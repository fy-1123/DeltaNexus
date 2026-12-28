package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;
import com.deltanexus.system.container.PuzzleSessionService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：玩家自认为解出了解谜容器（0.6.0Beta W5-C）。
 *
 * <p>客户端把「本次挑战 token + 答案」回传；服务端<b>不信任</b>这个包里的任何断言，
 * 只把 token/answer 交给 {@link PuzzleSessionService#solve} 走会话校验：
 * token 是否属于该玩家、会话是否过期、答案与「同 seed + 同参数」重算结果是否一致。
 * 校验通过才真正打开容器菜单，校验失败只回 {@link S2CPuzzleFailPacket}。</p>
 *
 * <p><b>答案口径</b>（与 W5-D {@code ClientPuzzleScreens} 一致）：</p>
 * <ul>
 *     <li>电脑解密：明文数字串，如 {@code "0427"}；</li>
 *     <li>保险箱密码锁：每列正确文字按列序直接拼接，如 {@code "DELTA"}（大写、无分隔符）。</li>
 * </ul>
 */
public class C2SPuzzleSolvedPacket {

    /** 会话 token 最大长度（服务端生成的是 UUID 字符串，36 位；留余量）。 */
    public static final int MAX_TOKEN_LEN = 64;
    /** 答案最大长度：密码锁列数上限 12，解密位数上限 12，留足余量。 */
    public static final int MAX_ANSWER_LEN = 128;

    /** 本次挑战的会话 token（空串表示无效请求）。 */
    public final String token;
    /** 玩家解出的答案（空串会被服务端直接判错）。 */
    public final String answer;

    public C2SPuzzleSolvedPacket(String token, String answer) {
        this.token = token == null ? "" : token;
        this.answer = answer == null ? "" : answer;
    }

    public static void encode(C2SPuzzleSolvedPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.token, MAX_TOKEN_LEN);
        buf.writeUtf(msg.answer, MAX_ANSWER_LEN);
    }

    public static C2SPuzzleSolvedPacket decode(FriendlyByteBuf buf) {
        return new C2SPuzzleSolvedPacket(buf.readUtf(MAX_TOKEN_LEN), buf.readUtf(MAX_ANSWER_LEN));
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.PuzzleHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SPuzzleSolvedPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
