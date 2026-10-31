package com.deltanexus.system.bullet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 换弹消耗计划（W7「混合弹夹 + 逐发等级」的纯逻辑推演）。
 *
 * <p>TACZ 的换弹消耗是<b>确定且可预测</b>的：{@code AbstractGunItem.findAndExtractInventoryAmmo}
 * 按物品栏槽位 0..N 顺序取「与该枪兼容」的弹药堆（含弹药盒），依次扣减直到凑够所需发数。
 * 本类按同样规则在内存里推演一遍，得到<b>每一发的等级序列</b>，用于换弹完成时写入枪械 NBT
 * （{@link BulletAmmoNbt#setMagazineLevels}）。</p>
 *
 * <p>「玩家切换子弹」的实现方式：换弹开始时若玩家选了某个等级，先用
 * {@link #reorderForSelection(List, int)} 算出重排后的槽位顺序（选中的等级排到前面），
 * 事件处理器按该顺序真正交换背包里的物品堆，TACZ 随后的消耗就自然按选中等级优先；
 * 本类只负责推演，不碰任何 MC 类型，可完整 GameTest。</p>
 */
public final class AmmoPlan {

    private AmmoPlan() {
    }

    /**
     * 推演一次换弹会消耗哪些等级。
     *
     * @param slots         物品栏快照（按 TACZ 消耗顺序，即槽位 0..N；可为 {@code null}）
     * @param need          需要的发数（{@code <= 0} → 空计划）
     * @param selectedLevel 玩家选择的等级（{@code <= 0} 表示不干预，按原有槽位顺序）
     * @return 计划（等级列表按装填顺序，{@link Plan#orderedSlots()} 为重排后的槽位顺序）
     */
    public static Plan planReload(List<AmmoSlot> slots, int need, int selectedLevel) {
        return planReload(slots, need, null, selectedLevel);
    }

    /**
     * 推演一次换弹会消耗哪些等级/弹种（W13 #7：按「弹种 × 等级」选择）。
     *
     * <p>选中弹种优先（{@code selectedAmmoId} 非空时精确匹配物品 id），其余弹药保持原槽位顺序排在后面；
     * 选中弹种为空时退回旧的「按等级优先」语义，旧配置/旧存档无痛。</p>
     *
     * @param slots          物品栏快照（按 TACZ 消耗顺序，即槽位 0..N；可为 {@code null}）
     * @param need           需要的发数（{@code <= 0} → 空计划）
     * @param selectedAmmoId 玩家选择的弹种 id（{@code null}/空 → 只按等级）
     * @param selectedLevel  玩家选择的等级（{@code <= 0} 表示不干预，按原有槽位顺序）
     * @return 计划（等级/弹种列表按装填顺序，{@link Plan#orderedSlots()} 为重排后的槽位顺序）
     */
    public static Plan planReload(List<AmmoSlot> slots, int need, String selectedAmmoId,
                                  int selectedLevel) {
        List<AmmoSlot> ordered = reorderForSelection(slots, selectedAmmoId, selectedLevel);
        return consume(ordered, need);
    }

    /**
     * 按「选中等级优先、其余保持原顺序」重排槽位。
     *
     * @param slots         物品栏快照（可为 {@code null}）
     * @param selectedLevel 选中等级（{@code <= 0} → 原样返回）
     * @return 重排后的列表（不可变；{@code slots} 为 {@code null} 时返回空列表）
     */
    public static List<AmmoSlot> reorderForSelection(List<AmmoSlot> slots, int selectedLevel) {
        return reorderForSelection(slots, null, selectedLevel);
    }

    /**
     * 按「选中弹种优先（再按选中等级）、其余保持原顺序」重排槽位（W13 #7）。
     *
     * <p>为什么弹种优先于等级：同一等级可以有多条不同数值的 tier，选中弹种后必须只优先消耗该弹种，
     * 否则「同等级不同弹种」的库存会被混着装进弹匣；其余弹药仍排在后面兜底，
     * 弹匣不会被剩半仓（每发弹种都会逐发记录，混装也不影响逐发结算）。</p>
     *
     * @param slots          物品栏快照（可为 {@code null}）
     * @param selectedAmmoId 选中弹种 id（{@code null}/空 → 退回按等级）
     * @param selectedLevel  选中等级（{@code <= 0} 且无弹种 → 原样返回）
     * @return 重排后的列表（不可变；{@code slots} 为 {@code null} 时返回空列表）
     */
    public static List<AmmoSlot> reorderForSelection(List<AmmoSlot> slots, String selectedAmmoId,
                                                    int selectedLevel) {
        if (slots == null || slots.isEmpty()) {
            return List.of();
        }
        String ammoKey = selectedAmmoId == null ? "" : selectedAmmoId.trim().toLowerCase(Locale.ROOT);
        if (ammoKey.isEmpty() && selectedLevel <= 0) {
            return List.copyOf(slots);
        }
        List<AmmoSlot> preferred = new ArrayList<>();
        List<AmmoSlot> others = new ArrayList<>();
        for (AmmoSlot slot : slots) {
            if (slot == null) {
                continue;
            }
            boolean ammoMatch = !ammoKey.isEmpty() && ammoKey.equals(slot.ammoId());
            boolean levelMatch = ammoKey.isEmpty() && slot.level() == selectedLevel;
            if (ammoMatch || levelMatch) {
                preferred.add(slot);
            } else {
                others.add(slot);
            }
        }
        preferred.addAll(others);
        return List.copyOf(preferred);
    }

    /**
     * 按给定槽位顺序推演消耗（不重排）。
     *
     * @param ordered 槽位顺序（可为 {@code null}）
     * @param need    需要的发数
     * @return 计划
     */
    public static Plan consume(List<AmmoSlot> ordered, int need) {
        if (ordered == null || ordered.isEmpty() || need <= 0) {
            return new Plan(List.of(), List.of(), List.of());
        }
        List<Integer> levels = new ArrayList<>(Math.min(need, 128));
        List<String> ammoIds = new ArrayList<>(Math.min(need, 128));
        List<Integer> usedSlots = new ArrayList<>();
        int remaining = need;
        for (AmmoSlot slot : ordered) {
            if (remaining <= 0) {
                break;
            }
            if (slot == null || slot.count() <= 0) {
                continue;
            }
            int take = Math.min(slot.count(), remaining);
            int level = BulletTier.clampLevel(slot.level());
            String ammoId = slot.ammoId();
            for (int i = 0; i < take; i++) {
                levels.add(level);
                ammoIds.add(ammoId);
            }
            remaining -= take;
            usedSlots.add(slot.slot());
        }
        return new Plan(List.copyOf(levels), List.copyOf(ammoIds), List.copyOf(usedSlots));
    }

    /**
     * 计算「选中等级优先」需要做的槽位交换（把选中等级的堆移到前面的槽位）。
     *
     * <p>返回 {@code (fromSlot, toSlot)} 列表，按顺序执行两两交换即可完成重排；
     * 只交换弹药堆，不交换其他物品。</p>
     *
     * @param slots         物品栏快照（可为 {@code null}）
     * @param selectedLevel 选中等级（{@code <= 0} → 空列表）
     * @return 交换指令列表（不可变）
     */
    public static List<Swap> swapsForSelection(List<AmmoSlot> slots, int selectedLevel) {
        return swapsForSelection(slots, null, selectedLevel);
    }

    /**
     * 计算「选中弹种（优先）/选中等级优先」需要做的槽位交换（W13 #7）。
     *
     * <p>返回 {@code (fromSlot, toSlot)} 列表，按顺序执行两两交换即可完成重排；
     * 只交换弹药堆，不交换其他物品。选中弹种非空时只看弹种 id（同等级不同弹种不再混为一谈）。</p>
     *
     * @param slots          物品栏快照（可为 {@code null}）
     * @param selectedAmmoId 选中弹种 id（{@code null}/空 → 退回按等级）
     * @param selectedLevel  选中等级（弹种为空且 {@code <= 0} → 空列表）
     * @return 交换指令列表（不可变）
     */
    public static List<Swap> swapsForSelection(List<AmmoSlot> slots, String selectedAmmoId,
                                               int selectedLevel) {
        String ammoKey = selectedAmmoId == null ? "" : selectedAmmoId.trim().toLowerCase(Locale.ROOT);
        if (slots == null || slots.isEmpty() || (ammoKey.isEmpty() && selectedLevel <= 0)) {
            return List.of();
        }
        List<AmmoSlot> slotsCopy = new ArrayList<>(slots);
        slotsCopy.sort(Comparator.comparingInt(AmmoSlot::slot));
        List<Swap> swaps = new ArrayList<>();
        int writeIndex = 0;
        for (int i = 0; i < slotsCopy.size(); i++) {
            AmmoSlot slot = slotsCopy.get(i);
            boolean match = ammoKey.isEmpty() ? slot.level() == selectedLevel : ammoKey.equals(slot.ammoId());
            if (!match) {
                continue;
            }
            if (i != writeIndex) {
                AmmoSlot target = slotsCopy.get(writeIndex);
                swaps.add(new Swap(slot.slot(), target.slot()));
                slotsCopy.set(i, target);
                slotsCopy.set(writeIndex, slot);
            }
            writeIndex++;
        }
        return List.copyOf(swaps);
    }

    /**
     * 物品栏里的一个可消耗弹药槽位。
     *
     * @param slot    槽位（0..N，按 TACZ 消耗顺序）
     * @param count   该堆数量
     * @param level   等级（弹药盒为整盒等级）
     * @param ammoId  弹种（弹药物品 id 小写；W13 #7，空 = 未知/旧数据）
     * @param ammoBox 是否弹药盒（TACZ {@code IAmmoBox}，整盒同一等级）
     */
    public record AmmoSlot(int slot, int count, int level, String ammoId, boolean ammoBox) {

        public AmmoSlot {
            slot = Math.max(0, slot);
            count = Math.max(0, count);
            level = BulletTier.clampLevel(level);
            ammoId = ammoId == null ? "" : ammoId.trim().toLowerCase(Locale.ROOT);
        }

        /** 旧签名（无弹种）：弹种按空处理。 */
        public AmmoSlot(int slot, int count, int level, boolean ammoBox) {
            this(slot, count, level, "", ammoBox);
        }

        /** 旧签名（无弹种、普通弹药堆）。 */
        public AmmoSlot(int slot, int count, int level) {
            this(slot, count, level, "", false);
        }
    }

    /**
     * 换弹消耗计划。
     *
     * @param levels       逐发等级（装填顺序，长度 = 实际消耗发数）
     * @param ammoIds      逐发弹种 id（与 {@code levels} 并行；空列表 = 旧数据/未知）
     * @param orderedSlots 参与消耗的槽位（重排后的顺序）
     */
    public record Plan(List<Integer> levels, List<String> ammoIds, List<Integer> orderedSlots) {

        public Plan {
            levels = levels == null ? List.of() : List.copyOf(levels);
            ammoIds = ammoIds == null ? List.of() : List.copyOf(ammoIds);
            orderedSlots = orderedSlots == null ? List.of() : List.copyOf(orderedSlots);
        }

        /** 旧签名（无逐发弹种）：弹种按空列表处理。 */
        public Plan(List<Integer> levels, List<Integer> orderedSlots) {
            this(levels, List.of(), orderedSlots);
        }

        /** 实际能装填的发数。 */
        public int count() {
            return levels.size();
        }

        /**
         * 第 {@code index} 发的弹种 id（缺失 → {@code ""}，调用方按等级回落）。
         *
         * @param index 发数下标（0 起）
         * @return 弹种 id 或 {@code ""}
         */
        public String ammoIdAt(int index) {
            if (index < 0 || index >= ammoIds.size()) {
                return "";
            }
            String id = ammoIds.get(index);
            return id == null ? "" : id;
        }
    }

    /**
     * 槽位交换指令（交换两格物品堆）。
     *
     * @param from 选中等级所在的槽位
     * @param to   目标（更靠前）的槽位
     */
    public record Swap(int from, int to) {
    }
}
