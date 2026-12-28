package com.deltanexus.system.server;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.api.IPlayerData;
import com.deltanexus.system.common.WorkbenchRegistry;
import com.deltanexus.system.config.ModConfig;
import com.deltanexus.system.config.Recipe;
import com.deltanexus.system.config.RecipeCache;
import com.deltanexus.system.config.UpgradeConfig;
import com.deltanexus.system.menu.WarehouseMenu;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.OpenScreenPacket;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * /dn 指令树（配置修改全部指令化，任务一；参数动态补全，任务五）。
 *
 * <p>子指令：open / reload / export / setting / warehouse / info / workbench / recipe /
 * tree / data / safe / perm / feature / grid / class / trade / gear / lore / world /
 * raid / loot / door / dfs / spawner / tool / migrate / help。战局（{@code raid}）
 * 是独立根节点，撤离点管理挂在 {@code /dn raid extract ...}；W14 起 {@code /dn help <模块>}
 * 提供分组帮助，裸 {@code /dn} 与 {@code /dn help} 输出同一份总览。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID)
public final class CommandDN {

    /** 工作台 id 动态补全（任务五）。 */
    private static final SuggestionProvider<CommandSourceStack> WORKBENCH_IDS = (ctx, builder) -> {
        for (WorkbenchRegistry.Workbench wb : WorkbenchRegistry.get().all()) {
            builder.suggest(wb.id, Component.literal(wb.display));
        }
        return builder.buildFuture();
    };

    /** 配方 id 动态补全（全部配方）。 */
    private static final SuggestionProvider<CommandSourceStack> RECIPE_IDS = (ctx, builder) -> {
        for (Recipe r : RecipeCache.get().all()) {
            builder.suggest(r.recipeId);
        }
        return builder.buildFuture();
    };

    /** 升级树等级动态补全（已有等级）。 */
    private static final SuggestionProvider<CommandSourceStack> TREE_LEVELS = (ctx, builder) -> {
        for (UpgradeConfig.UpgradeLevel u : UpgradeConfig.get().all()) {
            builder.suggest(u.level);
        }
        return builder.buildFuture();
    };

    /** 安全箱升级树等级动态补全（已有等级，1.1.0Alpha）。 */
    private static final SuggestionProvider<CommandSourceStack> SAFE_TREE_LEVELS = (ctx, builder) -> {
        for (UpgradeConfig.UpgradeLevel u : UpgradeConfig.get().safeAll()) {
            builder.suggest(u.level);
        }
        return builder.buildFuture();
    };

    /** 权限类型补全（warehouse/workbench/special/safe_box/trade/gear/all，1.1.0Alpha / 2.0.3 Alpha/ 2.1Alpha / 0.2.0Beta / 0.5.0Beta）。 */
    private static final SuggestionProvider<CommandSourceStack> PERM_TYPES = (ctx, builder) -> {
        builder.suggest("warehouse", Component.literal("仓库"));
        builder.suggest("workbench", Component.literal("配方工作台"));
        builder.suggest("special", Component.literal("特勤处"));
        builder.suggest("safe_box", Component.literal("安全箱"));
        builder.suggest("trade", Component.literal("交易行"));
        builder.suggest("gear", Component.literal("胸挂/背包装备"));
        // 0.6.0Beta（W6-D）：权限 6→8 类
        builder.suggest("match_play", Component.literal("进入战局"));
        builder.suggest("match_admin", Component.literal("战局管理"));
        // 0.6.0Beta（B3）：第 9 类
        builder.suggest("key_pack_edit", Component.literal("钥匙包编辑"));
        builder.suggest("all", Component.literal("全部"));
        return builder.buildFuture();
    };

    /** 权限取值补全（allow/deny，1.1.0）。 */
    private static final SuggestionProvider<CommandSourceStack> PERM_VALUES = (ctx, builder) -> {
        builder.suggest("allow", Component.literal("允许"));
        builder.suggest("deny", Component.literal("拒绝"));
        return builder.buildFuture();
    };

    /** NBT 匹配模式补全（安全箱限制，1.1.0Alpha）。 */
    private static final SuggestionProvider<CommandSourceStack> NBT_MATCH_MODES = (ctx, builder) -> {
        builder.suggest("partial_nbt", Component.literal("部分匹配（包含键值），默认"));
        builder.suggest("full_nbt", Component.literal("完全匹配"));
        return builder.buildFuture();
    };

    /** 在线玩家名补全（权限/玩家数据指令，2.0.7Alpha）。 */
    private static final SuggestionProvider<CommandSourceStack> PLAYER_NAMES = (ctx, builder) -> {
        var server = ctx.getSource().getServer();
        if (server != null) {
            for (net.minecraft.server.level.ServerPlayer p : server.getPlayerList().getPlayers()) {
                builder.suggest(p.getGameProfile().getName());
            }
        }
        return builder.buildFuture();
    };

    /** 注册物品 ID 补全（minecraft:xxx / 模组:xxx，2.0.7Alpha）。 */
    private static final SuggestionProvider<CommandSourceStack> ITEM_IDS = (ctx, builder) ->
            net.minecraft.commands.SharedSuggestionProvider.suggestResource(
                    net.minecraftforge.registries.ForgeRegistries.ITEMS.getKeys(), builder);

    /** 物品「类」名补全（已存在的类，2.0.7Alpha）。 */
    private static final SuggestionProvider<CommandSourceStack> CLASS_NAMES = (ctx, builder) -> {
        for (String name : com.deltanexus.system.grid.GridClassConfig.allClasses().keySet()) {
            builder.suggest(name);
        }
        return builder.buildFuture();
    };

    /** 已注册模组容器类名补全（0.3.0Beta）。 */
    private static final SuggestionProvider<CommandSourceStack> CONTAINER_NAMES = (ctx, builder) -> {
        for (String name : com.deltanexus.system.grid.GridRegistry.registeredNames()) {
            builder.suggest(name);
        }
        return builder.buildFuture();
    };

    /** 列表索引补全（0 ~ 9，配方/升级材料索引等，2.0.7Alpha）。 */
    private static final SuggestionProvider<CommandSourceStack> LIST_INDEX = (ctx, builder) -> {
        for (int i = 0; i < 10; i++) {
            builder.suggest(i);
        }
        return builder.buildFuture();
    };

    /** 安全箱限制物品补全（any 或物品 ID，2.0.7Alpha）。 */
    private static final SuggestionProvider<CommandSourceStack> RESTRICT_ITEM = (ctx, builder) -> {
        builder.suggest("any", Component.literal("任意物品"));
        net.minecraft.commands.SharedSuggestionProvider.suggestResource(
                net.minecraftforge.registries.ForgeRegistries.ITEMS.getKeys(), builder);
        return builder.buildFuture();
    };

    /** {@code /dn help <模块>} 的模块名补全（W14：分组帮助页；B8 起补 admin）。 */
    private static final SuggestionProvider<CommandSourceStack> HELP_MODULES = (ctx, builder) -> {
        builder.suggest("admin", Component.translatable("msg.dn.help.module.admin"));
        builder.suggest("open", Component.translatable("msg.dn.help.module.open"));
        builder.suggest("reload", Component.translatable("msg.dn.help.module.reload"));
        builder.suggest("export", Component.translatable("msg.dn.help.module.export"));
        builder.suggest("setting", Component.translatable("msg.dn.help.module.setting"));
        builder.suggest("warehouse", Component.translatable("msg.dn.help.module.warehouse"));
        builder.suggest("info", Component.translatable("msg.dn.help.module.info"));
        builder.suggest("workbench", Component.translatable("msg.dn.help.module.workbench"));
        builder.suggest("recipe", Component.translatable("msg.dn.help.module.recipe"));
        builder.suggest("tree", Component.translatable("msg.dn.help.module.tree"));
        builder.suggest("data", Component.translatable("msg.dn.help.module.data"));
        builder.suggest("safe", Component.translatable("msg.dn.help.module.safe"));
        builder.suggest("perm", Component.translatable("msg.dn.help.module.perm"));
        builder.suggest("feature", Component.translatable("msg.dn.help.module.feature"));
        builder.suggest("grid", Component.translatable("msg.dn.help.module.grid"));
        builder.suggest("class", Component.translatable("msg.dn.help.module.class"));
        builder.suggest("trade", Component.translatable("msg.dn.help.module.trade"));
        builder.suggest("gear", Component.translatable("msg.dn.help.module.gear"));
        builder.suggest("lore", Component.translatable("msg.dn.help.module.lore"));
        builder.suggest("world", Component.translatable("msg.dn.help.module.world"));
        builder.suggest("raid", Component.translatable("msg.dn.help.module.raid"));
        builder.suggest("loot", Component.translatable("msg.dn.help.module.loot"));
        builder.suggest("door", Component.translatable("msg.dn.help.module.door"));
        builder.suggest("dfs", Component.translatable("msg.dn.help.module.dfs"));
        builder.suggest("botpreset", Component.translatable("msg.dn.help.module.botpreset"));
        builder.suggest("spawner", Component.translatable("msg.dn.help.module.spawner"));
        builder.suggest("tool", Component.translatable("msg.dn.help.module.tool"));
        builder.suggest("migrate", Component.translatable("msg.dn.help.module.migrate"));
        builder.suggest("help", Component.translatable("msg.dn.help.module.help"));
        return builder.buildFuture();
    };

