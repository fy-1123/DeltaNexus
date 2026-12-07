package com.deltanexus.system.network.packet;

import java.util.function.Supplier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

/**
 * 客户端 -&gt; 服务端：进入 / 离开 / 切换「配置场景」（B12-E，C2S）。
 *
 * <p><b>为什么需要这个包</b>：撤离点、刷兵点、炸弹安放点、战局出生点都是<b>世界空间的概念</b>——
 * 它们的正确性取决于「放在哪儿、多大、朝向哪边、和别的点重不重叠」，而这些东西在
 * 49 个字段的平铺表单里<b>一个字都看不到</b>。玩家只能靠脑补填数字，然后进游戏试。
 * 这个包让客户端能告诉服务端「我现在正在配某一页，请把该页对应的世界数据推给我」，
 * 客户端据此在世界上画出范围框、点位标记、连接线，配的时候就能看见。</p>
 *
 * <p><b>为什么是 C2S 而不是纯客户端算</b>：撤离点的几何来自 {@code extract/points.json}，
 * 刷兵点来自世界存档的 {@code spawners.json}，炸弹点来自 {@code match/bomb/*.json}——
 * 全在服务端。客户端没有这些数据的副本，也不该为了画个框就把整份配置下发一遍。</p>
 *
 * <p><b>权限</b>：服务端收到后按 {@code PointMarkerService.REQUIRED_PERMISSION}（OP 2）判，
 * 与「点位显示」共用同一道门——两者都是「看见服务端配置」的能力，没有理由一套松一套紧。</p>
 *
 * <p><b>与 {@link PointMarkersTogglePacket} 的分工</b>：那个是「玩的时候看点位」，
 * 这个是「配的时候看范围」。前者只推点位中心，后者还要推几何（box 六轴 / 圆柱半径高度）、
 * 该页的字段清单、以及哪些字段当前是「未设置」。</p>
 *
 * <p><b>注册</b>：由 Lead 在 {@code PacketHandler#register()} 追加一行
 * {@code c2s(C2SConfigScenePacket.class, C2SConfigScenePacket::encode,
 * C2SConfigScenePacket::decode, C2SConfigScenePacket::handle);}。</p>
 */
public final class C2SConfigScenePacket {

    /** 场景 id 最大长度（如 {@code "extract"} / {@code "raid:factory"} / {@code "bomb:c4"}）。 */
    public static final int MAX_SCENE = 64;

    /** 空场景 id = 离开配置场景（服务端回一条空场景，客户端清屏）。 */
    public static final String SCENE_NONE = "";

    private final String scene;

    /**
     * 构造。
     *
     * @param scene 场景 id（null / 空白 → {@link #SCENE_NONE}，即「离开配置态」）
     */
    public C2SConfigScenePacket(String scene) {
        String trimmed = scene == null ? "" : scene.trim();
        this.scene = trimmed.length() > MAX_SCENE ? trimmed.substring(0, MAX_SCENE) : trimmed;
    }

    /**
     * 编码。
     *
     * @param msg 包体
     * @param buf 目标缓冲
     */
    public static void encode(C2SConfigScenePacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.scene, MAX_SCENE);
    }

    /**
     * 解码。
     *
     * @param buf 源缓冲
     * @return 包体
     */
    public static C2SConfigScenePacket decode(FriendlyByteBuf buf) {
        return new C2SConfigScenePacket(buf.readUtf(MAX_SCENE));
    }

    /**
     * 处理：切到服务端主线程后交给配置场景服务。
     *
     * @param msg 包体
     * @param ctx 网络上下文
     */
    public static void handle(C2SConfigScenePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player ->
                com.deltanexus.system.config.scene.ConfigSceneService.enter(player, msg.scene));
    }

    /** @return 场景 id（空串 = 离开） */
    public String scene() {
        return scene;
    }
}
