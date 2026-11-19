package com.deltanexus.system.match.party;

import com.deltanexus.system.match.core.MatchGlobalConfig;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 小队注册表（进程级单例，静态方法即入口；0.6.0Beta B11a，用户 m08885 第 2 条）。
 *
 * <p>与 {@link com.deltanexus.system.match.core.MatchManager} 同构：一个玩家最多在一个队里，
 * 队与玩家双向可查。所有方法线程安全（底层 ConcurrentHashMap + {@link Party} 内部 synchronized）。</p>
 *
 * <p><b>为什么队伍是会话级、不写盘</b>：见 {@link Party} 的类注释。这里只补一条操作后果——
 * 服务端重启后所有队消失，玩家需要重新建队；这与「战局实例重启后也清空」是一致的，
 * 不会产生「队还在但战局没了」这种半吊子状态。</p>
 *
 * <p><b>队长离开的处理</b>：{@code owner} 是 {@link Party} 的 final 字段，所以转让 = 用新队长
 * 重建一个 {@code Party} 并把成员/开关搬过去。队 id 保持不变（客户端缓存的 id 不会失效）。
 * 队里没有别的成员时直接解散。</p>
 *
 * <p><b>与战局的关系</b>：本类<b>不</b>碰 {@code MatchInstance}。整队加入的逻辑在
 * {@code C2SMatchJoinPacket}，进局后同阵营的偏好在 {@code MatchPlayerView.preferredTeamId}。</p>
 */
public final class PartyManager {

    /** 玩家 UUID → 所在队。 */
    private static final Map<UUID, Party> BY_PLAYER = new ConcurrentHashMap<>();

    /** 队 id → 队。 */
    private static final Map<String, Party> BY_ID = new ConcurrentHashMap<>();

    /** 队 id 自增计数（只用于生成不重复的 id，不参与业务）。 */
    private static final AtomicLong SEQ = new AtomicLong();

    /** 列表排序：先按建队时刻，再按 id（保证客户端列表顺序稳定）。 */
    private static final Comparator<Party> BY_CREATED = Comparator
            .comparingLong(Party::createdAtMs)
            .thenComparing(Party::id);

