package com.deltanexus.system.network.packet;

import com.deltanexus.system.match.bomb.BombMatchInstance;
import com.deltanexus.system.match.bomb.BombRoundPhase;
import com.deltanexus.system.match.bomb.BombTeam;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * S2C：爆破对局的回合状态（0.6.0Beta W4-D，方案 §3.3 / §10.1）。
 *
 * <p>服务端世界侧（W4-C {@code BombService}）每 20 tick 给每位参战在线玩家下发一份；客户端
 * {@code ClientBombState} 收下后驱动 {@code BombHudOverlay}。字段顺序即协议 encode/decode 顺序，
 * 任何改动必须双端同步（{@link BombRoundPhase} 的 ordinal 已被本协议固化，禁止改序）。</p>
 *
 * <p>本包只做数据归一化（负值夹取、非法坐标归零、字符串截断），不做任何世界侧判定，
 * 因此除 {@link #of} 之外的部分都可以脱离服务端独立测试。</p>
 *
 * <p>接线由 Lead 完成（{@code PacketHandler} 内注册，协议版本 {@code dn4}）。</p>
 */
public final class S2CBombStatePacket {

    /** 战局 id 协议上限。 */
    private static final int MAX_ID_LEN = 64;
    /** 坐标绝对值上限（与 Minecraft 世界边界同量级，防止 NaN / 极端值污染客户端）。 */
    private static final double MAX_COORD = 30_000_000.0D;
    /** 计数类字段上限（防御异常数据把 HUD 撑爆）。 */
    private static final int MAX_COUNT = 1_000_000;
    /** 合法的阶段序数区间（与 {@link BombRoundPhase} 的 6 个常量对齐）。 */
    private static final int MAX_PHASE_ORDINAL = BombRoundPhase.values().length - 1;

    /** 战局 id；空串表示「不在爆破对局中」，客户端据此清空状态。 */
    public final String matchId;
    /** 回合阶段序数（{@link BombRoundPhase#ordinal()}）。 */
    public final int roundPhaseOrdinal;
    /** 回合号（从 1 开始）。 */
    public final int roundNumber;
    /** C 方比分。 */
    public final int attackerScore;
    /** CT 方比分。 */
    public final int defenderScore;
    /** 当前阶段剩余秒数（已下包时由 {@link #fuseSecondsLeft} 单独表达 C4 倒计时）。 */
    public final int secondsLeft;
    /** 该玩家当前的战局金钱（对局内独立经济，与模组货币无关）。 */
    public final int money;
    /** C4 是否已安装。 */
    public final boolean planted;
    /** C4 安装点 x（未安装时为 0；服务端暂无公开坐标 accessor，见 {@link #of}）。 */
    public final double plantX;
    /** C4 安装点 y（同上）。 */
    public final double plantY;
    /** C4 安装点 z（同上）。 */
    public final double plantZ;
    /** C4 剩余引爆秒数（未安装时为 0）。 */
    public final int fuseSecondsLeft;
    /** 当前阶段是否允许购买（服务端权威判定：仅 PREP）。 */
    public final boolean buyable;
    /** C 方存活人数。 */
    public final int attackersAlive;
    /** CT 方存活人数。 */
    public final int defendersAlive;

    public S2CBombStatePacket(String matchId,
                              int roundPhaseOrdinal,
                              int roundNumber,
                              int attackerScore,
                              int defenderScore,
                              int secondsLeft,
                              int money,
                              boolean planted,
                              double plantX,
                              double plantY,
                              double plantZ,
                              int fuseSecondsLeft,
                              boolean buyable,
                              int attackersAlive,
                              int defendersAlive) {
        this.matchId = clamp(matchId, MAX_ID_LEN);
        this.roundPhaseOrdinal = clamp(roundPhaseOrdinal, 0, MAX_PHASE_ORDINAL);
        this.roundNumber = clamp(roundNumber, 0, MAX_COUNT);
        this.attackerScore = clamp(attackerScore, 0, MAX_COUNT);
        this.defenderScore = clamp(defenderScore, 0, MAX_COUNT);
        this.secondsLeft = clamp(secondsLeft, 0, MAX_COUNT);
        this.money = clamp(money, 0, MAX_COUNT);
        this.planted = planted;
        this.plantX = clamp(plantX);
        this.plantY = clamp(plantY);
        this.plantZ = clamp(plantZ);
        this.fuseSecondsLeft = clamp(fuseSecondsLeft, 0, MAX_COUNT);
        this.buyable = buyable;
        this.attackersAlive = clamp(attackersAlive, 0, MAX_COUNT);
        this.defendersAlive = clamp(defendersAlive, 0, MAX_COUNT);
    }

    // ---------------- getter（字段同名访问器，便于服务端/客户端以统一风格读取） ----------------

    public String matchId() {
        return matchId;
    }

    public int roundPhaseOrdinal() {
        return roundPhaseOrdinal;
    }

    public int roundNumber() {
        return roundNumber;
    }

    public int attackerScore() {
        return attackerScore;
    }

    public int defenderScore() {
        return defenderScore;
    }

    public int secondsLeft() {
        return secondsLeft;
    }

    public int money() {
        return money;
    }

    public boolean planted() {
        return planted;
    }

    public double plantX() {
        return plantX;
    }

    public double plantY() {
        return plantY;
    }

    public double plantZ() {
        return plantZ;
    }

    public int fuseSecondsLeft() {
        return fuseSecondsLeft;
    }

    public boolean buyable() {
        return buyable;
    }

    public int attackersAlive() {
        return attackersAlive;
    }

    public int defendersAlive() {
        return defendersAlive;
    }

    /** 全零/空串状态：客户端收到后清空本地爆破缓存（离开战局、断线、对局结束）。 */
    public static S2CBombStatePacket none() {
        return new S2CBombStatePacket("", 0, 0, 0, 0, 0, 0,
                false, 0.0D, 0.0D, 0.0D, 0, false, 0, 0);
    }

    /**
     * 由服务端爆破实例组装一份状态（W4-C 的 {@code BombService#tick} 调用）。
     *
     * <p>只依赖 W4-B 契约里已承诺的公开方法，避免与并行任务产生额外耦合：
     * {@code id()/roundPhase()/roundNumber()/attackerScore()/defenderScore()/secondsLeft(long)/
     * money(UUID)/aliveCount(BombTeam)}。</p>
     *
     * <p><b>已知缺口</b>：W4-B 契约未暴露「C4 安装坐标」的公开访问器，因此
     * {@link #plantX}/{@link #plantY}/{@link #plantZ} 暂填 0；已下包时
     * {@link #fuseSecondsLeft} 复用 {@code secondsLeft(nowMs)}（该阶段服务端计时即 C4 倒计时）。
     * 等 W4-B 补充坐标 accessor 后，只需在 {@link #of} 内替换这三个入参即可，协议本身无需改动。</p>
     */
    public static S2CBombStatePacket of(BombMatchInstance instance, UUID viewer, long nowMs) {
        if (instance == null) {
            return none();
        }
        BombRoundPhase phase = instance.roundPhase();
        int phaseOrdinal = phase == null ? 0 : phase.ordinal();
        boolean planted = phase == BombRoundPhase.BOMB_PLANTED;
        int secondsLeft = Math.max(0, instance.secondsLeft(nowMs));
        int fuseSecondsLeft = planted ? secondsLeft : 0;
        int money = viewer == null ? 0 : Math.max(0, instance.money(viewer));
        int attackersAlive = Math.max(0, instance.aliveCount(BombTeam.ATTACKER));
        int defendersAlive = Math.max(0, instance.aliveCount(BombTeam.DEFENDER));
        boolean buyable = phase == BombRoundPhase.PREP;
        return new S2CBombStatePacket(
                instance.id(),
                phaseOrdinal,
                instance.roundNumber(),
                instance.attackerScore(),
                instance.defenderScore(),
                secondsLeft,
                money,
                planted,
                0.0D,
                0.0D,
                0.0D,
                fuseSecondsLeft,
                buyable,
                attackersAlive,
                defendersAlive);
    }

    public static void encode(S2CBombStatePacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.matchId, MAX_ID_LEN);
        buf.writeVarInt(msg.roundPhaseOrdinal);
        buf.writeVarInt(msg.roundNumber);
        buf.writeVarInt(msg.attackerScore);
        buf.writeVarInt(msg.defenderScore);
        buf.writeVarInt(msg.secondsLeft);
        buf.writeVarInt(msg.money);
        buf.writeBoolean(msg.planted);
        buf.writeDouble(msg.plantX);
        buf.writeDouble(msg.plantY);
        buf.writeDouble(msg.plantZ);
        buf.writeVarInt(msg.fuseSecondsLeft);
        buf.writeBoolean(msg.buyable);
        buf.writeVarInt(msg.attackersAlive);
        buf.writeVarInt(msg.defendersAlive);
    }

    public static S2CBombStatePacket decode(FriendlyByteBuf buf) {
        // 构造器统一做夹取/归一，decode 只负责按序读取。
        return new S2CBombStatePacket(
                buf.readUtf(MAX_ID_LEN),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readBoolean(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readVarInt(),
                buf.readBoolean(),
                buf.readVarInt(),
                buf.readVarInt());
    }

    public static void handle(S2CBombStatePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    private static String clamp(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clamp(double value) {
        if (!Double.isFinite(value)) {
            return 0.0D;
        }
        return Math.max(-MAX_COORD, Math.min(MAX_COORD, value));
    }

    /** 仅客户端；服务端不会加载（{@link DnPacket#runOnClient} 包了 DistExecutor）。 */
    @net.minecraftforge.api.distmarker.OnlyIn(net.minecraftforge.api.distmarker.Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CBombStatePacket msg) {
            if (msg.matchId.isEmpty()) {
                // 空 id = 不在爆破对局中：整体清空，HUD 自动隐藏。
                com.deltanexus.system.client.bomb.ClientBombState.clear();
                return;
            }
            com.deltanexus.system.client.bomb.ClientBombState.setState(
                    new com.deltanexus.system.client.bomb.ClientBombState.State(
                            msg.matchId,
                            msg.roundPhaseOrdinal,
                            msg.roundNumber,
                            msg.attackerScore,
                            msg.defenderScore,
                            msg.secondsLeft,
                            msg.money,
                            msg.planted,
                            msg.plantX,
                            msg.plantY,
                            msg.plantZ,
                            msg.fuseSecondsLeft,
                            msg.buyable,
                            msg.attackersAlive,
                            msg.defendersAlive));
        }
    }
}
