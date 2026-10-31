package com.deltanexus.system.client;

/**
 * 客户端子弹等级缓存（W7 模块四）。
 *
 * <p>只保存服务端 {@code S2CBulletLevelsPacket} 下发的两个事实：当前选中等级、背包内可用等级集合。
 * 子弹切换 HUD（{@code BulletLevelHudOverlay}）只读本类；切换键从本类取「下一个等级」。
 * 纯客户端状态，不引用任何 TACZ 类型，未安装 TACZ 时集合恒为空、HUD 不显示。</p>
 */
public final class ClientBulletState {

    private static volatile int selectedLevel = 0;
    private static volatile int[] availableLevels = new int[0];

    /** 当前选中的弹种（W13 #7；空串 = 未指定，按等级旧语义）。 */
    private static volatile String selectedAmmoId = "";

    /** 可用「弹种 × 等级」条目（升序；旧服务端不下发弹种时为空）。 */
    private static volatile AmmoEntry[] availableAmmo = new AmmoEntry[0];

    /** 压弹总耗时（毫秒；0 = 未在压弹）。 */
    private static volatile int reloadTotalMs = 0;
    /** 压弹结束时刻（{@link System#currentTimeMillis()}；0 = 未在压弹）。 */
    private static volatile long reloadEndAt = 0L;

    private ClientBulletState() {
    }

    /**
     * 可选的一条「弹种 × 等级」（W13 #7：同一等级可以有多种弹种，各自独立选择）。
     *
     * @param ammoId 弹种 id（小写；空串 = 只有等级、没有弹种信息）
     * @param level  等级（≥1）
     */
    public record AmmoEntry(String ammoId, int level) {

        public AmmoEntry {
            ammoId = ammoId == null ? "" : ammoId.trim().toLowerCase(java.util.Locale.ROOT);
            level = Math.max(0, level);
        }

        /** @return 是否匹配给定弹种与等级（用于轮盘高亮/下一步计算）。 */
        public boolean matches(String ammoId, int level) {
            String key = ammoId == null ? "" : ammoId.trim().toLowerCase(java.util.Locale.ROOT);
            return this.level == level && this.ammoId.equals(key);
        }
    }

    /**
     * 更新缓存（旧协议：只有等级）。
     *
     * @param selected 当前选中等级（≤0 表示无选择）
     * @param levels   可用等级（升序去重；null 视为空）
     */
    public static void update(int selected, int[] levels) {
        update(selected, "", levels, null, null);
    }

    /**
     * 更新缓存（W13 #7：弹种 × 等级）。
     *
     * @param selected         当前选中等级（≤0 表示无选择）
     * @param selectedAmmoId   当前选中弹种（null/空白 → 空串）
     * @param levels           可用等级（升序去重；null 视为空）
     * @param ammoIds          与 {@code ammoLevels} 并行的弹种 id（可为 null = 旧数据）
     * @param ammoLevels       与 {@code ammoIds} 并行的等级（可为 null = 旧数据）
     */
    public static void update(int selected, String selectedAmmoId, int[] levels, String[] ammoIds,
                              int[] ammoLevels) {
        int[] copy = levels == null ? new int[0] : levels.clone();
        java.util.Arrays.sort(copy);
        int[] dedup = new int[copy.length];
        int size = 0;
        for (int level : copy) {
            if (level <= 0) {
                continue;
            }
            if (size == 0 || dedup[size - 1] != level) {
                dedup[size++] = level;
            }
        }
        int[] result = new int[size];
        System.arraycopy(dedup, 0, result, 0, size);
        availableLevels = result;
        selectedLevel = selected;
        ClientBulletState.selectedAmmoId = selectedAmmoId == null
                ? "" : selectedAmmoId.trim().toLowerCase(java.util.Locale.ROOT);

        // 逐条弹种：与等级列表独立（同等级不同弹种各占一条）
        Update: {
            if (ammoIds == null || ammoLevels == null || ammoIds.length != ammoLevels.length) {
                availableAmmo = new AmmoEntry[0];
                break Update;
            }
            java.util.List<AmmoEntry> entries = new java.util.ArrayList<>(ammoIds.length);
            for (int i = 0; i < ammoIds.length; i++) {
                int level = ammoLevels[i];
                if (level <= 0) {
                    continue;
                }
                AmmoEntry entry = new AmmoEntry(ammoIds[i], level);
                if (!entries.contains(entry)) {
                    entries.add(entry);
                }
            }
            entries.sort(java.util.Comparator.comparingInt(AmmoEntry::level)
                    .thenComparing(AmmoEntry::ammoId));
            availableAmmo = entries.toArray(new AmmoEntry[0]);
        }
    }

