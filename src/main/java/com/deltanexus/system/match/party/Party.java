package com.deltanexus.system.match.party;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 玩家小队（0.6.0Beta B11a，用户 m08885 第 2 条）。
 *
 * <p>与 {@link com.deltanexus.system.match.core.MatchTeam} 的分工：</p>
 * <ul>
 *   <li>{@code MatchTeam} 是<b>局内阵营</b>——由服务端在进局/开局时自动分配，玩家看不到也改不了，
 *       生命周期跟战局实例走；</li>
 *   <li>{@code Party} 是<b>局前社交小队</b>——玩家自己建、自己申请、自己退，跨战局存在，
 *       进局时决定「要不要整队塞进同一个 {@code MatchTeam}」。</li>
 * </ul>
 *
 * <p><b>为什么是会话级</b>：队伍不写盘。持久化要处理「队长 30 天没上线」「队伍上限从 8 改成 4 之后
 * 超员的队怎么办」这类问题，而收益只是「重启后还记得你和谁组过队」——不值得。
 * 服务端重启即全部解散，玩家重新建队。</p>
 *
 * <p><b>ready 的语义（只服务一件事）</b>：除队长外全员 ready = 队长可以点「开始」。
 * 进局那一刻由 {@link PartyManager} 清空，局内准备完全走既有的
 * {@link com.deltanexus.system.network.packet.C2SMatchReadyPacket}，两套 ready 不并存。</p>
 *
 * <p>线程安全：所有读写方法都 {@code synchronized}。网络包在服务端主线程跑，
 * 但列表查询与广播可能来自不同调用点，统一加锁最省心。</p>
 */
public final class Party {

    /** 队伍 id 前缀；最终形如 {@code party-1}。 */
    public static final String ID_PREFIX = "party-";

    /** 申请者队列上限（防止有人刷申请把内存撑爆）。 */
    public static final int MAX_PENDING = 32;

    private final String id;
    private final UUID owner;
    private final LinkedHashSet<UUID> members = new LinkedHashSet<>();
    private final Set<UUID> ready = new LinkedHashSet<>();
    private final LinkedHashSet<UUID> pending = new LinkedHashSet<>();
    private final long createdAtMs;
    private volatile boolean autoAssign;

    /**
     * @param id           队伍 id（由 {@link PartyManager} 生成，非空）
     * @param owner        队长
     * @param autoAssign   进局后是否强制全队塞进同一个局内阵营
     * @param createdAtMs  建队时刻（列表排序用）
     */
    Party(String id, UUID owner, boolean autoAssign, long createdAtMs) {
        this.id = Objects.requireNonNull(id, "id");
        this.owner = Objects.requireNonNull(owner, "owner");
        this.autoAssign = autoAssign;
        this.createdAtMs = createdAtMs;
        this.members.add(owner);
    }

    /** @return 队伍 id（{@code party-<n>}）。 */
    public String id() {
        return id;
    }

    /** @return 队长 UUID。 */
    public UUID owner() {
        return owner;
    }

    /** @return 建队时刻（毫秒）。 */
    public long createdAtMs() {
        return createdAtMs;
    }

    /** @return 进局后是否强制全队同阵营。 */
    public boolean autoAssign() {
        return autoAssign;
    }

    /** @param on 新的自动分队开关（仅队长可改，权限由 {@link PartyManager} 校验） */
    public synchronized void setAutoAssign(boolean on) {
        this.autoAssign = on;
    }

    /** @return 当前人数（含队长）。 */
    public synchronized int size() {
        return members.size();
    }

    /** @return 是否空队（理论上不会，最后一人离开即解散）。 */
    public synchronized boolean isEmpty() {
        return members.isEmpty();
    }

    /** @param member 成员 UUID @return 是否在队里。 */
    public synchronized boolean contains(UUID member) {
        return member != null && members.contains(member);
    }

    /** @param uuid 玩家 @return 是否队长。 */
    public synchronized boolean isOwner(UUID uuid) {
        return owner.equals(uuid);
    }

    /**
     * @param maxSize 队伍人数上限（来自 {@code match/global.json} 的 {@code party.max_size}）
     * @return 是否已满
     */
    public synchronized boolean isFull(int maxSize) {
        return members.size() >= Math.max(1, maxSize);
    }

