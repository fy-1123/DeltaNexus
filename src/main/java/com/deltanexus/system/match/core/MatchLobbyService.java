package com.deltanexus.system.match.core;

import com.deltanexus.system.match.bomb.BombCatalog;
import com.deltanexus.system.match.bomb.BombDefinition;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.raid.RaidMatchInstance;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 大厅数据装配（0.6.0Beta W12 拆系统）。
 *
 * <p>需求③：S2C 列表<b>不再只遍历运行中实例</b>，而是「<b>该系统的全部 enabled 定义</b>」
 * 各出一行，再叠上 {@link MatchManager} 里同 id 活实例的运行状态。这样大厅里能同时看到
 * 没开过的、正在跑的、刚打完的战局。</p>
 *
 * <p>两个系统彻底分表：raid 只读 {@link MatchRegistry}（{@code match/raids/*.json}），
 * bomb 只读 {@link BombCatalog}（{@code match/bomb/*.json}），互不串台。</p>
 *
 * <p>「能不能加入」按需求②收紧：只有<b>进行中</b>且在中途加入窗口内、且未满时
 * {@link MatchLobbyEntry#joinable()} 为 true；未开始不可加入（服务端
 * {@code C2SMatchJoinPacket} 的 IDLE/QUEUED 加入路径保持原样，供管理端/命令使用）。</p>
 *
 * <p>线程模型：全静态、无状态；读的都是 {@code volatile} 快照与 {@link MatchManager}
 * 的并发表，可在服务端主线程直接调用。</p>
 */
public final class MatchLobbyService {

    private static final Comparator<MatchLobbyEntry> BY_STATUS_THEN_ID =
            Comparator.comparingInt((MatchLobbyEntry entry) -> statusOrder(entry.status()))
                    .thenComparing(MatchLobbyEntry::id);

    private MatchLobbyService() {
    }

    /**
     * 取某系统的全部大厅条目（用当前时钟）。
     *
     * @param type 系统（null 视为 {@link MatchType#RAID}）
     * @return 不可变列表，按「进行中 → 未开始 → 已结束」再按 id 排序
     */
    public static List<MatchLobbyEntry> entries(MatchType type) {
        return entries(type, System.currentTimeMillis());
    }

    /**
     * 取某系统的全部大厅条目。
     *
     * @param type  系统（null 视为 {@link MatchType#RAID}）
     * @param nowMs 当前时间戳（毫秒），便于测试注入
     * @return 不可变列表（元素非 null）
     */
    public static List<MatchLobbyEntry> entries(MatchType type, long nowMs) {
        MatchType actual = type == null ? MatchType.RAID : type;
        List<MatchLobbyEntry> out = new ArrayList<>();
        if (actual == MatchType.BOMB) {
            for (BombDefinition definition : BombCatalog.all().values()) {
                if (definition == null || !definition.enabled()) {
                    continue;
                }
                out.add(entry(definition, actual, nowMs));
            }
        } else {
            for (RaidDefinition definition : MatchRegistry.all().values()) {
                if (definition == null || !definition.enabled()) {
                    continue;
                }
                out.add(entry(definition, actual, nowMs));
            }
        }
        out.sort(BY_STATUS_THEN_ID);
        return List.copyOf(out);
    }

    /**
     * 查单个条目的当前快照。
     *
     * @param type  系统（null 视为 RAID）
     * @param id    战局 id（大小写不敏感、允许首尾空格）
     * @param nowMs 当前时间戳
     * @return 条目；定义不存在或未启用返回 empty
     */
    public static Optional<MatchLobbyEntry> find(MatchType type, String id, long nowMs) {
        if (id == null) {
            return Optional.empty();
        }
        String key = id.trim();
        for (MatchLobbyEntry entry : entries(type, nowMs)) {
            if (entry.id().equalsIgnoreCase(key)) {
                return Optional.of(entry);
            }
        }
        return Optional.empty();
    }

    /**
     * 查单个条目的当前快照（用当前时钟）。
     *
     * @param type 系统
     * @param id   战局 id
     * @return 条目；不存在返回 empty
     */
    public static Optional<MatchLobbyEntry> find(MatchType type, String id) {
        return find(type, id, System.currentTimeMillis());
    }

    /**
     * 中途加入窗口是否打开（raid 专属；bomb 没有该机制 → 恒 false）。
     *
     * @param instance 战局实例（可空）
     * @param nowMs    当前时间戳
     * @return 仅「RUNNING + raid mid_join 窗口内」为 true
     */
    public static boolean inMidJoinWindow(MatchInstance instance, long nowMs) {
        if (instance == null || instance.phase() != MatchPhase.RUNNING) {
            return false;
        }
        if (instance instanceof RaidMatchInstance raid) {
            return raid.midJoinOpen(nowMs);
        }
        return false;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private static MatchLobbyEntry entry(MatchDefinition definition, MatchType type, long nowMs) {
        String id = definition.id();
        MatchInstance instance = MatchManager.byId(id).orElse(null);
        if (instance != null && instance.type() != type) {
            // 两个系统共用 MatchManager 的 id 命名空间；类型不符就不算本系统的运行态。
            instance = null;
        }
        MatchPhase phase = instance == null ? MatchPhase.IDLE : instance.phase();
        MatchStatus status = instance == null ? MatchStatus.NOT_STARTED : MatchStatus.of(phase);
        int players = instance == null ? 0 : instance.playerCount();
        int maxPlayers = instance == null ? definition.maxPlayers() : instance.maxPlayers();
        int secondsLeft = instance == null ? 0 : instance.secondsLeft(nowMs);
        boolean joinable = instance != null
                && status.joinWindowOpen()
                && !instance.isFull()
                && inMidJoinWindow(instance, nowMs);
        long minValue = definitionMinValue(definition);
        long maxValue = definitionMaxValue(definition);
        if (instance != null) {
            minValue = instance.minValue();
            maxValue = instance.maxValue();
        }
        return new MatchLobbyEntry(id, type, MatchNames.displayName(definition.displayNameKey(), id),
                status, phase, players, maxPlayers, secondsLeft, joinable, minValue, maxValue);
    }

    /**
     * 战局未创建时的准入价值下限：直接用定义里的配置值（W15 修复「大厅价值区间恒 0」）。
     *
     * @param definition 战局定义（raid/bomb）
     * @return 下限；未知定义类型按 0（不限）
     */
    private static long definitionMinValue(MatchDefinition definition) {
        if (definition instanceof RaidDefinition raid) {
            return raid.minValue();
        }
        if (definition instanceof BombDefinition bomb) {
            return bomb.minValue();
        }
        return 0L;
    }

    /**
     * 战局未创建时的准入价值上限：直接用定义里的配置值。
     *
     * @param definition 战局定义（raid/bomb）
     * @return 上限；未知定义类型按 {@link Long#MAX_VALUE}（不限）
     */
    private static long definitionMaxValue(MatchDefinition definition) {
        if (definition instanceof RaidDefinition raid) {
            return raid.maxValue();
        }
        if (definition instanceof BombDefinition bomb) {
            return bomb.maxValue();
        }
        return Long.MAX_VALUE;
    }

    private static int statusOrder(MatchStatus status) {
        if (status == MatchStatus.RUNNING) {
            return 0;
        }
        return status == MatchStatus.NOT_STARTED ? 1 : 2;
    }
}