    /** 当前选中等级（≤0 = 无）。 */
    public static int selectedLevel() {
        return selectedLevel;
    }

    /** 背包内可用等级（升序；可能为空数组）。 */
    public static int[] availableLevels() {
        return availableLevels.clone();
    }

    /** 是否存在可用弹药等级（决定 HUD 是否显示）。 */
    public static boolean hasLevels() {
        return availableLevels.length > 0;
    }

    /**
     * 计算「下一个」等级：在可用集合里循环；当前等级不在集合里时取第一个。
     *
     * @param current 当前等级
     * @return 下一个等级；无可用等级返回 {@code current}
     */
    public static int nextLevel(int current) {
        int[] levels = availableLevels;
        if (levels.length == 0) {
            return current;
        }
        for (int i = 0; i < levels.length; i++) {
            if (levels[i] == current) {
                return levels[(i + 1) % levels.length];
            }
        }
        return levels[0];
    }

    /** 清空（离开服务器时调用）。 */
    public static void clear() {
        selectedLevel = 0;
        availableLevels = new int[0];
        selectedAmmoId = "";
        availableAmmo = new AmmoEntry[0];
        reloadTotalMs = 0;
        reloadEndAt = 0L;
    }

    // ------------------------------------------------------------------
    // W13 #7：弹种 × 等级（可选条目列表）
    // ------------------------------------------------------------------

    /** 当前选中的弹种（空串 = 未指定，按等级旧语义）。 */
    public static String selectedAmmoId() {
        return selectedAmmoId;
    }

    /** 是否存在「弹种 × 等级」条目（服务端未下发弹种时为空）。 */
    public static boolean hasAmmoEntries() {
        return availableAmmo.length > 0;
    }

    /** 可用「弹种 × 等级」条目（升序、去重；可能为空数组）。 */
    public static java.util.List<AmmoEntry> availableAmmoEntries() {
        return java.util.List.of(availableAmmo);
    }

    /**
     * 计算「下一个可选条目」：在可用条目里循环；当前选择不在列表时取第一条。
     *
     * <p>无弹种数据（旧服务端）时回退为「按等级」条目，行为与旧版 {@link #nextLevel(int)} 一致。</p>
     *
     * @return 下一个条目；没有任何可用弹药 → {@code null}
     */
    public static AmmoEntry nextAmmoEntry() {
        AmmoEntry[] entries = availableAmmo;
        if (entries.length > 0) {
            for (int i = 0; i < entries.length; i++) {
                if (entries[i].matches(selectedAmmoId, selectedLevel)) {
                    return entries[(i + 1) % entries.length];
                }
            }
            return entries[0];
        }
        int[] levels = availableLevels;
        if (levels.length == 0) {
            return null;
        }
        return new AmmoEntry("", nextLevel(selectedLevel));
    }

    /**
     * 最高可用的「弹种 × 等级」条目（短按 R 优先装填它）。
     *
     * @return 最高等级条目；没有任何可用弹药 → {@code null}
     */
    public static AmmoEntry highestAmmoEntry() {
        AmmoEntry best = null;
        for (AmmoEntry entry : availableAmmo) {
            if (best == null || entry.level() > best.level()) {
                best = entry;
            }
        }
        if (best != null) {
            return best;
        }
        int highest = highestAvailable();
        return highest <= 0 ? null : new AmmoEntry("", highest);
    }

