package com.deltanexus.system.client.config;

import com.deltanexus.system.client.dfs.ClientDfsWorkbenchState;
import com.deltanexus.system.client.door.ClientDoorConfigState;
import com.deltanexus.system.client.loot.ClientLootConfigState;
import com.deltanexus.system.client.modularui.ModularUIRuntime;
import com.deltanexus.system.config.schema.CfgSchemas;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SCfgRequestPacket;
import com.deltanexus.system.network.packet.C2SDfsWorkbenchConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SDoorConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SLootConfigRequestPacket;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/**
 * 游戏内配置入口 {@code /dn config}（0.6.0Beta / W16 起，W19 扩充）。
 *
 * <pre>
 * /dn config            打印可用配置页
 * /dn config world      打开「世界规则 17 个开关」页（需安装 ModularUI）
 * /dn config loot       打开「战利品表级配置」页（需安装 ModularUI + OP2）
 * /dn config door       打开「门禁配置」页（需安装 ModularUI + OP2）
 * /dn config dfs        打开「DFS 改枪台兑换规则」页（需安装 ModularUI + OP2）
 * /dn config edit &lt;页&gt; [文件]  打开通用配置编辑器（18 个配置页共用，需安装 ModularUI + OP2）
 * </pre>
 *
 * <p><b>通用配置编辑器（B7）</b>：{@code edit} 这一个子命令覆盖其余全部配置页——战局、爆破、战局全局、
 * 撤离点、战利品、世界规则、物品价值、弹甲、弹夹、解谜容器、交易、网格分类、升级树、全局 lore、
 * 安全箱限制、DFS、物品尺寸、工作台。加一页只需要在服务端加一份 schema，客户端不用改。</p>
 *
 * <p><b>四入口永久保留</b>（{@code 0.6.0REBUILD-PLAN.md} §5 核心原则 2）：游戏内 / Web / 指令 / 文件
 * 四条路永远都能改同一份配置，谁也不取代谁。游戏内页的价值在于「位置参数一键取、跨文件引用给下拉、
 * 分模块给引导」——不是把 Web 表单原样搬进游戏里。</p>
 *
 * <p>纯客户端指令（不需要 OP，真正的权限门在服务端：{@code C2SSetWorldRulePacket} 校验
 * 玩家功能开关 + OP2；{@code C2SSetLootTableFieldsPacket} 同样校验，没权限的改动会被服务端丢弃）。
 * 本类只负责打开界面，不读写任何配置文件——配置权威永远在服务端。</p>
 *
 * <p><b>为什么 {@code /dn config loot} 不是「发请求 + 立刻开界面」</b>：客户端没有
 * {@code tables.json}，界面在构造期（{@code CustomModularScreen} 的父构造器调
 * {@code buildUI}）就要把下拉的选项建出来。所以流程是：发 {@link C2SLootConfigRequestPacket}
 * → 服务端回 {@code S2CLootTablesPacket} → {@link #tick()} 在客户端 tick 里看到清单到了再开界面
 * （超时也开，界面会显示「没有可配置的表」而不是永远打不开）。</p>
 *
 * <p>后续配置页（战局/撤离点/爆破等）都在这里继续挂 {@code .then(...)} 子节点，与
 * {@code /dn config world} 并列。</p>
 */
public final class ClientConfigCommand {

    private static final String ROOT = "config";
    private static final String WORLD = "world";
    private static final String LOOT = "loot";
    private static final String DOOR = "door";
    private static final String DFS = "dfs";
    private static final String EDIT = "edit";
    private static final String ARG_PAGE = "page";
    private static final String ARG_FILE = "file";

    /** 等清单回包的截止时刻（{@code 0} = 没有待打开的界面）。 */
    private static long pendingLootDeadline;

    /** 打开界面后要默认选中的表 id（空串 = 取清单第一张）。 */
    private static String pendingLootTable = "";

    /** 等门禁快照回包的截止时刻（{@code 0} = 没有待打开的界面）。 */
    private static long pendingDoorDeadline;

    /** 等 DFS 改枪台配置回包的截止时刻（{@code 0} = 没有待打开的界面）。 */
    private static long pendingDfsDeadline;

