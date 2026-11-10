package com.deltanexus.system.server;

import com.deltanexus.system.match.core.MatchGlobalConfig;
import com.deltanexus.system.match.core.MatchPermissions;
import com.deltanexus.system.match.core.MatchRegistry;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.nio.file.Path;
import java.util.Locale;

/**
 * 「战局内禁用权限」九类的指令入口（0.6.0Beta B3，{@code docs/0.6.0REBUILD-PLAN.md} §5 第 6/7/15 条）。
 *
 * <p>两条指令树：</p>
 * <ul>
 *   <li>{@code /dn perm match ...} —— <b>全局默认</b>（写 {@code config/deltanexus/match/global.json}
 *       的 {@code match_permissions} 子对象）；</li>
 *   <li>{@code /dn raid perm <战局id> ...} —— <b>战局覆盖</b>（写 {@code match/raids/<id>.json}
 *       的同名子对象，只写被显式设置的位）。</li>
 * </ul>
 *
 * <p><b>为什么战局覆盖要有 {@code inherit}</b>：覆盖是三态（未覆盖/强制允许/强制禁止）。
 * 只给 allow/deny 两态的话，管理员一旦给某个战局设过一次，就再也回不到「跟随全局」，
 * 只能手改 JSON。{@code inherit} 就是「删掉这一位」。</p>
 *
 * <p><b>为什么改完立刻写盘 + 重载</b>：§5 第 7 条要求「管理员中途改动立即生效」。
 * 全局默认改完调 {@link MatchGlobalConfig#reload()}；战局覆盖改完写盘并让
 * {@link MatchRegistry} 重新加载该战局定义（在 {@link #reloadRaid} 里做）。</p>
 */
public final class MatchPermissionCommand {

    /** 全局默认子树的根字面量（挂在 {@code /dn perm} 下）。 */
    public static final String GLOBAL_ROOT = "match";

    /** 战局覆盖子树的根字面量（挂在 {@code /dn raid} 下）。 */
    public static final String RAID_ROOT = "perm";

    /** 权限类型补全（九类 + all）。 */
    private static final SuggestionProvider<CommandSourceStack> TYPES = (ctx, builder) -> {
        for (String key : MatchPermissions.KEYS) {
            builder.suggest(key, label(key));
        }
        builder.suggest("all", Component.translatable("msg.dn.perm.match.all"));
        return builder.buildFuture();
    };

    /** 取值补全（allow/deny；战局覆盖多一个 inherit）。 */
    private static final SuggestionProvider<CommandSourceStack> VALUES = (ctx, builder) -> {
        builder.suggest("allow", Component.translatable("msg.dn.perm.match.allow"));
        builder.suggest("deny", Component.translatable("msg.dn.perm.match.deny"));
        return builder.buildFuture();
    };

    /** 战局覆盖的取值补全（多 inherit）。 */
    private static final SuggestionProvider<CommandSourceStack> OVERRIDE_VALUES = (ctx, builder) -> {
        builder.suggest("allow", Component.translatable("msg.dn.perm.match.allow"));
        builder.suggest("deny", Component.translatable("msg.dn.perm.match.deny"));
        builder.suggest("inherit", Component.translatable("msg.dn.perm.match.inherit"));
        return builder.buildFuture();
    };

    /** 战局 id 补全。 */
    private static final SuggestionProvider<CommandSourceStack> RAID_IDS = (ctx, builder) -> {
        for (RaidDefinition def : MatchRegistry.all().values()) {
            builder.suggest(def.id());
        }
        return builder.buildFuture();
    };

    private MatchPermissionCommand() {
    }

    // ------------------------------------------------------------------
    // 指令树
    // ------------------------------------------------------------------