    private CommandDN() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("dn")
                // 裸 /dn 打印同一份总览（W14：此前裸 /dn 报「命令不完整」）
                .executes(ctx -> help(ctx.getSource()))
                // open：打开界面（裸 /dn open 也给 help）
                .then(Commands.literal("open")
                        .executes(ctx -> helpOpen(ctx.getSource()))
                        .then(Commands.literal("help").executes(ctx -> helpOpen(ctx.getSource())))
                        .then(Commands.literal("warehouse")
                                .executes(ctx -> openWarehouse(ctx.getSource())))
                        .then(Commands.literal("special")
                                .executes(ctx -> openSpecialOps(ctx.getSource())))
                        .then(Commands.literal("manufacture")
                                .executes(ctx -> openManufacture(ctx.getSource())))
                        .then(Commands.literal("trade")
                                .executes(ctx -> openTrade(ctx.getSource()))))
                // reload
                .then(Commands.literal("reload")
                        .requires(s -> s.hasPermission(4))
                        .executes(ctx -> reload(ctx.getSource()))
                        .then(Commands.literal("help").executes(ctx -> helpReload(ctx.getSource()))))
                // export
                .then(Commands.literal("export")
                        .requires(s -> s.hasPermission(4))
                        .executes(ctx -> export(ctx.getSource()))
                        .then(Commands.literal("help").executes(ctx -> helpExport(ctx.getSource()))))
                // setting（全局设置：原 speed / queue / currency / mode 顶层指令迁入）
                .then(Commands.literal("setting")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("help").executes(ctx -> helpSetting(ctx.getSource())))
                        .then(Commands.literal("speed")
                                .then(Commands.argument("multiplier", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0.01D, 100.0D))
                                        .executes(ctx -> speed(ctx.getSource(),
                                                com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "multiplier")))))
                        .then(Commands.literal("queue")
                                .then(Commands.argument("size", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 100))
                                        .executes(ctx -> queue(ctx.getSource(),
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "size")))))
                        .then(Commands.literal("mode")
                                .then(Commands.literal("offline")
                                        .executes(ctx -> mode(ctx.getSource(), "offline")))
                                .then(Commands.literal("online")
                                        .executes(ctx -> mode(ctx.getSource(), "online"))))
                        .then(Commands.literal("currency")
                                .then(Commands.literal("scoreboard")
                                        .then(Commands.argument("objective", StringArgumentType.word())
                                                .executes(ctx -> currencyScoreboard(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "objective")))))
                                .then(Commands.literal("vault")
                                        .executes(ctx -> currencyVault(ctx.getSource())))
                                .then(Commands.literal("playerpoints")
                                        .executes(ctx -> currencyPlayerPoints(ctx.getSource())))
                                .then(Commands.literal("nexus")
                                        .executes(ctx -> currencyNexus(ctx.getSource())))))
                // econ（模组内置 N币：查余额 / 管理员增删改 / 玩家转账）
                .then(Commands.literal("econ")
                        .executes(ctx -> econSelf(ctx.getSource()))
                        .then(Commands.literal("help").executes(ctx -> econHelp(ctx.getSource())))
                        .then(Commands.literal("get")
                                .executes(ctx -> econSelf(ctx.getSource()))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> econGetAdmin(ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "player")))))
                        .then(Commands.literal("give")
                                .requires(s -> s.hasPermission(2))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .then(Commands.argument("amount", LongArgumentType.longArg(1L, Long.MAX_VALUE))
                                                .executes(ctx -> econGive(ctx.getSource(),
                                                        EntityArgument.getPlayer(ctx, "player"),
                                                        LongArgumentType.getLong(ctx, "amount"))))))
                        .then(Commands.literal("take")
                                .requires(s -> s.hasPermission(2))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .then(Commands.argument("amount", LongArgumentType.longArg(1L, Long.MAX_VALUE))
                                                .executes(ctx -> econTake(ctx.getSource(),
                                                        EntityArgument.getPlayer(ctx, "player"),
                                                        LongArgumentType.getLong(ctx, "amount"))))))
                        .then(Commands.literal("set")
                                .requires(s -> s.hasPermission(2))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .then(Commands.argument("amount", LongArgumentType.longArg(0L, Long.MAX_VALUE))
                                                .executes(ctx -> econSet(ctx.getSource(),
                                                        EntityArgument.getPlayer(ctx, "player"),
                                                        LongArgumentType.getLong(ctx, "amount"))))))
                        .then(Commands.literal("pay")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .then(Commands.argument("amount", LongArgumentType.longArg(1L, Long.MAX_VALUE))
                                                .executes(ctx -> econPay(ctx.getSource(),
                                                        EntityArgument.getPlayer(ctx, "player"),
                                                        LongArgumentType.getLong(ctx, "amount")))))))
                // warehouse
                .then(Commands.literal("warehouse")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("help").executes(ctx -> helpWarehouse(ctx.getSource())))
                        .then(Commands.literal("rows")
                                .then(Commands.argument("rows", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, com.deltanexus.system.config.ModConfig.WAREHOUSE_ROWS_MAX))
                                        .executes(ctx -> whRows(ctx.getSource(),
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "rows")))))
                        .then(Commands.literal("slots")
                                .then(Commands.argument("base_slots", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 576))
                                        .executes(ctx -> whSlots(ctx.getSource(),
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "base_slots"))))))
                // info
                .then(Commands.literal("info")
                        .requires(s -> s.hasPermission(4))
                        .executes(ctx -> info(ctx.getSource()))
                        .then(Commands.literal("help").executes(ctx -> helpInfo(ctx.getSource()))))
                // workbench
                .then(Commands.literal("workbench")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("help").executes(ctx -> helpWorkbench(ctx.getSource())))
                        .then(Commands.literal("list")
                                .executes(ctx -> workbenchList(ctx.getSource())))
                        .then(Commands.literal("add")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .then(Commands.argument("display", StringArgumentType.greedyString())
                                                .executes(ctx -> workbenchAdd(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "id"),
                                                        StringArgumentType.getString(ctx, "display"))))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests(WORKBENCH_IDS)
                                        .executes(ctx -> workbenchRemove(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id")))))
                        .then(Commands.literal("rename")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests(WORKBENCH_IDS)
                                        .then(Commands.argument("display", StringArgumentType.greedyString())
                                                .executes(ctx -> workbenchRename(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "id"),
                                                        StringArgumentType.getString(ctx, "display")))))))
                // recipe（含 time / level 配置指令）
                .then(Commands.literal("recipe")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("help").executes(ctx -> helpRecipe(ctx.getSource())))
                        .then(Commands.literal("list")
                                .then(Commands.argument("workbench", StringArgumentType.word())
                                        .suggests(WORKBENCH_IDS)
                                        .executes(ctx -> recipeList(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "workbench")))))
                        .then(Commands.literal("get")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests(RECIPE_IDS)
                                        .executes(ctx -> recipeGet(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id")))))
                        .then(Commands.literal("add")
                                .then(Commands.argument("workbench", StringArgumentType.word())
                                        .suggests(WORKBENCH_IDS)
                                        .then(Commands.argument("recipe_id", StringArgumentType.word())
                                                .executes(ctx -> recipeAdd(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "workbench"),
                                                        StringArgumentType.getString(ctx, "recipe_id"))))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests(RECIPE_IDS)
                                        .executes(ctx -> recipeRemove(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id")))))
                        .then(Commands.literal("rename")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests(RECIPE_IDS)
                                        .then(Commands.argument("display", StringArgumentType.greedyString())
                                                .executes(ctx -> recipeRename(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "id"),
                                                        StringArgumentType.getString(ctx, "display"))))))
                        .then(Commands.literal("addinput")
                                .then(Commands.argument("recipe_id", StringArgumentType.word())
                                        .suggests(RECIPE_IDS)
                                        .executes(ctx -> recipeAddInput(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "recipe_id")))))
                        .then(Commands.literal("addoutput")
                                .then(Commands.argument("recipe_id", StringArgumentType.word())
                                        .suggests(RECIPE_IDS)
                                        .executes(ctx -> recipeAddOutput(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "recipe_id")))))
                        .then(Commands.literal("delinput")
                                .then(Commands.argument("recipe_id", StringArgumentType.word())
                                        .suggests(RECIPE_IDS)
                                        .then(Commands.argument("index", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0)).suggests(LIST_INDEX)
                                                .executes(ctx -> recipeDelInput(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "recipe_id"),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "index"))))))
                        .then(Commands.literal("deloutput")
                                .then(Commands.argument("recipe_id", StringArgumentType.word())
                                        .suggests(RECIPE_IDS)
                                        .then(Commands.argument("index", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0)).suggests(LIST_INDEX)
                                                .executes(ctx -> recipeDelOutput(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "recipe_id"),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "index"))))))
                        .then(Commands.literal("setinput")
                                .then(Commands.argument("recipe_id", StringArgumentType.word())
                                        .suggests(RECIPE_IDS)
                                        .then(Commands.argument("index", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0)).suggests(LIST_INDEX)
                                                .then(Commands.argument("count", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                                        .executes(ctx -> recipeSetInput(ctx.getSource(),
                                                                StringArgumentType.getString(ctx, "recipe_id"),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "index"),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "count")))))))
                        .then(Commands.literal("setoutput")
                                .then(Commands.argument("recipe_id", StringArgumentType.word())
                                        .suggests(RECIPE_IDS)
                                        .then(Commands.argument("index", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0)).suggests(LIST_INDEX)
                                                .then(Commands.argument("count", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                                        .executes(ctx -> recipeSetOutput(ctx.getSource(),
                                                                StringArgumentType.getString(ctx, "recipe_id"),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "index"),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "count")))))))
                        .then(Commands.literal("time")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests(RECIPE_IDS)
                                        .then(Commands.argument("seconds", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                                .executes(ctx -> recipeTime(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "id"),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "seconds"))))))
                        .then(Commands.literal("level")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests(RECIPE_IDS)
                                        .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0))
                                                .executes(ctx -> recipeLevel(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "id"),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level"))))))
                        .then(Commands.literal("parallel")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests(RECIPE_IDS)
                                        .then(Commands.argument("limit", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 100))
                                                .executes(ctx -> recipeParallel(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "id"),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "limit"))))))
                        .then(Commands.literal("reload")
                                .executes(ctx -> reload(ctx.getSource()))))
                // tree（level 参数补全已有等级）
                .then(Commands.literal("tree")
                        .requires(s -> s.hasPermission(4))
                        .then(Commands.literal("help").executes(ctx -> helpTree(ctx.getSource())))
                        .then(Commands.literal("get")
                                .executes(ctx -> treeGet(ctx.getSource())))
                        .then(Commands.literal("add")
                                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .executes(ctx -> treeAdd(ctx.getSource(),
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level")))))
                        .then(Commands.literal("cost")
                                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .suggests(TREE_LEVELS)
                                        .then(Commands.argument("cost_money", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0))
                                                .executes(ctx -> treeCost(ctx.getSource(),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level"),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "cost_money"))))))
                        .then(Commands.literal("slots")
                                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .suggests(TREE_LEVELS)
                                        .then(Commands.argument("unlock_slots", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                                .executes(ctx -> treeSlots(ctx.getSource(),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level"),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "unlock_slots"))))))
                        .then(Commands.literal("additem")
                                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .suggests(TREE_LEVELS)
                                        .executes(ctx -> treeAddItem(ctx.getSource(),
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level")))))
                        .then(Commands.literal("delitem")
                                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .suggests(TREE_LEVELS)
                                        .then(Commands.argument("index", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0)).suggests(LIST_INDEX)
                                                .executes(ctx -> treeDelItem(ctx.getSource(),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level"),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "index"))))))
                        .then(Commands.literal("setitem")
                                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .suggests(TREE_LEVELS)
                                        .then(Commands.argument("index", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0)).suggests(LIST_INDEX)
                                                .then(Commands.argument("count", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                                        .executes(ctx -> treeSetItem(ctx.getSource(),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level"),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "index"),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "count")))))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .suggests(TREE_LEVELS)
                                        .executes(ctx -> treeRemove(ctx.getSource(),
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level"))))))
                // data（玩家仓库/安全箱数据管理，玩家名 Tab 补全在线玩家）
                .then(Commands.literal("data")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("help").executes(ctx -> helpData(ctx.getSource())))
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.literal("get")
                                        .executes(ctx -> dataGet(ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "player"))))
                                .then(Commands.literal("level")
                                        .then(Commands.argument("level", IntegerArgumentType.integer(0))
                                                .executes(ctx -> dataLevel(ctx.getSource(),
                                                        EntityArgument.getPlayer(ctx, "player"),
                                                        IntegerArgumentType.getInteger(ctx, "level")))))
                                .then(Commands.literal("slots")
                                        .then(Commands.argument("slots", IntegerArgumentType.integer(0))
                                                .executes(ctx -> dataSlots(ctx.getSource(),
                                                        EntityArgument.getPlayer(ctx, "player"),
                                                        IntegerArgumentType.getInteger(ctx, "slots")))))
                                .then(Commands.literal("safe")
                                        .then(Commands.argument("level", IntegerArgumentType.integer(0))
                                                .executes(ctx -> dataSafe(ctx.getSource(),
                                                        EntityArgument.getPlayer(ctx, "player"),
                                                        IntegerArgumentType.getInteger(ctx, "level")))))
                                .then(Commands.literal("reset")
                                        .executes(ctx -> dataReset(ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "player"))))))
                // safe（安全箱：默认尺寸 + 升级树管理，1.1.0Alpha）
                .then(Commands.literal("safe")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("help").executes(ctx -> helpSafe(ctx.getSource())))
                        .then(Commands.literal("get")
                                .executes(ctx -> safeGet(ctx.getSource())))
                        .then(Commands.literal("size")
                                .then(Commands.argument("width", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 3))
                                        .then(Commands.argument("height", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 3))
                                                .executes(ctx -> safeSize(ctx.getSource(),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "width"),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "height"))))))
                        .then(Commands.literal("add")
                                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .executes(ctx -> safeAdd(ctx.getSource(),
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level")))))
                        .then(Commands.literal("cost")
                                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .suggests(SAFE_TREE_LEVELS)
                                        .then(Commands.argument("cost_money", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0))
                                                .executes(ctx -> safeCost(ctx.getSource(),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level"),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "cost_money"))))))
                        .then(Commands.literal("rows")
                                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .suggests(SAFE_TREE_LEVELS)
                                        .then(Commands.argument("unlock_rows", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 3))
                                                .then(Commands.argument("unlock_cols", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 3))
                                                        .executes(ctx -> safeRows(ctx.getSource(),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level"),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "unlock_rows"),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "unlock_cols")))))))
                        .then(Commands.literal("additem")
                                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .suggests(SAFE_TREE_LEVELS)
                                        .executes(ctx -> safeAddItem(ctx.getSource(),
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level")))))
                        .then(Commands.literal("delitem")
                                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .suggests(SAFE_TREE_LEVELS)
                                        .then(Commands.argument("index", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0)).suggests(LIST_INDEX)
                                                .executes(ctx -> safeDelItem(ctx.getSource(),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level"),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "index"))))))
                        .then(Commands.literal("setitem")
                                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .suggests(SAFE_TREE_LEVELS)
                                        .then(Commands.argument("index", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0)).suggests(LIST_INDEX)
                                                .then(Commands.argument("count", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                                        .executes(ctx -> safeSetItem(ctx.getSource(),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level"),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "index"),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "count")))))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .suggests(SAFE_TREE_LEVELS)
                                        .executes(ctx -> safeRemove(ctx.getSource(),
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level")))))
                        .then(Commands.literal("restrict")
                                .then(Commands.argument("item", StringArgumentType.word()).suggests(RESTRICT_ITEM)
                                        .then(Commands.argument("match_mode", StringArgumentType.word())
                                                .suggests(NBT_MATCH_MODES)
                                                .then(Commands.argument("nbt", StringArgumentType.greedyString())
                                                        .executes(ctx -> safeRestrict(ctx.getSource(),
                                                                StringArgumentType.getString(ctx, "item"),
                                                                StringArgumentType.getString(ctx, "match_mode"),
                                                                StringArgumentType.getString(ctx, "nbt")))))))
                        .then(Commands.literal("restrictions")
                                .executes(ctx -> safeRestrictions(ctx.getSource())))
                        .then(Commands.literal("unrestrict")
                                .then(Commands.argument("index", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0)).suggests(LIST_INDEX)
                                        .executes(ctx -> safeUnrestrict(ctx.getSource(),
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "index"))))))
                // perm（权限管理，1.1.0Alpha：控制玩家能否打开仓库/工作台/特勤处/安全箱）
                .then(Commands.literal("perm")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("help").executes(ctx -> helpPerm(ctx.getSource())))
                        .then(Commands.literal("get")
                                .executes(ctx -> permGet(ctx.getSource()))
                                .then(Commands.argument("target", EntityArgument.entities())
                                        .executes(ctx -> permGetOne(ctx.getSource(),
                                                EntityArgument.getEntities(ctx, "target")))))
                        .then(Commands.literal("set")
                                .then(Commands.argument("target", EntityArgument.entities())
                                        .then(Commands.argument("type", StringArgumentType.word())
                                                .suggests(PERM_TYPES)
                                                .then(Commands.argument("allow", StringArgumentType.word())
                                                        .suggests(PERM_VALUES)
                                                        .executes(ctx -> permSet(ctx.getSource(),
                                                                EntityArgument.getEntities(ctx, "target"),
                                                                StringArgumentType.getString(ctx, "type"),
                                                                StringArgumentType.getString(ctx, "allow")))))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("target", EntityArgument.entities())
                                        .executes(ctx -> permRemove(ctx.getSource(),
                                                EntityArgument.getEntities(ctx, "target")))))
                        .then(Commands.literal("default")
                                .then(Commands.argument("type", StringArgumentType.word())
                                        .suggests(PERM_TYPES)
                                        .then(Commands.argument("allow", StringArgumentType.word())
                                                .suggests(PERM_VALUES)
                                                .executes(ctx -> permDefault(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "type"),
                                                        StringArgumentType.getString(ctx, "allow"))))))
                        .then(Commands.literal("op")
                                .then(Commands.argument("allow", StringArgumentType.word())
                                        .suggests(PERM_VALUES)
                                        .executes(ctx -> permOp(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "allow")))))
                        .then(Commands.literal("getop")
                                .executes(ctx -> permGetOp(ctx.getSource())))
                        // match（0.6.0Beta B3：战局内禁用权限的全局默认，九类）
                        .then(MatchPermissionCommand.globalNode()))
                // feature（2.1Alpha：禁用玩家全部 mod 功能，UI 恢复原版）
                .then(Commands.literal("feature")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("help").executes(ctx -> helpFeature(ctx.getSource())))
                        .then(Commands.literal("get")
                                .executes(ctx -> featureGet(ctx.getSource()))
                                .then(Commands.argument("target", EntityArgument.entities())
                                        .executes(ctx -> featureGetOne(ctx.getSource(),
                                                EntityArgument.getEntities(ctx, "target")))))
                        .then(Commands.literal("set")
                                .then(Commands.argument("target", EntityArgument.entities())
                                        .then(Commands.argument("allow", StringArgumentType.word())
                                                .suggests(PERM_VALUES)
                                                .executes(ctx -> featureSet(ctx.getSource(),
                                                        EntityArgument.getEntities(ctx, "target"),
                                                        StringArgumentType.getString(ctx, "allow")))))))
                // grid（格式背包配置：物品尺寸 + 快捷栏规则 + 物品类，2.0.2Alpha / 2.0.3Alpha）
                .then(Commands.literal("grid")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("help").executes(ctx -> helpGrid(ctx.getSource())))
                        .then(Commands.literal("list")
                                .executes(ctx -> gridList(ctx.getSource())))
                        .then(Commands.literal("size")
                                .then(Commands.argument("w", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 9))
                                        .then(Commands.argument("h", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 9))
                                                .executes(ctx -> gridSize(ctx.getSource(),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "w"),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "h"))))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("item_id", net.minecraft.commands.arguments.ResourceLocationArgument.id()).suggests(ITEM_IDS)
                                        .executes(ctx -> gridRemove(ctx.getSource(),
                                                net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "item_id").toString()))))
                        .then(Commands.literal("hotbar")
                                .then(Commands.argument("rules", StringArgumentType.greedyString())
                                        .executes(ctx -> gridHotbar(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "rules")))))
                        // 0.3.0Beta：容器显式注册（未注册的模组容器不再默认启用网格）
                        .then(Commands.literal("containers")
                                .executes(ctx -> gridContainers(ctx.getSource())))
                        .then(Commands.literal("register")
                                .then(Commands.argument("class_name", StringArgumentType.greedyString())
                                        .executes(ctx -> gridRegister(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "class_name")))))
                        .then(Commands.literal("unregister")
                                .then(Commands.argument("class_name", StringArgumentType.greedyString())
                                        .suggests(CONTAINER_NAMES)
                                        .executes(ctx -> gridUnregister(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "class_name")))))
                        // 2.0.6Alpha：类命令顶层别名（/dn grid setclass 与 /dn grid class setclass 等价）
                        // 0.5.1Beta：类名前移、物品 ID 可选（缺省用主手物品）
                        .then(Commands.literal("setclass")
                                .then(Commands.argument("name", StringArgumentType.word()).suggests(CLASS_NAMES)
                                        .executes(ctx -> gridSetClass(ctx.getSource(), null,
                                                StringArgumentType.getString(ctx, "name")))
                                        .then(Commands.argument("item_id", net.minecraft.commands.arguments.ResourceLocationArgument.id()).suggests(ITEM_IDS)
                                                .executes(ctx -> gridSetClass(ctx.getSource(),
                                                        net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "item_id").toString(),
                                                        StringArgumentType.getString(ctx, "name"))))))
                        .then(Commands.literal("unsetclass")
                                .executes(ctx -> gridUnsetClass(ctx.getSource(), null))
                                .then(Commands.argument("item_id", net.minecraft.commands.arguments.ResourceLocationArgument.id()).suggests(ITEM_IDS)
                                        .executes(ctx -> gridUnsetClass(ctx.getSource(),
                                                net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "item_id").toString()))))
                        .then(Commands.literal("class")
                                .then(Commands.literal("list")
                                        .executes(ctx -> gridClassList(ctx.getSource())))
                                .then(Commands.literal("set")
                                        .then(Commands.argument("name", StringArgumentType.word()).suggests(CLASS_NAMES)
                                                .then(Commands.argument("r", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 255))
                                                        .then(Commands.argument("g", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 255))
                                                                .then(Commands.argument("b", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 255))
                                                                        .executes(ctx -> gridClassSet(ctx.getSource(),
                                                                                StringArgumentType.getString(ctx, "name"),
                                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "r"),
                                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "g"),
                                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "b"), 255))
                                                                        .then(Commands.argument("a", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 255))
                                                                                .executes(ctx -> gridClassSet(ctx.getSource(),
                                                                                        StringArgumentType.getString(ctx, "name"),
                                                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "r"),
                                                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "g"),
                                                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "b"),
                                                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "a")))))))))
                                .then(Commands.literal("remove")
                                        .then(Commands.argument("name", StringArgumentType.word()).suggests(CLASS_NAMES)
                                                .executes(ctx -> gridClassRemove(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "name")))))
                                // 0.6.0Beta（W22 / 用户 m06309）：搜刮单格时长（与 /dn class search 等价）
                                .then(Commands.literal("search")
                                        .executes(ctx -> classSearchList(ctx.getSource()))
                                        .then(Commands.literal("time")
                                                .then(Commands.argument("name", StringArgumentType.word()).suggests(CLASS_NAMES)
                                                        .then(Commands.argument("seconds", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(
                                                                        com.deltanexus.system.grid.GridClassConfig.MIN_SEARCH_SECONDS,
                                                                        com.deltanexus.system.grid.GridClassConfig.MAX_SEARCH_SECONDS))
                                                                .executes(ctx -> classSearchTime(ctx.getSource(),
                                                                        StringArgumentType.getString(ctx, "name"),
                                                                        com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "seconds"))))))
                                        .then(Commands.literal("clear")
                                                .then(Commands.argument("name", StringArgumentType.word()).suggests(CLASS_NAMES)
                                                        .executes(ctx -> classSearchClear(ctx.getSource(),
                                                                StringArgumentType.getString(ctx, "name")))))
                                        .then(Commands.literal("default")
                                                .then(Commands.argument("seconds", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(
                                                                com.deltanexus.system.grid.GridClassConfig.MIN_SEARCH_SECONDS,
                                                                com.deltanexus.system.grid.GridClassConfig.MAX_SEARCH_SECONDS))
                                                        .executes(ctx -> classSearchDefault(ctx.getSource(),
                                                                com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "seconds")))))
                                        .then(Commands.literal("on").executes(ctx -> classSearchEnabled(ctx.getSource(), true)))
                                        .then(Commands.literal("off").executes(ctx -> classSearchEnabled(ctx.getSource(), false)))
                                        .then(Commands.literal("help").executes(ctx -> classSearchHelp(ctx.getSource()))))
                                .then(Commands.literal("setclass")
                                        .then(Commands.argument("name", StringArgumentType.word()).suggests(CLASS_NAMES)
                                                .executes(ctx -> gridSetClass(ctx.getSource(), null,
                                                        StringArgumentType.getString(ctx, "name")))
                                                .then(Commands.argument("item_id", net.minecraft.commands.arguments.ResourceLocationArgument.id()).suggests(ITEM_IDS)
                                                        .executes(ctx -> gridSetClass(ctx.getSource(),
                                                                net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "item_id").toString(),
                                                                StringArgumentType.getString(ctx, "name"))))))
                                .then(Commands.literal("unsetclass")
                                        .executes(ctx -> gridUnsetClass(ctx.getSource(), null))
                                        .then(Commands.argument("item_id", net.minecraft.commands.arguments.ResourceLocationArgument.id()).suggests(ITEM_IDS)
                                                .executes(ctx -> gridUnsetClass(ctx.getSource(),
                                                        net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "item_id").toString()))))))
                // class（2.0.7Alpha：物品「类」配置顶层指令，与 /dn grid class 等价）
                .then(Commands.literal("class")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("help").executes(ctx -> helpClass(ctx.getSource())))
                        .then(Commands.literal("list")
                                .executes(ctx -> gridClassList(ctx.getSource())))
                        .then(Commands.literal("set")
                                .then(Commands.argument("name", StringArgumentType.word()).suggests(CLASS_NAMES)
                                        .then(Commands.argument("r", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 255))
                                                .then(Commands.argument("g", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 255))
                                                        .then(Commands.argument("b", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 255))
                                                                .executes(ctx -> gridClassSet(ctx.getSource(),
                                                                        StringArgumentType.getString(ctx, "name"),
                                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "r"),
                                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "g"),
                                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "b"), 255))
                                                                .then(Commands.argument("a", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 255))
                                                                        .executes(ctx -> gridClassSet(ctx.getSource(),
                                                                                StringArgumentType.getString(ctx, "name"),
                                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "r"),
                                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "g"),
                                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "b"),
                                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "a")))))))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("name", StringArgumentType.word()).suggests(CLASS_NAMES)
                                        .executes(ctx -> gridClassRemove(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "name")))))
                        // 0.6.0Beta（W22 / 用户 m06309）：搜刮单格时长（类时长与默认时长的优先级可调）
                        .then(Commands.literal("search")
                                .executes(ctx -> classSearchList(ctx.getSource()))
                                .then(Commands.literal("time")
                                        .then(Commands.argument("name", StringArgumentType.word()).suggests(CLASS_NAMES)
                                                .then(Commands.argument("seconds", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(
                                                                com.deltanexus.system.grid.GridClassConfig.MIN_SEARCH_SECONDS,
                                                                com.deltanexus.system.grid.GridClassConfig.MAX_SEARCH_SECONDS))
                                                        .executes(ctx -> classSearchTime(ctx.getSource(),
                                                                StringArgumentType.getString(ctx, "name"),
                                                                com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "seconds"))))))
                                .then(Commands.literal("clear")
                                        .then(Commands.argument("name", StringArgumentType.word()).suggests(CLASS_NAMES)
                                                .executes(ctx -> classSearchClear(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "name")))))
                                .then(Commands.literal("default")
                                        .then(Commands.argument("seconds", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(
                                                        com.deltanexus.system.grid.GridClassConfig.MIN_SEARCH_SECONDS,
                                                        com.deltanexus.system.grid.GridClassConfig.MAX_SEARCH_SECONDS))
                                                .executes(ctx -> classSearchDefault(ctx.getSource(),
                                                        com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "seconds")))))
                                .then(Commands.literal("on").executes(ctx -> classSearchEnabled(ctx.getSource(), true)))
                                .then(Commands.literal("off").executes(ctx -> classSearchEnabled(ctx.getSource(), false)))
                                .then(Commands.literal("help").executes(ctx -> classSearchHelp(ctx.getSource())))
                                .then(Commands.literal("setclass")
                                        .then(Commands.argument("name", StringArgumentType.word()).suggests(CLASS_NAMES)
                                                .executes(ctx -> gridSetClass(ctx.getSource(), null,
                                                        StringArgumentType.getString(ctx, "name")))
                                                .then(Commands.argument("item_id", net.minecraft.commands.arguments.ResourceLocationArgument.id()).suggests(ITEM_IDS)
                                                        .executes(ctx -> gridSetClass(ctx.getSource(),
                                                                net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "item_id").toString(),
                                                                StringArgumentType.getString(ctx, "name"))))))
                                .then(Commands.literal("unsetclass")
                                        .executes(ctx -> gridUnsetClass(ctx.getSource(), null))
                                        .then(Commands.argument("item_id", net.minecraft.commands.arguments.ResourceLocationArgument.id()).suggests(ITEM_IDS)
                                                .executes(ctx -> gridUnsetClass(ctx.getSource(),
                                                        net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "item_id").toString())))))
                        .then(Commands.literal("setclass")
                                .then(Commands.argument("name", StringArgumentType.word()).suggests(CLASS_NAMES)
                                        .executes(ctx -> gridSetClass(ctx.getSource(), null,
                                                StringArgumentType.getString(ctx, "name")))
                                        .then(Commands.argument("item_id", net.minecraft.commands.arguments.ResourceLocationArgument.id()).suggests(ITEM_IDS)
                                                .executes(ctx -> gridSetClass(ctx.getSource(),
                                                        net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "item_id").toString(),
                                                        StringArgumentType.getString(ctx, "name"))))))
                        .then(Commands.literal("unsetclass")
                                .executes(ctx -> gridUnsetClass(ctx.getSource(), null))
                                .then(Commands.argument("item_id", net.minecraft.commands.arguments.ResourceLocationArgument.id()).suggests(ITEM_IDS)
                                        .executes(ctx -> gridUnsetClass(ctx.getSource(),
                                                net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "item_id").toString())))))
                // trade（0.2.0Beta：交易行管理：分类/商品/价格/上下限/补货/外部源）
                .then(TradeAdminHandler.tradeNode().requires(s -> s.hasPermission(2)))
                // gear（0.5.0Beta：格子背包装备登记/穿戴/打开）
                .then(GearCommand.gearNode().requires(s -> s.hasPermission(2)))
                // lore（0.5.1Beta：全局 lore 规则管理，P8）
                .then(LoreCommand.loreNode().requires(s -> s.hasPermission(2)))
                // world（0.6.0Beta：按维度的功能开关，模块七）
                .then(com.deltanexus.system.match.worldrule.WorldRuleCommand.worldNode()
                        .requires(s -> s.hasPermission(2)))
                // raid（W12：搜打撤独立根节点；管理子命令 OP2，撤离点管理在 /dn raid extract ...）
                // help 叶子由 CommandDN 补挂（W14：该组此前没有 help）
                .then(MatchCommand.raidNode()
                        .then(Commands.literal("help").executes(ctx -> helpModule(ctx.getSource(), "raid"))))
                // loot（0.6.0Beta：战利品表管理，模块三 W5-A）
                .then(com.deltanexus.system.server.LootCommand.lootNode()
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("help").executes(ctx -> helpModule(ctx.getSource(), "loot"))))
                // door（0.6.0Beta B2：门禁——受管门坐标表 + 卡定义 + 发卡）
                .then(com.deltanexus.system.door.DoorCommand.doorNode()
                        .requires(s -> s.hasPermission(2)))
                // dfs（0.6.0Beta：DFS 改枪台兑换比 + 兑换上下限，改完立刻生效）
                .then(com.deltanexus.system.compat.dfs.DfsWorkbenchCommand.dfsNode()
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("help").executes(ctx -> helpModule(ctx.getSource(), "dfs"))))
                // botpreset（B14-B 用户 m21880：人机预设管理——list / info / create / remove /
                // character / count / weight / difficulty / name；只在装了 DFS 时能真造出人机，
                // 但预设本身随时可改，所以不在这里判 DFS 是否加载）
                .then(com.deltanexus.system.match.bot.BotPresetCommand.botPresetNode())
                // spawner（0.6.0Beta B5：刷兵独立运行入口——list / info / run / dry-run / log）
                .then(com.deltanexus.system.spawner.SpawnerCommand.spawnerNode()
                        .requires(s -> s.hasPermission(2)))
                // tool（W7 收尾：配置辅助物品——撤离点/战局出生点/炸弹安放点/刷兵点标记棒）
                // toolNode 在 system/tool 包内（本任务只读该包），help 叶子在 CommandDN 侧补挂
                .then(com.deltanexus.system.tool.ToolCommand.toolNode()
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("help").executes(ctx -> helpModule(ctx.getSource(), "tool"))))
                // migrate（0.6.0Beta：旧扁平配置迁移，W6-D）
                .then(com.deltanexus.system.server.MigrateCommand.migrateNode()
                        .requires(s -> s.hasPermission(2)))
                // help（总览；分组帮助用 /dn help <模块>，单指令详情用 /dn <指令> help）
                .then(Commands.literal("help")
                        .executes(ctx -> help(ctx.getSource()))
                        .then(Commands.argument("module", StringArgumentType.word())
                                .suggests(HELP_MODULES)
                                .executes(ctx -> helpModule(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "module"))))));

        // B8-2（用户 m03783）：给全部管理指令挂一个 /dn admin 镜像入口。
        // 做法是 redirect——不是复制一份节点树，所以两边永远同步，改一处两边都变。
        // 旧路径（/dn raid、/dn warehouse ...）照旧可用，文档与既有习惯不受影响；
        // admin 只是让「我要改配置」这件事有一个语义明确的落脚点。
        attachAdminMirror(dispatcher);
    }

    /**
     * 把管理类顶层指令镜像到 {@code /dn admin <同名>} 下（B8-2）。
     *
     * <p>为什么用 {@code redirect} 而不是重建节点：Brigadier 的 {@code redirect} 在解析时直接跳到目标
     * 节点，命令实现、补全、权限判定全部沿用原节点——加一条镜像不会产生「两份逻辑漂移」的风险。</p>
     *
     * <p>为什么不把旧节点摘掉：{@code CommandNode#children} 是私有 final Map，没有 remove API
     * （已用 {@code javap} 核实），注册后无法移除节点。所以「旧路径保留但不出现在总览里」是唯一
     * 低风险形态——总览（{@code msg.dn.help}）只讲主入口与分组，旧名仍可用但不主动引导。</p>
     */
    private static void attachAdminMirror(CommandDispatcher<CommandSourceStack> dispatcher) {
        com.mojang.brigadier.tree.CommandNode<CommandSourceStack> dn = dispatcher.getRoot().getChild("dn");
        if (dn == null) {
            return;
        }
        com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> admin =
                Commands.literal("admin");
        int mirrored = 0;
        for (String name : ADMIN_MIRROR) {
            com.mojang.brigadier.tree.CommandNode<CommandSourceStack> target = dn.getChild(name);
            if (target == null) {
                // 目标不存在就跳过：镜像表允许比实际节点多，少一条不会让整棵树注册失败
                continue;
            }
            admin.then(Commands.literal(name).redirect(target));
            mirrored++;
        }
        if (mirrored > 0) {
            dn.addChild(admin.build());
        }
    }

    /** 允许被 {@code /dn admin} 镜像的管理类指令名（顺序即补全顺序）。 */
    private static final String[] ADMIN_MIRROR = {
            "open", "setting", "warehouse", "info", "workbench", "recipe", "tree", "data",
            "safe", "perm", "feature", "grid", "class", "trade", "gear", "lore",
            "world", "raid", "loot", "door", "dfs", "botpreset", "spawner", "tool",
            "migrate", "reload", "export",
    };

    private static int openWarehouse(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ManufacturingService.openWarehouse(player);
        return 1;
    }

    /** 打开特勤处（2.0.2Alpha：仓库/安全箱升级独立界面）。 */
    private static int openSpecialOps(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ManufacturingService.openSpecialOps(player);
        return 1;
    }

    private static int openManufacture(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        // 直接打开工作台总览（与 G 键一致，无单独工作台界面参数）
        ManufacturingService.openWorkbenchOverview(player);
        return 1;
    }

    /** 打开交易行（0.2.0Beta）：服务端权限校验 + 目录下发 + OpenScreen。 */
    private static int openTrade(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        TradeService.open(player);
        return 1;
    }

    private static int reload(CommandSourceStack source) {
        // W14（A4）：统一热重载入口，与 Web 顶栏「重载配置」共用 DnReloadService.reloadAll
        DnReloadService.Result result = DnReloadService.reloadAll(source.getServer());
        source.sendSuccess(() -> Component.translatable("msg.dn.reload.done",
                result.recipes(), result.maxLevel(), result.workbenches()), true);
        // 检测机制：外部修改升级树后重载，解锁容量超过当前行数容量时自动扩容并同步在线玩家
        if (result.rowsExpanded()) {
            source.sendSuccess(() -> Component.translatable("msg.dn.tree.rows_expanded",
                    UpgradeConfig.get().maxUnlockSlots(), ModConfig.warehouseRows(),
                    ModConfig.warehouseRows() * WarehouseMenu.WAREHOUSE_COLS), true);
        }
        return 1;
    }

    private static int export(CommandSourceStack source) {
        RecipeCache.get().exportBackup();
        source.sendSuccess(() -> Component.translatable("msg.dn.export.done"), true);
        return 1;
    }

    // ------------------------------------------------------------------
    // 配置专用子命令（任务二：替代 /dn config，按功能分组、热加载生效）
    // ------------------------------------------------------------------

    private static int speed(CommandSourceStack source, double multiplier) {
        ModConfig.TIME_MULTIPLIER.set(multiplier);
        ModConfig.SERVER_SPEC.save();
        source.sendSuccess(() -> Component.translatable("msg.dn.config.set",
                Component.translatable("gui.dn.config.speed").getString(), multiplier), true);
        return 1;
    }

    private static int queue(CommandSourceStack source, int size) {
        ModConfig.MAX_QUEUE_SIZE.set(size);
        ModConfig.SERVER_SPEC.save();
        source.sendSuccess(() -> Component.translatable("msg.dn.config.set",
                Component.translatable("gui.dn.config.queue").getString(), size), true);
        return 1;
    }

    private static int currencyScoreboard(CommandSourceStack source, String objective) {
        ModConfig.CURRENCY_TYPE.set("scoreboard");
        ModConfig.CURRENCY_SCOREBOARD.set(objective.trim());
        ModConfig.SERVER_SPEC.save();
        source.sendSuccess(() -> Component.translatable("msg.dn.config.set",
                Component.translatable("gui.dn.config.currency").getString(), "scoreboard:" + objective.trim()), true);
        return 1;
    }

    private static int currencyVault(CommandSourceStack source) {
        boolean api = CurrencyManager.isVaultApiPresent();
        boolean provider = CurrencyManager.isVaultAvailable();
        DeltaNexus.LOGGER.info("[DN] Vault 检测结果: API={}, 经济提供者={}", api, provider);
        if (!provider) {
            // 区分两类故障：Vault 未安装 / 已装但无经济插件提供者
            source.sendFailure(Component.translatable(api
                    ? "msg.dn.config.vault_no_provider" : "msg.dn.config.vault_missing"));
            return 0;
        }
        ModConfig.CURRENCY_TYPE.set("vault");
        ModConfig.SERVER_SPEC.save();
        source.sendSuccess(() -> Component.translatable("msg.dn.config.set",
                Component.translatable("gui.dn.config.currency").getString(), "vault"), true);
        return 1;
    }

    /** 切换为 PlayerPoints 点券货币（需已安装 PlayerPoints，与 WarZDM 点券同源）。 */
    private static int currencyPlayerPoints(CommandSourceStack source) {
        if (!CurrencyManager.isPlayerPointsAvailable()) {
            source.sendFailure(Component.translatable("msg.dn.config.playerpoints_missing"));
            return 0;
        }
        ModConfig.CURRENCY_TYPE.set("playerpoints");
        ModConfig.SERVER_SPEC.save();
        source.sendSuccess(() -> Component.translatable("msg.dn.config.set",
                Component.translatable("gui.dn.config.currency").getString(), "playerpoints"), true);
        return 1;
    }

    /** 切换为模组内置 N币（余额存当前存档，无外部插件依赖）。 */
    private static int currencyNexus(CommandSourceStack source) {
        if (!InternalEconomy.isReady()) {
            InternalEconomy.ensureReady(source.getServer());
        }
        ModConfig.CURRENCY_TYPE.set(InternalEconomy.CURRENCY_ID);
        ModConfig.SERVER_SPEC.save();
        source.sendSuccess(() -> Component.translatable("msg.dn.config.set",
                Component.translatable("gui.dn.config.currency").getString(), InternalEconomy.CURRENCY_ID), true);
        return 1;
    }

    // ------------------------------------------------------------------
    // 模组内置 N币（/dn econ）
    // ------------------------------------------------------------------

    private static int econHelp(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.econ.help"), false);
        return 1;
    }

    /** /dn econ：查看自己的 N币 余额。 */
    private static int econSelf(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable("msg.dn.econ.player_required"));
            return 0;
        }
        return econGet(source, player, true);
    }

    /** /dn econ get <玩家>：查他人余额需 OP2，查自己不需要。 */
    private static int econGetAdmin(CommandSourceStack source, ServerPlayer target) {
        ServerPlayer self = source.getPlayer();
        boolean isSelf = self != null && self.getUUID().equals(target.getUUID());
        if (!isSelf && !source.hasPermission(2)) {
            source.sendFailure(Component.translatable("msg.dn.econ.no_permission"));
            return 0;
        }
        return econGet(source, target, isSelf);
    }

    private static int econGet(CommandSourceStack source, ServerPlayer target, boolean self) {
        if (!InternalEconomy.isReady()) {
            source.sendFailure(Component.translatable("msg.dn.econ.not_ready"));
            return 0;
        }
        long balance = InternalEconomy.get(target.getUUID());
        if (self) {
            source.sendSuccess(() -> Component.translatable("msg.dn.econ.self", balance), false);
        } else {
            source.sendSuccess(() -> Component.translatable("msg.dn.econ.balance",
                    target.getGameProfile().getName(), balance), false);
        }
        return 1;
    }

    private static int econGive(CommandSourceStack source, ServerPlayer target, long amount) {
        if (!InternalEconomy.isReady()) {
            source.sendFailure(Component.translatable("msg.dn.econ.not_ready"));
            return 0;
        }
        if (!InternalEconomy.add(target.getUUID(), amount)) {
            source.sendFailure(Component.translatable("msg.dn.econ.failed"));
            return 0;
        }
        long now = InternalEconomy.get(target.getUUID());
        source.sendSuccess(() -> Component.translatable("msg.dn.econ.give",
                target.getGameProfile().getName(), amount, now), true);
        if (source.getPlayer() == null || !source.getPlayer().getUUID().equals(target.getUUID())) {
            ServerFeedback.hotbar(target, "msg.dn.econ.received", amount, now);
        }
        return 1;
    }

    private static int econTake(CommandSourceStack source, ServerPlayer target, long amount) {
        if (!InternalEconomy.isReady()) {
            source.sendFailure(Component.translatable("msg.dn.econ.not_ready"));
            return 0;
        }
        if (!InternalEconomy.subtract(target.getUUID(), amount)) {
            source.sendFailure(Component.translatable("msg.dn.econ.failed"));
            return 0;
        }
        long now = InternalEconomy.get(target.getUUID());
        source.sendSuccess(() -> Component.translatable("msg.dn.econ.take",
                target.getGameProfile().getName(), amount, now), true);
        if (source.getPlayer() == null || !source.getPlayer().getUUID().equals(target.getUUID())) {
            ServerFeedback.hotbar(target, "msg.dn.econ.taken", amount, now);
        }
        return 1;
    }

    private static int econSet(CommandSourceStack source, ServerPlayer target, long amount) {
        if (!InternalEconomy.isReady()) {
            source.sendFailure(Component.translatable("msg.dn.econ.not_ready"));
            return 0;
        }
        if (!InternalEconomy.set(target.getUUID(), amount)) {
            source.sendFailure(Component.translatable("msg.dn.econ.failed"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.econ.set",
                target.getGameProfile().getName(), amount), true);
        return 1;
    }

    private static int econPay(CommandSourceStack source, ServerPlayer target, long amount) {
        ServerPlayer self = source.getPlayer();
        if (self == null) {
            source.sendFailure(Component.translatable("msg.dn.econ.player_required"));
            return 0;
        }
        if (self.getUUID().equals(target.getUUID())) {
            source.sendFailure(Component.translatable("msg.dn.econ.pay_self"));
            return 0;
        }
        if (!InternalEconomy.isReady()) {
            source.sendFailure(Component.translatable("msg.dn.econ.not_ready"));
            return 0;
        }
        if (!InternalEconomy.transfer(self.getUUID(), target.getUUID(), amount)) {
            source.sendFailure(Component.translatable("msg.dn.econ.pay_insufficient"));
            return 0;
        }
        long selfNow = InternalEconomy.get(self.getUUID());
        long targetNow = InternalEconomy.get(target.getUUID());
        source.sendSuccess(() -> Component.translatable("msg.dn.econ.pay",
                target.getGameProfile().getName(), amount, selfNow), false);
        ServerFeedback.hotbar(target, "msg.dn.econ.pay_received",
                self.getGameProfile().getName(), amount, targetNow);
        return 1;
    }

    private static int whRows(CommandSourceStack source, int rows) {
        ModConfig.WAREHOUSE_ROWS.set(rows);
        ModConfig.SERVER_SPEC.save();
        // 检测机制：行数低于升级树所需容量时自动扩容，以树的需求为准
        boolean expanded = ManufacturingService.autoExpandRows();
        // 行数变更立即生效：在线玩家容量扩容 + 同步包重发（打开中的仓库界面刷新滚动范围）
        ManufacturingService.applyRowsToOnline(source.getServer());
        if (expanded) {
            source.sendSuccess(() -> Component.translatable("msg.dn.tree.rows_expanded",
                    UpgradeConfig.get().maxUnlockSlots(), ModConfig.warehouseRows(),
                    ModConfig.warehouseRows() * WarehouseMenu.WAREHOUSE_COLS), true);
            return 1;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.config.set",
                Component.translatable("gui.dn.config.wh_rows").getString(), rows), true);
        return 1;
    }

    private static int whSlots(CommandSourceStack source, int baseSlots) {
        ModConfig.BASE_SLOTS.set(baseSlots);
        ModConfig.SERVER_SPEC.save();
        source.sendSuccess(() -> Component.translatable("msg.dn.config.set",
                Component.translatable("gui.dn.config.wh_slots").getString(), baseSlots), true);
        return 1;
    }

    /** 制造计时模式切换（离线/在线）。 */
    private static int mode(CommandSourceStack source, String mode) {
        ModConfig.MANUFACTURE_MODE.set(mode);
        ModConfig.SERVER_SPEC.save();
        source.sendSuccess(() -> Component.translatable("msg.dn.config.set",
                Component.translatable("gui.dn.config.mode").getString(),
                Component.translatable("gui.dn.config.mode_" + mode).getString()), true);
        return 1;
    }

    /**
     * 查看当前全部配置（2.0.7Alpha 分节排版：全局/仓库/安全箱/权限/格式背包/其他）。
     * 与旧版单行堆积不同，逐项分行 + 着色，管理员一眼可读；全部文案走 lang 键，按玩家语言显示。
     */
    private static int info(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.info.header"), false);

        // 全局设置
        source.sendSuccess(() -> Component.translatable("msg.dn.info.section.global"), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.info.global",
                ModConfig.timeMultiplier(),
                ModConfig.maxQueueSize(),
                Component.translatable(ModConfig.onlineMode()
                        ? "msg.dn.info.mode.online" : "msg.dn.info.mode.offline")), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.info.currency", currencySummary()), false);

        // 仓库
        source.sendSuccess(() -> Component.translatable("msg.dn.info.section.warehouse"), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.info.warehouse",
                UpgradeConfig.get().maxLevel(),
                ModConfig.warehouseRows(),
                ModConfig.baseSlots(),
                ModConfig.warehouseRows() * 9), false);

        // 安全箱
        source.sendSuccess(() -> Component.translatable("msg.dn.info.section.safebox"), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.info.safebox",
                ModConfig.safeBoxWidth(),
                ModConfig.safeBoxHeight(),
                UpgradeConfig.get().safeMaxLevel(),
                com.deltanexus.system.config.SafeBoxRestrictions.size()), false);

        // 权限
        source.sendSuccess(() -> Component.translatable("msg.dn.info.section.perm"), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.info.perm",
                yesNoText(PermissionManager.opExempt()),
                boolText(PermissionManager.defaultWarehouse()),
                boolText(PermissionManager.defaultWorkbench()),
                boolText(PermissionManager.defaultSpecial()),
                boolText(PermissionManager.defaultSafeBox())), false);

        // 格式背包
        source.sendSuccess(() -> Component.translatable("msg.dn.info.section.grid"), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.info.grid",
                String.join(",", com.deltanexus.system.grid.GridConfig.rules()),
                com.deltanexus.system.grid.ItemSizeConfig.allCustom().size(),
                com.deltanexus.system.grid.GridClassConfig.allClasses().size(),
                com.deltanexus.system.grid.GridClassConfig.allItemClasses().size()), false);

        // 其他
        source.sendSuccess(() -> Component.translatable("msg.dn.info.section.other"), false);
        int online = source.getServer() != null ? source.getServer().getPlayerList().getPlayers().size() : 0;
        source.sendSuccess(() -> Component.translatable("msg.dn.info.other", online, modVersion()), false);
        return 1;
    }

    /** 允许 / 拒绝的本地化文本（信息总览用）。 */
    private static Component boolText(boolean value) {
        return Component.translatable(value ? "msg.dn.info.allow" : "msg.dn.info.deny");
    }

    /** 是 / 否的本地化文本（信息总览用）。 */
    private static Component yesNoText(boolean value) {
        return Component.translatable(value ? "msg.dn.info.yes" : "msg.dn.info.no");
    }

    /** 货币类型摘要（含可用性自诊断）。 */
    private static Component currencySummary() {
        String type = ModConfig.currencyType();
        switch (type) {
            case "vault" -> {
                return CurrencyManager.isVaultAvailable()
                        ? Component.translatable("msg.dn.info.currency.vault.ok")
                        : (CurrencyManager.isVaultApiPresent()
                                ? Component.translatable("msg.dn.info.currency.vault.no_provider")
                                : Component.translatable("msg.dn.info.currency.vault.no_api"));
            }
            case "playerpoints" -> {
                return CurrencyManager.isPlayerPointsAvailable()
                        ? Component.translatable("msg.dn.info.currency.playerpoints.ok")
                        : Component.translatable("msg.dn.info.currency.playerpoints.unavailable");
            }
            case "scoreboard" -> {
                return Component.translatable("msg.dn.info.currency.scoreboard", ModConfig.currencyScoreboard());
            }
            case InternalEconomy.CURRENCY_ID -> {
                return InternalEconomy.isReady()
                        ? Component.translatable("msg.dn.info.currency.nexus.ready")
                        : Component.translatable("msg.dn.info.currency.nexus.not_ready");
            }
            default -> {
                return Component.translatable("msg.dn.info.currency.scoreboard", ModConfig.currencyScoreboard());
            }
        }
    }

    /** 实际模组版本（读取 mods.toml，而非硬编码）。 */
    private static String modVersion() {
        return net.minecraftforge.fml.ModList.get().getModContainerById(DeltaNexus.MODID)
                .map(c -> c.getModInfo().getVersion().toString())
                .orElse("?");
    }

    // ------------------------------------------------------------------
    // 工作台管理
    // ------------------------------------------------------------------

    private static int workbenchList(CommandSourceStack source) {
        StringBuilder sb = new StringBuilder();
        for (WorkbenchRegistry.Workbench wb : WorkbenchRegistry.get().all()) {
            sb.append(wb.id).append("=").append(wb.display).append("(").append(wb.recipesDir).append(") ");
        }
        source.sendSuccess(() -> Component.literal(
                Component.translatable("msg.dn.workbench.list", WorkbenchRegistry.get().size()).getString()
                        + " " + sb), true);
        return 1;
    }

    private static int workbenchAdd(CommandSourceStack source, String id, String display) {
        String lowerId = id.toLowerCase(Locale.ROOT);
        if (WorkbenchRegistry.get().exists(lowerId)) {
            source.sendFailure(Component.translatable("msg.dn.workbench.exists", lowerId));
            return 0;
        }
        WorkbenchRegistry.get().add(new WorkbenchRegistry.Workbench(lowerId, display, lowerId));
        JsonConfigWriterSave();
        try {
            java.nio.file.Files.createDirectories(RecipeCache.get().recipesDir().resolve(lowerId));
        } catch (Exception ignored) {
        }
        RecipeCache.get().reload();
        source.sendSuccess(() -> Component.translatable("msg.dn.workbench.added", lowerId, display, lowerId), true);
        return 1;
    }

    private static int workbenchRemove(CommandSourceStack source, String id) {
        String lowerId = id.toLowerCase(Locale.ROOT);
        WorkbenchRegistry.Workbench removed = WorkbenchRegistry.get().remove(lowerId);
        if (removed == null) {
            source.sendFailure(Component.translatable("msg.dn.workbench.not_found", lowerId));
            return 0;
        }
        JsonConfigWriterSave();
        source.sendSuccess(() -> Component.translatable("msg.dn.workbench.removed", lowerId), true);
        return 1;
    }

    private static int workbenchRename(CommandSourceStack source, String id, String display) {
        String lowerId = id.toLowerCase(Locale.ROOT);
        WorkbenchRegistry.Workbench wb = WorkbenchRegistry.get().getById(lowerId);
        if (wb == null) {
            source.sendFailure(Component.translatable("msg.dn.workbench.not_found", lowerId));
            return 0;
        }
        wb.display = display;
        JsonConfigWriterSave();
        source.sendSuccess(() -> Component.translatable("msg.dn.workbench.renamed", lowerId, display), true);
        return 1;
    }

    private static void JsonConfigWriterSave() {
        com.deltanexus.system.config.JsonConfigWriter.saveJsonDebounced(
                WorkbenchRegistry.get().path(), WorkbenchRegistry.get().toJson(), ModConfig.saveDebounceMs());
    }

    // ------------------------------------------------------------------
    // 配方管理（指令化，替代原配方编辑 UI）
    // ------------------------------------------------------------------

    private static int recipeList(CommandSourceStack source, String workbenchId) {
        WorkbenchRegistry.Workbench wb = WorkbenchRegistry.get().getById(workbenchId.toLowerCase(Locale.ROOT));
        if (wb == null) {
            source.sendFailure(Component.translatable("msg.dn.workbench.not_found", workbenchId));
            return 0;
        }
        StringBuilder sb = new StringBuilder();
        for (Recipe r : RecipeCache.get().getByWorkbench(wb.id)) {
            sb.append(r.displayName());
            if (!r.displayName().equals(r.recipeId)) {
                sb.append("[").append(r.recipeId).append("]");
            }
            sb.append("(").append(r.baseDuration).append("s) ");
        }
        source.sendSuccess(() -> Component.literal(
                Component.translatable("msg.dn.recipe.list", wb.display, RecipeCache.get().getByWorkbench(wb.id).size()).getString()
                        + " " + sb), true);
        return 1;
    }

    private static int recipeGet(CommandSourceStack source, String recipeId) {
        Recipe r = RecipeCache.get().get(recipeId);
        if (r == null) {
            source.sendFailure(Component.translatable("msg.dn.recipe.not_found"));
            return 0;
        }
        StringBuilder sb = new StringBuilder("§e=== 配方 ").append(r.recipeId).append(" ===§r\n");
        if (!r.displayName().equals(r.recipeId)) {
            sb.append("§a显示名§r: ").append(r.displayName()).append("\n");
        }
        sb.append("§a工作台§r: ").append(r.workbenchId()).append("\n");
        sb.append("§a等级§r: ").append(r.requiredLevel)
                .append(" | §a耗时§r: ").append(r.baseDuration).append("s")
                .append(" | §a并行§r: ").append(r.maxParallel).append("\n");
        sb.append("§a原料§r: ");
        if (r.input.isEmpty()) {
            sb.append("空，用 addinput 补充");
        } else {
            for (int i = 0; i < r.input.size(); i++) {
                Recipe.Ingredient ing = r.input.get(i);
                if (i > 0) sb.append(", ");
                sb.append("[").append(i).append("] ").append(ing.item).append("x").append(ing.count);
                if (!ing.nbt.isBlank()) sb.append("(NBT:").append(ing.matchMode.key).append(")");
            }
        }
        sb.append("\n§a产物§r: ");
        if (r.output.isEmpty()) {
            sb.append("空，用 addoutput 补充");
        } else {
            for (int i = 0; i < r.output.size(); i++) {
                Recipe.Output out = r.output.get(i);
                if (i > 0) sb.append(", ");
                sb.append("[").append(i).append("] ").append(out.item).append("x").append(out.count);
                if (!out.nbt.isBlank()) sb.append("(+NBT)");
            }
        }
        source.sendSuccess(() -> Component.literal(sb.toString()), false);
        return 1;
    }

    /** 创建空配方骨架（无需 JSON，后续用 addinput/addoutput 补充原料产物）。 */
    private static int recipeAdd(CommandSourceStack source, String workbenchId, String recipeId) {
        try {
            ManufacturingService.createRecipe(workbenchId, recipeId);
            source.sendSuccess(() -> Component.translatable("msg.dn.recipe.saved", recipeId), true);
            return 1;
        } catch (IllegalArgumentException e) {
            source.sendFailure(Component.translatable("msg.dn.workbench.not_found", workbenchId));
            return 0;
        }
    }

    private static int recipeRemove(CommandSourceStack source, String recipeId) {
        if (!ManufacturingService.removeRecipe(recipeId)) {
            source.sendFailure(Component.translatable("msg.dn.recipe.not_found"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.recipe.removed", recipeId), true);
        return 1;
    }

    /** 设置配方显示名（/dn recipe rename <id> <显示名>；未设置时界面回退显示 recipeId）。 */
    private static int recipeRename(CommandSourceStack source, String recipeId, String display) {
        Recipe r = RecipeCache.get().get(recipeId);
        if (r == null) {
            source.sendFailure(Component.translatable("msg.dn.recipe.not_found"));
            return 0;
        }
        r.displayName = display;
        RecipeCache.get().saveSingleRecipe(r);
        source.sendSuccess(() -> Component.translatable("msg.dn.recipe.renamed", recipeId, display), true);
        return 1;
    }

    /** 主手物品（含 NBT）添加为配方原料。 */
    private static int recipeAddInput(CommandSourceStack source, String recipeId) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        net.minecraft.server.level.ServerPlayer player = source.getPlayerOrException();
        if (!ManufacturingService.addRecipeInput(player, recipeId)) {
            source.sendFailure(Component.translatable("msg.dn.recipe.add_input_failed", recipeId));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.recipe.add_input_ok", recipeId), true);
        return 1;
    }

    /** 主手物品（含 NBT）添加为配方产物。 */
    private static int recipeAddOutput(CommandSourceStack source, String recipeId) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        net.minecraft.server.level.ServerPlayer player = source.getPlayerOrException();
        if (!ManufacturingService.addRecipeOutput(player, recipeId)) {
            source.sendFailure(Component.translatable("msg.dn.recipe.add_output_failed", recipeId));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.recipe.add_output_ok", recipeId), true);
        return 1;
    }

    /** 删除配方原料（按索引）。 */
    private static int recipeDelInput(CommandSourceStack source, String recipeId, int index) {
        if (!ManufacturingService.removeRecipeInput(recipeId, index)) {
            source.sendFailure(Component.translatable("msg.dn.recipe.del_failed", recipeId, index));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.recipe.del_input_ok", recipeId, index), true);
        return 1;
    }

    /** 删除配方产物（按索引）。 */
    private static int recipeDelOutput(CommandSourceStack source, String recipeId, int index) {
        if (!ManufacturingService.removeRecipeOutput(recipeId, index)) {
            source.sendFailure(Component.translatable("msg.dn.recipe.del_failed", recipeId, index));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.recipe.del_output_ok", recipeId, index), true);
        return 1;
    }

    /** 修改配方原料数量（按索引，1.0.4）。 */
    private static int recipeSetInput(CommandSourceStack source, String recipeId, int index, int count) {
        if (!ManufacturingService.setRecipeInputCount(recipeId, index, count)) {
            source.sendFailure(Component.translatable("msg.dn.recipe.set_failed", recipeId, index));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.recipe.set_input_ok", recipeId, index, count), true);
        return 1;
    }

    /** 修改配方产物数量（按索引，1.0.4）。 */
    private static int recipeSetOutput(CommandSourceStack source, String recipeId, int index, int count) {
        if (!ManufacturingService.setRecipeOutputCount(recipeId, index, count)) {
            source.sendFailure(Component.translatable("msg.dn.recipe.set_failed", recipeId, index));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.recipe.set_output_ok", recipeId, index, count), true);
        return 1;
    }

    /** 设置配方基础耗时（秒）。 */
    private static int recipeTime(CommandSourceStack source, String recipeId, int seconds) {
        if (!ManufacturingService.setRecipeTime(recipeId, seconds)) {
            source.sendFailure(Component.translatable("msg.dn.recipe.not_found"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.recipe.time_set", recipeId, seconds), true);
        return 1;
    }

    /** 设置配方所需仓库等级。 */
    private static int recipeLevel(CommandSourceStack source, String recipeId, int level) {
        if (!ManufacturingService.setRecipeLevel(recipeId, level)) {
            source.sendFailure(Component.translatable("msg.dn.recipe.not_found"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.recipe.level_set", recipeId, level), true);
        return 1;
    }

    /** 设置配方同时制作上限。 */
    private static int recipeParallel(CommandSourceStack source, String recipeId, int limit) {
        if (!ManufacturingService.setRecipeParallel(recipeId, limit)) {
            source.sendFailure(Component.translatable("msg.dn.recipe.not_found"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.recipe.parallel_set", recipeId, limit), true);
        return 1;
    }

    // ------------------------------------------------------------------
    // 升级树管理（指令化，替代原升级编辑 UI）
    // ------------------------------------------------------------------

    /**
     * 把一组升级所需材料追加为一行文本（` | 材料: [0] id xN(NBT:matchMode), ...`）。
     * 无材料时不追加任何内容；升级树与安全箱升级树共用此渲染。
     */
    private static void appendMaterials(StringBuilder sb, java.util.List<UpgradeConfig.RequiredItem> requiredItems) {
        if (requiredItems.isEmpty()) return;
        sb.append(" | 材料: ");
        for (int i = 0; i < requiredItems.size(); i++) {
            if (i > 0) sb.append(", ");
            UpgradeConfig.RequiredItem req = requiredItems.get(i);
            sb.append("[").append(i).append("] ").append(req.item).append("x").append(req.count);
            if (!req.nbt.isBlank()) sb.append("(NBT:").append(req.matchMode.key).append(")");
        }
    }

    /**
     * 材料增删改的统一收尾：操作失败发 {@code failKey} 并返回 0，成功发 {@code okKey} 热栏提示并返回 1。
     * 升级树与安全箱升级树的失败键共用（{@code msg.dn.tree.*_failed}），成功键各自独立。
     */
    private static int materialOp(CommandSourceStack source, boolean ok, String failKey, String okKey, Object... args) {
        if (!ok) {
            source.sendFailure(Component.translatable(failKey, args));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(okKey, args), true);
        return 1;
    }

    private static int treeGet(CommandSourceStack source) {
        java.util.List<UpgradeConfig.UpgradeLevel> list = UpgradeConfig.get().all();
        if (list.isEmpty()) {
            source.sendSuccess(() -> Component.literal("§e升级树为空"), false);
            return 1;
        }
        StringBuilder sb = new StringBuilder("§e=== 升级树 ===§r\n");
        for (UpgradeConfig.UpgradeLevel u : list) {
            sb.append("§aLv").append(u.level).append("§r: 费用 ").append(u.costMoney)
                    .append(" | 解锁槽位 ").append(u.unlockSlots);
            appendMaterials(sb, u.requiredItems);
            sb.append("\n");
        }
        source.sendSuccess(() -> Component.literal(sb.toString().trim()), false);
        return 1;
    }

    /** 添加空等级节点（后续用 cost/slots/additem 补充）。 */
    private static int treeAdd(CommandSourceStack source, int level) {
        UpgradeConfig.get().getOrCreate(level);
        UpgradeConfig.get().saveNow();
        source.sendSuccess(() -> Component.translatable("msg.dn.tree.added", level), true);
        return 1;
    }

    /** 设置升级等级费用。 */
    private static int treeCost(CommandSourceStack source, int level, int cost) {
        ManufacturingService.setTreeCost(level, cost);
        source.sendSuccess(() -> Component.translatable("msg.dn.tree.cost_set", level, cost), true);
        return 1;
    }

    /** 设置升级解锁槽位数（超过当前容量时自动扩容行数并同步在线玩家）。 */
    private static int treeSlots(CommandSourceStack source, int level, int slots) {
        ManufacturingService.setTreeSlots(level, slots);
        source.sendSuccess(() -> Component.translatable("msg.dn.tree.slots_set", level, slots), true);
        // 检测机制：树中开放容量超过当前最大容量（行数 x 9）时自动扩容行数
        if (ManufacturingService.autoExpandRows()) {
            ManufacturingService.applyRowsToOnline(source.getServer());
            source.sendSuccess(() -> Component.translatable("msg.dn.tree.rows_expanded",
                    UpgradeConfig.get().maxUnlockSlots(), ModConfig.warehouseRows(),
                    ModConfig.warehouseRows() * WarehouseMenu.WAREHOUSE_COLS), true);
        }
        return 1;
    }

    /** 主手物品添加为升级所需材料。 */
    private static int treeAddItem(CommandSourceStack source, int level) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        net.minecraft.server.level.ServerPlayer player = source.getPlayerOrException();
        return materialOp(source, ManufacturingService.addTreeItem(player, level),
                "msg.dn.tree.add_item_failed", "msg.dn.tree.add_item_ok", level);
    }

    /** 删除升级所需材料（按索引）。 */
    private static int treeDelItem(CommandSourceStack source, int level, int index) {
        return materialOp(source, ManufacturingService.removeTreeItem(level, index),
                "msg.dn.tree.del_item_failed", "msg.dn.tree.del_item_ok", level, index);
    }

    /** 修改升级所需材料数量（按索引，1.0.4）。 */
    private static int treeSetItem(CommandSourceStack source, int level, int index, int count) {
        return materialOp(source, ManufacturingService.setTreeItemCount(level, index, count),
                "msg.dn.tree.item_set_failed", "msg.dn.tree.item_set_ok", level, index, count);
    }

    private static int treeRemove(CommandSourceStack source, int level) {
        JsonObject tree = UpgradeConfig.get().toJson();
        JsonArray arr = tree.has("warehouse_upgrades") ? tree.getAsJsonArray("warehouse_upgrades") : new JsonArray();
        boolean removed = false;
        List<JsonElement> toRemove = new ArrayList<>();
        for (JsonElement el : arr) {
            if (el.isJsonObject() && el.getAsJsonObject().has("level")
                    && el.getAsJsonObject().get("level").getAsInt() == level) {
                toRemove.add(el);
            }
        }
        for (JsonElement el : toRemove) {
            arr.remove(el);
            removed = true;
        }
        if (!removed) {
            source.sendFailure(Component.translatable("msg.dn.tree.level_not_found", level));
            return 0;
        }
        ManufacturingService.saveUpgradeTree(tree.toString());
        source.sendSuccess(() -> Component.translatable("msg.dn.tree.saved"), true);
        return 1;
    }

    // ------------------------------------------------------------------
    // 玩家仓库数据管理（/dn data <玩家>，需 op 权限 4）
    // ------------------------------------------------------------------

    /** 查看玩家仓库/安全箱数据（等级 / 解锁槽位 / 容量）。 */
    private static int dataGet(CommandSourceStack source, ServerPlayer target) {
        IPlayerData data = ManufacturingService.data(target);
        if (data == null) {
            source.sendFailure(Component.translatable("msg.dn.data.not_found", target.getGameProfile().getName()));
            return 0;
        }
        int capacity = data.getCapacity();
        int unlocked = data.getUnlockedSlots().cardinality();
        int rows = Math.max(1, (capacity + 8) / 9);
        String name = target.getGameProfile().getName();
        source.sendSuccess(() -> Component.translatable("msg.dn.data.get",
                name, data.getWarehouseLevel(), UpgradeConfig.get().maxLevel(),
                unlocked, capacity, capacity, rows,
                data.getSafeBoxLevel(), UpgradeConfig.get().safeMaxLevel(),
                data.getSafeBoxHeight(), data.getSafeBoxWidth()), false);
        return 1;
    }

    /** 设置玩家仓库等级（0 ~ 升级树最大等级，超出拒绝）；容量随等级联动解锁。 */
    private static int dataLevel(CommandSourceStack source, ServerPlayer target, int level) {
        int max = UpgradeConfig.get().maxLevel();
        if (level > max) {
            source.sendFailure(Component.translatable("msg.dn.data.level_too_high", max));
            return 0;
        }
        IPlayerData data = ManufacturingService.data(target);
        if (data == null) {
            source.sendFailure(Component.translatable("msg.dn.data.not_found", target.getGameProfile().getName()));
            return 0;
        }
        // 会话内扩容：等级对应容量可能超过登录时容量，先按当前配置页数扩容
        ManufacturingService.ensureWarehouseCapacity(target);
        data.setWarehouseLevel(level);
        // 容量联动：按升级树该等级（取不高于 level 的最高已定义等级）的解锁数解锁（只增不减）
        data.unlockUpTo(UpgradeConfig.get().unlockSlotsForLevel(level));
        int unlocked = data.getUnlockedSlots().cardinality();
        notifyTarget(target, "msg.dn.data.notify.level", level);
        ManufacturingService.sendSyncWarehouse(target);
        source.sendSuccess(() -> Component.translatable("msg.dn.data.level_set",
                target.getGameProfile().getName(), level, unlocked, data.getCapacity()), true);
        return 1;
    }

    /** 精确设置玩家解锁槽位（0 ~ 当前容量，缩小会锁定多余槽位）。 */
    private static int dataSlots(CommandSourceStack source, ServerPlayer target, int slots) {
        IPlayerData data = ManufacturingService.data(target);
        if (data == null) {
            source.sendFailure(Component.translatable("msg.dn.data.not_found", target.getGameProfile().getName()));
            return 0;
        }
        // 会话内扩容：使容量跟上当前配置页数，管理员可设置到完整容量
        ManufacturingService.ensureWarehouseCapacity(target);
        int capacity = data.getCapacity();
        if (slots > capacity) {
            source.sendFailure(Component.translatable("msg.dn.data.slots_out_of_range", capacity));
            return 0;
        }
        data.setUnlockedSlots(slots);
        notifyTarget(target, "msg.dn.data.notify.slots", slots);
        ManufacturingService.sendSyncWarehouse(target);
        source.sendSuccess(() -> Component.translatable("msg.dn.data.slots_set",
                target.getGameProfile().getName(), slots, capacity), true);
        return 1;
    }

    /** 设置玩家安全箱等级（0 ~ 安全箱升级树最大等级，1.1.0Alpha）。 */
    private static int dataSafe(CommandSourceStack source, ServerPlayer target, int level) {
        int max = UpgradeConfig.get().safeMaxLevel();
        if (level > max) {
            source.sendFailure(Component.translatable("msg.dn.safe.data.level_too_high", max));
            return 0;
        }
        if (!ManufacturingService.setPlayerSafeLevel(target, level)) {
            source.sendFailure(Component.translatable("msg.dn.data.not_found", target.getGameProfile().getName()));
            return 0;
        }
        IPlayerData data = ManufacturingService.data(target);
        source.sendSuccess(() -> Component.translatable("msg.dn.safe.data.level_set",
                target.getGameProfile().getName(), level,
                data != null ? data.getSafeBoxHeight() : 0,
                data != null ? data.getSafeBoxWidth() : 0,
                data != null ? data.getSafeBoxUnlockedSlots() : 0), true);
        return 1;
    }

    /** 重置玩家仓库 + 安全箱数据（等级归 0；物品保留，缩位部分暂不可取）。 */
    private static int dataReset(CommandSourceStack source, ServerPlayer target) {
        IPlayerData data = ManufacturingService.data(target);
        if (data == null) {
            source.sendFailure(Component.translatable("msg.dn.data.not_found", target.getGameProfile().getName()));
            return 0;
        }
        int base = Math.min(ModConfig.baseSlots(), data.getCapacity());
        data.setWarehouseLevel(0);
        data.setUnlockedSlots(base);
        data.setSafeBoxLevel(0);
        // 0.2.0Beta：管理员重置视为显式意图 → 清除数据备份，避免登录兜底把旧数据恢复回来
        com.deltanexus.system.capability.CapabilityAttacher.clearBackupFor(target.getUUID());
        notifyTarget(target, "msg.dn.data.notify.reset");
        ManufacturingService.sendSyncWarehouse(target);
        ManufacturingService.syncSafeBox(target);
        source.sendSuccess(() -> Component.translatable("msg.dn.data.reset",
                target.getGameProfile().getName(), base), true);
        return 1;
    }

    /** 向被操作玩家发送热栏提示（数据被管理员修改）。 */
    private static void notifyTarget(ServerPlayer target, String key, Object... args) {
        ServerFeedback.hotbar(target, key, args);
    }

    // ------------------------------------------------------------------
    // 安全箱管理（/dn safe，1.1.0Alpha）
    // ------------------------------------------------------------------

    /** 查看安全箱配置与升级树。 */
    private static int safeGet(CommandSourceStack source) {
        StringBuilder sb = new StringBuilder("§e=== 安全箱 ===§r\n");
        sb.append("§a默认尺寸§r: ").append(ModConfig.safeBoxWidth()).append("x").append(ModConfig.safeBoxHeight())
                .append("，最大 3x3\n");
        java.util.List<UpgradeConfig.UpgradeLevel> list = UpgradeConfig.get().safeAll();
        if (list.isEmpty()) {
            sb.append("§e安全箱升级树为空，用 /dn safe add <等级> 添加§r");
        } else {
            sb.append("§e=== 安全箱升级树 ===§r\n");
            for (UpgradeConfig.UpgradeLevel u : list) {
                int[] dims = UpgradeConfig.safeDims(Math.max(1, u.unlockSlots));
                int r = u.unlockRows > 0 ? u.unlockRows : dims[1];
                int c = u.unlockCols > 0 ? u.unlockCols : dims[0];
                sb.append("§aLv").append(u.level).append("§r: 费用 ").append(u.costMoney)
                        .append(" | 解锁 ").append(r).append(" 行 x ").append(c)
                        .append(" 列，共 ").append(u.unlockSlots).append(" 格");
                appendMaterials(sb, u.requiredItems);
                sb.append("\n");
            }
        }
        source.sendSuccess(() -> Component.literal(sb.toString().trim()), false);
        return 1;
    }

    /** 设置安全箱默认尺寸（1 ~ 3 x 1 ~ 3，0 级玩家初始尺寸）。 */
    private static int safeSize(CommandSourceStack source, int width, int height) {
        ModConfig.SAFE_BOX_WIDTH.set(width);
        ModConfig.SAFE_BOX_HEIGHT.set(height);
        ModConfig.SERVER_SPEC.save();
        source.sendSuccess(() -> Component.translatable("msg.dn.config.set",
                Component.translatable("gui.dn.config.safe_size").getString(),
                width + "x" + height), true);
        return 1;
    }

    /** 添加空安全箱升级等级节点。 */
    private static int safeAdd(CommandSourceStack source, int level) {
        UpgradeConfig.get().safeGetOrCreate(level);
        UpgradeConfig.get().saveNow();
        source.sendSuccess(() -> Component.translatable("msg.dn.safe.tree.added", level), true);
        return 1;
    }

    /** 设置安全箱升级费用。 */
    private static int safeCost(CommandSourceStack source, int level, int cost) {
        ManufacturingService.setSafeTreeCost(level, cost);
        source.sendSuccess(() -> Component.translatable("msg.dn.safe.tree.cost_set", level, cost), true);
        return 1;
    }

    /** 设置安全箱升级解锁行 x 列（各 1 ~ 3，2.0.1Alpha 行列制）。 */
    private static int safeRows(CommandSourceStack source, int level, int rows, int cols) {
        ManufacturingService.setSafeTreeDims(level, rows, cols);
        source.sendSuccess(() -> Component.translatable("msg.dn.safe.tree.dims_set",
                level, rows, cols, rows * cols), true);
        return 1;
    }

    /** 主手物品添加为安全箱升级材料。 */
    private static int safeAddItem(CommandSourceStack source, int level) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        net.minecraft.server.level.ServerPlayer player = source.getPlayerOrException();
        return materialOp(source, ManufacturingService.addSafeTreeItem(player, level),
                "msg.dn.tree.add_item_failed", "msg.dn.safe.tree.add_item_ok", level);
    }

    /** 删除安全箱升级材料（按索引）。 */
    private static int safeDelItem(CommandSourceStack source, int level, int index) {
        return materialOp(source, ManufacturingService.removeSafeTreeItem(level, index),
                "msg.dn.tree.del_item_failed", "msg.dn.safe.tree.del_item_ok", level, index);
    }

    /** 修改安全箱升级材料数量（按索引）。 */
    private static int safeSetItem(CommandSourceStack source, int level, int index, int count) {
        return materialOp(source, ManufacturingService.setSafeTreeItemCount(level, index, count),
                "msg.dn.tree.item_set_failed", "msg.dn.tree.item_set_ok", level, index, count);
    }

    /** 删除安全箱升级等级。 */
    private static int safeRemove(CommandSourceStack source, int level) {
        if (!ManufacturingService.removeSafeLevel(level)) {
            source.sendFailure(Component.translatable("msg.dn.safe.tree.level_not_found", level));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.safe.tree.saved"), true);
        return 1;
    }

    // ------------------------------------------------------------------
    // 安全箱 NBT 限制（/dn safe restrict，1.1.0Alpha）
    // ------------------------------------------------------------------

    /** 添加安全箱 NBT 限制规则：/dn safe restrict <item|any> <full_nbt|partial_nbt> <nbt>。 */
    private static int safeRestrict(CommandSourceStack source, String item, String matchMode, String nbt) {
        if (nbt.isBlank()) {
            source.sendFailure(Component.translatable("msg.dn.safe.restrict.nbt_empty"));
            return 0;
        }
        com.deltanexus.system.common.NbtSpec.MatchMode mt =
                com.deltanexus.system.common.NbtSpec.MatchMode.parse(matchMode);
        if (mt == com.deltanexus.system.common.NbtSpec.MatchMode.ID) {
            source.sendFailure(Component.translatable("msg.dn.safe.restrict.type_invalid"));
            return 0;
        }
        String itemId = "";
        if (!"any".equalsIgnoreCase(item)) {
            itemId = item.toLowerCase(Locale.ROOT);
            if (net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(
                    net.minecraft.resources.ResourceLocation.tryParse(itemId)) == null) {
                source.sendFailure(Component.translatable("msg.dn.safe.restrict.item_invalid", item));
                return 0;
            }
        }
        final String displayItem = itemId.isEmpty() ? "any" : itemId;
        int index = com.deltanexus.system.config.SafeBoxRestrictions.add(itemId, nbt, mt);
        source.sendSuccess(() -> Component.translatable("msg.dn.safe.restrict.added",
                index, displayItem, mt.key), true);
        return 1;
    }

    /** 查看安全箱 NBT 限制列表。 */
    private static int safeRestrictions(CommandSourceStack source) {
        java.util.List<com.deltanexus.system.config.SafeBoxRestrictions.Rule> rules =
                com.deltanexus.system.config.SafeBoxRestrictions.all();
        if (rules.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("msg.dn.safe.restrict.empty"), false);
            return 1;
        }
        StringBuilder sb = new StringBuilder("§e=== 安全箱 NBT 限制 ===§r\n");
        for (int i = 0; i < rules.size(); i++) {
            com.deltanexus.system.config.SafeBoxRestrictions.Rule r = rules.get(i);
            sb.append("§a[").append(i).append("]§r 物品: ")
                    .append(r.item.isBlank() ? "any" : r.item)
                    .append(" | 匹配: ").append(r.matchMode.key)
                    .append(" | NBT: ").append(r.nbt)
                    .append("\n");
        }
        source.sendSuccess(() -> Component.literal(sb.toString().trim()), false);
        return 1;
    }

    /** 删除安全箱 NBT 限制（按索引）。 */
    private static int safeUnrestrict(CommandSourceStack source, int index) {
        if (!com.deltanexus.system.config.SafeBoxRestrictions.remove(index)) {
            source.sendFailure(Component.translatable("msg.dn.safe.restrict.not_found", index));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.safe.restrict.removed", index), true);
        return 1;
    }

    // ------------------------------------------------------------------
    // 权限管理（/dn perm，1.1.0Alpha）
    // ------------------------------------------------------------------

    /** 查看权限规则：全局默认 + 玩家覆盖。 */
    private static int permGet(CommandSourceStack source) {
        StringBuilder sb = new StringBuilder("§e=== 权限管理 ===§r\n");
        sb.append("§a").append(permDefaultLine()).append('\n');
        if (PermissionManager.overrides().isEmpty()) {
            sb.append("§7无玩家覆盖，全部按全局默认§r");
        } else {
            for (Map.Entry<String, Boolean[]> e : PermissionManager.overrides().entrySet()) {
                sb.append(permLine(e.getKey(), e.getValue())).append('\n');
            }
        }
        source.sendSuccess(() -> Component.literal(sb.toString().trim()), false);
        return 1;
    }

    /** 权限显示：覆盖值 null 时跟随全局默认。 */
    private static String permLabel(Boolean override, boolean def) {
        boolean value = override != null ? override : def;
        return (value ? "允许" : "拒绝") + (override == null ? "(默认)" : "(覆盖)");
    }

    /** 权限展示名（下标 = {@code PermissionManager.TYPE_*} 顺序，长度必须等于 {@code TYPE_COUNT}）。 */
    private static final String[] PERM_LABELS = {"仓库", "工作台", "特勤处", "安全箱", "交易行", "胸挂背包",
            "进入战局", "战局管理", "卡包编辑"};

    /** 按类型索引取覆盖值（数组可能来自旧存档，长度不足时为 null）。 */
    private static Boolean permOverrideAt(Boolean[] overrides, int type) {
        return overrides != null && type >= 0 && type < overrides.length ? overrides[type] : null;
    }

    /** 某个玩家的单行权限摘要（调用方拼接前缀文案）。 */
    private static String permPairLine(Boolean[] overrides) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < PermissionManager.TYPE_COUNT; i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(PERM_LABELS[i]).append('=')
                    .append(permLabel(permOverrideAt(overrides, i), PermissionManager.defaultOf(i)));
        }
        return sb.toString();
    }

    /** 某个玩家的权限摘要行：{@code §e名称§r: 仓库=允许(覆盖) 工作台=…}。 */
    private static String permLine(String name, Boolean[] overrides) {
        return "§e" + name + "§r: " + permPairLine(overrides);
    }

    /** 全局默认权限摘要：{@code 全局默认: 仓库=允许 工作台=…，OP 始终允许}。 */
    private static String permDefaultLine() {
        StringBuilder sb = new StringBuilder("全局默认: ");
        for (int i = 0; i < PermissionManager.TYPE_COUNT; i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(PERM_LABELS[i]).append('=').append(PermissionManager.defaultOf(i) ? "允许" : "拒绝");
        }
        return sb.append("，OP 始终允许").toString();
    }

    /** 查看目标（选择器/玩家名）的权限；非玩家实体跳过并提示。 */
    private static int permGetOne(CommandSourceStack source,
                                  java.util.Collection<? extends net.minecraft.world.entity.Entity> targets) {
        int shown = 0, skipped = 0;
        for (net.minecraft.world.entity.Entity e : targets) {
            if (!(e instanceof ServerPlayer sp)) {
                skipped++;
                continue;
            }
            String name = sp.getGameProfile().getName();
            final Boolean[] overrides = new Boolean[PermissionManager.TYPE_COUNT];
            for (int i = 0; i < PermissionManager.TYPE_COUNT; i++) {
                overrides[i] = PermissionManager.getOverride(name, i);
            }
            final String fName = name;
            source.sendSuccess(() -> Component.literal(permLine(fName, overrides)), false);
            shown++;
        }
        if (skipped > 0) {
            final int fSkipped = skipped;
            source.sendSuccess(() -> Component.translatable("msg.dn.perm.skipped", fSkipped), false);
        }
        return shown > 0 ? 1 : 0;
    }

    /** 设置玩家权限覆盖（支持 @a 等目标选择器；非玩家实体跳过并提示）。 */
    private static int permSet(CommandSourceStack source,
                               java.util.Collection<? extends net.minecraft.world.entity.Entity> targets,
                               String type, String allow) {
        boolean value = parseAllow(allow);
        if (value && !allow.equalsIgnoreCase("allow")) {
            source.sendFailure(Component.literal("allow 仅支持 allow/deny"));
            return 0;
        }
        int t = parsePermType(type);
        if (t < -1) {
            source.sendFailure(Component.literal("type 仅支持 " + String.join("/", PermissionManager.TYPE_KEYS) + "/all"));
            return 0;
        }
        int applied = 0, skipped = 0;
        for (net.minecraft.world.entity.Entity e : targets) {
            if (e instanceof ServerPlayer sp) {
                String name = sp.getGameProfile().getName();
                PermissionManager.setOverride(name, t, value);
                final String fName = name;
                final String fType = type;
                final String fValue = value ? "允许" : "拒绝";
                source.sendSuccess(() -> Component.translatable("msg.dn.perm.set",
                        fName, fType, fValue), true);
                applied++;
            } else {
                skipped++;
            }
        }
        if (skipped > 0) {
            final int fSkipped = skipped;
            source.sendSuccess(() -> Component.translatable("msg.dn.perm.skipped", fSkipped), false);
        }
        if (applied == 0 && skipped > 0) {
            source.sendFailure(Component.translatable("msg.dn.perm.no_player"));
            return 0;
        }
        return applied > 0 ? 1 : 0;
    }

    /** 移除玩家权限覆盖（支持 @a 等目标选择器；非玩家实体跳过并提示）。 */
    private static int permRemove(CommandSourceStack source,
                                  java.util.Collection<? extends net.minecraft.world.entity.Entity> targets) {
        int removed = 0, skipped = 0;
        for (net.minecraft.world.entity.Entity e : targets) {
            if (e instanceof ServerPlayer sp) {
                String name = sp.getGameProfile().getName();
                final String fName = name;
                if (PermissionManager.removeOverride(name)) {
                    source.sendSuccess(() -> Component.translatable("msg.dn.perm.removed", fName), true);
                    removed++;
                } else {
                    source.sendFailure(Component.translatable("msg.dn.perm.not_found", fName));
                }
            } else {
                skipped++;
            }
        }
        if (skipped > 0) {
            final int fSkipped = skipped;
            source.sendSuccess(() -> Component.translatable("msg.dn.perm.skipped", fSkipped), false);
        }
        return removed > 0 ? 1 : 0;
    }

    /** 设置全局默认权限。 */
    private static int permDefault(CommandSourceStack source, String type, String allow) {
        boolean value = parseAllow(allow);
        if (value && !allow.equalsIgnoreCase("allow")) {
            source.sendFailure(Component.literal("allow 仅支持 allow/deny"));
            return 0;
        }
        int t = parsePermType(type);
        if (t < -1) {
            source.sendFailure(Component.literal("type 仅支持 " + String.join("/", PermissionManager.TYPE_KEYS) + "/all"));
            return 0;
        }
        PermissionManager.setDefault(t, value);
        source.sendSuccess(() -> Component.translatable("msg.dn.perm.default_set",
                type, value ? "允许" : "拒绝"), true);
        return 1;
    }

    private static boolean parseAllow(String allow) {
        return allow.equalsIgnoreCase("allow");
    }

    /** 解析权限类型：warehouse=0 / workbench=1 / special=2 / safe_box=3 / trade=4 / gear=5 / all=-1；非法返回 -2。 */
    private static int parsePermType(String type) {
        return switch (type.toLowerCase(Locale.ROOT)) {
            case "warehouse" -> PermissionManager.TYPE_WAREHOUSE;
            case "workbench" -> PermissionManager.TYPE_WORKBENCH;
            case "special" -> PermissionManager.TYPE_SPECIAL;
            case "safe_box", "safebox" -> PermissionManager.TYPE_SAFE_BOX;
            case "trade" -> PermissionManager.TYPE_TRADE;
            case "gear" -> PermissionManager.TYPE_GEAR;
            case "match_play" -> PermissionManager.TYPE_MATCH_PLAY;
            case "match_admin" -> PermissionManager.TYPE_MATCH_ADMIN;
            case "key_pack_edit" -> PermissionManager.TYPE_KEY_PACK_EDIT;
            case "all" -> -1;
            default -> -2;
        };
    }

    // ------------------------------------------------------------------
    // OP 豁免（2.1Alpha：/dn perm op / getop）
    // ------------------------------------------------------------------

    /** 设置 OP 是否豁免权限判定。 */
    private static int permOp(CommandSourceStack source, String allow) {
        boolean value = parseAllow(allow);
        if (value && !allow.equalsIgnoreCase("allow")) {
            source.sendFailure(Component.literal("allow 仅支持 allow/deny"));
            return 0;
        }
        PermissionManager.setOpExempt(value);
        source.sendSuccess(() -> Component.translatable("msg.dn.perm.op_set",
                value ? "豁免，OP 不受权限限制" : "不豁免，OP 同样受权限限制"), true);
        return 1;
    }

    /** 查看 OP 豁免状态。 */
    private static int permGetOp(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.perm.op_get",
                PermissionManager.opExempt() ? "豁免，OP 不受权限限制" : "不豁免，OP 同样受权限限制"), false);
        return 1;
    }

    // ------------------------------------------------------------------
    // 功能开关（2.1Alpha：/dn feature，禁用后无法使用全部 mod 功能，UI 恢复原版）
    // ------------------------------------------------------------------

    /** 查看功能开关状态：全局提示 + 被禁用玩家列表。 */
    private static int featureGet(CommandSourceStack source) {
        StringBuilder sb = new StringBuilder("§e=== 功能开关 ===§r\n");
        sb.append("§7说明§r: 被禁用的玩家无法使用任何 mod 功能，所有 UI 界面恢复原版。\n");
        java.util.Set<String> disabled = PermissionManager.disabledFeatures();
        if (disabled.isEmpty()) {
            sb.append("§7无玩家被禁用§r");
        } else {
            for (String name : disabled) {
                sb.append("§c").append(name).append("§r: 已禁用\n");
            }
        }
        source.sendSuccess(() -> Component.literal(sb.toString().trim()), false);
        return 1;
    }

    /** 查看单个目标的开关状态。 */
    private static int featureGetOne(CommandSourceStack source,
                                     java.util.Collection<? extends net.minecraft.world.entity.Entity> targets) {
        int skipped = 0;
        for (net.minecraft.world.entity.Entity e : targets) {
            if (!(e instanceof ServerPlayer sp)) {
                skipped++;
                continue;
            }
            String name = sp.getGameProfile().getName();
            source.sendSuccess(() -> Component.literal("§e" + name + "§r: "
                    + (PermissionManager.featuresDisabled(name) ? "§c已禁用，所有 mod 功能不可用§r" : "§a已启用§r")), false);
        }
        if (skipped > 0) {
            final int fSkipped = skipped;
            source.sendSuccess(() -> Component.translatable("msg.dn.perm.skipped", fSkipped), false);
        }
        return 1;
    }

    /** 设置目标功能开关（支持 @a 等选择器；非玩家实体跳过并提示）。 */
    private static int featureSet(CommandSourceStack source,
                                  java.util.Collection<? extends net.minecraft.world.entity.Entity> targets,
                                  String allow) {
        boolean enabled = parseAllow(allow);
        if (enabled && !allow.equalsIgnoreCase("allow")) {
            source.sendFailure(Component.literal("allow 仅支持 allow/deny"));
            return 0;
        }
        int applied = 0, skipped = 0;
        for (net.minecraft.world.entity.Entity e : targets) {
            if (e instanceof ServerPlayer sp) {
                String name = sp.getGameProfile().getName();
                PermissionManager.setFeatures(name, enabled);
                // 立即同步 UI 白名单/功能开关到该玩家（界面即时恢复原版）
                ManufacturingService.sendUiWhitelist(sp);
                final String fName = name;
                final String fState = enabled ? "已启用" : "已禁用，所有 UI 恢复原版";
                source.sendSuccess(() -> Component.translatable("msg.dn.feature.set", fName, fState), true);
                applied++;
            } else {
                skipped++;
            }
        }
        if (skipped > 0) {
            final int fSkipped = skipped;
            source.sendSuccess(() -> Component.translatable("msg.dn.perm.skipped", fSkipped), false);
        }
        if (applied == 0 && skipped > 0) {
            source.sendFailure(Component.translatable("msg.dn.perm.no_player"));
            return 0;
        }
        return applied > 0 ? 1 : 0;
    }

    // ------------------------------------------------------------------
    // help 系统：/dn help 列出所有同级指令简述，/dn <指令> help 展开该指令详情
    // ------------------------------------------------------------------

    private static int help(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help"), false);
        return 1;
    }

    private static int helpOpen(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.open"), false);
        return 1;
    }

    private static int helpReload(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.reload"), false);
        return 1;
    }

    private static int helpExport(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.export"), false);
        return 1;
    }

    private static int helpSetting(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.setting"), false);
        return 1;
    }

    private static int helpWarehouse(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.warehouse"), false);
        return 1;
    }

    private static int helpInfo(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.info"), false);
        return 1;
    }

    private static int helpWorkbench(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.workbench"), false);
        return 1;
    }

    private static int helpRecipe(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.recipe"), false);
        return 1;
    }

    private static int helpTree(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.tree"), false);
        return 1;
    }

    private static int helpData(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.data"), false);
        return 1;
    }

    private static int helpSafe(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.safe"), false);
        return 1;
    }

    private static int helpPerm(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.perm"), false);
        return 1;
    }

    private static int helpFeature(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.feature"), false);
        return 1;
    }

    /**
     * {@code /dn help <模块>}：打印该顶层分组的子命令与用途（W14 A2）。
     *
     * <p>世界规则/旧配置迁移复用各自已有的 {@code msg.dn.world.help} / {@code msg.dn.migrate.help}，
     * 其余分组使用 {@code msg.dn.help.<模块>}；未知模块给出可点击提示而不静默成功。</p>
     */
    private static int helpModule(CommandSourceStack source, String module) {
        String key = switch (module == null ? "" : module.toLowerCase(Locale.ROOT)) {
            case "admin" -> "msg.dn.help.admin";
            case "open" -> "msg.dn.help.open";
            case "reload" -> "msg.dn.help.reload";
            case "export" -> "msg.dn.help.export";
            case "setting" -> "msg.dn.help.setting";
            case "warehouse" -> "msg.dn.help.warehouse";
            case "info" -> "msg.dn.help.info";
            case "workbench" -> "msg.dn.help.workbench";
            case "recipe" -> "msg.dn.help.recipe";
            case "tree" -> "msg.dn.help.tree";
            case "data" -> "msg.dn.help.data";
            case "safe" -> "msg.dn.help.safe";
            case "perm" -> "msg.dn.help.perm";
            case "feature" -> "msg.dn.help.feature";
            case "grid" -> "msg.dn.help.grid";
            case "class" -> "msg.dn.help.class";
            case "trade" -> "msg.dn.help.trade";
            case "gear" -> "msg.dn.help.gear";
            case "lore" -> "msg.dn.help.lore";
            case "world" -> "msg.dn.world.help";
            case "raid" -> "msg.dn.help.raid";
            case "loot" -> "msg.dn.help.loot";
            case "door" -> "msg.dn.help.door";
            case "dfs" -> "msg.dn.help.dfs";
            case "botpreset" -> "msg.dn.help.botpreset";
            case "spawner" -> "msg.dn.help.spawner";
            case "tool" -> "msg.dn.help.tool";
            case "migrate" -> "msg.dn.migrate.help";
            case "help" -> "msg.dn.help";
            default -> "";
        };
        if (key.isEmpty()) {
            source.sendFailure(Component.translatable("msg.dn.help.unknown", module));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(key), false);
        return 1;
    }

    // ------------------------------------------------------------------
    // 格式背包配置管理（/dn grid，2.0.2Alpha）
    // ------------------------------------------------------------------

    /** 查看自定义物品尺寸与快捷栏规则。 */
    private static int gridList(CommandSourceStack source) {
        java.util.LinkedHashMap<String, int[]> sizes = com.deltanexus.system.grid.ItemSizeConfig.allCustom();
        source.sendSuccess(() -> Component.translatable("msg.dn.grid.list.header"), false);
        if (sizes.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("msg.dn.grid.list.sizes_empty"), false);
        } else {
            source.sendSuccess(() -> Component.translatable("msg.dn.grid.list.sizes_header"), false);
            for (java.util.Map.Entry<String, int[]> e : sizes.entrySet()) {
                String line = "  " + e.getKey() + " -> " + e.getValue()[0] + "x" + e.getValue()[1];
                source.sendSuccess(() -> Component.literal(line), false);
            }
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.grid.list.hotbar",
                String.join(", ", com.deltanexus.system.grid.GridConfig.rules())), false);
        java.util.Set<String> names = com.deltanexus.system.grid.GridRegistry.registeredNames();
        source.sendSuccess(() -> names.isEmpty()
                ? Component.translatable("msg.dn.grid.list.containers_none")
                : Component.translatable("msg.dn.grid.list.containers",
                        String.join(", ", names)), false);
        source.sendSuccess(() -> Component.translatable(com.deltanexus.system.grid.GridConfig.legacyAnyContainer()
                ? "msg.dn.grid.list.legacy_on" : "msg.dn.grid.list.legacy_off"), false);
        return 1;
    }

    /** 列出已注册的模组容器（0.3.0Beta）。 */
    private static int gridContainers(CommandSourceStack source) {
        java.util.Set<String> names = com.deltanexus.system.grid.GridRegistry.registeredNames();
        source.sendSuccess(() -> Component.translatable("msg.dn.grid.containers.header"), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.grid.containers.builtin"), false);
        if (names.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("msg.dn.grid.containers.none"), false);
        } else {
            source.sendSuccess(() -> Component.translatable("msg.dn.grid.containers.list_header"), false);
            for (String n : names) {
                source.sendSuccess(() -> Component.literal("  " + n), false);
            }
        }
        source.sendSuccess(() -> Component.translatable(com.deltanexus.system.grid.GridConfig.legacyAnyContainer()
                ? "msg.dn.grid.containers.legacy_on" : "msg.dn.grid.containers.legacy_off"), false);
        return 1;
    }

    /** 注册模组容器类名（落盘 common.toml）。 */
    private static int gridRegister(CommandSourceStack source, String className) {
        if (!com.deltanexus.system.grid.GridRegistry.register(className)) {
            source.sendFailure(Component.translatable("msg.dn.grid.container_exists", className.trim()));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.grid.container_registered", className.trim()), true);
        return 1;
    }

    /** 取消注册模组容器类名。 */
    private static int gridUnregister(CommandSourceStack source, String className) {
        if (!com.deltanexus.system.grid.GridRegistry.unregister(className)) {
            source.sendFailure(Component.translatable("msg.dn.grid.container_not_found", className.trim()));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.grid.container_unregistered", className.trim()), true);
        return 1;
    }

    /** 设置主手物品占用尺寸（1 ~ 9 x 1 ~ 9，写入 deltanexus-sizes.json 并同步客户端；2.1Alpha 不再需要物品 ID）。 */
    private static int gridSize(CommandSourceStack source, int w, int h) {
        if (!(source.getEntity() instanceof ServerPlayer sp)) {
            source.sendFailure(Component.translatable("msg.dn.grid.player_only_held"));
            return 0;
        }
        HeldItem held = HeldItem.of(sp);
        if (held == null) {
            source.sendFailure(Component.translatable("msg.dn.grid.no_held"));
            return 0;
        }
        String itemId = held.id();
        if (!com.deltanexus.system.grid.ItemSizeConfig.setSize(itemId, w, h)) {
            source.sendFailure(Component.translatable("msg.dn.grid.size_invalid"));
            return 0;
        }
        ManufacturingService.broadcastGridConfig();
        source.sendSuccess(() -> Component.translatable("msg.dn.grid.size_set", itemId, w, h), true);
        return 1;
    }

    /** 移除物品自定义尺寸（恢复内置规则）。 */
    private static int gridRemove(CommandSourceStack source, String itemId) {
        if (!com.deltanexus.system.grid.ItemSizeConfig.removeSize(itemId.trim())) {
            source.sendFailure(Component.translatable("msg.dn.grid.size_not_found", itemId));
            return 0;
        }
        ManufacturingService.broadcastGridConfig();
        source.sendSuccess(() -> Component.translatable("msg.dn.grid.size_removed", itemId.trim()), true);
        return 1;
    }

    /** 设置快捷栏规则（格式 '起始-结束:模式,...'，同步客户端）。 */
    private static int gridHotbar(CommandSourceStack source, String rules) {
        if (!com.deltanexus.system.grid.GridConfig.setRules(rules)) {
            source.sendFailure(Component.translatable("msg.dn.grid.hotbar_invalid"));
            return 0;
        }
        ManufacturingService.broadcastGridConfig();
        source.sendSuccess(() -> Component.translatable("msg.dn.grid.hotbar_set", rules.trim()), true);
        return 1;
    }

    /** 查看物品「类」配置（类颜色 + 物品归属 + 搜刮单格时长）。 */
    private static int gridClassList(CommandSourceStack source) {
        var classes = com.deltanexus.system.grid.GridClassConfig.allClasses();
        var items = com.deltanexus.system.grid.GridClassConfig.allItemClasses();
        var seconds = com.deltanexus.system.grid.GridClassConfig.allSearchSeconds();
        boolean searchByClass = com.deltanexus.system.grid.GridClassConfig.searchClassSecondsEnabled();
        double fallback = com.deltanexus.system.grid.GridClassConfig.searchDefaultSeconds();
        source.sendSuccess(() -> Component.translatable("msg.dn.class.list.header"), false);
        if (classes.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("msg.dn.class.list.empty"), false);
        } else {
            source.sendSuccess(() -> Component.translatable("msg.dn.class.list.classes_header"), false);
            for (java.util.Map.Entry<String, int[]> e : classes.entrySet()) {
                int[] v = e.getValue();
                String color = v.length >= 4
                        ? "RGBA(" + v[0] + "," + v[1] + "," + v[2] + "," + v[3] + ")"
                        : "RGB(" + v[0] + "," + v[1] + "," + v[2] + ")";
                // W22（用户 m06309）：类时长与默认时长的优先级
                Double sec = seconds.get(e.getKey());
                Component suffix = !searchByClass
                        ? Component.translatable("msg.dn.class.list.search_disabled", fallback)
                        : (sec == null
                                ? Component.translatable("msg.dn.class.list.search_fallback", fallback)
                                : Component.translatable("msg.dn.class.list.search_set", sec));
                Component line = Component.literal("  " + e.getKey() + " -> " + color).append(suffix);
                source.sendSuccess(() -> line, false);
            }
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.class.list.search_summary",
                Component.translatable(searchByClass
                        ? "msg.dn.class.list.search_on" : "msg.dn.class.list.search_off"),
                fallback), false);
        if (items.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("msg.dn.class.list.items_empty"), false);
        } else {
            source.sendSuccess(() -> Component.translatable("msg.dn.class.list.items_header"), false);
            for (java.util.Map.Entry<String, String> e : items.entrySet()) {
                String line = "  " + e.getKey() + " -> " + e.getValue();
                source.sendSuccess(() -> Component.literal(line), false);
            }
        }
        return 1;
    }

    /**
     * 查看搜刮单格时长配置（W22 / 用户 m06309）。
     *
     * <p>打印开关、兜底时长、每个类的时长（未配的类显示「未配置」），
     * 让管理者一眼看出「类时长优先」还是「全部走兜底」。</p>
     */
    private static int classSearchList(CommandSourceStack source) {
        var seconds = com.deltanexus.system.grid.GridClassConfig.allSearchSeconds();
        var classes = com.deltanexus.system.grid.GridClassConfig.allClasses();
        boolean enabled = com.deltanexus.system.grid.GridClassConfig.searchClassSecondsEnabled();
        double fallback = com.deltanexus.system.grid.GridClassConfig.searchDefaultSeconds();
        source.sendSuccess(() -> Component.translatable("msg.dn.class.search.list.header"), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.class.search.list.mode",
                Component.translatable(enabled
                        ? "msg.dn.class.search.list.on" : "msg.dn.class.search.list.off"),
                Component.translatable(enabled
                        ? "msg.dn.class.search.list.mode_class" : "msg.dn.class.search.list.mode_all")), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.class.search.list.default", fallback), false);
        if (classes.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("msg.dn.class.search.list.empty"), false);
        } else {
            source.sendSuccess(() -> Component.translatable("msg.dn.class.search.list.classes_header"), false);
            for (String name : classes.keySet()) {
                Double value = seconds.get(name);
                Component line = Component.literal("  " + name + " -> ").append(value == null
                        ? Component.translatable("msg.dn.class.search.list.unset", fallback)
                        : Component.translatable("msg.dn.class.search.list.value", value));
                source.sendSuccess(() -> line, false);
            }
        }
        return 1;
    }

    /** 设置某类的搜刮单格时长（W22 / 用户 m06309）。 */
    private static int classSearchTime(CommandSourceStack source, String name, double seconds) {
        if (!com.deltanexus.system.grid.GridClassConfig.setSearchSeconds(name, seconds)) {
            source.sendFailure(Component.translatable("msg.dn.class.search.class_missing", name));
            return 0;
        }
        ManufacturingService.broadcastGridConfig();
        source.sendSuccess(() -> Component.translatable("msg.dn.class.search.time_set", name, seconds), true);
        return 1;
    }

    /** 清除某类的单格时长（回落到兜底，W22 / 用户 m06309）。 */
    private static int classSearchClear(CommandSourceStack source, String name) {
        if (!com.deltanexus.system.grid.GridClassConfig.setSearchSeconds(name, 0.0D)) {
            source.sendFailure(Component.translatable("msg.dn.class.search.not_set", name));
            return 0;
        }
        ManufacturingService.broadcastGridConfig();
        source.sendSuccess(() -> Component.translatable("msg.dn.class.search.time_cleared", name), true);
        return 1;
    }

    /** 设置兜底单格时长（W22 / 用户 m06309）。 */
    private static int classSearchDefault(CommandSourceStack source, double seconds) {
        if (!com.deltanexus.system.grid.GridClassConfig.setSearchDefaultSeconds(seconds)) {
            source.sendFailure(Component.translatable("msg.dn.class.search.unchanged"));
            return 0;
        }
        ManufacturingService.broadcastGridConfig();
        source.sendSuccess(() -> Component.translatable("msg.dn.class.search.default_set", seconds), true);
        return 1;
    }

    /** 开关「类时长优先」（W22 / 用户 m06309）。 */
    private static int classSearchEnabled(CommandSourceStack source, boolean enabled) {
        if (!com.deltanexus.system.grid.GridClassConfig.setSearchClassSecondsEnabled(enabled)) {
            source.sendFailure(Component.translatable("msg.dn.class.search.unchanged"));
            return 0;
        }
        ManufacturingService.broadcastGridConfig();
        source.sendSuccess(() -> Component.translatable(
                enabled ? "msg.dn.class.search.enabled" : "msg.dn.class.search.disabled"), true);
        return 1;
    }

    private static int classSearchHelp(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.class_search"), false);
        return 1;
    }

    /** 设置类颜色（不存在则创建）。{@code a} 为透明度（255 = 不透明）。 */
    private static int gridClassSet(CommandSourceStack source, String name, int r, int g, int b, int a) {
        if (!com.deltanexus.system.grid.GridClassConfig.setClass(name, r, g, b, a)) {
            source.sendFailure(Component.translatable("msg.dn.class.invalid"));
            return 0;
        }
        ManufacturingService.broadcastGridConfig();
        source.sendSuccess(() -> Component.translatable("msg.dn.class.set", name, r, g, b), true);
        return 1;
    }

    /** 删除类（物品归属一并清除）。 */
    private static int gridClassRemove(CommandSourceStack source, String name) {
        if (!com.deltanexus.system.grid.GridClassConfig.removeClass(name)) {
            source.sendFailure(Component.translatable("msg.dn.class.not_found", name));
            return 0;
        }
        ManufacturingService.broadcastGridConfig();
        source.sendSuccess(() -> Component.translatable("msg.dn.class.removed", name), true);
        return 1;
    }

    /** 解析物品 id：显式给出优先，否则回退当前主手物品（0.5.1Beta）；无解返回 null。 */
    private static String resolveClassItemId(CommandSourceStack source, String explicit) {
        if (explicit != null && !explicit.isBlank()) {
            return explicit.trim();
        }
        if (source.getEntity() instanceof ServerPlayer sp) {
            return HeldItem.idOf(sp);
        }
        return null;
    }

    /** 设置物品所属类（类必须存在；0.5.1Beta：物品 ID 可选，缺省用主手物品）。 */
    private static int gridSetClass(CommandSourceStack source, String itemId, String name) {
        String resolved = resolveClassItemId(source, itemId);
        if (resolved == null) {
            source.sendFailure(Component.translatable("msg.dn.grid.no_held"));
            return 0;
        }
        if (!com.deltanexus.system.grid.GridClassConfig.setItemClass(resolved, name)) {
            source.sendFailure(Component.translatable("msg.dn.class.setclass_invalid", resolved, name));
            return 0;
        }
        ManufacturingService.broadcastGridConfig();
        source.sendSuccess(() -> Component.translatable("msg.dn.class.setclass_done", resolved, name), true);
        return 1;
    }

    /** 移除物品所属类（0.5.1Beta：物品 ID 可选，缺省用主手物品）。 */
    private static int gridUnsetClass(CommandSourceStack source, String itemId) {
        String resolved = resolveClassItemId(source, itemId);
        if (resolved == null) {
            source.sendFailure(Component.translatable("msg.dn.grid.no_held"));
            return 0;
        }
        if (!com.deltanexus.system.grid.GridClassConfig.unsetItemClass(resolved)) {
            source.sendFailure(Component.translatable("msg.dn.grid.size_not_found", resolved));
            return 0;
        }
        ManufacturingService.broadcastGridConfig();
        source.sendSuccess(() -> Component.translatable("msg.dn.class.unsetclass_done", resolved), true);
        return 1;
    }

    private static int helpClass(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.class"), false);
        return 1;
    }

    private static int helpGrid(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.grid"), false);
        return 1;
    }

    /**
     * 服务器启动检测：外部编辑的升级树解锁容量超过配置行数容量（行数 x 9）时，
     * 自动扩容仓库行数（配置加载完成后触发，保证 ModConfig 可写）。
     */
    @SubscribeEvent
    public static void onServerStarting(net.minecraftforge.event.server.ServerStartingEvent event) {
        // 启动横幅（2.0.7Alpha：版本动态读取 mods.toml，替代硬编码；分节排版便于日志检索）
        String ver = modVersion();
        DeltaNexus.LOGGER.info("[DN] ============================================");
        DeltaNexus.LOGGER.info("[DN]   三角联结 DeltaNexus v{}", ver);
        DeltaNexus.LOGGER.info("[DN]   Minecraft 1.20.1 / Forge 47.4.x / 协议 {}", com.deltanexus.system.network.PacketHandler.PROTOCOL);
        DeltaNexus.LOGGER.info("[DN] ============================================");
        // 2.0.10Alpha：SERVER 类型旧配置（<world>/serverconfig/ModConfig.toml）逐键迁移至全局
        // config/deltanexus/ModConfig.toml（COMMON），旧文件改名 .migrated 保留
        ModConfig.migrateLegacyServerConfig(event.getServer()
                .getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .resolve("serverconfig"));
        if (ManufacturingService.autoExpandRows()) {
            DeltaNexus.LOGGER.info("[DN] 升级树解锁容量 {} 格超过配置容量，仓库行数自动扩容至 {} 行，总容量 {} 格",
                    UpgradeConfig.get().maxUnlockSlots(), ModConfig.warehouseRows(),
                    ModConfig.warehouseRows() * WarehouseMenu.WAREHOUSE_COLS);
        }
    }
}
