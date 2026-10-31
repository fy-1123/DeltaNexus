package com.deltanexus.system.network.packet;

import com.deltanexus.system.client.container.ClientPuzzleState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：下发一次解谜挑战（0.6.0Beta W5-C）。
 *
 * <p>玩家右键电脑/保险箱方块时，服务端创建一次性会话并下发本包。客户端只做两件事：
 * 把状态写进 {@link ClientPuzzleState}，再由 W5-D 的 {@code ClientPuzzleScreens} 打开对应解谜界面。</p>
 *
 * <p><b>为什么带着谜题参数一起下发</b>：两端必须用同一套确定性算法——客户端用
 * {@code seed + challengeJson} 本地重建盘面，服务端用同一对输入重算标准答案（见 {@code PuzzleVerifier}）。
 * 参数里包含密码/难度旋钮/战利品表等（具体键名见 W5-D {@code NetworkLockPuzzleSource} /
 * {@code NetworkDecryptPuzzleSource} 的挑战 JSON 约定）。</p>
 */
public class S2CPuzzleChallengePacket {

    /** token 最大长度（UUID 字符串 36 位，留余量）。 */
    private static final int MAX_TOKEN_LEN = 64;
    /** 挑战 JSON 最大长度：默认参数只有几百字节，4096 足够且能防恶意客户端撑爆缓冲。 */
    private static final int MAX_JSON_LEN = 4096;

    /** 解谜类型（与 {@link ClientPuzzleState#KIND_COMPUTER_DECRYPT} / {@code KIND_SAFE_LOCK} 对齐）。 */
    public final int kind;
    /** 谜题种子（同种子必须生成同一道题）。 */
    public final long seed;
    /** 谜题参数 JSON 文本（W5-D 用它与种子一起还原盘面）。 */
    public final String challengeJson;
    /** 本次会话 token，解出答案后随 {@link C2SPuzzleSolvedPacket} 回传。 */
    public final String token;

    public S2CPuzzleChallengePacket(int kind, long seed, String challengeJson, String token) {
        this.kind = kind;
        this.seed = seed;
        this.challengeJson = challengeJson == null ? "" : challengeJson;
        this.token = token == null ? "" : token;
    }

    public static void encode(S2CPuzzleChallengePacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.kind);
        buf.writeLong(msg.seed);
        buf.writeUtf(msg.challengeJson, MAX_JSON_LEN);
        buf.writeUtf(msg.token, MAX_TOKEN_LEN);
    }

    public static S2CPuzzleChallengePacket decode(FriendlyByteBuf buf) {
        return new S2CPuzzleChallengePacket(buf.readVarInt(), buf.readLong(),
                buf.readUtf(MAX_JSON_LEN), buf.readUtf(MAX_TOKEN_LEN));
    }

    public static void handle(S2CPuzzleChallengePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 客户端处理器：只在物理客户端加载，避免专用服务端类加载客户端状态类。 */
    @OnlyIn(Dist.CLIENT)
    private static final class ClientHandler {

        private ClientHandler() {
        }

        private static void handle(S2CPuzzleChallengePacket msg) {
            ClientPuzzleState.setChallenge(msg.kind, msg.seed, msg.challengeJson, msg.token);
        }
    }
}
