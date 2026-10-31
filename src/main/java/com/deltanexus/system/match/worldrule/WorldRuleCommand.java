package com.deltanexus.system.match.worldrule;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * {@code /dn world ...} 世界规则命令（W1-B）。
 *
 * <p>接线由 Lead 在 {@code CommandDN} 完成，本类只提供节点工厂（与 {@code LoreCommand.loreNode()} 同模式），
 * 权限校验不写在本类里，由接线处的 {@code .requires(s -> s.hasPermission(2))} 统一控制：</p>
 * <pre>{@code
 * // src/main/java/com/deltanexus/system/server/CommandDN.java 的 .then(...) 链上
 * .then(WorldRuleCommand.worldNode().requires(s -> s.hasPermission(2)))
 * }</pre>
 *
 * <p>W13（反馈 #2）：搜打撤 / 爆破的世界规则入口分开，支持按系统分组查看与设置：</p>
 * <ul>
 *   <li>{@code /dn world ...}：全部功能，按「通用 / 搜打撤 / 爆破」分组展示；</li>
 *   <li>{@code /dn raid world ...}：只管理搜打撤系统（含通用功能）的世界规则；</li>
 *   <li>{@code /dn bomb world ...}：只管理爆破系统（含通用功能）的世界规则。</li>
 * </ul>
 *
 * <p>子命令：{@code list}、{@code set <dimension> <feature> <true|false>}、{@code reset <dimension>}、{@code help}。</p>
 */
public final class WorldRuleCommand {

    private static final SuggestionProvider<CommandSourceStack> DIMENSION_SUGGESTIONS =
            (context, builder) -> SharedSuggestionProvider.suggest(knownDimensions(context.getSource().getServer()), builder);

    private WorldRuleCommand() {
    }

    /**
     * {@code /dn world} 节点工厂：只含 {@code world} 字面量及其子节点，不带 requires。
     * 返回类型与 {@code LoreCommand.loreNode()} 一致，供 {@code CommandDN} 直接拼进 {@code /dn}。
     */
    public static LiteralArgumentBuilder<CommandSourceStack> worldNode() {
        return worldNode(WorldSystem.BOTH);
    }