    private PartyManager() {
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    /**
     * @param playerId 玩家 UUID
     * @return 所在队伍；不在任何队返回 empty
     */
    public static Optional<Party> byPlayer(UUID playerId) {
        if (playerId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_PLAYER.get(playerId));
    }

    /**
     * @param partyId 队伍 id
     * @return 对应队伍；null / 不存在返回 empty
     */
    public static Optional<Party> byId(String partyId) {
        if (partyId == null || partyId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_ID.get(partyId.trim()));
    }

    /** @param playerId 玩家 UUID @return 是否在某个队里。 */
    public static boolean inParty(UUID playerId) {
        return playerId != null && BY_PLAYER.containsKey(playerId);
    }

    /** @param playerId 玩家 UUID @return 是否某个队的队长。 */
    public static boolean isOwner(UUID playerId) {
        Party party = playerId == null ? null : BY_PLAYER.get(playerId);
        return party != null && party.isOwner(playerId);
    }

    /**
     * @param playerId 玩家 UUID
     * @return 所在队伍人数；不在队里返回 0
     */
    public static int sizeOf(UUID playerId) {
        Party party = playerId == null ? null : BY_PLAYER.get(playerId);
        return party == null ? 0 : party.size();
    }

    /** @return 全部队伍快照（按建队时刻升序）。 */
    public static List<Party> all() {
        List<Party> out = new ArrayList<>(BY_ID.values());
        out.sort(BY_CREATED);
        return List.copyOf(out);
    }

    /** @return 当前队伍数（调试/测试用）。 */
    public static int size() {
        return BY_ID.size();
    }

    /**
     * @return 队伍人数硬上限（来自 {@code match/global.json} 的 {@code party.max_size}）
     */
    public static int maxSize() {
        return Math.max(1, MatchGlobalConfig.get().party().maxSize());
    }

    // ------------------------------------------------------------------
    // 建队 / 申请 / 审批
    // ------------------------------------------------------------------

    /**
     * 建队。已在某个队里时<b>直接返回现有队</b>（不报错、不新建），
     * 这样「点两次建队」不会造出两个队。
     *
     * @param owner 队长 UUID
     * @return 新建或现有的队伍；{@code owner} 为 null 返回 null
     */
    public static Party create(UUID owner) {
        if (owner == null) {
            return null;
        }
        synchronized (PartyManager.class) {
            Party existing = BY_PLAYER.get(owner);
            if (existing != null) {
                return existing;
            }
            String id = Party.ID_PREFIX + SEQ.incrementAndGet();
            boolean autoAssign = MatchGlobalConfig.get().party().autoAssignOnJoin();
            Party party = new Party(id, owner, autoAssign, System.currentTimeMillis());
            BY_ID.put(id, party);
            BY_PLAYER.put(owner, party);
            return party;
        }
    }

    /**
     * 申请加入别人的队。
     *
     * <p>拒绝条件：队不存在 / 申请人已在某个队里 / 队已满 / 申请人就是队长。
     * 重复申请返回 {@code false}（不报错）。</p>
     *
     * @param applicant 申请者 UUID
     * @param partyId   目标队伍 id
     * @return 是否登记成功（进入待审批队列）
     */
    public static boolean apply(UUID applicant, String partyId) {
        if (applicant == null) {
            return false;
        }
        Party party = byId(partyId).orElse(null);
        if (party == null) {
            return false;
        }
        if (BY_PLAYER.containsKey(applicant)) {
            return false;
        }
        if (party.isOwner(applicant) || party.isFull(maxSize())) {
            return false;
        }
        return party.addPending(applicant);
    }

    /**
     * 批准入队（仅队长）。
     *
     * @param owner     队长 UUID
     * @param applicant 申请者 UUID
     * @return 是否真的加进来了（非队长 / 队已满 / 申请人已在别的队 → false）
     */
    public static boolean approve(UUID owner, UUID applicant) {
        if (owner == null || applicant == null) {
            return false;
        }
        Party party = BY_PLAYER.get(owner);
        if (party == null || !party.isOwner(owner)) {
            return false;
        }
        synchronized (PartyManager.class) {
            if (party.isFull(maxSize())) {
                return false;
            }
            if (BY_PLAYER.containsKey(applicant)) {
                return false;
            }
            if (!party.add(applicant)) {
                return false;
            }
            party.removePending(applicant);
            BY_PLAYER.put(applicant, party);
            // 有人进来，之前的 ready 全部作废——队长要重新确认队伍状态。
            party.clearReady();
            return true;
        }
    }

    /**
     * 拒绝申请（仅队长）。
     *
     * @param owner     队长 UUID
     * @param applicant 申请者 UUID
     * @return 是否移除了这条申请
     */
    public static boolean deny(UUID owner, UUID applicant) {
        if (owner == null || applicant == null) {
            return false;
        }
        Party party = BY_PLAYER.get(owner);
        if (party == null || !party.isOwner(owner)) {
            return false;
        }
        return party.removePending(applicant);
    }

    // ------------------------------------------------------------------
    // 离队 / 踢人 / 转让 / 解散
    // ------------------------------------------------------------------

    /**
     * 主动离队。
     *
     * <p>队长离队走「转让给下一个成员」，没有成员则解散。</p>
     *
     * @param member 玩家 UUID
     * @return 是否真的离开了（不在队里 → false）
     */
    public static boolean leave(UUID member) {
        if (member == null) {
            return false;
        }
        synchronized (PartyManager.class) {
            Party party = BY_PLAYER.get(member);
            if (party == null) {
                return false;
            }
            if (party.isOwner(member)) {
                return transferOrDisband(party);
            }
            party.remove(member);
            BY_PLAYER.remove(member);
            party.clearReady();
            return true;
        }
    }

    /**
     * 踢人（仅队长，且不能踢自己）。
     *
     * @param owner  队长 UUID
     * @param target 被踢者 UUID
     * @return 是否踢掉了
     */
    public static boolean kick(UUID owner, UUID target) {
        if (owner == null || target == null || owner.equals(target)) {
            return false;
        }
        synchronized (PartyManager.class) {
            Party party = BY_PLAYER.get(owner);
            if (party == null || !party.isOwner(owner)) {
                return false;
            }
            if (!party.contains(target)) {
                return false;
            }
            party.remove(target);
            BY_PLAYER.remove(target);
            party.clearReady();
            return true;
        }
    }

    /**
     * 转让队长（仅现任队长）。
     *
     * @param owner 现任队长
     * @param next  新队长（必须是本队成员）
     * @return 是否转让成功
     */
    public static boolean transfer(UUID owner, UUID next) {
        if (owner == null || next == null) {
            return false;
        }
        synchronized (PartyManager.class) {
            Party party = BY_PLAYER.get(owner);
            if (party == null || !party.isOwner(owner) || !party.canTransferTo(next)) {
                return false;
            }
            rebuildWithOwner(party, next);
            return true;
        }
    }

    /**
     * 解散队伍（仅队长）。
     *
     * @param owner 队长 UUID
     * @return 是否真的解散了
     */
    public static boolean disband(UUID owner) {
        if (owner == null) {
            return false;
        }
        synchronized (PartyManager.class) {
            Party party = BY_PLAYER.get(owner);
            if (party == null || !party.isOwner(owner)) {
                return false;
            }
            for (UUID member : party.orderedMembers()) {
                BY_PLAYER.remove(member);
            }
            BY_ID.remove(party.id());
            return true;
        }
    }

    /**
     * 队长离开时的处理：有别的成员就转让，没有就解散。
     *
     * @return 恒为 true（调用方已确认 {@code party} 非 null）
     */
    private static boolean transferOrDisband(Party party) {
        UUID owner = party.owner();
        List<UUID> others = party.othersThan(owner);
        if (others.isEmpty()) {
            BY_PLAYER.remove(owner);
            BY_ID.remove(party.id());
            return true;
        }
        UUID next = others.get(0);
        BY_PLAYER.remove(owner);
        // 关键：队长是「离队」不是「转让」，必须先从成员集里摘掉。
        // 否则 rebuildWithOwner 遍历旧队成员时会把他重新加回去，
        // 转让后人数变成 2，队伍里留着一个已经走掉的人。
        party.remove(owner);
        rebuildWithOwner(party, next);
        return true;
    }

    /**
     * 用新队长重建 {@code Party}（{@code owner} 是 final，只能换对象），
     * 保留队 id、成员、申请队列、autoAssign 开关。
     *
     * <p><b>调用前必须已经把「不该留在队里的人」从 {@code old} 摘掉</b>：
     * 本方法无条件把 {@code old} 的全部成员搬进新对象（{@code nextOwner} 由构造器放入）。
     * 队长「离队」走的是 {@link #transferOrDisband}，那里会先 {@code remove} 原队长；
     * 队长「转让」走 {@link #transfer}，原队长要留在队里，所以不摘。</p>
     */
    private static void rebuildWithOwner(Party old, UUID nextOwner) {
        Party rebuilt = new Party(old.id(), nextOwner, old.autoAssign(), old.createdAtMs());
        for (UUID member : old.orderedMembers()) {
            if (!member.equals(nextOwner)) {
                rebuilt.add(member);
            }
        }
        for (UUID applicant : old.pendingView()) {
            rebuilt.addPending(applicant);
        }
        BY_ID.put(rebuilt.id(), rebuilt);
        for (UUID member : rebuilt.orderedMembers()) {
            BY_PLAYER.put(member, rebuilt);
        }
    }

    // ------------------------------------------------------------------
    // 状态
    // ------------------------------------------------------------------

    /**
     * 设置自动分队开关（仅队长）。
     *
     * @param owner 队长 UUID
     * @param on    true = 进局后整队同阵营
     * @return 是否生效
     */
    public static boolean setAutoAssign(UUID owner, boolean on) {
        Party party = owner == null ? null : BY_PLAYER.get(owner);
        if (party == null || !party.isOwner(owner)) {
            return false;
        }
        party.setAutoAssign(on);
        return true;
    }

    /**
     * 设置成员准备状态（队长不能给自己设）。
     *
     * @param member 成员 UUID
     * @param ready  true = 已准备
     * @return 是否生效
     */
    public static boolean setReady(UUID member, boolean ready) {
        Party party = member == null ? null : BY_PLAYER.get(member);
        if (party == null) {
            return false;
        }
        return party.setReady(member, ready);
    }

    /**
     * 玩家断线：等同主动离队（队长断线也会转让/解散）。
     *
     * @param playerId 断线玩家 UUID
     */
    public static void onPlayerQuit(UUID playerId) {
        leave(playerId);
    }

    // ------------------------------------------------------------------
    // 测试
    // ------------------------------------------------------------------

    /** 清空所有队伍（GameTest 之间隔离用）。 */
    public static void clearForTests() {
        BY_PLAYER.clear();
        BY_ID.clear();
        SEQ.set(0L);
    }
}
