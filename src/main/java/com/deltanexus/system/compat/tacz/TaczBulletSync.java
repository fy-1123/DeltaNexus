package com.deltanexus.system.compat.tacz;

import com.deltanexus.system.bullet.BulletAmmoEntry;
import com.deltanexus.system.bullet.BulletAmmoNbt;
import com.deltanexus.system.bullet.BulletConfig;
import com.deltanexus.system.bullet.BulletService;
import com.deltanexus.system.bullet.BulletTier;
import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.grid.GridStore;
import com.deltanexus.system.grid.StoreContainer;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SLoadBulletPacket;
import com.deltanexus.system.network.packet.S2CBulletLevelsPacket;
import com.deltanexus.system.server.GearService;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 子弹选择的服务端同步与「单发装填」（W7 模块四；W13 #7 起带弹种维度）。
 *
 * <p>本类引用 TACZ 类型，<b>只在 TACZ 已加载时</b>由包处理器 / 事件在
 * {@code TaczRuntime.taczLoaded()} 分支内调用；未装 TACZ 时不会被加载。</p>
 *
 * <h2>子弹身份 = 弹种 × 等级（W13 #7）</h2>
 * <p>同一等级可以有多条不同数值的 tier（{@code bullets.json} 用 {@code items[]} 区分弹种），
 * 所以「可用集合」不再是纯等级列表，而是 {@link BulletAmmoEntry} 列表：TACZ 的所有弹药共用一个
 * 物品 {@code tacz:ammo}，真正区分弹种的是 TACZ AmmoId（{@code TaczBridge#ammoTypeId}）。
 * 客户端按条目循环/轮盘选择，服务端只接受真实存在的条目，不会出现「选了却装不上」。</p>
 *
 * <h2>背包拖拽单发装填</h2>
 * <p>玩家在背包界面把子弹拖到枪械上：服务端以当前容器光标栈为弹药来源，校验
 * 「该弹药原本就能装进这把枪」后扣 1 发、弹匣 +1 发，并把这一发的等级/弹种追加进
 * {@code dn.MagLevels}/{@code dn.MagAmmo}（逐发记录，与换弹推演共用同一 NBT）。</p>
 */
public final class TaczBulletSync {

    /** 同步节拍（tick）。 */
    private static final int SYNC_INTERVAL = 20;

    /** 每个玩家上次同步的签名（选中条目 + 可用集合），用于节流。 */
    private static final Map<UUID, String> LAST_SIGNATURE = new ConcurrentHashMap<>();

    private static int tickCounter;

    private TaczBulletSync() {
    }

    // ------------------------------------------------------------------
    // 可用「弹种 × 等级」集合
    // ------------------------------------------------------------------

    /**
     * 扫描玩家背包（主背包 + 副手 + 已装备的胸挂/背包？仅物品栏，与旧语义一致），
     * 得到真实可用的「弹种 × 等级」条目（升序、去重）。
     *
     * @param player 玩家
     * @return 可用条目；无弹药返回空列表
     */
    public static List<BulletAmmoEntry> availableAmmo(ServerPlayer player) {
        List<BulletAmmoEntry> entries = new ArrayList<>(4);
        if (player == null) {
            return entries;
        }
        var inventory = player.getInventory();
        for (ItemStack stack : inventory.items) {
            collectAmmo(stack, entries);
        }
        for (ItemStack stack : inventory.offhand) {
            collectAmmo(stack, entries);
        }
        entries.sort(java.util.Comparator.comparingInt(BulletAmmoEntry::level)
                .thenComparing(BulletAmmoEntry::ammoId));
        List<BulletAmmoEntry> dedup = new ArrayList<>(entries.size());
        for (BulletAmmoEntry entry : entries) {
            if (!dedup.contains(entry)) {
                dedup.add(entry);
            }
        }
        return dedup;
    }

    private static void collectAmmo(ItemStack stack, List<BulletAmmoEntry> out) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        try {
            if (TaczBridge.isAmmo(stack)) {
                out.add(new BulletAmmoEntry(TaczBridge.tierAmmoId(stack), TaczBridge.tierOf(stack)));
            } else if (TaczBridge.isAmmoBox(stack)) {
                out.add(new BulletAmmoEntry(TaczBridge.tierAmmoId(stack), TaczBridge.ammoBoxTier(stack)));
            }
        } catch (RuntimeException ignored) {
            // 单个物品识别失败不影响其它弹药
        }
    }

    /**
     * 扫描玩家背包，得到真实可用的子弹等级集合（升序去重）。
     *
     * <p>保留旧 API：等级维度仍被 HUD/短按 R 的旧路径使用；数据源统一为 {@link #availableAmmo}。</p>
     *
     * @param player 玩家
     * @return 可用等级；无弹药返回空列表
     */
    public static List<Integer> availableLevels(ServerPlayer player) {
        List<Integer> levels = new ArrayList<>(4);
        for (BulletAmmoEntry entry : availableAmmo(player)) {
            if (levels.isEmpty() || levels.get(levels.size() - 1) != entry.level()) {
                levels.add(entry.level());
            }
        }
        return levels;
    }

    // ------------------------------------------------------------------
    // 同步
    // ------------------------------------------------------------------

    /**
     * 立即把当前选择与可用集合下发给客户端。
     *
     * @param player 玩家
     */
    public static void sync(ServerPlayer player) {
        if (player == null) {
            return;
        }
        sendState(player, availableAmmo(player));
    }

    private static void sendState(ServerPlayer player, List<BulletAmmoEntry> entries) {
        List<Integer> levels = new ArrayList<>(4);
        for (BulletAmmoEntry entry : entries) {
            if (levels.isEmpty() || levels.get(levels.size() - 1) != entry.level()) {
                levels.add(entry.level());
            }
        }
        int[] levelArray = new int[levels.size()];
        for (int i = 0; i < levelArray.length; i++) {
            levelArray[i] = levels.get(i);
        }
        String[] ammoIds = new String[entries.size()];
        int[] ammoLevels = new int[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            ammoIds[i] = entries.get(i).ammoId();
            ammoLevels[i] = entries.get(i).level();
        }
        int selected = BulletService.selectedLevel(player.getUUID());
        String selectedAmmoId = BulletService.selectedAmmoId(player.getUUID());
        PacketHandler.sendToPlayer(player,
                new S2CBulletLevelsPacket(selected, selectedAmmoId, ammoIds, ammoLevels, levelArray));
        LAST_SIGNATURE.put(player.getUUID(), signature(selected, selectedAmmoId, ammoIds, ammoLevels));
    }

    /**
     * 周期性同步：由 {@code TaczBulletEvents.tick} 每 tick 调用，内部按 {@value #SYNC_INTERVAL} 节流，
     * 且只在「选中条目 / 可用集合」变化时才发包。
     *
     * @param server 服务端
     */
    public static void tick(MinecraftServer server) {
        if (server == null) {
            return;
        }
        if (++tickCounter % SYNC_INTERVAL != 0) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            List<BulletAmmoEntry> entries = availableAmmo(player);
            String[] ammoIds = new String[entries.size()];
            int[] ammoLevels = new int[entries.size()];
            for (int i = 0; i < entries.size(); i++) {
                ammoIds[i] = entries.get(i).ammoId();
                ammoLevels[i] = entries.get(i).level();
            }
            int selected = BulletService.selectedLevel(player.getUUID());
            String selectedAmmoId = BulletService.selectedAmmoId(player.getUUID());
            String signature = signature(selected, selectedAmmoId, ammoIds, ammoLevels);
            if (!signature.equals(LAST_SIGNATURE.get(player.getUUID()))) {
                sendState(player, entries);
            }
        }
    }

    private static String signature(int selected, String selectedAmmoId, String[] ammoIds, int[] ammoLevels) {
        StringBuilder builder = new StringBuilder(24 + ammoIds.length * 12);
        builder.append(selected).append(':').append(selectedAmmoId).append(':');
        for (int i = 0; i < ammoIds.length; i++) {
            builder.append(ammoIds[i]).append('/').append(ammoLevels[i]).append(',');
        }
        return builder.toString();
    }

    /** 玩家登出清理。 */
    public static void clear(UUID playerId) {
        LAST_SIGNATURE.remove(playerId);
    }

    // ------------------------------------------------------------------
    // 切换子弹（W13 #7：按「弹种 × 等级」）
    // ------------------------------------------------------------------

    /**
     * 设置玩家选中等级（旧语义：只按等级，弹种置空）。
     *
     * <p>等级会被夹到「可用等级集合」内（集合为空时只按配置范围夹取）。</p>
     *
     * @param player 玩家
     * @param level  目标等级
     */
    public static void selectLevel(ServerPlayer player, int level) {
        if (player == null) {
            return;
        }
        List<Integer> levels = availableLevels(player);
        int target = BulletTier.clampLevel(level);
        if (!levels.isEmpty() && !levels.contains(target)) {
            target = nearest(levels, target);
        }
        BulletService.setSelectedLevel(player.getUUID(), target);
        sync(player);
    }

    /**
     * 设置玩家选中的「弹种 × 等级」（W13 #7）。
     *
     * <p>服务端只在<b>真实可用</b>的条目里选择：
     * <ol>
     *   <li>弹种为空 → 退回 {@link #selectLevel(ServerPlayer, int)}；</li>
     *   <li>精确命中 {@code (弹种, 等级)} → 采用；</li>
     *   <li>该弹种存在但等级不匹配 → 取该弹种里最接近的等级；</li>
     *   <li>该弹种完全没有 → 退回全局最接近等级（弹种置空），避免玩家卡在装不上的选择。</li>
     * </ol>
     * 同等级不同弹种不会被混为一谈：第 2/3 步只在该弹种的条目里找。</p>
     *
     * @param player 玩家
     * @param ammoId 目标弹种 id（null/空白 → 只按等级）
     * @param level  目标等级
     */
    public static void selectAmmo(ServerPlayer player, String ammoId, int level) {
        if (player == null) {
            return;
        }
        String key = ammoId == null ? "" : ammoId.trim().toLowerCase(java.util.Locale.ROOT);
        if (key.isEmpty()) {
            selectLevel(player, level);
            return;
        }
        List<BulletAmmoEntry> entries = availableAmmo(player);
        int target = BulletTier.clampLevel(level);
        BulletAmmoEntry best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (BulletAmmoEntry entry : entries) {
            if (!entry.ammoId().equals(key)) {
                continue;
            }
            int distance = Math.abs(entry.level() - target);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = entry;
            }
        }
        if (best == null) {
            // 该弹种一件都没有：退回全局最近等级（旧语义），保证选中的一定是能装上的
            List<Integer> levels = availableLevels(player);
            int fallback = levels.isEmpty() ? target : nearest(levels, target);
            BulletService.setSelectedLevel(player.getUUID(), fallback);
            sync(player);
            return;
        }
        BulletService.selectAmmo(player.getUUID(), best.ammoId(), best.level());
        sync(player);
    }

    private static int nearest(List<Integer> sorted, int target) {
        int best = sorted.get(0);
        for (int level : sorted) {
            if (Math.abs(level - target) < Math.abs(best - target)) {
                best = level;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------
    // 背包拖拽单发装填
    // ------------------------------------------------------------------

    /**
     * 把光标上的 1 发子弹装进指定枪械（一次拖拽 = 一次装填）。
     *
     * @param player 玩家
     * @param target {@link C2SLoadBulletPacket#TARGET_RIG} /
     *               {@link C2SLoadBulletPacket#TARGET_BACKPACK} /
     *               {@link C2SLoadBulletPacket#TARGET_MENU}
     * @param cell   网格格号或菜单槽位下标
     */
    public static void loadOne(ServerPlayer player, int target, int cell) {
        if (player == null || player.containerMenu == null) {
            return;
        }
        ItemStack carried = player.containerMenu.getCarried();
        if (!TaczBridge.isAmmo(carried)) {
            return;
        }
        ItemStack gun = resolveGun(player, target, cell);
        if (gun == null || gun.isEmpty() || !TaczBridge.isGun(gun)) {
            return;
        }
        if (!TaczBridge.isAmmoOfGun(gun, carried)) {
            feedback(player, Component.translatable("msg.dn.bullet.incompatible"));
            return;
        }
        int capacity = TaczBridge.magazineCapacity(gun);
        int current = TaczBridge.currentAmmoCount(gun);
        if (capacity <= 0 || current >= capacity) {
            feedback(player, Component.translatable("msg.dn.bullet.full"));
            return;
        }
        String ammoId = TaczBridge.tierAmmoId(carried);
        int level = BulletTier.clampLevel(TaczBridge.tierOf(carried));
        // 把弹种规范化到弹药堆 NBT 上，后续同堆弹药都能按弹种识别（W13 #7）
        BulletAmmoNbt.setAmmoId(carried, ammoId);
        TaczBridge.setCurrentAmmoCount(gun, current + 1);
        BulletAmmoNbt.pushMagazineLevel(gun, level);
        BulletAmmoNbt.pushMagazineAmmo(gun, ammoId);

        ItemStack remain = carried.copy();
        remain.shrink(1);
        player.containerMenu.setCarried(remain.isEmpty() ? ItemStack.EMPTY : remain);
        player.containerMenu.broadcastChanges();

        if (target == C2SLoadBulletPacket.TARGET_RIG || target == C2SLoadBulletPacket.TARGET_BACKPACK) {
            commitGear(player, target);
        }
        feedback(player, Component.translatable("msg.dn.bullet.loaded", level));
        sync(player);
    }

    /**
     * 解析枪械：胸挂/背包网格按锚点格取；菜单槽位按槽位下标取。
     *
     * @return 枪械栈（活引用，可直接修改）；未找到返回 {@code null}
     */
    private static ItemStack resolveGun(ServerPlayer player, int target, int cell) {
        if (target == C2SLoadBulletPacket.TARGET_MENU) {
            if (cell < 0 || cell >= player.containerMenu.slots.size()) {
                return null;
            }
            return player.containerMenu.slots.get(cell).getItem();
        }
        GearKind kind = target == C2SLoadBulletPacket.TARGET_RIG ? GearKind.RIG : GearKind.BACKPACK;
        ItemStack gear = GearService.equipped(player, kind);
        if (gear.isEmpty()) {
            return null;
        }
        GridStore store = GearService.store(gear);
        if (store == null) {
            return null;
        }
        int anchor = store.anchorAt(cell);
        int targetCell = anchor >= 0 ? anchor : cell;
        StoreContainer container = new StoreContainer(store);
        return container.getItem(targetCell);
    }

    private static void commitGear(ServerPlayer player, int target) {
        GearKind kind = target == C2SLoadBulletPacket.TARGET_RIG ? GearKind.RIG : GearKind.BACKPACK;
        ItemStack gear = GearService.equipped(player, kind);
        GridStore store = GearService.store(gear);
        if (store != null) {
            GearService.commit(gear, store);
        }
    }

    private static void feedback(ServerPlayer player, Component message) {
        player.displayClientMessage(message, true);
    }

    /** 配置里的默认等级（供 HUD 在无选择时展示）。 */
    public static int defaultLevel() {
        return BulletConfig.get().defaultLevel();
    }
}