    /**
     * 按系统分组的 {@code world} 节点工厂（W13 反馈 #2）。
     *
     * @param scope 系统视图；{@link WorldSystem#BOTH} 为全部功能（不做限制），
     *              {@link WorldSystem#RAID} / {@link WorldSystem#BOMB} 只展示与设置该系统功能
     * @return 可直接挂到 {@code /dn}、{@code /dn raid}、{@code /dn bomb} 下的 {@code world} 节点
     */
    public static LiteralArgumentBuilder<CommandSourceStack> worldNode(WorldSystem scope) {
        WorldSystem system = scope == null ? WorldSystem.BOTH : scope;
        return Commands.literal("world")
                .executes(context -> help(context.getSource(), system))
                .then(Commands.literal("help").executes(context -> help(context.getSource(), system)))
                .then(Commands.literal("list").executes(context -> list(context.getSource(), system)))
                .then(Commands.literal("set")
                        .then(Commands.argument("dimension", StringArgumentType.word())
                                .suggests(DIMENSION_SUGGESTIONS)
                                .then(Commands.argument("feature", StringArgumentType.word())
                                        .suggests(featureSuggestions(system))
                                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                                .executes(context -> set(
                                                        context.getSource(),
                                                        StringArgumentType.getString(context, "dimension"),
                                                        StringArgumentType.getString(context, "feature"),
                                                        BoolArgumentType.getBool(context, "enabled"),
                                                        system))))))
                .then(Commands.literal("reset")
                        .then(Commands.argument("dimension", StringArgumentType.word())
                                .suggests(DIMENSION_SUGGESTIONS)
                                .executes(context -> reset(
                                        context.getSource(),
                                        StringArgumentType.getString(context, "dimension")))));
    }

    // ---------------------------------------------------------------- 子命令实现

    private static int help(CommandSourceStack source, WorldSystem scope) {
        source.sendSuccess(() -> Component.translatable("msg.dn.world.help"), false);
        if (scope != WorldSystem.BOTH) {
            source.sendSuccess(() -> Component.translatable("msg.dn.world.help.scope", systemLabel(scope)), false);
        }
        return 1;
    }

    private static int list(CommandSourceStack source, WorldSystem scope) {
        WorldRuleConfig config = WorldRuleConfig.get();
        source.sendSuccess(() -> Component.translatable("msg.dn.world.list.header"), false);
        if (scope != WorldSystem.BOTH) {
            source.sendSuccess(() -> Component.translatable("msg.dn.world.list.scope", systemLabel(scope)), false);
            source.sendSuccess(() -> Component.translatable(
                    "msg.dn.world.list.default", featuresInSystem(config, null, scope)), false);
            for (String dimensionId : knownDimensions(source.getServer())) {
                source.sendSuccess(() -> Component.translatable(
                        "msg.dn.world.list.dim", dimensionId, featuresInSystem(config, dimensionId, scope)), false);
            }
            return 1;
        }
        // 全部视图：按「通用 / 搜打撤 / 爆破」三组分别展示，避免 16 个开关挤在一行。
        for (WorldSystem owner : new WorldSystem[]{WorldSystem.BOTH, WorldSystem.RAID, WorldSystem.BOMB}) {
            source.sendSuccess(() -> Component.translatable(
                    "msg.dn.world.list.group.default", systemLabel(owner), featuresOwnedBy(config, null, owner)), false);
        }
        for (String dimensionId : knownDimensions(source.getServer())) {
            for (WorldSystem owner : new WorldSystem[]{WorldSystem.BOTH, WorldSystem.RAID, WorldSystem.BOMB}) {
                source.sendSuccess(() -> Component.translatable(
                        "msg.dn.world.list.group.dim",
                        dimensionId,
                        systemLabel(owner),
                        featuresOwnedBy(config, dimensionId, owner)), false);
            }
        }
        return 1;
    }

    private static int set(CommandSourceStack source, String rawDimension, String rawFeature,
                           boolean enabled, WorldSystem scope) {
        WorldFeature feature = WorldFeature.byId(rawFeature);
        if (feature == null) {
            source.sendFailure(Component.translatable(
                    "msg.dn.world.set.unknown_feature",
                    rawFeature,
                    String.join(", ", WorldFeature.ids())));
            return 0;
        }
        if (!feature.inSystem(scope)) {
            source.sendFailure(Component.translatable(
                    "msg.dn.world.set.wrong_system", rawFeature, systemLabel(scope)));
            return 0;
        }
        ResourceLocation dimension = parseDimension(rawDimension);
        if (dimension == null) {
            source.sendFailure(Component.translatable("msg.dn.world.invalid_dimension", rawDimension));
            return 0;
        }
        String dimensionId = dimension.toString();
        WorldRuleConfig config = WorldRuleConfig.get();
        config.setDimension(dimensionId, feature, enabled);
        config.save();
        WorldRuleService.invalidate();
        WorldRuleService.sendToAll(source.getServer());
        source.sendSuccess(
                () -> Component.translatable("msg.dn.world.set.done", dimensionId, feature.id(), state(enabled)),
                true);
        return 1;
    }

    private static int reset(CommandSourceStack source, String rawDimension) {
        ResourceLocation dimension = parseDimension(rawDimension);
        if (dimension == null) {
            source.sendFailure(Component.translatable("msg.dn.world.invalid_dimension", rawDimension));
            return 0;
        }
        String dimensionId = dimension.toString();
        WorldRuleConfig config = WorldRuleConfig.get();
        if (!config.clearDimension(dimensionId)) {
            source.sendSuccess(() -> Component.translatable("msg.dn.world.reset.none", dimensionId), false);
            return 1;
        }
        config.save();
        WorldRuleService.invalidate();
        WorldRuleService.sendToAll(source.getServer());
        source.sendSuccess(() -> Component.translatable("msg.dn.world.reset.done", dimensionId), true);
        return 1;
    }

    // ---------------------------------------------------------------- 展示/补全辅助

    /** 按系统视图过滤后的功能补全（BOTH 视图给全部）。 */
    private static SuggestionProvider<CommandSourceStack> featureSuggestions(WorldSystem scope) {
        List<String> ids = new ArrayList<>();
        for (WorldFeature feature : WorldFeature.valuesCopy()) {
            if (feature.inSystem(scope)) {
                ids.add(feature.id());
            }
        }
        List<String> finalIds = List.copyOf(ids);
        return (context, builder) -> SharedSuggestionProvider.suggest(finalIds, builder);
    }

    /** 系统视图标签（翻译键 msg.dn.world.system.<id>，缺失时回退 id）。 */
    private static Component systemLabel(WorldSystem system) {
        return Component.translatableWithFallback("msg.dn.world.system." + system.id(), system.id());
    }

    /** 某系统视图包含的功能行（含 BOTH 通用功能），供分系统入口展示。 */
    private static Component featuresInSystem(WorldRuleConfig config, String dimensionId, WorldSystem scope) {
        MutableComponent line = Component.empty();
        boolean first = true;
        for (WorldFeature feature : WorldFeature.valuesCopy()) {
            if (!feature.inSystem(scope)) {
                continue;
            }
            if (!first) {
                line.append(Component.literal(", "));
            }
            first = false;
            line.append(Component.literal(feature.id() + "=")).append(state(enabledOf(config, dimensionId, feature)));
        }
        return line;
    }

    /** 只属于某个系统归属的功能行（用于全部视图的三组分组展示，BOTH 组只列通用功能）。 */
    private static Component featuresOwnedBy(WorldRuleConfig config, String dimensionId, WorldSystem owner) {
        MutableComponent line = Component.empty();
        boolean first = true;
        for (WorldFeature feature : WorldFeature.valuesCopy()) {
            if (feature.system() != owner) {
                continue;
            }
            if (!first) {
                line.append(Component.literal(", "));
            }
            first = false;
            line.append(Component.literal(feature.id() + "=")).append(state(enabledOf(config, dimensionId, feature)));
        }
        return line;
    }

    private static boolean enabledOf(WorldRuleConfig config, String dimensionId, WorldFeature feature) {
        return dimensionId == null ? config.defaultOf(feature) : config.enabled(dimensionId, feature);
    }

    private static Component state(boolean enabled) {
        return Component.translatable(enabled ? "msg.dn.world.state.on" : "msg.dn.world.state.off");
    }

    /** 已知维度 id：服务器已加载的维度 ∪ 配置里出现过覆盖的维度（排序稳定，供 list 与补全）。 */
    private static Set<String> knownDimensions(MinecraftServer server) {
        Set<String> ids = new LinkedHashSet<>();
        if (server != null) {
            for (ResourceKey<Level> key : server.levelKeys()) {
                ids.add(key.location().toString());
            }
        }
        ids.addAll(WorldRuleConfig.get().dimensionIds());
        return ids;
    }

    /** 解析维度 id：非法时返回 null；合法则补全默认命名空间（如 {@code overworld} → {@code minecraft:overworld}）。 */
    private static ResourceLocation parseDimension(String rawDimension) {
        if (rawDimension == null || rawDimension.isBlank()) {
            return null;
        }
        ResourceLocation location = ResourceLocation.tryParse(rawDimension.trim());
        return location == null ? null : location;
    }
}
