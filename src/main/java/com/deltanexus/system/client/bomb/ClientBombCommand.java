package com.deltanexus.system.client.bomb;

import com.deltanexus.system.client.gui.BombHudOverlay;
import com.deltanexus.system.client.match.ClientMatchState;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SBombBuyPacket;
import com.deltanexus.system.network.packet.C2SBombDefusePacket;
import com.deltanexus.system.network.packet.C2SBombPlantPacket;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;

/**
 * 爆破客户端调试命令（0.6.0Beta / 模块四 · W4-D 客户端）：{@code /dn bomb ...}。
 *
 * <p>子命令：</p>
 * <ul>
 *   <li>{@code /dn bomb} 或 {@code /dn bomb info} —— 打印当前爆破状态（回合、比分、阶段、倒计时、
 *       金钱、双方存活）；</li>
 *   <li>{@code /dn bomb shop} —— 打印服务端最近推送的爆破商店目录（含限购剩余次数）；</li>
 *   <li>{@code /dn bomb buy <entryId>} —— 发送购买请求；</li>
 *   <li>{@code /dn bomb plant} —— 发送下包请求；</li>
 *   <li>{@code /dn bomb defuse} —— 发送开始拆包请求；</li>
 *   <li>{@code /dn bomb stopdefuse} —— 发送取消拆包请求。</li>
 * </ul>
 *
 * <p>本命令只负责回显客户端缓存与发送 C2S 请求，所有判定（阶段/金钱/限购/点位/是否有 C4）
 * 都在服务端完成；服务端会把结果以 HUD 操作提示或聊天回执的形式送回。</p>
 *
 * <p>注册需由 Lead 在 {@code com.deltanexus.system.client.ClientEvents} 的
 * {@code onRegisterClientCommands} 中补一行：
 * {@code com.deltanexus.system.client.bomb.ClientBombCommand.register(event.getDispatcher());}</p>
 */
public final class ClientBombCommand {

    private static final String ROOT = "bomb";
    private static final String ARG_ENTRY = "entryId";
    private static final int MAX_LINES = 10;

    private static final String KEY_PREFIX = "msg.dn.bomb.cmd.prefix";
    private static final String KEY_EMPTY = "msg.dn.bomb.cmd.list.empty";
    private static final String KEY_INFO_HEADER = "msg.dn.bomb.cmd.info.header";
    private static final String KEY_STATE = "msg.dn.bomb.cmd.state";
    private static final String KEY_SHOP_EMPTY = "msg.dn.bomb.cmd.shop.empty";
    private static final String KEY_SHOP_LINE = "msg.dn.bomb.cmd.shop.line";
    private static final String KEY_SHOP_UNLIMITED = "msg.dn.bomb.cmd.shop.unlimited";
    private static final String KEY_BUY_REQUEST = "msg.dn.bomb.cmd.buy.request";
    private static final String KEY_PLANT_REQUEST = "msg.dn.bomb.cmd.plant.request";
    private static final String KEY_DEFUSE_REQUEST = "msg.dn.bomb.cmd.defuse.request";
    private static final String KEY_DEFUSE_STOP = "msg.dn.bomb.cmd.defuse.stop";

    private ClientBombCommand() {
    }

