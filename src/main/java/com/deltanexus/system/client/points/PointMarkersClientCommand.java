package com.deltanexus.system.client.points;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.PointMarkersTogglePacket;

import com.mojang.brigadier.CommandDispatcher;

import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 点位显示的客户端开关入口（0.6.0Beta W12）。
 *
 * <p>独立根指令 {@code /dnpoints}（<b>不</b>并进 {@code /dn}：{@code DnClientCommands} 由主分支维护，
 * 本类在 {@code client.points} 包内自注册，避免改别人的文件）：</p>
 *
 * <pre>
 * /dnpoints            切换服务端开关（需要 OP2；服务端会重发点位或清空）
 * /dnpoints local      仅本客户端隐藏/显示（不打扰服务端，纯视觉）
 * /dnpoints status     回显本地缓存里当前维度的点位数量
 * /dnpoints clear      清空本地缓存（排障用）
 * </pre>
 *
 * <p>为什么「服务端开关」要发个包：点位只有服务端知道（配置全在服务端），
 * 客户端自己藏起来只能图一时清净，真正「不再下发」得让服务端知道——
 * 两边各留一个开关，代价是零风险，收益是排障时能分清「服务端没发」和「客户端没画」。</p>
 *
 * <p>键位：本类不注册键位（{@code KeyBindings} 由主分支维护）；需要键位时在
 * {@code KeyBindings} 加一条并把 {@code consumeClick()} 接到
 * {@link #requestServerToggle()} 即可，报告里已列出接线点。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT)
public final class PointMarkersClientCommand {

    private PointMarkersClientCommand() {
    }

    /**
     * 注册客户端指令（Forge 总线，{@code RegisterClientCommandsEvent}）。
     *
     * @param event 注册事件
     */
    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("dnpoints")
                .executes(context -> {
                    requestServerToggle();
                    return 1;
                })
                .then(Commands.literal("local").executes(context -> {
                    boolean hidden = ClientPointMarkers.toggleHidden();
                    reply(hidden ? "点位（本地）：隐藏" : "点位（本地）：显示");
                    return 1;
                }))
                .then(Commands.literal("status").executes(context -> {
                    reply("点位缓存：" + ClientPointMarkers.markers().size()
                            + " 条（本维度可见 "
                            + ClientPointMarkers.visible(ClientPointMarkers.clientDimension()).size()
                            + " 条），维度=" + ClientPointMarkers.dimension()
                            + (ClientPointMarkers.hidden() ? "，本地已隐藏" : ""));
                    return 1;
                }))
                .then(Commands.literal("clear").executes(context -> {
                    ClientPointMarkers.clear();
                    reply("点位缓存已清空");
                    return 1;
                })));
    }

    /**
     * 请服务端翻转开关（服务端会回推点位或空列表）。
     *
     * <p>也供以后的键位接线直接调用。</p>
     */
    public static void requestServerToggle() {
        try {
            PacketHandler.sendToServer(new PointMarkersTogglePacket());
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 点位开关包未注册（PointMarkersTogglePacket），"
                    + "请在 PacketHandler#register() 追加注册行：{}", e.toString());
            reply("点位开关包未注册（见日志）");
        }
    }

    /** 客户端本地回显（不经过服务端）。 */
    private static void reply(String text) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null && minecraft.player != null) {
            minecraft.player.displayClientMessage(Component.literal(text), false);
        }
    }
}