    /**
     * @return {@code match} 节点（全局默认，挂到 {@code /dn perm} 下）
     */
    public static LiteralArgumentBuilder<CommandSourceStack> globalNode() {
        return Commands.literal(GLOBAL_ROOT)
                .executes(ctx -> listGlobal(ctx.getSource()))
                .then(Commands.literal("list").executes(ctx -> listGlobal(ctx.getSource())))
                .then(Commands.literal("set")
                        .then(Commands.argument("type", StringArgumentType.word())
                                .suggests(TYPES)
                                .then(Commands.argument("value", StringArgumentType.word())
                                        .suggests(VALUES)
                                        .executes(ctx -> setGlobal(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "type"),
                                                StringArgumentType.getString(ctx, "value"))))))
                .then(Commands.literal("reset").executes(ctx -> resetGlobal(ctx.getSource())));
    }

    /**
     * @return {@code perm} 节点（战局覆盖，挂到 {@code /dn raid} 下）
     */
    public static LiteralArgumentBuilder<CommandSourceStack> raidNode() {
        return Commands.literal(RAID_ROOT)
                .then(Commands.argument("id", StringArgumentType.word())
                        .suggests(RAID_IDS)
                        .executes(ctx -> listRaid(ctx.getSource(), StringArgumentType.getString(ctx, "id")))
                        .then(Commands.literal("list")
                                .executes(ctx -> listRaid(ctx.getSource(), StringArgumentType.getString(ctx, "id"))))
                        .then(Commands.literal("set")
                                .then(Commands.argument("type", StringArgumentType.word())
                                        .suggests(TYPES)
                                        .then(Commands.argument("value", StringArgumentType.word())
                                                .suggests(OVERRIDE_VALUES)
                                                .executes(ctx -> setRaid(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "id"),
                                                        StringArgumentType.getString(ctx, "type"),
                                                        StringArgumentType.getString(ctx, "value"))))))
                        .then(Commands.literal("reset")
                                .executes(ctx -> resetRaid(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "id")))));
    }

    // ------------------------------------------------------------------
    // 全局默认
    // ------------------------------------------------------------------

    /** 打印九类全局默认。 */
    private static int listGlobal(CommandSourceStack source) {
        MatchGlobalConfig config = MatchGlobalConfig.get();
        MatchPermissions.Global global = config == null
                ? MatchPermissions.Global.defaults() : config.permissions();
        source.sendSuccess(() -> Component.translatable("msg.dn.perm.match.title")
                .withStyle(ChatFormatting.GOLD), false);
        for (int i = 0; i < MatchPermissions.COUNT; i++) {
            final int index = i;
            final boolean allowed = global.allows(index);
            source.sendSuccess(() -> Component.translatable("msg.dn.perm.match.line",
                            label(MatchPermissions.keyOf(index)),
                            Component.translatable(allowed
                                    ? "msg.dn.perm.match.state.allow"
                                    : "msg.dn.perm.match.state.deny"),
                            MatchPermissions.keyOf(index))
                    .withStyle(allowed ? ChatFormatting.GREEN : ChatFormatting.RED), false);
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.perm.match.hint")
                .withStyle(ChatFormatting.GRAY), false);
        return MatchPermissions.COUNT;
    }

    /** 改全局默认的某一类（{@code all} = 九类一起改）。 */
    private static int setGlobal(CommandSourceStack source, String type, String value) {
        Boolean allow = parseAllow(value);
        if (allow == null) {
            source.sendFailure(Component.translatable("msg.dn.perm.match.bad_value", value));
            return 0;
        }
        MatchGlobalConfig current = MatchGlobalConfig.get();
        MatchPermissions.Global base = current == null
                ? MatchPermissions.Global.defaults() : current.permissions();
        int index = MatchPermissions.indexOf(type);
        boolean[] values = new boolean[MatchPermissions.COUNT];
        for (int i = 0; i < MatchPermissions.COUNT; i++) {
            values[i] = i == index || index < 0 ? allow : base.allows(i);
        }
        if (index < 0 && !"all".equalsIgnoreCase(type.trim())) {
            source.sendFailure(Component.translatable("msg.dn.perm.match.bad_type", type));
            return 0;
        }
        if (!writeGlobal(new MatchPermissions.Global(values))) {
            source.sendFailure(Component.translatable("msg.dn.perm.match.save_failed"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.perm.match.set",
                "all".equalsIgnoreCase(type.trim())
                        ? Component.translatable("msg.dn.perm.match.all") : label(type),
                Component.translatable(allow
                        ? "msg.dn.perm.match.state.allow"
                        : "msg.dn.perm.match.state.deny"))
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    /** 恢复出厂默认（禁仓库/工作台/交易行/钥匙包编辑）。 */
    private static int resetGlobal(CommandSourceStack source) {
        if (!writeGlobal(MatchPermissions.Global.defaults())) {
            source.sendFailure(Component.translatable("msg.dn.perm.match.save_failed"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.perm.match.reset")
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    // ------------------------------------------------------------------
    // 战局覆盖
    // ------------------------------------------------------------------

    /** 打印某战局的九类生效值（覆盖 / 跟随全局 / 出厂默认）。 */
    private static int listRaid(CommandSourceStack source, String id) {
        RaidDefinition def = raidOf(id);
        if (def == null) {
            source.sendFailure(Component.translatable("msg.dn.perm.match.no_raid", id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.perm.match.raid.title", def.id())
                .withStyle(ChatFormatting.GOLD), false);
        for (int i = 0; i < MatchPermissions.COUNT; i++) {
            final int index = i;
            Boolean override = def.permissions().at(index);
            final boolean allowed = def.permitsInMatch(index);
            final Component origin = Component.translatable(override == null
                    ? "msg.dn.perm.match.origin.global"
                    : "msg.dn.perm.match.origin.raid");
            source.sendSuccess(() -> Component.translatable("msg.dn.perm.match.raid.line",
                            label(MatchPermissions.keyOf(index)),
                            Component.translatable(allowed
                                    ? "msg.dn.perm.match.state.allow"
                                    : "msg.dn.perm.match.state.deny"),
                            origin)
                    .withStyle(allowed ? ChatFormatting.GREEN : ChatFormatting.RED), false);
        }
        return MatchPermissions.COUNT;
    }

    /** 改某战局的覆盖（{@code inherit} = 删掉这一位）。 */
    private static int setRaid(CommandSourceStack source, String id, String type, String value) {
        RaidDefinition def = raidOf(id);
        if (def == null) {
            source.sendFailure(Component.translatable("msg.dn.perm.match.no_raid", id));
            return 0;
        }
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        Boolean allow;
        if ("inherit".equals(normalized)) {
            allow = null;
        } else {
            allow = parseAllow(normalized);
            if (allow == null) {
                source.sendFailure(Component.translatable("msg.dn.perm.match.bad_value", value));
                return 0;
            }
        }
        int index = MatchPermissions.indexOf(type);
        boolean all = "all".equalsIgnoreCase(type == null ? "" : type.trim());
        if (index < 0 && !all) {
            source.sendFailure(Component.translatable("msg.dn.perm.match.bad_type", type));
            return 0;
        }
        MatchPermissions.Override updated = def.permissions();
        for (int i = 0; i < MatchPermissions.COUNT; i++) {
            if (i == index || all) {
                updated = updated.with(i, allow);
            }
        }
        if (!writeRaid(def, updated)) {
            source.sendFailure(Component.translatable("msg.dn.perm.match.save_failed"));
            return 0;
        }
        Component shown = allow == null
                ? Component.translatable("msg.dn.perm.match.origin.global")
                : Component.translatable(allow
                        ? "msg.dn.perm.match.state.allow" : "msg.dn.perm.match.state.deny");
        source.sendSuccess(() -> Component.translatable("msg.dn.perm.match.raid.set",
                        def.id(),
                        all ? Component.translatable("msg.dn.perm.match.all") : label(type),
                        shown)
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    /** 清空某战局的全部覆盖（回到全部跟随全局）。 */
    private static int resetRaid(CommandSourceStack source, String id) {
        RaidDefinition def = raidOf(id);
        if (def == null) {
            source.sendFailure(Component.translatable("msg.dn.perm.match.no_raid", id));
            return 0;
        }
        if (!writeRaid(def, MatchPermissions.Override.EMPTY)) {
            source.sendFailure(Component.translatable("msg.dn.perm.match.save_failed"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.perm.match.raid.reset", def.id())
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    // ------------------------------------------------------------------
    // 写盘
    // ------------------------------------------------------------------

    /**
     * 把全局默认写回 {@code match/global.json} 并重载。
     *
     * @return 成功返回 true
     */
    private static boolean writeGlobal(MatchPermissions.Global global) {
        Path file = MatchGlobalConfig.standardPath();
        JsonObject json = com.deltanexus.system.config.JsonConfigWriter.readJson(file);
        if (json == null) {
            json = MatchGlobalConfig.defaults().toJson();
        }
        json.add(MatchPermissions.JSON_KEY, MatchPermissions.globalToJson(global));
        com.deltanexus.system.config.JsonConfigWriter.writeJsonNow(file, json);
        MatchGlobalConfig.reload();
        return true;
    }

    /**
     * 把战局覆盖写回 {@code match/raids/<id>.json} 并重载该战局。
     *
     * <p>写的是 {@link RaidDefinition#toJson()} 的完整形状，因此顺带把文件里
     * 未知/多余字段丢掉——这与 {@code /dn raid edit} 的既有行为一致。</p>
     *
     * @return 成功返回 true
     */
    private static boolean writeRaid(RaidDefinition def, MatchPermissions.Override override) {
        JsonObject json = def.toJson();
        if (override == null || override.isEmpty()) {
            json.remove(MatchPermissions.JSON_KEY);
        } else {
            json.add(MatchPermissions.JSON_KEY, MatchPermissions.overrideToJson(override));
        }
        Path file = raidFileOf(def);
        if (file == null) {
            return false;
        }
        com.deltanexus.system.config.JsonConfigWriter.writeJsonNow(file, json);
        MatchRegistry.reload();
        return true;
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------

    @Nullable
    private static RaidDefinition raidOf(String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        return MatchRegistry.byId(id.trim()).orElse(null);
    }

    /**
     * @param def 战局定义
     * @return 该定义对应的 {@code match/raids/<id>.json}
     */
    private static Path raidFileOf(RaidDefinition def) {
        return MatchRegistry.raidsDir().resolve(def.id() + ".json");
    }

    /** @return allow/deny 解析；非法返回 {@code null}（{@code inherit} 由调用方单独处理）。 */
    @Nullable
    private static Boolean parseAllow(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "allow", "true", "1", "允许" -> Boolean.TRUE;
            case "deny", "false", "0", "禁止", "拒绝" -> Boolean.FALSE;
            default -> null;
        };
    }

    /**
     * 中文展示名，走 lang 键 {@code msg.dn.permission.type.<key>}。
     *
     * <p>为什么不用本地 {@code String[]}：{@code key_pack_edit} 是 B2 新增的第 9 位，
     * 硬编码数组最容易漏项（{@code CommandDN.PERM_LABELS} 就漏过一次，直接抛
     * {@code ArrayIndexOutOfBoundsException}）。lang 键缺失时 Minecraft 会原样显示键名，
     * 一眼就能看出来，不会静默错位。</p>
     */
    static Component label(String key) {
        int index = MatchPermissions.indexOf(key);
        return index < 0
                ? Component.literal(String.valueOf(key))
                : Component.translatable("msg.dn.permission.type." + MatchPermissions.keyOf(index));
    }

    /** @return 当前全局默认（测试/Web 用） */
    public static MatchPermissions.Global globalOrDefault() {
        MatchGlobalConfig config = MatchGlobalConfig.get();
        return config == null ? MatchPermissions.Global.defaults() : config.permissions();
    }

    /** 供 {@link CommandDN} 的 help 分派复用：{@code perm match} 的帮助键。 */
    public static int help(CommandContext<CommandSourceStack> ctx) {
        ctx.getSource().sendSuccess(() -> Component.translatable("msg.dn.help.perm.match"), false);
        return 1;
    }
}
