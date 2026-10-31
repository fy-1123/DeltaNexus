package com.deltanexus.system.client.hud;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * 统一 HUD 客户端命令 {@code /dn hud}（W7 模块二）。
 *
 * <pre>
 * /dn hud                         打开 HUD 布局编辑器
 * /dn hud editor                  同上（便于脚本/键位一致）
 * /dn hud toggle &lt;element&gt;        开关某个元素（raid_info/extract_points/bullet_tier）
 * /dn hud anchor &lt;anchor&gt;         设置锚点（top_left/top_right/bottom_left/bottom_right）
 * /dn hud offset &lt;x&gt; &lt;y&gt;          设置像素偏移（各轴 -64~64）
 * /dn hud page &lt;size&gt; &lt;seconds&gt;   设置撤离点每页数量与自动翻页间隔
 * /dn hud info                    打印当前配置
 * /dn hud reload                  从磁盘重新读取
 * /dn hud save                    立即写盘
 * </pre>
 *
 * <p>纯客户端命令（不经过服务端），由 {@code DnClientCommands} 合并进 {@code /dn} 根；
 * 与旧 HUD 的关系：关掉 {@code unified} 只关闭右上角战局面板，撤离点/子弹等级面板始终独立显示。</p>
 */
public final class ClientHudCommand {

    private static final String ROOT = "hud";
    private static final String ARG_ELEMENT = "element";
    private static final String ARG_ANCHOR = "anchor";
    private static final String ARG_X = "x";
    private static final String ARG_Y = "y";
    private static final String ARG_SIZE = "size";
    private static final String ARG_SECONDS = "seconds";

    private ClientHudCommand() {
    }

    /** 构建挂到 {@code /dn} 下的子指令节点。 */
    public static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal(ROOT)
                .executes(context -> openEditor(context.getSource()))
                .then(Commands.literal("editor")
                        .executes(context -> openEditor(context.getSource())))
                .then(Commands.literal("toggle")
                        .then(Commands.argument(ARG_ELEMENT, StringArgumentType.word())
                                .executes(context -> toggle(context.getSource(),
                                        StringArgumentType.getString(context, ARG_ELEMENT)))))
                .then(Commands.literal("anchor")
                        .then(Commands.argument(ARG_ANCHOR, StringArgumentType.word())
                                .executes(context -> anchor(context.getSource(),
                                        StringArgumentType.getString(context, ARG_ANCHOR)))))
                .then(Commands.literal("offset")
                        .then(Commands.argument(ARG_X, IntegerArgumentType.integer(-64, 64))
                                .then(Commands.argument(ARG_Y, IntegerArgumentType.integer(-64, 64))
                                        .executes(context -> offset(context.getSource(),
                                                IntegerArgumentType.getInteger(context, ARG_X),
                                                IntegerArgumentType.getInteger(context, ARG_Y))))))
                .then(Commands.literal("page")
                        .then(Commands.argument(ARG_SIZE, IntegerArgumentType.integer(
                                        DnHudConfig.MIN_PAGE_SIZE, DnHudConfig.MAX_PAGE_SIZE))
                                .then(Commands.argument(ARG_SECONDS, IntegerArgumentType.integer(
                                                DnHudConfig.MIN_PAGE_INTERVAL, DnHudConfig.MAX_PAGE_INTERVAL))
                                        .executes(context -> page(context.getSource(),
                                                IntegerArgumentType.getInteger(context, ARG_SIZE),
                                                IntegerArgumentType.getInteger(context, ARG_SECONDS))))))
                .then(Commands.literal("info")
                        .executes(context -> info(context.getSource())))
                .then(Commands.literal("reload")
                        .executes(context -> reload(context.getSource())))
                .then(Commands.literal("save")
                        .executes(context -> save(context.getSource())));
    }

    private static int openEditor(CommandSourceStack source) {
        Minecraft.getInstance().setScreen(new HudEditorScreen());
        return reply(source, Component.translatable("msg.dn.hud.editor_opened"));
    }

    private static int toggle(CommandSourceStack source, String raw) {
        HudElement element = HudElement.byId(raw);
        if (element == null) {
            return reply(source, Component.translatable("msg.dn.hud.unknown_element", raw));
        }
        DnHudConfig config = DnHudConfig.get();
        boolean value = config.toggle(element);
        config.save();
        return reply(source, Component.translatable("msg.dn.hud.toggled",
                Component.translatable(element.langKey()),
                Component.translatable(value ? "gui.dn.hud.on" : "gui.dn.hud.off")));
    }

    private static int anchor(CommandSourceStack source, String raw) {
        DnHudConfig config = DnHudConfig.get();
        DnHudConfig.Anchor anchor = DnHudConfig.Anchor.byId(raw);
        config.setAnchor(anchor);
        config.save();
        return reply(source, Component.translatable("msg.dn.hud.anchor_set",
                Component.translatable("gui.dn.hud.anchor." + anchor.id())));
    }

    private static int offset(CommandSourceStack source, int x, int y) {
        DnHudConfig config = DnHudConfig.get();
        config.setOffset(x, y);
        config.save();
        return reply(source, Component.translatable("msg.dn.hud.offset_set",
                config.offsetX(), config.offsetY()));
    }

    private static int page(CommandSourceStack source, int size, int seconds) {
        DnHudConfig config = DnHudConfig.get();
        config.setExtractPageSize(size);
        config.setExtractPageIntervalSeconds(seconds);
        config.save();
        return reply(source, Component.translatable("msg.dn.hud.page_set",
                config.extractPageSize(), config.extractPageIntervalSeconds()));
    }

    private static int info(CommandSourceStack source) {
        DnHudConfig config = DnHudConfig.get();
        reply(source, Component.translatable("msg.dn.hud.info.header",
                Component.translatable(config.unified() ? "gui.dn.hud.on" : "gui.dn.hud.off"),
                Component.translatable("gui.dn.hud.anchor." + config.anchor().id()),
                config.offsetX(), config.offsetY(),
                config.panelWidth(), config.extractPageSize(),
                config.extractPageIntervalSeconds()));
        for (HudElement element : HudElement.values()) {
            reply(source, Component.translatable("msg.dn.hud.info.element",
                    Component.translatable(element.langKey()),
                    Component.translatable(config.enabled(element) ? "gui.dn.hud.on" : "gui.dn.hud.off")));
        }
        return 1;
    }

    private static int reload(CommandSourceStack source) {
        DnHudConfig config = DnHudConfig.get();
        config.load();
        return reply(source, Component.translatable("msg.dn.hud.reloaded", DnHudConfig.path().toString()));
    }

    private static int save(CommandSourceStack source) {
        DnHudConfig config = DnHudConfig.get();
        config.save();
        return reply(source, Component.translatable("msg.dn.hud.saved", DnHudConfig.path().toString()));
    }

    /** 统一加「HUD ▸ 」前缀回显。 */
    private static int reply(CommandSourceStack source, Component message) {
        source.sendSuccess(() -> Component.translatable("msg.dn.hud.prefix").append(message), false);
        return 1;
    }

    /** 元素 id 列表（错误提示用）。 */
    public static String elementIds() {
        StringBuilder builder = new StringBuilder();
        for (HudElement element : HudElement.values()) {
            if (builder.length() > 0) {
                builder.append(", ");
            }
            builder.append(element.id());
        }
        return builder.toString().toLowerCase(Locale.ROOT);
    }
}
