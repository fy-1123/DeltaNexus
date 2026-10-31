package com.deltanexus.system.match.raid;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.core.MatchGlobalConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 死亡盒服务（0.6.0Beta / W2-C D4，仅服务端）。
 *
 * <p>职责：玩家死亡时，把待掉落物品放进一个「死亡盒」容器方块。配置来自
 * {@link MatchGlobalConfig#deathBox()}（字段 enabled / block / contents / owner_only /
 * owner_only_seconds / despawn_seconds / marker_glow / fallback）。</p>
 *
 * <p>流程（方案文档 §2.6 九步）：</p>
 * <ol>
 *   <li>死亡点方块坐标（脚部向下取整）作为基准；</li>
 *   <li>{@link DeathBoxPlacement#plan} 选落点（死亡点 → 向下 ≤8 → 螺旋 ≤4 → fallback）；</li>
 *   <li>{@link DeathBoxPlacement#place} 落位并回查容器，失败自动回滚；</li>
 *   <li>按格 {@link Container#setItem} 装填，容量不足的部分走 fallback；</li>
 *   <li>fallback（drop / keep）<b>绝不静默丢弃</b>：keep 先尝试塞回背包，仍放不下则掉在玩家脚下；</li>
 *   <li>写 {@code logs/deltanexus/match/death-box-<日期>.log}；</li>
 *   <li>owner_only / despawn 只记录进内存 {@link DeathBoxRecord} 列表，
 *       归属拦截与到期清理留给 W4（比赛规则）/ W5（世界规则）。</li>
 * </ol>
 *
 * <p>物品所有权约定：本方法把 {@code items} 中的非空堆<b>直接</b>放进容器或 fallback，
 * 调用方（死亡处理）必须在此前把这些堆从玩家背包移除，之后不要再引用它们。</p>
 */
public final class DeathBoxService {

    /** 死亡盒日志相对游戏目录的位置。 */
    public static final String LOG_DIR = "logs/deltanexus/match";
    /** 方块 id 解析失败时的兜底方块。 */
    public static final String FALLBACK_BLOCK = "minecraft:chest";

    /** 内存记录（归属/到期清理由后续任务消费）。 */
    private static final List<DeathBoxRecord> RECORDS = Collections.synchronizedList(new ArrayList<>());

    private DeathBoxService() {
    }

    /**
     * 为死亡玩家生成死亡盒。
     *
     * @param player 死亡的玩家（服务端）
     * @param items  待放入死亡盒的物品（调用方已从背包取出；空堆会被忽略）
     * @param nowMs  当前时间（毫秒，用于记录时间戳；测试可注入）
     * @return true = 成功生成并装填（或部分装填 + fallback）；false = 未生成（配置禁用/空物品/无合法落点且已 fallback）
     */
    public static boolean spawnFor(ServerPlayer player, List<ItemStack> items, long nowMs) {
        if (player == null) {
            return false;
        }
        List<ItemStack> payload = collectNonEmpty(items);
        if (payload.isEmpty()) {
            return false;
        }
        MatchGlobalConfig global = MatchGlobalConfig.get();
        MatchGlobalConfig.DeathBox box = global == null ? null : global.deathBox();
        if (box == null || !box.enabled()) {
            // 功能关闭：物品由调用方自行处理（本服务不接管）。
            log("死亡盒已禁用，跳过 player=" + playerName(player));
            return false;
        }

        ServerLevel level = player.serverLevel();
        BlockState boxState = resolveBlockState(box.block());
        WorldProbe probe = new WorldProbe(level, boxState);

        BlockPos foot = BlockPos.containing(player.getX(), player.getY(), player.getZ());
        DeathBoxPlacement.Placement placement = DeathBoxPlacement.plan(
                foot.getX(), foot.getY(), foot.getZ(), probe);
        if (placement.isFallback()) {
            applyFallback(player, payload, box.fallback(), "无合法落点");
            log("无合法落点，fallback player=" + playerName(player) + " 物品数=" + payload.size()
                    + " fallback=" + box.fallback());
            return false;
        }

        if (!DeathBoxPlacement.place(placement, probe)) {
            applyFallback(player, payload, box.fallback(), "落位/容器校验失败");
            log("落位失败（已回滚），fallback player=" + playerName(player)
                    + " 目标=" + placement.x() + "," + placement.y() + "," + placement.z()
                    + " kind=" + placement.kind() + " fallback=" + box.fallback());
            return false;
        }

        BlockPos pos = new BlockPos(placement.x(), placement.y(), placement.z());
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (!(blockEntity instanceof Container container)) {
            // 理论上 verifyContainer 已保证，这里防御「校验后立刻被破坏」等竞态。
            probe.restore(pos.getX(), pos.getY(), pos.getZ(), 0);
            applyFallback(player, payload, box.fallback(), "容器方块实体丢失");
            log("容器方块实体丢失，fallback player=" + playerName(player));
            return false;
        }

        // 装填：按格 setItem，超容量部分走 fallback（绝不静默丢弃）。
        int slots = container.getContainerSize();
        List<ItemStack> leftover = new ArrayList<>();
        for (int i = 0; i < payload.size(); i++) {
            ItemStack stack = payload.get(i);
            if (i < slots) {
                container.setItem(i, stack);
            } else {
                leftover.add(stack);
            }
        }
        container.setChanged();
        if (!leftover.isEmpty()) {
            applyFallback(player, leftover, box.fallback(), "容器容量不足");
            log("容器容量不足，多余物品 fallback player=" + playerName(player)
                    + " leftover=" + leftover.size() + " slots=" + slots);
        }

        DeathBoxRecord record = new DeathBoxRecord(
                player.getUUID(),
                playerName(player),
                pos.getX(), pos.getY(), pos.getZ(),
                box.block(), box.contents(), placement.kind().name(),
                box.ownerOnly(), box.ownerOnlySeconds(), box.despawnSeconds(), box.markerGlow(),
                nowMs, payload.size());
        RECORDS.add(record);

        log("生成死亡盒 player=" + playerName(player)
                + " pos=" + pos.getX() + "," + pos.getY() + "," + pos.getZ()
                + " kind=" + placement.kind() + " block=" + box.block()
                + " items=" + payload.size() + " ownerOnly=" + box.ownerOnly()
                + " despawn=" + box.despawnSeconds());
        return true;
    }

    // ------------------------------------------------------------------
    // 内存记录（归属/清理留给 W4/W5）
    // ------------------------------------------------------------------

    /**
     * @return 本次服务器运行期间已知的死亡盒记录（只读快照）。
     */
    public static List<DeathBoxRecord> records() {
        synchronized (RECORDS) {
            return List.copyOf(RECORDS);
        }
    }

    /**
     * @param ownerId 玩家 UUID
     * @return 该玩家名下的死亡盒记录（只读快照，可能为空）
     */
    public static List<DeathBoxRecord> recordsOf(UUID ownerId) {
        List<DeathBoxRecord> out = new ArrayList<>();
        synchronized (RECORDS) {
            for (DeathBoxRecord record : RECORDS) {
                if (record.ownerId().equals(ownerId)) {
                    out.add(record);
                }
            }
        }
        return List.copyOf(out);
    }

    /** 清空内存记录（测试/换地图用）。 */
    public static void clearRecords() {
        RECORDS.clear();
    }

    // ------------------------------------------------------------------
    // 真实世界探针
    // ------------------------------------------------------------------

    /**
     * 真实世界探针：{@link ServerLevel} + 目标方块状态。
     *
     * <p>{@link #setBlock} 写入前记录原 {@link BlockState}，{@link #restore} 据此回滚；
     * 因此 {@link DeathBoxPlacement#place} 传 {@code backup = 0} 即可。</p>
     */
    private static final class WorldProbe implements DeathBoxProbe {

        private final ServerLevel level;
        private final BlockState boxState;
        /** 待回滚的原方块状态（按坐标记录；setBlock 失败也保留，restore 幂等）。 */
        private final Map<BlockPos, BlockState> backups = new HashMap<>();

        WorldProbe(ServerLevel level, BlockState boxState) {
            this.level = level;
            this.boxState = boxState;
        }

        @Override
        public boolean canReplace(int x, int y, int z) {
            if (y < minBuildY() || y > maxBuildY()) {
                return false;
            }
            BlockPos pos = new BlockPos(x, y, z);
            BlockState state = level.getBlockState(pos);
            if (state.canBeReplaced()) {
                return true;
            }
            // 1.20.1 里地毯 / 雪层不一定 canBeReplaced，但允许被死亡盒替换（方案 §2.6 第 2 步）。
            Block block = state.getBlock();
            return block instanceof CarpetBlock || block instanceof SnowLayerBlock;
        }

        @Override
        public boolean hasSolidSupport(int x, int y, int z) {
            BlockPos below = new BlockPos(x, y - 1, z);
            return level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
        }

        @Override
        public boolean canPlace(int x, int y, int z) {
            return canReplace(x, y, z) && hasSolidSupport(x, y, z);
        }

        @Override
        public int minBuildY() {
            return level.getMinBuildHeight();
        }

        @Override
        public int maxBuildY() {
            return level.getMaxBuildHeight() - 1;
        }

        @Override
        public boolean occupied(int x, int y, int z) {
            if (recordsContain(x, y, z)) {
                return true;
            }
            BlockPos pos = new BlockPos(x, y, z);
            return level.getBlockEntity(pos) instanceof Container;
        }

        @Override
        public boolean setBlock(int x, int y, int z) {
            BlockPos pos = new BlockPos(x, y, z);
            backups.putIfAbsent(pos, level.getBlockState(pos));
            return level.setBlock(pos, boxState, 3);
        }

        @Override
        public boolean verifyContainer(int x, int y, int z) {
            BlockPos pos = new BlockPos(x, y, z);
            if (!(level.getBlockEntity(pos) instanceof Container)) {
                return false;
            }
            return level.getBlockState(pos).getBlock() == boxState.getBlock();
        }

        @Override
        public void restore(int x, int y, int z, int backup) {
            BlockPos pos = new BlockPos(x, y, z);
            BlockState previous = backups.remove(pos);
            if (previous != null) {
                level.setBlock(pos, previous, 3);
            }
        }
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    private static List<ItemStack> collectNonEmpty(List<ItemStack> items) {
        List<ItemStack> out = new ArrayList<>();
        if (items == null) {
            return out;
        }
        for (ItemStack stack : items) {
            if (stack != null && !stack.isEmpty()) {
                out.add(stack);
            }
        }
        return out;
    }

    /**
     * fallback：keep 先尝试塞回背包；仍放不下（或 drop 模式）则掉在玩家脚下。
     * 任何情况下都不删除物品（物品守恒）。
     */
    private static void applyFallback(ServerPlayer player, List<ItemStack> items, String mode, String reason) {
        boolean keep = "keep".equalsIgnoreCase(mode);
        int kept = 0;
        int dropped = 0;
        for (ItemStack stack : items) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            if (keep && player.getInventory().add(stack)) {
                kept++;
                continue;
            }
            player.drop(stack, false);
            dropped++;
        }
        log("fallback mode=" + mode + " reason=" + reason
                + " player=" + playerName(player) + " kept=" + kept + " dropped=" + dropped);
    }

    /** 解析配置里的方块 id；非法/缺失回退 {@value #FALLBACK_BLOCK}。 */
    private static BlockState resolveBlockState(String blockId) {
        Block block = null;
        if (blockId != null && !blockId.isBlank()) {
            ResourceLocation id = ResourceLocation.tryParse(blockId.trim());
            if (id != null) {
                block = BuiltInRegistries.BLOCK.getOptional(id).orElse(null);
            }
        }
        if (block == null || block == Blocks.AIR) {
            if (blockId != null && !blockId.isBlank()) {
                log("方块 id 非法，回退 " + FALLBACK_BLOCK + ": " + blockId);
            }
            block = Blocks.CHEST;
        }
        return block.defaultBlockState();
    }

    private static boolean recordsContain(int x, int y, int z) {
        synchronized (RECORDS) {
            for (DeathBoxRecord record : RECORDS) {
                if (record.x() == x && record.y() == y && record.z() == z) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String playerName(ServerPlayer player) {
        try {
            return player.getGameProfile().getName();
        } catch (RuntimeException e) {
            return player.getUUID().toString();
        }
    }

    /** 写内存日志 + {@code logs/deltanexus/match/death-box-<日期>.log}（失败只告警）。 */
    private static void log(String line) {
        DeltaNexus.LOGGER.info("[DN][死亡盒] {}", line);
        try {
            Path file = FMLPaths.GAMEDIR.get().resolve(LOG_DIR)
                    .resolve("death-box-" + LocalDate.now() + ".log");
            Files.createDirectories(file.getParent());
            String text = "[" + LocalDateTime.now() + "] " + line + System.lineSeparator();
            Files.writeString(file, text, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 死亡盒日志写入失败: {}", e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // 记录
    // ------------------------------------------------------------------

    /**
     * 死亡盒记录（内存；用于 owner_only 归属校验与 despawn 到期清理）。
     *
     * @param ownerId          死亡玩家 UUID
     * @param ownerName        死亡玩家名（日志/调试）
     * @param x                方块 x
     * @param y                方块 y
     * @param z                方块 z
     * @param blockId          容器方块 id
     * @param contents         配置的物品来源策略（all / carried / loot）
     * @param placementKind    落点类型（DIRECT / DOWN_SCAN / SPIRAL）
     * @param ownerOnly        是否仅归属者可见/可开
     * @param ownerOnlySeconds 归属保护时长（0 = 永久归属）
     * @param despawnSeconds   过期清理时长（0 = 不自动消失）
     * @param markerGlow       是否发光标记
     * @param createdAtMs      生成时间（毫秒）
     * @param itemCount        放入的物品堆数
     */
    public record DeathBoxRecord(UUID ownerId, String ownerName, int x, int y, int z,
                                 String blockId, String contents, String placementKind,
                                 boolean ownerOnly, int ownerOnlySeconds, int despawnSeconds,
                                 boolean markerGlow, long createdAtMs, int itemCount) {

        /**
         * @param nowMs 当前时间（毫秒）
         * @return 当前是否仍处于归属者保护期（owner_only 关闭或永久保护时为 true）
         */
        public boolean isOwnerProtected(long nowMs) {
            if (!ownerOnly) {
                return false;
            }
            return ownerOnlySeconds <= 0 || nowMs - createdAtMs < ownerOnlySeconds * 1000L;
        }

        /**
         * @param nowMs 当前时间（毫秒）
         * @return 是否已到自动清理时间（despawn_seconds = 0 表示不清理）
         */
        public boolean isExpired(long nowMs) {
            return despawnSeconds > 0 && nowMs - createdAtMs >= despawnSeconds * 1000L;
        }
    }
}