    /**
     * 轮盘要列出的条目（W13 #7：每条 = 弹种 + 等级）。
     *
     * <p>有弹种数据时直接列可用条目（同等级不同弹种各占一格）；否则回退为
     * {@code 1..max(configMaxLevel, 最高可用等级)} 的纯等级条目。</p>
     *
     * @param configMaxLevel {@code bullets.json} 的 {@code max_level}
     * @return 升序条目列表
     */
    public static java.util.List<AmmoEntry> wheelEntries(int configMaxLevel) {
        if (availableAmmo.length > 0) {
            return java.util.List.of(availableAmmo);
        }
        int[] levels = wheelLevels(configMaxLevel);
        java.util.List<AmmoEntry> entries = new java.util.ArrayList<>(levels.length);
        for (int level : levels) {
            entries.add(new AmmoEntry("", level));
        }
        return java.util.List.copyOf(entries);
    }

    // ------------------------------------------------------------------
    // W10 需求①：压弹进度（服务端下发总耗时，本地按真实时间倒计时）
    // ------------------------------------------------------------------

    /**
     * 开始/结束压弹进度显示。
     *
     * @param totalMs 本次压弹总耗时（毫秒；{@code <=0} = 结束并清除）
     */
    public static void setReloadProgress(int totalMs) {
        if (totalMs <= 0) {
            reloadTotalMs = 0;
            reloadEndAt = 0L;
            return;
        }
        reloadTotalMs = totalMs;
        reloadEndAt = System.currentTimeMillis() + totalMs;
    }

    /** 清除压弹进度（登出/取消）。 */
    public static void clearReloadProgress() {
        reloadTotalMs = 0;
        reloadEndAt = 0L;
    }

    /** @return 是否正在压弹（总耗时未走完）。 */
    public static boolean isReloading() {
        return reloadTotalMs > 0 && remainingReloadMs() > 0;
    }

    /** @return 本次压弹总耗时（毫秒；未压弹 → 0）。 */
    public static int reloadTotalMs() {
        return reloadTotalMs;
    }

    /** @return 剩余压弹时间（毫秒；未压弹/已走完 → 0）。 */
    public static int remainingReloadMs() {
        if (reloadTotalMs <= 0) {
            return 0;
        }
        long remain = reloadEndAt - System.currentTimeMillis();
        if (remain <= 0L) {
            return 0;
        }
        return (int) Math.min(Integer.MAX_VALUE, remain);
    }

    /** @return 压弹进度 {@code 0..1}（未压弹 → 0）。 */
    public static float reloadProgress() {
        int total = reloadTotalMs;
        if (total <= 0) {
            return 0.0F;
        }
        float done = (float) (total - remainingReloadMs()) / (float) total;
        return Math.max(0.0F, Math.min(1.0F, done));
    }

    // ------------------------------------------------------------------
    // W10 需求③：R 键轮盘
    // ------------------------------------------------------------------

    /**
     * 可用等级里的最高一级（短按换弹优先装填它）。
     *
     * @return 最高可用等级；无可用弹药 → {@code 0}
     */
    public static int highestAvailable() {
        int[] levels = availableLevels;
        return levels.length == 0 ? 0 : levels[levels.length - 1];
    }

    /**
     * 轮盘要列出的等级：{@code 1..max(configMaxLevel, 最高可用等级)}。
     *
     * <p>正常情况下就是 {@code 1..maxLevel}；若背包里出现了配置外的更高等级（例如别的模组
     * 写了 {@code dn.BulletTier}），也把它纳入，避免「有弹却选不到」。</p>
     *
     * @param configMaxLevel {@code bullets.json} 的 {@code max_level}
     * @return 升序等级数组（至少含 1）
     */
    public static int[] wheelLevels(int configMaxLevel) {
        int max = Math.max(1, Math.max(configMaxLevel, highestAvailable()));
        int[] levels = new int[max];
        for (int i = 0; i < max; i++) {
            levels[i] = i + 1;
        }
        return levels;
    }
}