    /** 等通用配置快照回包的截止时刻（{@code 0} = 没有待打开的界面）。 */
    private static long pendingEditDeadline;

    /** 待打开的通用配置页 id / 文件 id。 */
    private static String pendingEditPage = "";
    private static String pendingEditFile = "";

    /** 18 个配置页 id（与 {@code CfgSchemas.pageIds()} 保持一致；客户端不加载服务端 schema 类）。 */
    private static final String[] PAGE_IDS = {
            "raid", "bomb", "matchglobal", "extract", "loot", "worldrules", "value",
            "ballistic", "magazines", "puzzle", "trade", "gridclass", "upgrade", "lore",
            "safebox", "dfs", "sizes", "workbenches"
    };

    /** 页面 id 的补全（顺序与 {@link #PAGE_IDS} 一致，也就是游戏内菜单顺序）。 */
    private static final SuggestionProvider<CommandSourceStack> PAGE_SUGGESTIONS =
            (context, builder) -> {
                for (String id : PAGE_IDS) {
                    builder.suggest(id);
                }
                return builder.buildFuture();
            };

    /** 等待回包的宽限（毫秒）：跨一次请求-响应往返足够，超时就带空清单开界面。 */
    private static final long PENDING_TIMEOUT_MS = 2_000L;

    private ClientConfigCommand() {
    }

