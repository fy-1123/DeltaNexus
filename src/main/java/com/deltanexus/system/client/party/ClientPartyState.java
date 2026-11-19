package com.deltanexus.system.client.party;

import com.deltanexus.system.network.packet.S2CPartyListPacket;
import com.deltanexus.system.network.packet.S2CPartyStatePacket;

import java.util.List;
import java.util.UUID;

/**
 * 客户端队伍缓存（0.6.0Beta B11a，用户 m08885 第 2 条）。
 *
 * <p>全静态 volatile，与 {@code ClientMatchState} / {@code ClientExtractState} 同一套路：
 * 服务端推什么就存什么，界面只读不写。<b>不做本地乐观更新</b>——队伍的权限校验全在服务端
 * （谁能批、谁能踢、能不能建第二个队），本地猜一个再被驳回会让按钮状态闪。</p>
 */
public final class ClientPartyState {

    /** 自己所在队伍的 id；空串 = 不在任何队。 */
    private static volatile String selfPartyId = "";
    /** 队长 UUID；不在队时为 {@link S2CPartyStatePacket#NIL_UUID}。 */
    private static volatile UUID owner = S2CPartyStatePacket.NIL_UUID;
    /** 进局后是否整队同阵营。 */
    private static volatile boolean autoAssign = true;
    /** 队伍人数上限。 */
    private static volatile int maxSize = 8;
    /** 服务端带回的一次性提示键（成功/失败原因），空串 = 无提示。 */
    private static volatile String noticeKey = "";
    /** 成员列表（队长第一）。 */
    private static volatile List<S2CPartyStatePacket.Member> members = List.of();
    /** 待审批申请。 */
    private static volatile List<S2CPartyStatePacket.Pending> pending = List.of();
    /** 全部队伍（找队加入用）。 */
    private static volatile List<S2CPartyListPacket.Entry> list = List.of();
    /** 是否收到过任何一次服务端推送（用于区分「还没加载」与「确实不在队」）。 */
    private static volatile boolean arrived = false;

    private ClientPartyState() {
    }

    /**
     * 应用自己的队伍快照。
     *
     * @param msg 服务端推送（不会为 null）
     */
    public static void setSelf(S2CPartyStatePacket msg) {
        if (msg == null) {
            return;
        }
        selfPartyId = msg.partyId;
        owner = msg.owner;
        autoAssign = msg.autoAssign;
        maxSize = msg.maxSize;
        noticeKey = msg.noticeKey;
        members = List.copyOf(msg.members);
        pending = List.copyOf(msg.pending);
        arrived = true;
    }

    /**
     * 应用全部队伍列表。
     *
     * @param entries 列表条目（null 按空表处理）
     */
    public static void setList(List<S2CPartyListPacket.Entry> entries) {
        list = entries == null ? List.of() : List.copyOf(entries);
        arrived = true;
    }

    /** @return 自己所在队伍 id；空串 = 不在任何队。 */
    public static String selfPartyId() {
        return selfPartyId;
    }

    /** @return 是否在某个队里。 */
    public static boolean hasParty() {
        return !selfPartyId.isEmpty();
    }

    /** @return 队长 UUID。 */
    public static UUID owner() {
        return owner;
    }

    /**
     * @param playerId 玩家 UUID
     * @return 该玩家是否是本队队长
     */
    public static boolean isOwner(UUID playerId) {
        return playerId != null && playerId.equals(owner);
    }

    /** @return 进局后是否整队同阵营。 */
    public static boolean autoAssign() {
        return autoAssign;
    }

    /** @return 队伍人数上限。 */
    public static int maxSize() {
        return maxSize;
    }

    /** @return 一次性提示键；空串 = 无提示。 */
    public static String noticeKey() {
        return noticeKey;
    }

    /** 清掉提示键（界面显示过一次后调用）。 */
    public static void clearNotice() {
        noticeKey = "";
    }

    /** @return 成员列表（队长第一，不可变）。 */
    public static List<S2CPartyStatePacket.Member> members() {
        return members;
    }

    /** @return 待审批申请列表（不可变）。 */
    public static List<S2CPartyStatePacket.Pending> pending() {
        return pending;
    }

    /** @return 全部队伍列表（不可变）。 */
    public static List<S2CPartyListPacket.Entry> list() {
        return list;
    }

    /** @return 是否收到过服务端推送。 */
    public static boolean arrived() {
        return arrived;
    }

    /**
     * @param playerId 玩家 UUID
     * @return 该玩家在本队的准备状态；不在队/找不到返回 false
     */
    public static boolean isReady(UUID playerId) {
        if (playerId == null) {
            return false;
        }
        for (S2CPartyStatePacket.Member m : members) {
            if (playerId.equals(m.uuid())) {
                return m.ready();
            }
        }
        return false;
    }

    /** @return 已准备的成员数（不含队长——队长的「开始」不是 ready）。 */
    public static int readyCount() {
        int n = 0;
        for (S2CPartyStatePacket.Member m : members) {
            if (m.ready()) {
                n++;
            }
        }
        return n;
    }

    /** @return 除队长外的成员数（队里只有队长时是 0）。 */
    public static int otherCount() {
        int n = 0;
        for (S2CPartyStatePacket.Member m : members) {
            if (!isOwner(m.uuid())) {
                n++;
            }
        }
        return n;
    }

    /**
     * @return 除队长外是否全员已准备（B11b，用户 m08885 第 3 条）。
     *
     * <p>队里只剩队长时返回 true——一个人也能开，不能因为「没人需要准备」就永远开不了。
     * 服务端 {@code Party#allOthersReady()} 用的是同一条语义，这里只是镜像一份给按钮置灰用。</p>
     */
    public static boolean allOthersReady() {
        for (S2CPartyStatePacket.Member m : members) {
            if (isOwner(m.uuid())) {
                continue;
            }
            if (!m.ready()) {
                return false;
            }
        }
        return true;
    }

    /** 清空全部缓存（登出/断线时调用）。 */
    public static void clear() {
        selfPartyId = "";
        owner = S2CPartyStatePacket.NIL_UUID;
        autoAssign = true;
        maxSize = 8;
        noticeKey = "";
        members = List.of();
        pending = List.of();
        list = List.of();
        arrived = false;
    }
}
