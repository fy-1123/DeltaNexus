package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ClientPacketRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * S2C：地图配置面板的全量快照（B12-F，m00001 / m00776）。
 *
 * <p>每个 {@link Entry} 除了地图摘要，还带出生点与撤离点的完整参数：面板的「地图一级配置页」
 * 要在同一页里直接列出并编辑两套列表，不能每点一下再问服务端要一次详情。</p>
 */
public final class S2CMapConfigPacket {

    /** 出生点参数；{@code extractPoints} 为 35 期新增的出生点撤离点白名单（空 = 不限制）。 */
    public record SpawnInfo(double x, double y, double z, float yaw, float pitch, int weight,
                            List<String> extractPoints) {
        public SpawnInfo {
            if (extractPoints == null || extractPoints.isEmpty()) {
                extractPoints = List.of();
            } else {
                int count = Math.min(extractPoints.size(), MAX_POINTS);
                List<String> kept = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    String id = extractPoints.get(i);
                    if (id != null && !id.isBlank()) {
                        kept.add(id);
                    }
                }
                extractPoints = List.copyOf(kept);
            }
        }
    }

    /** 撤离点参数；{@code shape=box} 时用 min/max，{@code cylinder} 时用 center/radius/height。 */
    public record ExtractInfo(String id, String name, String dimension, String shape,
                              double minX, double minY, double minZ,
                              double maxX, double maxY, double maxZ,
                              double centerX, double centerY, double centerZ,
                              double radius, double height, boolean enabled,
                              double probability) {
    }

    public record Entry(String id, String name, String dimension, boolean enabled,
                        boolean hasBounds,
                        int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                        int teamMaxTeams, int teamMaxSize,
                        int spawns, int extracts, boolean running,
                        List<SpawnInfo> spawnList, List<ExtractInfo> extractList) {
    }

    public static final int MAX_ENTRIES = 256;
    public static final int MAX_POINTS = 64;
    private static final int MAX_ID = 64;
    private static final int MAX_NAME = 64;
    private static final int MAX_DIMENSION = 96;
    private static final int MAX_SHAPE = 16;
    private static final int MAX_MESSAGE = 128;

    public final boolean ok;
    public final String messageKey;
    public final String messageArg;
    /** 非空时客户端把该地图设为全息预览（出生点棒加完点立即回显）。 */
    public final String previewId;
    public final List<Entry> entries;

    public S2CMapConfigPacket(boolean ok, String messageKey, String messageArg,
                              List<Entry> entries) {
        this(ok, messageKey, messageArg, entries, "");
    }

    public S2CMapConfigPacket(boolean ok, String messageKey, String messageArg,
                              List<Entry> entries, String previewId) {
        this.ok = ok;
        this.messageKey = clamp(messageKey, MAX_MESSAGE);
        this.messageArg = clamp(messageArg, MAX_MESSAGE);
        this.previewId = clamp(previewId, MAX_ID);
        List<Entry> copy = new ArrayList<>();
        if (entries != null) {
            for (Entry entry : entries) {
                if (entry == null) {
                    continue;
                }
                copy.add(normalize(entry));
                if (copy.size() >= MAX_ENTRIES) {
                    break;
                }
            }
        }
        this.entries = List.copyOf(copy);
    }

    private static Entry normalize(Entry entry) {
        List<SpawnInfo> spawnList = new ArrayList<>();
        if (entry.spawnList() != null) {
            for (SpawnInfo spawn : entry.spawnList()) {
                if (spawn == null) {
                    continue;
                }
                spawnList.add(spawn);
                if (spawnList.size() >= MAX_POINTS) {
                    break;
                }
            }
        }
        List<ExtractInfo> extractList = new ArrayList<>();
        if (entry.extractList() != null) {
            for (ExtractInfo extract : entry.extractList()) {
                if (extract == null) {
                    continue;
                }
                extractList.add(new ExtractInfo(
                        clamp(extract.id(), MAX_ID), clamp(extract.name(), MAX_NAME),
                        clamp(extract.dimension(), MAX_DIMENSION), clamp(extract.shape(), MAX_SHAPE),
                        extract.minX(), extract.minY(), extract.minZ(),
                        extract.maxX(), extract.maxY(), extract.maxZ(),
                        extract.centerX(), extract.centerY(), extract.centerZ(),
                        extract.radius(), extract.height(), extract.enabled(),
                        extract.probability()));
                if (extractList.size() >= MAX_POINTS) {
                    break;
                }
            }
        }
        return new Entry(
                clamp(entry.id(), MAX_ID),
                clamp(entry.name(), MAX_NAME),
                clamp(entry.dimension(), MAX_DIMENSION),
                entry.enabled(), entry.hasBounds(),
                entry.minX(), entry.minY(), entry.minZ(),
                entry.maxX(), entry.maxY(), entry.maxZ(),
                Math.max(1, entry.teamMaxTeams()), Math.max(1, entry.teamMaxSize()),
                Math.max(0, entry.spawns()), Math.max(0, entry.extracts()),
                entry.running(), List.copyOf(spawnList), List.copyOf(extractList));
    }

    public static void encode(S2CMapConfigPacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.ok);
        buf.writeUtf(msg.messageKey, MAX_MESSAGE);
        buf.writeUtf(msg.messageArg, MAX_MESSAGE);
        buf.writeUtf(msg.previewId, MAX_ID);
        buf.writeVarInt(msg.entries.size());
        for (Entry entry : msg.entries) {
            buf.writeUtf(entry.id(), MAX_ID);
            buf.writeUtf(entry.name(), MAX_NAME);
            buf.writeUtf(entry.dimension(), MAX_DIMENSION);
            buf.writeBoolean(entry.enabled());
            buf.writeBoolean(entry.hasBounds());
            buf.writeInt(entry.minX());
            buf.writeInt(entry.minY());
            buf.writeInt(entry.minZ());
            buf.writeInt(entry.maxX());
            buf.writeInt(entry.maxY());
            buf.writeInt(entry.maxZ());
            buf.writeVarInt(entry.teamMaxTeams());
            buf.writeVarInt(entry.teamMaxSize());
            buf.writeVarInt(entry.spawns());
            buf.writeVarInt(entry.extracts());
            buf.writeBoolean(entry.running());
            buf.writeVarInt(entry.spawnList().size());
            for (SpawnInfo spawn : entry.spawnList()) {
                buf.writeDouble(spawn.x());
                buf.writeDouble(spawn.y());
                buf.writeDouble(spawn.z());
                buf.writeFloat(spawn.yaw());
                buf.writeFloat(spawn.pitch());
                buf.writeVarInt(spawn.weight());
                buf.writeVarInt(spawn.extractPoints().size());
                for (String id : spawn.extractPoints()) {
                    buf.writeUtf(id, MAX_ID);
                }
            }
            buf.writeVarInt(entry.extractList().size());
            for (ExtractInfo extract : entry.extractList()) {
                buf.writeUtf(extract.id(), MAX_ID);
                buf.writeUtf(extract.name(), MAX_NAME);
                buf.writeUtf(extract.dimension(), MAX_DIMENSION);
                buf.writeUtf(extract.shape(), MAX_SHAPE);
                buf.writeDouble(extract.minX());
                buf.writeDouble(extract.minY());
                buf.writeDouble(extract.minZ());
                buf.writeDouble(extract.maxX());
                buf.writeDouble(extract.maxY());
                buf.writeDouble(extract.maxZ());
                buf.writeDouble(extract.centerX());
                buf.writeDouble(extract.centerY());
                buf.writeDouble(extract.centerZ());
                buf.writeDouble(extract.radius());
                buf.writeDouble(extract.height());
                buf.writeBoolean(extract.enabled());
                buf.writeDouble(extract.probability());
            }
        }
    }

    public static S2CMapConfigPacket decode(FriendlyByteBuf buf) {
        boolean ok = buf.readBoolean();
        String messageKey = buf.readUtf(MAX_MESSAGE);
        String messageArg = buf.readUtf(MAX_MESSAGE);
        String previewId = buf.readUtf(MAX_ID);
        int size = Math.min(buf.readVarInt(), MAX_ENTRIES);
        List<Entry> entries = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            String id = buf.readUtf(MAX_ID);
            String name = buf.readUtf(MAX_NAME);
            String dimension = buf.readUtf(MAX_DIMENSION);
            boolean enabled = buf.readBoolean();
            boolean hasBounds = buf.readBoolean();
            int minX = buf.readInt();
            int minY = buf.readInt();
            int minZ = buf.readInt();
            int maxX = buf.readInt();
            int maxY = buf.readInt();
            int maxZ = buf.readInt();
            int teamMaxTeams = buf.readVarInt();
            int teamMaxSize = buf.readVarInt();
            int spawns = buf.readVarInt();
            int extracts = buf.readVarInt();
            boolean running = buf.readBoolean();
            int spawnSize = Math.min(buf.readVarInt(), MAX_POINTS);
            List<SpawnInfo> spawnList = new ArrayList<>(spawnSize);
            for (int s = 0; s < spawnSize; s++) {
                double sx = buf.readDouble();
                double sy = buf.readDouble();
                double sz = buf.readDouble();
                float syaw = buf.readFloat();
                float spitch = buf.readFloat();
                int sweight = buf.readVarInt();
                int whiteSize = Math.min(buf.readVarInt(), MAX_POINTS);
                List<String> white = new ArrayList<>(whiteSize);
                for (int w = 0; w < whiteSize; w++) {
                    white.add(buf.readUtf(MAX_ID));
                }
                spawnList.add(new SpawnInfo(sx, sy, sz, syaw, spitch, sweight, white));
            }
            int extractSize = Math.min(buf.readVarInt(), MAX_POINTS);
            List<ExtractInfo> extractList = new ArrayList<>(extractSize);
            for (int e = 0; e < extractSize; e++) {
                extractList.add(new ExtractInfo(
                        buf.readUtf(MAX_ID), buf.readUtf(MAX_NAME), buf.readUtf(MAX_DIMENSION),
                        buf.readUtf(MAX_SHAPE),
                        buf.readDouble(), buf.readDouble(), buf.readDouble(),
                        buf.readDouble(), buf.readDouble(), buf.readDouble(),
                        buf.readDouble(), buf.readDouble(), buf.readDouble(),
                        buf.readDouble(), buf.readDouble(), buf.readBoolean(),
                        buf.readDouble()));
            }
            entries.add(new Entry(id, name, dimension, enabled, hasBounds,
                    minX, minY, minZ, maxX, maxY, maxZ,
                    teamMaxTeams, teamMaxSize,
                    spawns, extracts, running, List.copyOf(spawnList), List.copyOf(extractList)));
        }
        return new S2CMapConfigPacket(ok, messageKey, messageArg, entries, previewId);
    }

    public static void handle(S2CMapConfigPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientPacketRegistry.dispatch(msg));
    }

    private static String clamp(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
