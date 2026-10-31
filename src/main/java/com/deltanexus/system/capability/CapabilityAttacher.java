package com.deltanexus.system.capability;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.api.IPlayerData;
import com.deltanexus.system.config.ModConfig;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityManager;
import net.minecraftforge.common.capabilities.CapabilityToken;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.event.AttachCapabilitiesEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Deque;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

/**
 * Capability 绑定器。
 *
 * <p>阶段 6 要求：不依赖 {@code @CapabilityInject} 注解，
 * 改用 {@link AttachCapabilityEvent} 事件绑定 Capability 到玩家实体 ——
 * 这是最兼容 Forge 和 Mohist 混合服务端的方式。</p>
 *
 * <p>2.0.7Alpha 重构（死亡数据安全）：死亡 → 重生 → 登录三层防护统一收口到
 * {@link #restoreFromBackup}。修复旧版 {@code isEmptyData} 把「登录补齐的解锁位」
 * 误判为有数据、导致死亡备份恢复永不触发的问题；备份同时落盘
 * {@code config/deltanexus/backup/<uuid>.dat}（SNBT），服务器重启亦不丢失。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID)
public final class CapabilityAttacher {

    public static final Capability<IPlayerData> PLAYER_DATA =
            CapabilityManager.get(new CapabilityToken<>() { });

    private CapabilityAttacher() {
    }

    /** MOD 总线：注册能力类型。 */
    @Mod.EventBusSubscriber(modid = DeltaNexus.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static class Register {
        @SubscribeEvent
        public static void onRegisterCapabilities(RegisterCapabilitiesEvent event) {
            event.register(IPlayerData.class);
        }
    }

    /** FORGE 总线：绑定到玩家实体。 */
    @SubscribeEvent
    public static void onAttachCapability(AttachCapabilitiesEvent<Entity> event) {
        if (event.getObject() instanceof Player) {
            event.addCapability(ResourceLocation.fromNamespaceAndPath(DeltaNexus.MODID, "player_data"), new PlayerDataImpl());
        }
    }

    /**
     * 死亡重生 / 维度切换时保留仓库与任务数据（强制完整序列化，避免空标签丢数据）。
     * 源数据为空（异常路径）时不再复制空数据，而是优先从死亡备份恢复。
     */
    @SubscribeEvent
    public static void onPlayerClone(PlayerEvent.Clone event) {
        event.getOriginal().getCapability(PLAYER_DATA).ifPresent(old -> {
            boolean oldEmpty = old instanceof PlayerDataImpl impl && isEmptyData(impl);
            if (oldEmpty) {
                // 源数据为空（Clone 触发时机异常/源实体能力已被清空）：直接尝试从备份恢复，
                // 避免把空数据写入新实体（重生/登录兜底随后也会处理）
                restoreFromBackup(event.getEntity());
                return;
            }
            CompoundTag tag = old instanceof PlayerDataImpl impl
                    ? impl.serializeFull()
                    : old.serializeNBT();
            event.getEntity().getCapability(PLAYER_DATA).ifPresent(newData ->
                    newData.deserializeNBT(tag));
        });
    }

    // ------------------------------------------------------------------
    // 死亡数据备份（2.0.4Alpha 引入；2.0.7Alpha 重构：内存 + 磁盘双份，重启不丢）
    // ------------------------------------------------------------------

    /** 死亡备份目录（存档级持久化：死亡即写盘，服务器重启不丢失）。 */
    private static final Path BACKUP_DIR = FMLPaths.CONFIGDIR.get().resolve("deltanexus/backup");

    /** 死亡实体数据备份（内存快照；磁盘文件为持久兜底）。 */
    private static final java.util.Map<java.util.UUID, net.minecraft.nbt.CompoundTag> DEATH_BACKUP =
            new ConcurrentHashMap<>();

    /** 本轮生命周期内已写过濒死快照的玩家（复活后清除，避免每 tick 重复写盘）。 */
    private static final java.util.Set<UUID> DEATH_SNAPSHOT_DONE = ConcurrentHashMap.newKeySet();

    private static Path backupPath(UUID uuid) {
        return BACKUP_DIR.resolve(uuid + ".dat");
    }

    /**
     * 濒死检测（0.2.0Beta 修复 setHealth 死亡丢数据）：
     * 有些死亡路径（插件/命令直接 {@code setHealth(0)}、异常清血）不触发
     * {@link net.minecraftforge.event.entity.living.LivingDeathEvent}，
     * 因此在玩家 tick 里检测「已死亡/濒死」并立即快照，作为 die() 之外的可靠兜底。
     */
    @SubscribeEvent
    public static void onPlayerTick(net.minecraftforge.event.TickEvent.PlayerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) {
            return;
        }
        if (!(event.player instanceof net.minecraft.server.level.ServerPlayer sp)) {
            return;
        }
        boolean dying = sp.isDeadOrDying() || sp.getHealth() <= 0.0F;
        if (dying) {
            if (DEATH_SNAPSHOT_DONE.add(sp.getUUID())) {
                snapshot(sp, "濒死");
            }
        } else {
            DEATH_SNAPSHOT_DONE.remove(sp.getUUID());
        }
    }

    /** 玩家死亡：备份 capability 完整数据（内存 + 磁盘，供重生/登录兜底恢复）。 */
    @SubscribeEvent
    public static void onPlayerDeath(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
            snapshot(player, "死亡");
            // 0.6.0Beta（W2-E）：战局死亡流程——死亡登记、死亡盒、hooks.on_death、重入判定
            // 0.6.0Beta（W4-C）：带击杀者（爆破局击杀奖励需要）
            // 0.6.0Beta（W5-B）：击杀实体触发战利品表（by_trigger 未配置时为无操作）
            net.minecraft.server.level.ServerPlayer killer =
                    event.getSource().getEntity() instanceof net.minecraft.server.level.ServerPlayer k ? k : null;
            if (killer != null) {
                com.deltanexus.system.loot.LootService.onEntityKill(killer, event.getEntity());
            }
            com.deltanexus.system.match.core.MatchEvents.onPlayerDeath(player, killer);
        }
    }

    /** 玩家登出：再写一份快照（保证每个有进度的玩家"至少保留一份"最新数据）。 */
    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp) {
            snapshot(sp, "登出");
            // 0.3.0Beta：登出后清占位物 + 释放网格脏标记缓存
            com.deltanexus.system.grid.core.GridService.onPlayerLoggedOut(sp);
            // 0.6.0Beta（W2-E）：登出即移出战局，避免幽灵玩家一直占位
            com.deltanexus.system.match.core.MatchEvents.onPlayerLoggedOut(sp);
            // 0.6.0Beta（W5-B）：登出清理进行中的搜索会话
            com.deltanexus.system.loot.LootSearchService.clearPlayer(sp.getUUID());
        }
    }

    /**
     * 写一份玩家数据快照（内存 + 磁盘）。
     *
     * <p><b>绝不写入空数据</b>：空标签或"无进度"的数据不会覆盖已有备份，
     * 这样任何"被清空"的异常路径都不会把唯一副本覆盖掉。</p>
     */
    private static void snapshot(net.minecraft.server.level.ServerPlayer player, String reason) {
        player.getCapability(PLAYER_DATA).ifPresent(d -> {
            try {
                net.minecraft.nbt.CompoundTag tag = d instanceof PlayerDataImpl impl
                        ? impl.serializeFull() : d.serializeNBT();
                if (tag == null || tag.isEmpty()) {
                    return;
                }
                if (d instanceof PlayerDataImpl impl && isEmptyData(impl)) {
                    // 无进度：不覆盖旧备份（可能正是被清空的现场）
                    return;
                }
                // 问题1修复：备份与“当前世界”绑定——否则新存档登录时会从配置目录里
                // 读到上一个存档的备份并恢复，表现为「不同存档的仓库数据一样」
                tag.putString(BACKUP_WORLD_KEY, worldKey());
                DEATH_BACKUP.put(player.getUUID(), tag);
                writeBackupFile(player.getUUID(), tag);
                DeltaNexus.LOGGER.info("[DN] 玩家 {} 数据快照（{}）：等级 {}，安全箱 Lv{} → {}",
                        player.getGameProfile().getName(), reason,
                        d.getWarehouseLevel(), d.getSafeBoxLevel(), backupPath(player.getUUID()));
            } catch (Exception e) {
                DeltaNexus.LOGGER.warn("[DN] 数据快照失败: {}", e.getMessage());
            }
        });
    }

    /** 备份中记录“来自哪个世界”的键（问题1：防止跨存档恢复导致仓库数据串档）。 */
    private static final String BACKUP_WORLD_KEY = "dn_world";

    /** 当前世界的唯一标识（存档名 + 种子 + 根路径）；无法取得时返回 "unknown"。 */
    private static String worldKey() {
        try {
            net.minecraft.server.MinecraftServer server =
                    net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
            if (server == null) {
                return "unknown";
            }
            // 只用“世界根目录绝对路径”作为标识：它能唯一区分存档，且不依赖任何可能变动的字段
            return server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                    .toAbsolutePath().toString();
        } catch (Throwable t) {
            return "unknown";
        }
    }

    /** 备份是否属于当前世界（任一侧无法判定时不阻止恢复；两侧都已知且不同才拒绝）。 */
    private static boolean backupBelongsToCurrentWorld(CompoundTag backup) {
        String tag = backup.getString(BACKUP_WORLD_KEY);
        String current = worldKey();
        if (tag == null || tag.isEmpty() || tag.equals("unknown") || current.equals("unknown")) {
            return true; // 旧备份 / 判定不可用：保持原有恢复行为，绝不因此丢数据
        }
        return tag.equals(current);
    }
    /** 管理员重置玩家数据时清除备份（否则登录兜底会把旧数据恢复回来）。 */
    public static void clearBackupFor(UUID uuid) {
        clearBackup(uuid);
    }

    /** 写磁盘备份（SNBT；失败仅告警，不影响内存备份）。 */
    private static void writeBackupFile(UUID uuid, CompoundTag tag) {
        try {
            Files.createDirectories(BACKUP_DIR);
            Files.writeString(backupPath(uuid), tag.toString(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 死亡备份写盘失败: {}", e.getMessage());
        }
    }

    /** 读取备份：内存优先，磁盘兜底（磁盘文件可读则回填内存）。 */
    private static CompoundTag readBackup(UUID uuid) {
        CompoundTag mem = DEATH_BACKUP.get(uuid);
        if (mem != null && !mem.isEmpty()) {
            return mem;
        }
        try {
            Path p = backupPath(uuid);
            if (Files.exists(p)) {
                Tag parsed = TagParser.parseTag(Files.readString(p, StandardCharsets.UTF_8));
                if (parsed instanceof CompoundTag c && !c.isEmpty()) {
                    DEATH_BACKUP.put(uuid, c);
                    return c;
                }
            }
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 死亡备份磁盘读取失败: {}", e.getMessage());
        }
        return null;
    }

    /** 清除备份（内存 + 磁盘）。恢复成功后调用，避免陈旧备份复活旧数据。 */
    private static void clearBackup(UUID uuid) {
        DEATH_BACKUP.remove(uuid);
        try {
            Files.deleteIfExists(backupPath(uuid));
        } catch (Exception ignored) {
        }
    }

    /**
     * 数据是否「没有玩家进度」（未初始化 / 被异常清空 = true）。
     *
     * <p>2.0.7Alpha 修复：不再检查解锁位 —— 新实体构造时即按 base_slots 预解锁 108 格、
     * 登录还会补齐 12 行，解锁位恒非空；旧实现因此永远判定「有数据」，
     * 导致死亡备份恢复永不触发（Mohist 等 Clone 不触发环境直接丢光数据）。
     * 判定只看等级/物品/任务等真实进度，与登录补齐的解锁位无关。</p>
     */
    private static boolean isEmptyData(PlayerDataImpl impl) {
        return impl.getWarehouseLevel() <= 0
                && impl.getSafeBoxLevel() <= 0
                && impl.getAllTasks().values().stream().allMatch(Deque::isEmpty)
                && hasNoRealItem(impl.getWarehouseHandler())
                && hasNoRealItem(impl.getSafeBoxHandler());
    }

    /**
     * 0.3.0Beta：占位物（{@code blocked_slot}）不算进度。
     *
     * <p>旧实现直接判「格子是否为空」，一旦仓库里只剩下网格占位物（跨格物品被取走后的残留、
     * 或异常中断留下的残局），就会被判定为「有进度」，从而阻断死亡备份恢复。</p>
     */
    private static boolean hasNoRealItem(net.minecraftforge.items.ItemStackHandler handler) {
        for (int i = 0; i < handler.getSlots(); i++) {
            net.minecraft.world.item.ItemStack stack = handler.getStackInSlot(i);
            if (stack.isEmpty() || com.deltanexus.system.grid.core.GridTags.isSlave(stack)) {
                continue;
            }
            return false;
        }
        return true;
    }

    /**
     * 统一恢复入口：当前数据无进度且存在备份时，从备份恢复完整数据
     * （仓库/安全箱/任务一体）。返回是否恢复成功。
     */
    private static boolean restoreFromBackup(Entity entity) {
        if (entity == null) {
            return false;
        }
        final boolean[] restored = {false};
        entity.getCapability(PLAYER_DATA).ifPresent(d -> {
            if (d instanceof PlayerDataImpl impl && isEmptyData(impl)) {
                CompoundTag backup = readBackup(entity.getUUID());
                if (backup != null && !backupBelongsToCurrentWorld(backup)) {
                    // 问题1修复：该备份来自另一个存档 —— 绝不跨存档恢复，
                    // 否则新建世界时会把上一个世界的仓库/安全箱数据“继承”过来。
                    DeltaNexus.LOGGER.info("[DN] 忽略来自其它存档的数据备份（实体 {}）：备份世界={}，当前世界={}",
                            entity.getUUID(), backup.getString(BACKUP_WORLD_KEY), worldKey());
                    return;
                }
                if (backup != null) {
                    try {
                        impl.deserializeNBT(backup);
                        // 0.2.0Beta：恢复后**保留**备份（每个玩家至少留一份数据，防再次被清空）
                        restored[0] = true;
                        DeltaNexus.LOGGER.info("[DN] 已从数据备份恢复玩家 {}：等级 {}，安全箱 Lv{}",
                                entity instanceof Player p ? p.getGameProfile().getName() : entity.getUUID(),
                                impl.getWarehouseLevel(), impl.getSafeBoxLevel());
                    } catch (Exception e) {
                        DeltaNexus.LOGGER.warn("[DN] 数据备份恢复失败: {}", e.getMessage());
                    }
                }
            }
        });
        return restored[0];
    }

    /**
     * 0.6.0Beta（W5-B）：方块破坏触发战利品表（全仓库原先没有 BlockEvent.BreakEvent 订阅者）。
     */
    @SubscribeEvent
    public static void onBlockBreak(net.minecraftforge.event.level.BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof net.minecraft.server.level.ServerPlayer sp) {
            com.deltanexus.system.loot.LootService.onBlockBreak(sp, event.getPos(), null);
        }
    }

    /** 2.0.5Alpha：玩家重生后立即从死亡备份恢复（比登录兜底更早，覆盖 Clone 未触发的场景）。 */
    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        restoreFromBackup(event.getEntity());
        // 0.3.0Beta：维度切换/重生后清掉运行态占位物（重建由下一 tick 求解完成）
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp) {
            com.deltanexus.system.grid.core.GridService.onPlayerLoaded(sp);
            // 0.6.0Beta（W2-E）：战局重生——允许重入则传回出生点，不允许则送回大厅
            com.deltanexus.system.match.core.MatchEvents.onPlayerRespawn(sp);
        }
    }

    /**
     * 玩家登录：在线模式下重置任务在线段开始时间（离线时间不计入制造计时）。
     * 登录事件在玩家数据加载完成后触发，capability 已可用。
     */
    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        // 2.0.2Alpha：登录即推送格式背包配置（物品尺寸 + 快捷栏规则 + 类配置），客户端渲染与服务端一致
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp) {
            com.deltanexus.system.server.ManufacturingService.sendGridConfig(sp);
            // 2.0.9Alpha：登录即推送服务端 GUI 白名单（与客户端白名单取并集，命中任意即用原版 GUI）
            com.deltanexus.system.server.ManufacturingService.sendUiWhitelist(sp);
            // 交易行目录：登录即下发——否则仓库界面的「出售」在没打开过交易行时识别不出可回收物品
            com.deltanexus.system.server.TradeService.sendSync(sp);
            // 0.6.0Beta：登录即下发世界规则开关（按维度的功能位图，客户端据此隐藏被禁用的入口）
            com.deltanexus.system.match.worldrule.WorldRuleService.sendTo(sp);
        }
        // 2.0.10Alpha：0 级玩家解锁由 base_slots 配置决定（默认 9 = 首行），
        // 升级通过升级树 unlockUpTo 逐步解锁更多行；渲染/滚动按玩家实际解锁行数展示，
        // 未解锁行完全不渲染。用 setUnlockedSlots（可缩小）纠正旧版本把 0 级强制解锁到
        // 视口 12 行（108 格）的历史数据——看玩家解锁了多少，而非仓库总行数/视口行数。
        event.getEntity().getCapability(PLAYER_DATA).ifPresent(data -> {
            if (data.getWarehouseLevel() <= 0) {
                data.setUnlockedSlots(Math.min(ModConfig.baseSlots(), data.getCapacity()));
            }
        });
        // 2.0.4Alpha/2.0.7Alpha：数据备份兜底恢复（Clone 未触发且新数据无进度时）
        // 0.2.0Beta：不再恢复后清除备份（每个玩家至少保留一份）；管理员 /dn data reset 会显式清除
        restoreFromBackup(event.getEntity());
        // 0.3.0Beta：加载路径扫描并清除历史残留占位物（旧版本可能把它们写进存档）
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp) {
            com.deltanexus.system.grid.core.GridService.onPlayerLoaded(sp);
            // 0.5.0Beta：登录即同步胸挂/背包装备本体与几何（客户端界面要画装备槽图标）
            com.deltanexus.system.server.GearService.sendAllSync(sp);
            // 0.5.1Beta：登录下发 lore 渲染规则（P7 价格行 / P8 全局 lore，客户端 tooltip 实时追加）
            com.deltanexus.system.server.LoreRuleService.sendTo(sp);
        }
        if (!com.deltanexus.system.config.ModConfig.onlineMode()) {
            return;
        }
        event.getEntity().getCapability(PLAYER_DATA).ifPresent(data -> {
            long now = System.currentTimeMillis();
            for (var deque : data.getAllTasks().values()) {
                for (com.deltanexus.system.common.Task t : deque) {
                    if (t.status == com.deltanexus.system.common.TaskStatus.WAITING) {
                        t.startTime = now;
                    }
                }
            }
        });
    }
}