    /** 构建挂到 {@code /dn} 下的子指令节点。 */
    public static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal(ROOT)
                .executes(context -> list(context.getSource()))
                .then(Commands.literal(WORLD)
                        .executes(context -> openWorld(context.getSource())))
                .then(Commands.literal(LOOT)
                        .executes(context -> openLoot(context.getSource())))
                .then(Commands.literal(DOOR)
                        .executes(context -> openDoor(context.getSource())))
                .then(Commands.literal(DFS)
                        .executes(context -> openDfs(context.getSource())))
                .then(Commands.literal(EDIT)
                        .then(Commands.argument(ARG_PAGE, StringArgumentType.word())
                                .suggests(PAGE_SUGGESTIONS)
                                .executes(context -> openEdit(context.getSource(),
                                        StringArgumentType.getString(context, ARG_PAGE), ""))
                                .then(Commands.argument(ARG_FILE, StringArgumentType.word())
                                        .executes(context -> openEdit(context.getSource(),
                                                StringArgumentType.getString(context, ARG_PAGE),
                                                StringArgumentType.getString(context, ARG_FILE))))));
    }

    /** 无参：列出可用配置页（不打开界面）。 */
    private static int list(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.config.prefix"), false);
        source.sendSuccess(() -> Component.literal("  /dn config " + WORLD + "  ")
                .append(Component.translatable("msg.dn.config.world.title")), false);
        source.sendSuccess(() -> Component.literal("  /dn config " + LOOT + "  ")
                .append(Component.translatable("msg.dn.config.loot.title")), false);
        source.sendSuccess(() -> Component.literal("  /dn config " + DOOR + "  ")
                .append(Component.translatable("msg.dn.config.door.title")), false);
        source.sendSuccess(() -> Component.literal("  /dn config " + DFS + "  ")
                .append(Component.translatable("msg.dn.config.dfs.title")), false);
        source.sendSuccess(() -> Component.literal("  /dn config " + EDIT + " <页> [文件]  ")
                .append(Component.translatable("msg.dn.config.edit.title")), false);
        source.sendSuccess(() -> Component.literal("    §7" + String.join(" / ", PAGE_IDS)), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.config.hint"), false);
        return 1;
    }

    /**
     * {@code /dn config edit <页> [文件]}：请求 schema + 当前值，收到后再打开通用编辑器。
     *
     * <p>与其它页同一条链路（先请求、收到包、再开界面）：{@code GenericConfigScreen.buildUI}
     * 由父构造器调用，那时还拿不到服务端数据，必须先把快照灌进 {@link ClientCfgState}。</p>
     */
    private static int openEdit(CommandSourceStack source, String page, String file) {
        if (Minecraft.getInstance().player == null) {
            source.sendFailure(Component.translatable("msg.dn.config.no_player"));
            return 0;
        }
        if (!ModularUIRuntime.modularUILoaded()) {
            source.sendFailure(Component.translatable("msg.dn.config.modularui_missing"));
            return 0;
        }
        String id = page == null ? "" : page.trim().toLowerCase(java.util.Locale.ROOT);
        if (!java.util.Arrays.asList(PAGE_IDS).contains(id)) {
            source.sendFailure(Component.translatable("msg.dn.config.edit.unknown", id));
            return 0;
        }
        pendingEditPage = id;
        pendingEditFile = file == null ? "" : file.trim();
        PacketHandler.sendToServer(new C2SCfgRequestPacket(pendingEditPage, pendingEditFile));
        pendingEditDeadline = System.currentTimeMillis() + PENDING_TIMEOUT_MS;
        return 1;
    }

    /** {@code /dn config world}：打开世界规则开关页。 */
    private static int openWorld(CommandSourceStack source) {
        // 客户端指令的 source 不是 ServerPlayer，getPlayer() 恒为 null；判本地玩家对象
        if (Minecraft.getInstance().player == null) {
            source.sendFailure(Component.translatable("msg.dn.config.no_player"));
            return 0;
        }
        if (!ModularUIRuntime.openWorldRuleConfig()) {
            source.sendFailure(Component.translatable("msg.dn.config.modularui_missing"));
            return 0;
        }
        return 1;
    }

    /**
     * {@code /dn config loot}：请求表清单，收到后再打开战利品配置页。
     *
     * <p>先判本地玩家与 ModularUI，再发请求——库缺失时不必白跑一趟网络往返。</p>
     */
    private static int openLoot(CommandSourceStack source) {
        if (Minecraft.getInstance().player == null) {
            source.sendFailure(Component.translatable("msg.dn.config.no_player"));
            return 0;
        }
        if (!ModularUIRuntime.modularUILoaded()) {
            source.sendFailure(Component.translatable("msg.dn.config.modularui_missing"));
            return 0;
        }
        PacketHandler.sendToServer(new C2SLootConfigRequestPacket());
        pendingLootDeadline = System.currentTimeMillis() + PENDING_TIMEOUT_MS;
        pendingLootTable = "";
        return 1;
    }

    /**
     * {@code /dn config door}：请求门禁快照，收到后再打开门禁配置页。
     *
     * <p>与 {@link #openLoot} 同一条链路——客户端没有 {@code doors.json}，界面在构造期就要建行，
     * 所以必须「先请求、收到包、再开界面」。超时也开，界面显示「没有受管门」而不是永远打不开。</p>
     */
    private static int openDoor(CommandSourceStack source) {
        if (Minecraft.getInstance().player == null) {
            source.sendFailure(Component.translatable("msg.dn.config.no_player"));
            return 0;
        }
        if (!ModularUIRuntime.modularUILoaded()) {
            source.sendFailure(Component.translatable("msg.dn.config.modularui_missing"));
            return 0;
        }
        PacketHandler.sendToServer(new C2SDoorConfigRequestPacket());
        pendingDoorDeadline = System.currentTimeMillis() + PENDING_TIMEOUT_MS;
        return 1;
    }

    /**
     * {@code /dn config dfs}：请求 DFS 改枪台兑换规则，收到后再打开配置页。
     *
     * <p>与 {@link #openDoor} 同一条链路——客户端没有 {@code dfs_workbench.json}，
     * 界面在构造期就要把输入框的初值填出来。超时也开，界面显示服务端默认值。</p>
     */
    private static int openDfs(CommandSourceStack source) {
        if (Minecraft.getInstance().player == null) {
            source.sendFailure(Component.translatable("msg.dn.config.no_player"));
            return 0;
        }
        if (!ModularUIRuntime.modularUILoaded()) {
            source.sendFailure(Component.translatable("msg.dn.config.modularui_missing"));
            return 0;
        }
        PacketHandler.sendToServer(new C2SDfsWorkbenchConfigRequestPacket());
        pendingDfsDeadline = System.currentTimeMillis() + PENDING_TIMEOUT_MS;
        return 1;
    }

    /**
     * 由 {@code S2COpenLootConfigPacket} 调用：物品入口（战利品绑定器潜行右键）打开配置页，
     * 并默认选中物品身上那张表。
     *
     * <p>和 {@link #openLoot} 走同一条「先请求清单、收到后再开界面」的链路，区别只是记下
     * {@code tableId}——{@link #tick()} 打开界面时会把它传给 {@code LootConfigScreen}，
     * 省掉玩家在下拉里再找一遍。</p>
     *
     * @param tableId 要默认选中的表 id（空串 = 取清单第一张）
     */
    public static void openLootFor(String tableId) {
        if (Minecraft.getInstance().player == null) {
            return;
        }
        if (!ModularUIRuntime.modularUILoaded()) {
            Minecraft.getInstance().player.displayClientMessage(
                    Component.translatable("msg.dn.config.modularui_missing"), false);
            return;
        }
        pendingLootTable = tableId == null ? "" : tableId.trim();
        PacketHandler.sendToServer(new C2SLootConfigRequestPacket());
        pendingLootDeadline = System.currentTimeMillis() + PENDING_TIMEOUT_MS;
    }

    /**
     * 客户端每 tick 调一次（{@code ClientEvents#onClientTick} 的 END 阶段）。
     *
     * <p>清单已到（或等超时）就打开界面；打开后清掉待打开状态，避免重复弹窗。</p>
     *
     * <p>三个 {@code pendingXxxDeadline} 各自独立：玩家连着敲 {@code /dn config loot} 再
     * {@code /dn config door}，两页都会按各自的回包先后打开，不会互相吞掉。</p>
     */
    public static void tick() {
        tickLoot();
        tickDoor();
        tickDfs();
        tickEdit();
    }

    /**
     * 通用配置页：快照已到（或等超时）就开界面。
     *
     * <p>判 {@link ClientCfgState#matches}（页 id 对上；文件 id 为空时只比页）而不是「有没有数据」：
     * 玩家可能连着切两个页，用「有数据」判会把上一页的快照当成本页的。</p>
     */
    private static void tickEdit() {
        if (pendingEditDeadline == 0L) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean ready = ClientCfgState.matches(pendingEditPage, pendingEditFile);
        if (!ready && now < pendingEditDeadline) {
            return;
        }
        pendingEditDeadline = 0L;
        if (Minecraft.getInstance().player == null) {
            return;
        }
        String page = pendingEditPage;
        String wantedFile = pendingEditFile;
        // B10f（用户 m07554「能不能在编辑战局之前给个选择要编辑的战局的界面」）：
        // 请求时 fileId 为空 = 「让服务端挑第一个」。多文件页（raid / bomb）里这个「第一个」
        // 是按字母序排的，永远落在 example.json 上——示例文件天生内容少（1 个出生点、
        // 没有撤离点、hooks 全空），玩家打开就是满屏空值，以为编辑器坏了。
        // 所以这里先分叉：fileId 为空且该页有多个文件时，先弹文件选择界面。
        boolean autoPick = wantedFile.isBlank();
        pendingEditPage = "";
        pendingEditFile = "";
        // 注意顺序：选文件在「首次播放教程」之前——先让玩家定下要改哪个文件，
        // 教程看完再进的就是他选的那个；否则教程会先把他送进服务端挑的 example.json。
        if (autoPick && ClientCfgState.matches(page, "")) {
            java.util.List<String> files = ClientCfgState.fileIds();
            if (com.deltanexus.system.config.schema.CfgSchemaProvider.needsFileChoice(files)) {
                // 选完再用明确文件名重走一遍本流程（那时 autoPick 为 false，直接进编辑器）
                com.deltanexus.system.client.gui.CfgFilePickerScreen.open(
                        page, files, picked -> openGenericPage(page, picked));
                return;
            }
        }
        // 超时兜底：玩家明确点过文件就用它，不要退回服务端挑的旧值
        String pendingFile = wantedFile.isBlank()
                ? (ClientCfgState.matches(page, "") ? ClientCfgState.fileId() : "")
                : wantedFile;
        // B10：请求时没指定文件 = 让服务端挑第一个；这里把服务端挑中的那个接过来，
        // 否则开界面后保存 / 切文件会带着空 fileId 发出去，多文件页必然保存失败。
        final String file = pendingFile;
        if (com.deltanexus.system.client.config.TutorialState.shouldAutoStart()) {
            // B8-3：首次进编辑器（或终端里点了「新手引导」）先播教程，看完再开真正的编辑器。
            // 放在这里而不是 TerminalScreen 里：自动首播与手动重播共用同一条链路。
            com.deltanexus.system.client.config.TutorialState.start();
            com.deltanexus.system.client.gui.TutorialScreen.open(
                    () -> ModularUIRuntime.openGenericConfig(page, file));
            return;
        }
        if (!ModularUIRuntime.openGenericConfig(page, file)) {
            Minecraft.getInstance().player.displayClientMessage(
                    Component.translatable("msg.dn.config.modularui_missing"), false);
        }
    }

    /** 战利品页：清单已到（或等超时）就开界面。 */
    private static void tickLoot() {
        if (pendingLootDeadline == 0L) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean ready = ClientLootConfigState.received();
        if (!ready && now < pendingLootDeadline) {
            return;
        }
        pendingLootDeadline = 0L;
        if (Minecraft.getInstance().player == null) {
            return;
        }
        String wanted = pendingLootTable;
        pendingLootTable = "";
        if (!ModularUIRuntime.openLootConfig(wanted)) {
            Minecraft.getInstance().player.displayClientMessage(
                    Component.translatable("msg.dn.config.modularui_missing"), false);
        }
    }

    /**
     * 门禁页：快照已到（或等超时）就开界面。
     *
     * <p>判 {@link ClientDoorConfigState#received()} 而不是「列表非空」：刚建好的世界没有任何受管门，
     * 用非空判会让界面永远打不开。</p>
     */
    private static void tickDoor() {
        if (pendingDoorDeadline == 0L) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean ready = ClientDoorConfigState.received();
        if (!ready && now < pendingDoorDeadline) {
            return;
        }
        pendingDoorDeadline = 0L;
        if (Minecraft.getInstance().player == null) {
            return;
        }
        if (!ModularUIRuntime.openDoorConfig()) {
            Minecraft.getInstance().player.displayClientMessage(
                    Component.translatable("msg.dn.config.modularui_missing"), false);
        }
    }

    /**
     * DFS 改枪台页：快照已到（或等超时）就开界面。
     *
     * <p>判 {@link ClientDfsWorkbenchState#received()} 而不是「数值偏离默认」：全部取默认值时
     * 看起来像没收到，用显式标志才不会卡住。</p>
     */
    private static void tickDfs() {
        if (pendingDfsDeadline == 0L) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean ready = ClientDfsWorkbenchState.received();
        if (!ready && now < pendingDfsDeadline) {
            return;
        }
        pendingDfsDeadline = 0L;
        if (Minecraft.getInstance().player == null) {
            return;
        }
        if (!ModularUIRuntime.openDfsWorkbenchConfig()) {
            Minecraft.getInstance().player.displayClientMessage(
                    Component.translatable("msg.dn.config.modularui_missing"), false);
        }
    }

    // ------------------------------------------------------------------
    // 无 source 的公开入口（B8：终端 GUI 调用）
    //
    // 终端界面里没有 CommandSourceStack，拿不到 sendFailure 的通道，所以这里重写一组
    // 「只返回成败、失败走动作栏提示」的包装。逻辑与上面的 private 版本逐条对应：
    // 判本地玩家 → 判 ModularUI → 发同一个请求包 + 同一个 deadline。
    // 不直接复用 private 版本是因为它们要 CommandSourceStack 才能报错，
    // 而伪造一个 source 会在权限与坐标上引入假数据（终端是纯客户端界面，没有这些）。
    // ------------------------------------------------------------------

    /** 打开「世界规则 17 个开关」页；ModularUI 缺失时动作栏提示并返回 false。 */
    public static boolean openWorldPage() {
        if (!readyForConfig()) {
            return false;
        }
        if (!ModularUIRuntime.openWorldRuleConfig()) {
            warnModularUIMissing();
            return false;
        }
        return true;
    }

    /** 打开「战利品表级配置」页（先请求表清单）。 */
    public static boolean openLootPage() {
        if (!readyForConfig()) {
            return false;
        }
        pendingLootTable = "";
        PacketHandler.sendToServer(new C2SLootConfigRequestPacket());
        pendingLootDeadline = System.currentTimeMillis() + PENDING_TIMEOUT_MS;
        return true;
    }

    /** 打开「门禁配置」页（先请求快照）。 */
    public static boolean openDoorPage() {
        if (!readyForConfig()) {
            return false;
        }
        PacketHandler.sendToServer(new C2SDoorConfigRequestPacket());
        pendingDoorDeadline = System.currentTimeMillis() + PENDING_TIMEOUT_MS;
        return true;
    }

    /** 打开「DFS 改枪台兑换规则」页（先请求快照）。 */
    public static boolean openDfsPage() {
        if (!readyForConfig()) {
            return false;
        }
        PacketHandler.sendToServer(new C2SDfsWorkbenchConfigRequestPacket());
        pendingDfsDeadline = System.currentTimeMillis() + PENDING_TIMEOUT_MS;
        return true;
    }

    /**
     * 打开通用配置编辑器的第一页（{@code CfgSchemas.DEFAULT_PAGE} 的客户端镜像，即 {@code raid}）。
     *
     * <p>页与文件留空由服务端解析：{@code C2SCfgRequestPacket} 的 {@code fileId} 为空串时
     * 服务端取该页的第一个文件，这样终端不需要知道有哪些文件。</p>
     */
    public static boolean openDefaultPage() {
        return openGenericPage("raid", "");
    }

    /** 打开通用配置编辑器的指定页（页 id 必须是 18 页之一）。 */
    public static boolean openGenericPage(String page, String file) {
        if (!readyForConfig()) {
            return false;
        }
        String id = page == null ? "" : page.trim().toLowerCase(java.util.Locale.ROOT);
        if (!java.util.Arrays.asList(PAGE_IDS).contains(id)) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                mc.player.displayClientMessage(
                        Component.translatable("msg.dn.config.edit.unknown", id), false);
            }
            return false;
        }
        pendingEditPage = id;
        pendingEditFile = file == null ? "" : file.trim();
        PacketHandler.sendToServer(new C2SCfgRequestPacket(pendingEditPage, pendingEditFile));
        pendingEditDeadline = System.currentTimeMillis() + PENDING_TIMEOUT_MS;
        return true;
    }

    /**
     * 打开引导教程（B8-3）。
     *
     * <p>教程是一个<b>独立的 {@code Screen}</b>（不是编辑器上的浮层，理由见
     * {@code TutorialScreen} 的 javadoc），所以这里的做法是：标「待播放」→ 照常走
     * {@link #openDefaultPage()} 的请求流程 → {@link #tickEdit()} 在真正开编辑器之前
     * 发现标志为真，先弹教程、看完再开编辑器。这样「重看教程」与「首次自动播」共用同一条链路，
     * 不需要在终端里单独维护一套「先开教程再开编辑器」的时序。</p>
     */
    public static boolean openTutorial() {
        if (!readyForConfig()) {
            return false;
        }
        TutorialState.requestReplay();
        return openDefaultPage();
    }

    /** 本地玩家存在且 ModularUI 已加载。 */
    private static boolean readyForConfig() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return false;
        }
        if (!ModularUIRuntime.modularUILoaded()) {
            warnModularUIMissing();
            return false;
        }
        return true;
    }

    /** 动作栏提示「需要安装 ModularUI」。 */
    private static void warnModularUIMissing() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.displayClientMessage(
                    Component.translatable("msg.dn.config.modularui_missing"), false);
        }
    }

    /** 断线 / 切服时清掉待打开状态（由客户端断线事件调用）。 */
    public static void reset() {
        pendingLootDeadline = 0L;
        pendingLootTable = "";
        pendingDoorDeadline = 0L;
        pendingDfsDeadline = 0L;
        pendingEditDeadline = 0L;
        pendingEditPage = "";
        pendingEditFile = "";
        ClientCfgState.clear();
        ClientLootConfigState.clear();
        ClientDoorConfigState.clear();
        ClientDfsWorkbenchState.clear();
    }
}
