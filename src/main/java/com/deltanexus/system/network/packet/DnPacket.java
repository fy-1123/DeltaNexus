package com.deltanexus.system.network.packet;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 网络包处理入口共用骨架（HIGH-4）。
 *
 * <p>此前每个 C2S 包都复制同一段「取 context → enqueueWork → 取 sender → 判空 → 调用服务」
 * 7 行样板，每个 S2C 包都复制同一段 DistExecutor 5 行样板。收敛到这里，包类里只剩真正的一句业务调用。</p>
 *
 * <p>注意：{@link #runOnServer} 只负责「sender 非空才执行」，
 * 权限门（{@code PermissionManager.canUseFeatures} / {@code canOpenTrade}）必须留在各自包 lambda 体内 ——
 * 22 个 C2S 包里只有 2 个有该门，放进公共骨架会改变其余 20 个包的行为。</p>
 */
public interface DnPacket {

    /**
     * 在服务端线程执行：{@code ctx.getSender()} 非空时调用 {@code action}。
     *
     * <p>等价于原先的 {@code ServerPlayer player = context.getSender(); if (player != null) { … }}，
     * 同时保留 {@code context.setPacketHandled(true)}。</p>
     */
    static void runOnServer(Supplier<NetworkEvent.Context> ctx, Consumer<ServerPlayer> action) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> {
            ServerPlayer player = context.getSender();
            if (player != null) {
                action.accept(player);
            }
        });
        context.setPacketHandled(true);
    }

    /**
     * 在客户端线程执行：仅在物理客户端运行 {@code action}（专用服务器不加载客户端类型）。
     *
     * <p>等价于原先的
     * {@code context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> …));}
     * —— 内层 Runnable <b>只在客户端被创建/执行</b>，保持客户端类延迟加载的语义。</p>
     */
    static void runOnClient(Supplier<NetworkEvent.Context> ctx, Runnable action) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> action));
        context.setPacketHandled(true);
    }
}
