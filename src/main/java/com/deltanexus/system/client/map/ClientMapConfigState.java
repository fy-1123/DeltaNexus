package com.deltanexus.system.client.map;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SMapConfigActionPacket;
import com.deltanexus.system.network.packet.S2CMapConfigPacket;

import java.util.List;

/**
 * 客户端地图配置缓存（B12-F）。
 *
 * <p>服务端每次动作后回全量列表，本类只保存最近一份快照 + 最近一条提示；
 * {@code MapConfigScreen} 打开时先发 {@code list}，收到包后自动重画。</p>
 */
public final class ClientMapConfigState {

    private static volatile List<S2CMapConfigPacket.Entry> entries = List.of();
    private static volatile String messageKey = "";
    private static volatile String messageArg = "";
    private static volatile boolean ok = true;
    private static volatile long messageAtMs = 0L;

    /**
     * 最近一次在 J 面板里打开过的地图 id（空串 = 没有）。
     *
     * <p><b>为什么需要它</b>（用户 m13190 反馈 1 期第 5 条，原话
     * <i>「我想要地图编辑，撤离点，刷兵点这些都有这种全息显示」</i>）：
     * 原来世界里的全息框只在 {@code MapConfigScreen} 开着的时候画，
     * 一按 ESC 回世界就全没了——玩家没法「走出去看看这个点实际落在哪」。
     * 面板关掉之后得有个东西记住「刚才看的是哪张图」，本字段就是那个记忆。</p>
     *
     * <p><b>为什么不在 {@code clearMessage()} 里清掉</b>：那个方法是「切页时清提示」用的，
     * 与「记住哪张图」是两件事；只有玩家主动退回首页 / 换图时才改这里。</p>
     */
    private static volatile String previewId = "";

    private ClientMapConfigState() {
    }

    public static void accept(S2CMapConfigPacket packet) {
        if (packet == null) {
            return;
        }
        entries = packet.entries;
        messageKey = packet.messageKey;
        messageArg = packet.messageArg;
        ok = packet.ok;
        messageAtMs = System.currentTimeMillis();
    }

    public static List<S2CMapConfigPacket.Entry> entries() {
        return entries;
    }

    public static String messageKey() {
        return messageKey;
    }

    public static String messageArg() {
        return messageArg;
    }

    public static boolean ok() {
        return ok;
    }

    public static long messageAtMs() {
        return messageAtMs;
    }

    /** 清掉提示（面板切页 / 重开时用）。 */
    public static void clearMessage() {
        messageKey = "";
        messageArg = "";
        messageAtMs = 0L;
    }

    /**
     * 记住当前在看哪张地图（J 面板进 / 退一级页时调）。
     *
     * @param id 地图 id（null / 空串 = 回到首页，不再常显）
     */
    public static void previewId(String id) {
        String next = id == null ? "" : id;
        if (next.equals(previewId)) {
            return;
        }
        previewId = next;
        // 记住到磁盘：退出游戏 / 重进世界后全息框还能接着画（反馈 2 期第 2 条）。
        if (!next.isEmpty()) {
            ClientMapPreviewConfig.savePreviewMapId(next);
        }
    }

    /**
     * 进入世界时恢复上次记住的预览地图，并主动请求一次列表。
     *
     * <p>列表只在 OP 请求过面板之后才有内容；玩家刚进世界时本地缓存是空的，
     * 全息框会因为找不到条目而不画。这里进世界就请求一次，OP2 才收得到回包。</p>
     */
    public static void onJoinedWorld() {
        entries = List.of();
        previewId = ClientMapPreviewConfig.previewMapId();
        if (!previewId.isEmpty()) {
            PacketHandler.sendToServer(new C2SMapConfigActionPacket(
                    "list", "", "", "", false, -1, "", "", 0.0D));
        }
    }

    /** 离开世界时清掉上一局的列表快照，但保留记住的预览地图。 */
    public static void onLeftWorld() {
        entries = List.of();
        clearMessage();
    }

    /** @return 最近在 J 面板里看过的地图 id（空串 = 没有） */
    public static String previewId() {
        return previewId;
    }

    /**
     * 按 id 找地图（世界渲染 / 面板共用）。
     *
     * @param id 地图 id
     * @return 找到的条目；没有返回 {@code null}
     */
    public static S2CMapConfigPacket.Entry byId(String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        for (S2CMapConfigPacket.Entry entry : entries) {
            if (entry.id().equals(id)) {
                return entry;
            }
        }
        return null;
    }
}
