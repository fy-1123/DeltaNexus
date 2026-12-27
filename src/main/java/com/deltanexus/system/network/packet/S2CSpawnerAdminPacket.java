package com.deltanexus.system.network.packet;

import com.deltanexus.system.client.config.ClientSpawnerAdminState;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：刷怪器管理全量快照（0.6.28，设置 → 刷怪器管理）。
 *
 * <p>一份快照 = 全部刷兵器 + 全局点池 + 点组 + 一条操作反馈。服务端每次改动落盘后
 * 直接推全量，界面每帧从 {@link ClientSpawnerAdminState} 读最新数据，不做增量同步。</p>
 */
public class S2CSpawnerAdminPacket {

    public static final int MAX_SPAWNERS = 256;
    public static final int MAX_POINTS = 256;
    public static final int MAX_GROUPS = 128;
    public static final int MAX_MEMBERS = 128;

    /** 一条刷兵器（字符串字段与界面输入框一一对应，便于直接回填）。 */
    public record SpawnerInfo(String name, boolean enabled, String entity, String pool, String count,
                              String refs, String difficulty, int playerMin,
                              boolean requireSolidGround, boolean avoidLava, boolean avoidWater, int maxAttempts,
                              String particle, String sound, String commands,
                              boolean glowing, boolean persistent, boolean silent, boolean noAi) {
    }

    /** 全局点池里的一个点。 */
    public record PointInfo(String name, double x, double y, double z, double radius, boolean enabled) {
    }

    /** 点组（组名 → 点名单）。 */
    public record GroupInfo(String name, List<String> members) {
    }

    public final boolean editable;
    public final String messageKey;
    public final String messageArg;
    public final List<SpawnerInfo> spawners;
    public final List<PointInfo> points;
    public final List<GroupInfo> groups;

    public S2CSpawnerAdminPacket(boolean editable, String messageKey, String messageArg,
                                 List<SpawnerInfo> spawners, List<PointInfo> points, List<GroupInfo> groups) {
        this.editable = editable;
        this.messageKey = messageKey == null ? "" : messageKey;
        this.messageArg = messageArg == null ? "" : messageArg;
        this.spawners = spawners == null ? List.of() : List.copyOf(spawners);
        this.points = points == null ? List.of() : List.copyOf(points);
        this.groups = groups == null ? List.of() : List.copyOf(groups);
    }

    public static void encode(S2CSpawnerAdminPacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.editable);
        buf.writeUtf(msg.messageKey, 128);
        buf.writeUtf(msg.messageArg, 1024);
        buf.writeVarInt(msg.spawners.size());
        for (SpawnerInfo s : msg.spawners) {
            buf.writeUtf(s.name(), 64);
            buf.writeBoolean(s.enabled());
            buf.writeUtf(s.entity(), 128);
            buf.writeUtf(s.pool(), 512);
            buf.writeUtf(s.count(), 32);
            buf.writeUtf(s.refs(), 1024);
            buf.writeUtf(s.difficulty(), 128);
            buf.writeVarInt(s.playerMin());
            buf.writeBoolean(s.requireSolidGround());
            buf.writeBoolean(s.avoidLava());
            buf.writeBoolean(s.avoidWater());
            buf.writeVarInt(s.maxAttempts());
            buf.writeUtf(s.particle(), 128);
            buf.writeUtf(s.sound(), 128);
            buf.writeUtf(s.commands(), 1024);
            buf.writeBoolean(s.glowing());
            buf.writeBoolean(s.persistent());
            buf.writeBoolean(s.silent());
            buf.writeBoolean(s.noAi());
        }
        buf.writeVarInt(msg.points.size());
        for (PointInfo p : msg.points) {
            buf.writeUtf(p.name(), 64);
            buf.writeDouble(p.x());
            buf.writeDouble(p.y());
            buf.writeDouble(p.z());
            buf.writeDouble(p.radius());
            buf.writeBoolean(p.enabled());
        }
        buf.writeVarInt(msg.groups.size());
        for (GroupInfo g : msg.groups) {
            buf.writeUtf(g.name(), 64);
            List<String> members = g.members() == null ? List.of() : g.members();
            buf.writeVarInt(members.size());
            for (String m : members) {
                buf.writeUtf(m == null ? "" : m, 64);
            }
        }
    }

    public static S2CSpawnerAdminPacket decode(FriendlyByteBuf buf) {
        boolean editable = buf.readBoolean();
        String messageKey = buf.readUtf(128);
        String messageArg = buf.readUtf(1024);
        int spawnerCount = clamp(buf.readVarInt(), MAX_SPAWNERS);
        List<SpawnerInfo> spawners = new ArrayList<>(spawnerCount);
        for (int i = 0; i < spawnerCount; i++) {
            spawners.add(new SpawnerInfo(
                    buf.readUtf(64), buf.readBoolean(), buf.readUtf(128), buf.readUtf(512),
                    buf.readUtf(32), buf.readUtf(1024), buf.readUtf(128), buf.readVarInt(),
                    buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readVarInt(),
                    buf.readUtf(128), buf.readUtf(128), buf.readUtf(1024),
                    buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean()));
        }
        int pointCount = clamp(buf.readVarInt(), MAX_POINTS);
        List<PointInfo> points = new ArrayList<>(pointCount);
        for (int i = 0; i < pointCount; i++) {
            points.add(new PointInfo(buf.readUtf(64), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readBoolean()));
        }
        int groupCount = clamp(buf.readVarInt(), MAX_GROUPS);
        List<GroupInfo> groups = new ArrayList<>(groupCount);
        for (int i = 0; i < groupCount; i++) {
            String name = buf.readUtf(64);
            int memberCount = clamp(buf.readVarInt(), MAX_MEMBERS);
            List<String> members = new ArrayList<>(memberCount);
            for (int j = 0; j < memberCount; j++) {
                members.add(buf.readUtf(64));
            }
            groups.add(new GroupInfo(name, List.copyOf(members)));
        }
        return new S2CSpawnerAdminPacket(editable, messageKey, messageArg, spawners, points, groups);
    }

    private static int clamp(int n, int max) {
        return Math.max(0, Math.min(n, max));
    }

    public static void handle(S2CSpawnerAdminPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 客户端处理（专用服务端不加载）。 */
    @OnlyIn(Dist.CLIENT)
    private static final class ClientHandler {

        private ClientHandler() {
        }

        static void handle(S2CSpawnerAdminPacket msg) {
            ClientSpawnerAdminState.set(msg);
        }
    }
}