    /**
     * 把玩家加进队伍（<b>不检查上限</b>，上限由调用方判）。
     *
     * @param member 成员 UUID
     * @return 本次是否真的新增（已存在返回 false）
     */
    synchronized boolean add(UUID member) {
        if (member == null) {
            return false;
        }
        return members.add(member);
    }

    /**
     * 把玩家移出队伍，同时清掉他的 ready / pending 痕迹。
     *
     * @param member 成员 UUID
     * @return 本次是否真的移除
     */
    synchronized boolean remove(UUID member) {
        if (member == null) {
            return false;
        }
        ready.remove(member);
        pending.remove(member);
        return members.remove(member);
    }

    /**
     * 队长转让：把队长标记换到 {@code next} 身上。
     *
     * <p>{@code owner} 是 final 字段，所以转让的真实做法是「由 {@link PartyManager} 解散旧对象、
     * 用新队长重建一个」——本方法只负责校验「这个人是不是队里的」，让上层逻辑保持可读。</p>
     *
     * @param next 候选新队长
     * @return 是否合法候选（在队里且不是当前队长）
     */
    public synchronized boolean canTransferTo(UUID next) {
        return next != null && !owner.equals(next) && members.contains(next);
    }

    /**
     * 除队长外的成员是否全部 ready。
     *
     * <p>只剩队长一人时返回 {@code true}——单人队不该被自己的 ready 门槛卡住。</p>
     *
     * @return 除队长外全员 ready
     */
    public synchronized boolean allOthersReady() {
        for (UUID member : members) {
            if (member.equals(owner)) {
                continue;
            }
            if (!ready.contains(member)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 设置成员的 ready 状态（队长不能给自己设——他的「开始」是另一个动作）。
     *
     * @param member 成员 UUID
     * @param on     true = 已准备
     * @return 是否生效（不是本队成员 / 是队长 → false）
     */
    synchronized boolean setReady(UUID member, boolean on) {
        if (member == null || !members.contains(member) || owner.equals(member)) {
            return false;
        }
        if (on) {
            return ready.add(member);
        }
        ready.remove(member);
        return true;
    }

    /** @param member 成员 UUID @return 该成员是否已 ready。 */
    public synchronized boolean isReady(UUID member) {
        return member != null && ready.contains(member);
    }

    /** @return 已 ready 的成员数（不含队长）。 */
    public synchronized int readyCount() {
        return ready.size();
    }

    /** 清空所有人的 ready（进局、或有人进出队时调用）。 */
    public synchronized void clearReady() {
        ready.clear();
    }

    /**
     * 登记一条入队申请。
     *
     * @param applicant 申请者 UUID
     * @return 是否新增（已在队里 / 已申请过 / 队列满 → false）
     */
    synchronized boolean addPending(UUID applicant) {
        if (applicant == null || members.contains(applicant) || pending.size() >= MAX_PENDING) {
            return false;
        }
        return pending.add(applicant);
    }

    /**
     * @param applicant 申请者 UUID
     * @return 是否移除成功
     */
    synchronized boolean removePending(UUID applicant) {
        return applicant != null && pending.remove(applicant);
    }

    /** @param applicant 申请者 @return 是否在申请队列里。 */
    public synchronized boolean hasPending(UUID applicant) {
        return applicant != null && pending.contains(applicant);
    }

    /** @return 申请队列快照（按申请先后）。 */
    public synchronized List<UUID> pendingView() {
        return List.copyOf(pending);
    }

    /** @return 成员快照（队长在首位，其余按入队先后）。 */
    public synchronized List<UUID> orderedMembers() {
        return List.copyOf(members);
    }

    /** @return 成员快照（不可变）。 */
    public synchronized Set<UUID> membersView() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(members));
    }

    /**
     * @param exclude 要排除的玩家（通常是「自己」）
     * @return 除 {@code exclude} 外的成员快照
     */
    public synchronized List<UUID> othersThan(UUID exclude) {
        List<UUID> out = new ArrayList<>(members.size());
        for (UUID member : members) {
            if (!member.equals(exclude)) {
                out.add(member);
            }
        }
        return out;
    }

    @Override
    public String toString() {
        return "Party[" + id + ",owner=" + owner + "," + members.size() + "人,ready="
                + ready.size() + ",autoAssign=" + autoAssign + "]";
    }
}
