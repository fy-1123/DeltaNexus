package com.deltanexus.system.network.packet;

import com.deltanexus.system.match.core.MapConfigService;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * C2S：地图配置面板的一次动作（B12-F，m00776）。
 *
 * <p>面板只发这一个包，服务端处理完统一回 {@link S2CMapConfigPacket} 的全量地图列表；
 * 出生点/撤离点的索引、撤离点 id、形状和半径都塞在这里，避免为每个小操作再加包。</p>
 *
 * <p>权限：功能总开关 + OP2。无权限也回包（空列表 + 提示键），界面不会卡死。</p>
 */
public class C2SMapConfigActionPacket {

    public static final int MAX_ACTION = 24;
    public static final int MAX_ID = 64;
    public static final int MAX_NAME = 64;
    public static final int MAX_DIMENSION = 96;
    public static final int MAX_SHAPE = 16;

    public final String action;
    public final String mapId;
    public final String name;
    public final String dimension;
    public final boolean enabled;
    public final int index;
    public final String pointId;
    public final String shape;
    public final double value;

    /**
     * 坐标的另外两轴（{@link #value} 是 X）。
     *
     * <p><b>为什么要三个值</b>（用户 m13190 反馈 1 期第 2 条，原话
     * <i>「这些我想要可以直接编辑坐标」</i>）：面板上「边界 A/B」「出生点」「撤离点 A/B」
     * 每一行都是<b>一组</b>坐标，直接在输入框里改完得一次把 x/y/z 全送过去；
     * 只带一个 {@code double} 的话就得拆成三个动作、写一半时界面还会闪。
     * 三个值一次发，服务端一次落盘，语义干净。</p>
     *
     * <p>不涉及坐标的动作这两个字段保持 0，反序列化对称，不需要额外分支。</p>
     */
    public final double value2;

    /** 坐标第三轴（Z）；含义同 {@link #value2}。 */
    public final double value3;

    public C2SMapConfigActionPacket(String action, String mapId, String name,
                                    String dimension, boolean enabled) {
        this(action, mapId, name, dimension, enabled, -1, "", "", 0.0D, 0.0D, 0.0D);
    }

    public C2SMapConfigActionPacket(String action, String mapId, String name,
                                    String dimension, boolean enabled, int index,
                                    String pointId, String shape, double value) {
        this(action, mapId, name, dimension, enabled, index, pointId, shape, value, 0.0D, 0.0D);
    }

    public C2SMapConfigActionPacket(String action, String mapId, String name,
                                    String dimension, boolean enabled, int index,
                                    String pointId, String shape,
                                    double value, double value2, double value3) {
        this.action = action == null ? "" : action;
        this.mapId = mapId == null ? "" : mapId;
        this.name = name == null ? "" : name;
        this.dimension = dimension == null ? "" : dimension;
        this.enabled = enabled;
        this.index = index;
        this.pointId = pointId == null ? "" : pointId;
        this.shape = shape == null ? "" : shape;
        this.value = value;
        this.value2 = value2;
        this.value3 = value3;
    }

    public static void encode(C2SMapConfigActionPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.action, MAX_ACTION);
        buf.writeUtf(msg.mapId, MAX_ID);
        buf.writeUtf(msg.name, MAX_NAME);
        buf.writeUtf(msg.dimension, MAX_DIMENSION);
        buf.writeBoolean(msg.enabled);
        buf.writeVarInt(msg.index);
        buf.writeUtf(msg.pointId, MAX_ID);
        buf.writeUtf(msg.shape, MAX_SHAPE);
        buf.writeDouble(msg.value);
        buf.writeDouble(msg.value2);
        buf.writeDouble(msg.value3);
    }

    public static C2SMapConfigActionPacket decode(FriendlyByteBuf buf) {
        return new C2SMapConfigActionPacket(
                buf.readUtf(MAX_ACTION), buf.readUtf(MAX_ID),
                buf.readUtf(MAX_NAME), buf.readUtf(MAX_DIMENSION), buf.readBoolean(),
                buf.readVarInt(), buf.readUtf(MAX_ID), buf.readUtf(MAX_SHAPE),
                buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public static void handle(C2SMapConfigActionPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!PermissionManager.canUseFeatures(player) || !player.hasPermissions(2)) {
                PacketHandler.sendToPlayer(player, new S2CMapConfigPacket(
                        false, "msg.dn.mapcfg.no_perm", "",
                        java.util.List.of()));
                return;
            }
            ServerPlayer serverPlayer = player;
            MapConfigService.Result result = MapConfigService.handle(
                    serverPlayer, msg.action, msg.mapId, msg.name, msg.dimension, msg.enabled,
                    msg.index, msg.pointId, msg.shape, msg.value, msg.value2, msg.value3);
            PacketHandler.sendToPlayer(player, new S2CMapConfigPacket(
                    result.ok(), result.messageKey(), result.messageArg(), map(result.entries())));
        });
    }

    public static java.util.List<S2CMapConfigPacket.Entry> map(
            java.util.List<MapConfigService.MapEntry> entries) {
        java.util.List<S2CMapConfigPacket.Entry> out = new java.util.ArrayList<>();
        if (entries != null) {
            for (MapConfigService.MapEntry entry : entries) {
                java.util.List<S2CMapConfigPacket.SpawnInfo> spawns = new java.util.ArrayList<>();
                for (MapConfigService.SpawnView spawn : entry.spawnList()) {
                    spawns.add(new S2CMapConfigPacket.SpawnInfo(
                            spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), spawn.pitch(), spawn.weight()));
                }
                java.util.List<S2CMapConfigPacket.ExtractInfo> extracts = new java.util.ArrayList<>();
                for (MapConfigService.ExtractView extract : entry.extractList()) {
                    extracts.add(new S2CMapConfigPacket.ExtractInfo(
                            extract.id(), extract.name(), extract.dimension(), extract.shape(),
                            extract.minX(), extract.minY(), extract.minZ(),
                            extract.maxX(), extract.maxY(), extract.maxZ(),
                            extract.centerX(), extract.centerY(), extract.centerZ(),
                            extract.radius(), extract.height(), extract.enabled(),
                            extract.probability()));
                }
                out.add(new S2CMapConfigPacket.Entry(
                        entry.id(), entry.name(), entry.dimension(), entry.enabled(),
                        entry.hasBounds(), entry.minX(), entry.minY(), entry.minZ(),
                        entry.maxX(), entry.maxY(), entry.maxZ(),
                        entry.teamMaxTeams(), entry.teamMaxSize(),
                        entry.spawns(), entry.extracts(), entry.running(),
                        java.util.List.copyOf(spawns), java.util.List.copyOf(extracts)));
            }
        }
        return out;
    }
}
