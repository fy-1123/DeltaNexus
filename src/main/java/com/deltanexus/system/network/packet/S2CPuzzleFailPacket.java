package com.deltanexus.system.network.packet;

import com.deltanexus.system.client.container.ClientPuzzleState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：解谜尝试失败（0.6.0Beta W5-C）。
 *
 * <p>失败原因由服务端权威判定（token 失效 / 会话过期 / 冷却中 / 答案错误），客户端只负责把
 * {@code reasonKey} 对应的语言键显示给玩家，并根据剩余次数提示「还能试几次 / 已锁定」。</p>
 *
 * <p>{@code attemptsLeft} 语义：&gt; 0 表示还剩几次机会；{@code <= 0} 表示本次已用尽、
 * 进入锁定（或会话已不可用），客户端据此禁用输入并提示等待。</p>
 */
public class S2CPuzzleFailPacket {

    /** 失败原因语言键最大长度。 */
    private static final int MAX_REASON_LEN = 128;

    /** 失败原因语言键（如 {@code msg.dn.puzzle.fail.wrong}）。 */
    public final String reasonKey;
    /** 剩余尝试次数（&lt;=0 表示已用尽/锁定）。 */
    public final int attemptsLeft;

    public S2CPuzzleFailPacket(String reasonKey, int attemptsLeft) {
        this.reasonKey = reasonKey == null ? "" : reasonKey;
        this.attemptsLeft = attemptsLeft;
    }

    public static void encode(S2CPuzzleFailPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.reasonKey, MAX_REASON_LEN);
        buf.writeInt(msg.attemptsLeft);
    }

    public static S2CPuzzleFailPacket decode(FriendlyByteBuf buf) {
        return new S2CPuzzleFailPacket(buf.readUtf(MAX_REASON_LEN), buf.readInt());
    }

    public static void handle(S2CPuzzleFailPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 客户端处理器：只写客户端状态，由 W5-D 的界面层决定怎么展示。 */
    @OnlyIn(Dist.CLIENT)
    private static final class ClientHandler {

        private ClientHandler() {
        }

        private static void handle(S2CPuzzleFailPacket msg) {
            ClientPuzzleState.setFailure(msg.reasonKey, msg.attemptsLeft);
        }
    }
}