    /** 注册到客户端命令树（由 {@code ClientEvents#onRegisterClientCommands} 调用）。 */
    /**
     * 构建挂到 {@code /dn} 下的子指令节点（W7：由 {@code DnClientCommands} 统一合并注册）。
     */
    public static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal(ROOT)
                .executes(context -> info(context.getSource()))
                .then(Commands.literal("info")
                        .executes(context -> info(context.getSource())))
                .then(Commands.literal("shop")
                        .executes(context -> shop(context.getSource())))
                .then(Commands.literal("buy")
                        .then(Commands.argument(ARG_ENTRY, StringArgumentType.word())
                                .executes(context -> buy(context.getSource(),
                                        StringArgumentType.getString(context, ARG_ENTRY)))))
                .then(Commands.literal("plant")
                        .executes(context -> plant(context.getSource())))
                .then(Commands.literal("defuse")
                        .executes(context -> defuse(context.getSource())))
                .then(Commands.literal("stopdefuse")
                        .executes(context -> stopDefuse(context.getSource())));
    }

    /** {@code /dn bomb info}：打印客户端缓存的爆破状态。 */
    private static int info(CommandSourceStack source) {
        ClientBombState.State state = ClientBombState.state();
        if (state == null) {
            return noState(source);
        }
        reply(source, Component.translatable(KEY_INFO_HEADER));
        int seconds = state.planted() ? state.fuseSecondsLeft() : state.secondsLeft();
        reply(source, Component.translatable(KEY_STATE,
                state.matchId(),
                state.round(),
                state.attackerScore(),
                state.defenderScore(),
                BombHudOverlay.phaseLabel(state.phase()),
                BombHudOverlay.countdownText(seconds),
                formatMoney(state.money()),
                state.attackersAlive(),
                state.defendersAlive()));
        return 1;
    }

    /** {@code /dn bomb shop}：打印商店目录（最多 {@value #MAX_LINES} 条）。 */
    private static int shop(CommandSourceStack source) {
        List<ClientBombState.ShopEntry> entries = ClientBombState.shop();
        if (entries.isEmpty()) {
            reply(source, Component.translatable(KEY_SHOP_EMPTY));
            return 0;
        }
        int shown = Math.min(entries.size(), MAX_LINES);
        for (int i = 0; i < shown; i++) {
            ClientBombState.ShopEntry entry = entries.get(i);
            String icon = entry.iconItem() == null || entry.iconItem().isEmpty() ? "-" : entry.iconItem();
            reply(source, Component.translatable(KEY_SHOP_LINE,
                    entry.id(),
                    icon,
                    entry.kind(),
                    formatMoney(entry.price()),
                    remainingText(entry.remaining())));
        }
        if (entries.size() > shown) {
            // 复用大厅既有的「还有 N 条」键（msg.dn.match.list.more）。
            reply(source, Component.translatable("msg.dn.match.list.more", entries.size() - shown));
        }
        return 1;
    }

    /** {@code /dn bomb buy <entryId>}：发送购买请求，实际校验在服务端。 */
    private static int buy(CommandSourceStack source, String entryId) {
        if (!ensureInMatch(source)) {
            return 0;
        }
        String id = entryId == null ? "" : entryId.trim();
        PacketHandler.sendToServer(new C2SBombBuyPacket(id));
        String request = Component.translatable(KEY_BUY_REQUEST, id).getString();
        ClientBombState.setLastAction(request);
        reply(source, Component.translatable(KEY_BUY_REQUEST, id));
        return 1;
    }

    /** {@code /dn bomb plant}：发送下包请求。 */
    private static int plant(CommandSourceStack source) {
        if (!ensureInMatch(source)) {
            return 0;
        }
        PacketHandler.sendToServer(new C2SBombPlantPacket());
        String request = Component.translatable(KEY_PLANT_REQUEST).getString();
        ClientBombState.setLastAction(request);
        reply(source, Component.translatable(KEY_PLANT_REQUEST));
        return 1;
    }

    /** {@code /dn bomb defuse}：发送开始拆包请求（持续到移动/松手/取消）。 */
    private static int defuse(CommandSourceStack source) {
        if (!ensureInMatch(source)) {
            return 0;
        }
        PacketHandler.sendToServer(new C2SBombDefusePacket(true));
        String request = Component.translatable(KEY_DEFUSE_REQUEST).getString();
        ClientBombState.setLastAction(request);
        reply(source, Component.translatable(KEY_DEFUSE_REQUEST));
        return 1;
    }

    /** {@code /dn bomb stopdefuse}：发送取消拆包请求。 */
    private static int stopDefuse(CommandSourceStack source) {
        if (!ensureInMatch(source)) {
            return 0;
        }
        PacketHandler.sendToServer(new C2SBombDefusePacket(false));
        String request = Component.translatable(KEY_DEFUSE_STOP).getString();
        ClientBombState.setLastAction(request);
        reply(source, Component.translatable(KEY_DEFUSE_STOP));
        return 1;
    }

    /** 统一守卫：必须在战局中且已收到爆破状态，否则回显提示并返回 false。 */
    private static boolean ensureInMatch(CommandSourceStack source) {
        if (!ClientMatchState.hasSelf() || !ClientBombState.hasState()) {
            noState(source);
            return false;
        }
        return true;
    }

    private static int noState(CommandSourceStack source) {
        reply(source, Component.translatable(KEY_EMPTY));
        return 0;
    }

    /** 回显：统一加「爆破 ▸ 」前缀，与 /dnmatch、/dnextract 的风格一致。 */
    private static void reply(CommandSourceStack source, Component message) {
        source.sendSuccess(() -> Component.translatable(KEY_PREFIX).append(message), false);
    }

    /** 金额千分位，与 HUD / 大厅 / 结算的「12,400」格式一致。 */
    private static String formatMoney(long value) {
        return String.format(Locale.ROOT, "%,d", Math.max(0L, value));
    }

    /** 限购剩余次数：{@code < 0} 显示「不限」，否则显示具体次数。 */
    private static String remainingText(int remaining) {
        return remaining < 0
                ? Component.translatable(KEY_SHOP_UNLIMITED).getString()
                : Integer.toString(remaining);
    }
}
