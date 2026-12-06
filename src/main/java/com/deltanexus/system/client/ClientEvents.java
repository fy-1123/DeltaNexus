package com.deltanexus.system.client;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.gui.SpecialOpsScreen;
import com.deltanexus.system.client.gui.WorkbenchScreen;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SOpenWarehousePacket;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 客户端 FORGE 总线事件：快捷键分发与客户端命令注册。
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
            if (KeyBindings.OPEN_WAREHOUSE.consumeClick()) {
                PacketHandler.sendToServer(new C2SOpenWarehousePacket());
            }
            if (KeyBindings.OPEN_WORKBENCH.consumeClick()) {
                WorkbenchScreen.open();
            }
            if (KeyBindings.OPEN_SPECIAL.consumeClick()) {
                // 2.0.4alpha 修复：特勤处必须本地打开界面（此前仅发包导致无法打开）
                SpecialOpsScreen.open();
            }
            if (KeyBindings.OPEN_TRADE.consumeClick()) {
                // 交易行（0.2.0Beta）：只发请求，服务端校验权限后先下发目录再发 OpenScreenPacket
                PacketHandler.sendToServer(new com.deltanexus.system.network.packet.C2STradeOpenPacket());
            }
            if (KeyBindings.OPEN_MATCH_LOBBY.consumeClick()) {
                // 搜打撤大厅（W15 D5：M 键只开 RAID，爆破改走独立键位/指令）
                com.deltanexus.system.client.gui.MatchLobbyScreen.open(
                        com.deltanexus.system.match.core.MatchType.RAID);
            }
            if (KeyBindings.OPEN_BOMB_LOBBY.consumeClick()) {
                // 爆破大厅（W15 D5：新增键位，默认未绑定；列表同样由服务端 S2C 下发）
                com.deltanexus.system.client.gui.MatchLobbyScreen.open(
                        com.deltanexus.system.match.core.MatchType.BOMB);
            }
            if (KeyBindings.OPEN_HUD_EDITOR.consumeClick()) {
                // 统一 HUD 布局编辑器（W7 模块二）：纯客户端界面，保存到 hud.json
                net.minecraft.client.Minecraft.getInstance().setScreen(
                        new com.deltanexus.system.client.hud.HudEditorScreen());
            }
            if (KeyBindings.OPEN_TERMINAL.consumeClick()) {
                // B8 主入口（默认 P）：一屏打开所有功能与配置入口。
                // 这是「不必知道任何指令也能玩」的那扇门，细分键位（仓库/工作台/…）保留为熟练玩家快捷方式。
                // 用户 m00004：面板里全是配置入口，打开权限改由服务端判 OP 2（客户端等级联机时不同步）。
                PacketHandler.sendToServer(
                        new com.deltanexus.system.network.packet.C2STerminalOpenPacket());
            }
            if (KeyBindings.OPEN_EXTRACT_LIST.consumeClick()) {
                // B11（用户 m08885 第 6 条，默认 V）：撤离点列表，点一下标记那个点。
                // 标记后屏幕上画它的图标与距离（ExtractMarkerOverlay），世界里画它的范围框
                // （ExtractRangeRenderer）。纯客户端界面，不发包。
                com.deltanexus.system.client.gui.ExtractListScreen.open();
            }
            if (KeyBindings.OPEN_PARTY.consumeClick()) {
                // B11a（用户 m08885 第 2 条，默认 G）：队伍界面。
                // 打开即发一次列表查询——界面要同时显示「有哪些队」和「我在哪支队」，
                // 两样都由服务端权威决定，客户端不猜。
                com.deltanexus.system.network.PacketHandler.sendToServer(
                        new com.deltanexus.system.network.packet.C2SPartyListQueryPacket());
                com.deltanexus.system.client.gui.PartyScreen.open();
            }
            if (KeyBindings.CYCLE_BULLET.consumeClick()
                    && com.deltanexus.system.compat.TaczRuntime.taczLoaded()
                    && ClientBulletState.hasLevels()) {
                // 子弹切换（W7 模块四；W13 #7 按「弹种 × 等级」循环）：服务端权威校验后回发可用集合
                ClientBulletState.AmmoEntry next = ClientBulletState.nextAmmoEntry();
                if (next != null) {
                    PacketHandler.sendToServer(next.ammoId().isEmpty()
                            ? new com.deltanexus.system.network.packet.C2SSelectBulletLevelPacket(next.level())
                            : new com.deltanexus.system.network.packet.C2SSelectBulletLevelPacket(
                                    next.ammoId(), next.level()));
                }
            }
            // W19：/dn config loot 是「先请求表清单、收到后再开界面」，等包逻辑放在 tick 里
            com.deltanexus.system.client.config.ClientConfigCommand.tick();
        }
    }

    /** 客户端命令（W7：旧 /dnmatch、/dnextract、/dnlock、/dndecrypt、/dnbomb 全部并入 /dn 子指令）。 */
    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        DnClientCommands.register(event.getDispatcher());
    }
}
