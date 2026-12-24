package com.deltanexus.system.client;

import com.deltanexus.system.DeltaNexus;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 客户端 FORGE 总线事件：快捷键分发与客户端命令注册。
 *
 * <p>0.6.14 起唯一的功能入口按键是 H（功能大厅），旧的仓库 / 工作台 / 交易行 / 战局大厅 /
 * 队伍 / HUD 编辑器 / 地图配置快捷键全部移除，入口统一走 {@code DnHubScreen} 顶部导航栏。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT)
public final class ClientEvents {

    private ClientEvents() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        // 0.6.0Beta（W5-D）：解谜挑战监听器（幂等；服务端下发挑战后自动打开保险箱/电脑屏幕）
        com.deltanexus.system.client.container.ClientPuzzleScreens.register();
        if (event.phase == TickEvent.Phase.END) {
            if (KeyBindings.OPEN_HUB.consumeClick()) {
                // 0.6.15：H 直接进顶栏首页（战局大厅），其他功能页通过常驻顶栏切换。
                com.deltanexus.system.client.gui.DnShellNav.openHome();
            }
            // W19：/dn config loot 是「先请求表清单、收到后再开界面」，等包逻辑放在 tick 里
            com.deltanexus.system.client.config.ClientConfigCommand.tick();
        }
    }

    /** 客户端命令（W7：旧 /dnmatch、/dnextract、/dnlock、/dndecrypt 全部并入 /dn 子指令）。 */
    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        DnClientCommands.register(event.getDispatcher());
    }

    /** 进入世界：恢复上次记住的地图预览并请求一次列表（反馈 2 期第 2 条「全息显示」）。 */
    @SubscribeEvent
    public static void onClientLogin(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingIn event) {
        com.deltanexus.system.client.map.ClientMapConfigState.onJoinedWorld();
    }

    /** 退出世界：清掉上一局的列表快照。 */
    @SubscribeEvent
    public static void onClientLogout(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        com.deltanexus.system.client.map.ClientMapConfigState.onLeftWorld();
    }
}
