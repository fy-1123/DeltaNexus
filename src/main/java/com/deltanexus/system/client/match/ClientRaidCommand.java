package com.deltanexus.system.client.match;

import com.deltanexus.system.client.gui.MatchLobbyScreen;
import com.deltanexus.system.match.core.MatchLobbyEntry;
import com.deltanexus.system.match.core.MatchStatus;
import com.deltanexus.system.match.core.MatchType;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SMatchJoinPacket;
import com.deltanexus.system.network.packet.C2SMatchLeavePacket;
import com.deltanexus.system.network.packet.C2SMatchListQueryPacket;
import com.deltanexus.system.network.packet.C2SMatchReadyPacket;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * 客户端指令：{@code /dn raid ...}（0.6.0Beta W12，替代 W1 的 {@code /dn match ...}）。
 *
 * <p>W12 把 raid 与 bomb 拆成两个独立系统后，客户端指令也按系统分开：</p>
 * <ul>
 *   <li>{@code /dn raid}（无参）→ 打开<b>搜打撤大厅</b>；</li>
 *   <li>{@code /dn raid list} / {@code refresh} / {@code join <id>} / {@code ready [true|false]} /
 *       {@code leave} → 与大厅等价的纯文本操作（方便脚本 / 无鼠标场景）；</li>
 *   <li>{@code /dn bomb}（无参）与本类的 {@link #bombNode()} 提供，只负责打开<b>爆破大厅</b>；
 *       爆破的局内指令（shop / buy / plant / defuse）仍归 {@code ClientBombCommand}。</li>
 * </ul>
 *
 * <p><b>注册方式</b>：服务端根节点 {@code /dn raid} 由 {@code RaidCommand} 注册（带管理子命令），
 * 客户端在同一个 literal 上追加 {@code executes} 与玩家查询子命令；Brigadier 的命令树在客户端
 * bootstrap 时会合并两边的节点，所以这里不能再声明服务端已有的子命令（否则会重复）。</p>
 *
 * <p>本类只发意图包，所有判定（阶段、人数、准入价值、中途加入窗口）都在服务端；
 * 回执与状态由 {@code S2CMatchJoinResultPacket} / {@code S2CMatchStatePacket} 推回
 * {@link ClientMatchState}，大厅界面与 {@code /dn raid list} 都读同一份缓存。</p>
 */
public final class ClientRaidCommand {

    /** 主指令字面量（与服务端根节点同名）。 */
    private static final String ROOT = "raid";
    /** 文本列表最多打印多少行，多余的折叠成「还有 N 条」。 */
    private static final int MAX_LINES = 10;

    private ClientRaidCommand() {
    }

    /**
     * 构建 {@code /dn raid} 节点（客户端专用）。
     *
     * @return Brigadier 节点
     */
    public static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal(ROOT)
                .executes(ctx -> openLobby(ctx, MatchType.RAID))
                .then(Commands.literal("list").executes(ctx -> list(ctx, MatchType.RAID)))
                .then(Commands.literal("refresh").executes(ctx -> refresh(ctx, MatchType.RAID)))
                .then(Commands.literal("join")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ctx -> join(ctx, MatchType.RAID))))
                .then(Commands.literal("ready")
                        .executes(ctx -> ready(ctx, true))
                        .then(Commands.argument("ready", BoolArgumentType.bool())
                                .executes(ctx -> ready(ctx, BoolArgumentType.getBool(ctx, "ready")))))
                .then(Commands.literal("leave").executes(ClientRaidCommand::leave));
    }

    /**
     * 构建 {@code /dn bomb} 的<b>大厅入口</b>（客户端专用，无参打开爆破大厅）。
     *
     * <p>只挂 {@code executes}，子命令由 {@code ClientBombCommand} 负责；注册顺序上本节点先注册、
     * 后者再把子命令合并进来，因此 {@code /dn bomb} 与 {@code /dn bomb shop} 可以共存。</p>
     *
     * @return Brigadier 节点
     */
    public static LiteralArgumentBuilder<CommandSourceStack> bombNode() {
        return Commands.literal("bomb").executes(ctx -> openLobby(ctx, MatchType.BOMB));
    }

    // ------------------------------------------------------------------
    // 动作
    // ------------------------------------------------------------------

    /** 打开指定系统的大厅（客户端线程安全：{@link MatchLobbyScreen#open(MatchType)} 内部 execute）。 */
    private static int openLobby(CommandContext<CommandSourceStack> ctx, MatchType type) {
        MatchLobbyScreen.open(type);
        reply(ctx, Component.translatable(type == MatchType.BOMB ? "msg.dn.bomb.open" : "msg.dn.match.open"));
        return 1;
    }

    /** 打印某个系统的大厅列表（全部 enabled 定义 + 状态）。 */
    private static int list(CommandContext<CommandSourceStack> ctx, MatchType type) {
        List<MatchLobbyEntry> entries = ClientMatchState.entries(type);
        if (!ClientMatchState.arrived(type) || entries.isEmpty()) {
            // 还没有快照：先请服务端发一份，再提示稍后重试（避免误报「没有战局」）。
            refresh(ctx, type);
            reply(ctx, Component.translatable("gui.dn.match.empty"));
            return 0;
        }
        reply(ctx, Component.translatable("msg.dn.match.list.header"));
        int shown = 0;
        for (MatchLobbyEntry entry : entries) {
            if (shown >= MAX_LINES) {
                reply(ctx, Component.translatable("msg.dn.match.list.more", entries.size() - MAX_LINES));
                break;
            }
            reply(ctx, Component.translatable("msg.dn.match.list.line",
                    entry.displayName(),
                    statusText(entry.status()),
                    entry.playersText(),
                    countdown(entry.secondsLeft())));
            shown++;
        }
        if (ClientMatchState.hasSelf()) {
            reply(ctx, Component.translatable("msg.dn.match.list.self", ClientMatchState.selfMatchId()));
        } else {
            reply(ctx, Component.translatable("msg.dn.match.list.self_none"));
        }
        return 1;
    }

    /** 请服务端重发列表。 */
    private static int refresh(CommandContext<CommandSourceStack> ctx, MatchType type) {
        PacketHandler.sendToServer(new C2SMatchListQueryPacket(type));
        reply(ctx, Component.translatable("msg.dn.match.refresh"));
        return 1;
    }

    /** 请求加入某个战局（服务端做全部校验）。 */
    private static int join(CommandContext<CommandSourceStack> ctx, MatchType type) {
        if (ClientMatchState.hasSelf()) {
            reply(ctx, Component.translatable("msg.dn.match.join.already"));
            return 0;
        }
        String id = StringArgumentType.getString(ctx, "id");
        MatchLobbyEntry entry = findEntry(type, id);
        if (entry == null) {
            reply(ctx, Component.translatable("msg.dn.match.fail.not_found"));
            return 0;
        }
        if (!entry.joinable()) {
            // 未开始 / 已结束 / 窗口已关 / 已满：给出当前状态，具体原因由服务端回执补。
            reply(ctx, Component.translatable("msg.dn.match.join.unavailable",
                    statusText(entry.status())));
            return 0;
        }
        PacketHandler.sendToServer(new C2SMatchJoinPacket(id));
        reply(ctx, Component.translatable("msg.dn.match.join.request"));
        return 1;
    }

    /** 切换准备状态。 */
    private static int ready(CommandContext<CommandSourceStack> ctx, boolean ready) {
        if (!ClientMatchState.hasSelf()) {
            reply(ctx, Component.translatable("msg.dn.match.ready.no_match"));
            return 0;
        }
        ClientMatchState.setReady(ready);
        PacketHandler.sendToServer(new C2SMatchReadyPacket(ready));
        reply(ctx, Component.translatable(ready ? "msg.dn.match.ready.ok" : "msg.dn.match.ready_cancel"));
        return 1;
    }

    /** 离开当前战局。 */
    private static int leave(CommandContext<CommandSourceStack> ctx) {
        if (!ClientMatchState.hasSelf()) {
            reply(ctx, Component.translatable("msg.dn.match.leave.no_match"));
            return 0;
        }
        ClientMatchState.clearSelf();
        PacketHandler.sendToServer(new C2SMatchLeavePacket());
        reply(ctx, Component.translatable("msg.dn.match.leave.ok"));
        return 1;
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------

    /** 在缓存里按 id 找条目（找不到返回 null）。 */
    private static MatchLobbyEntry findEntry(MatchType type, String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        for (MatchLobbyEntry entry : ClientMatchState.entries(type)) {
            if (id.equals(entry.id())) {
                return entry;
            }
        }
        return null;
    }

    /** 状态名（与大厅一致，新键 + 中文兜底）。 */
    private static Component statusText(MatchStatus status) {
        MatchStatus value = status == null ? MatchStatus.NOT_STARTED : status;
        return switch (value) {
            case RUNNING -> Component.translatableWithFallback("gui.dn.match.status.running", "进行中");
            case ENDED -> Component.translatableWithFallback("gui.dn.match.status.ended", "已结束");
            default -> Component.translatableWithFallback("gui.dn.match.status.not_started", "未开始");
        };
    }

    /** 倒计时文本：{@code 1:23}；没有倒计时时用翻译键占位。 */
    private static Component countdown(int secondsLeft) {
        if (secondsLeft <= 0) {
            return Component.translatable("gui.dn.match.time_none");
        }
        return Component.literal(String.format(java.util.Locale.ROOT, "%d:%02d",
                secondsLeft / 60, secondsLeft % 60));
    }

    /** 统一加 {@code msg.dn.match.prefix} 前缀输出（失败走 error 通道，聊天栏显红）。 */
    private static void reply(CommandContext<CommandSourceStack> ctx, Component message) {
        ctx.getSource().sendSuccess(() -> Component.translatable("msg.dn.match.prefix", message), false);
    }
}
