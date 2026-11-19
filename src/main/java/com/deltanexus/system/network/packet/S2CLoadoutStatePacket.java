package com.deltanexus.system.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 行前战备状态回执（B11c）：有没有存过快照 + 上一次「应用」的结果（B11c）。
 *
 * <p>为什么要回执而不是让客户端自己记：<b>「上次起装」是服务端存档里的东西</b>，
 * 客户端重启、换号、甚至换服都要以服务端为准。界面靠这个包决定「上次起装」按钮是亮着还是灰着，
 * 以及要不要把缺失清单摆出来。</p>
 */
public class S2CLoadoutStatePacket {

    public static final int MAX_MISSING = 32;
    public static final int MAX_NAME_LEN = 64;

    /** 是否存过快照。 */
    public final boolean hasSnapshot;
    /** 上一次「应用」成功搬回的件数。 */
    public final int restored;
    /** 上一次「应用」缺失的物品名（最多 {@link #MAX_MISSING} 条）。 */
    public final List<String> missing;

    public S2CLoadoutStatePacket(boolean hasSnapshot, int restored) {
        this(hasSnapshot, restored, List.of());
    }

    public S2CLoadoutStatePacket(boolean hasSnapshot, int restored, List<String> missing) {
        this.hasSnapshot = hasSnapshot;
        this.restored = Math.max(0, restored);
        this.missing = missing == null ? List.of() : List.copyOf(missing);
    }

    /** 只带「有没有快照」的回执（保存后回）。 */
    public static S2CLoadoutStatePacket of(boolean hasSnapshot, int restored) {
        return new S2CLoadoutStatePacket(hasSnapshot, restored);
    }

    public static S2CLoadoutStatePacket of(boolean hasSnapshot, int restored, List<String> missing) {
        return new S2CLoadoutStatePacket(hasSnapshot, restored, missing);
    }

    public static void encode(S2CLoadoutStatePacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.hasSnapshot);
        buf.writeVarInt(msg.restored);
        int count = Math.min(msg.missing.size(), MAX_MISSING);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            String name = msg.missing.get(i);
            if (name == null) {
                name = "";
            }
            if (name.length() > MAX_NAME_LEN) {
                name = name.substring(0, MAX_NAME_LEN);
            }
            buf.writeUtf(name, MAX_NAME_LEN);
        }
    }

    public static S2CLoadoutStatePacket decode(FriendlyByteBuf buf) {
        boolean hasSnapshot = buf.readBoolean();
        int restored = buf.readVarInt();
        int count = Math.min(buf.readVarInt(), MAX_MISSING);
        List<String> missing = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            missing.add(buf.readUtf(MAX_NAME_LEN));
        }
        return new S2CLoadoutStatePacket(hasSnapshot, restored, missing);
    }

    public static void handle(S2CLoadoutStatePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    @OnlyIn(Dist.CLIENT)
    private static final class ClientHandler {

        private ClientHandler() {
        }

        static void handle(S2CLoadoutStatePacket msg) {
            com.deltanexus.system.client.loadout.ClientLoadoutState.set(
                    msg.hasSnapshot, msg.restored, msg.missing);
        }
    }
}
