package com.deltanexus.system.server;

import com.deltanexus.system.bullet.BulletConfig;
import com.deltanexus.system.bullet.BulletItemCatalog;
import com.deltanexus.system.bullet.BulletText;
import com.deltanexus.system.bullet.BulletTier;
import com.deltanexus.system.bullet.MagazineConfig;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * {@code /dn bullet} 指令树（W7 模块四 · 需求 ⑨：管理员配置子弹 ID 与弹匣包含关系）。
 *
 * <p>子命令：</p>
 * <ul>
 *   <li>{@code tiers}：查看子弹分级数值（穿透 / 护甲伤害 / 肉伤）；</li>
 *   <li>{@code magazines}：查看弹匣包含关系规则；</li>
 *   <li>{@code reload}：热重载 {@code bullets.json} 与 {@code magazines.json}；</li>
 *   <li>{@code generate [levels]}：按「穿透 10×级、护甲伤害 3、肉伤 20+10×(级-1)」生成/补齐
 *       1..levels 级（默认 6 级）并写回 {@code bullets.json}（矩阵按新等级数重建）；</li>
 *   <li>{@code give <targets> <ammoId> <level> [count]}：给予分级弹药（等级写 {@code dn.BulletTier}
 *       NBT，另见创造页 {@code deltanexus:bullet_tiers}）；</li>
 *   <li>{@code magazine <id> ...}：{@code create} / {@code remove} / {@code capacity <n>} /
 *       {@code ammo add|remove <ammoId>} / {@code tag add|remove <tag>}，写回即落盘（展开格式）。</li>
 * </ul>
 *
 * <p>语义（用户明确）：<b>弹匣包含关系只看弹药 item id / tag，与子弹等级无关</b>——同一 ammo id 可携带
 * 不同等级（逐发 NBT 记录），只要该 id 原本能装入该弹匣即可装入任意等级。</p>
 *
 * <p>纪律：节点内不做 OP 校验，由 {@link CommandDN} 接线时加
 * {@code .requires(s -> s.hasPermission(2))}。文案走 {@value #LANG_PREFIX}* 语言键。</p>
 */
public final class BulletCommand {

    /** 文案语言键前缀：{@code msg.dn.bullet.admin.}。 */
    public static final String LANG_PREFIX = "msg.dn.bullet.admin.";

    /** 容量覆盖上限（防止误配超大数据）。 */
    private static final int MAX_CAPACITY = 1024;

    private BulletCommand() {
    }

    /**
     * 构建 {@code bullet} 根节点（挂到 {@code /dn} 下即 {@code /dn bullet ...}）。
     *
     * @return 根节点，永不 {@code null}
     */
    public static LiteralArgumentBuilder<CommandSourceStack> bulletNode() {
        return Commands.literal("bullet")
                .then(Commands.literal("tiers").executes(BulletCommand::listTiers))
                .then(Commands.literal("magazines").executes(BulletCommand::listMagazines))
                .then(Commands.literal("reload").executes(BulletCommand::reload))
                .then(Commands.literal("generate")
                        .executes(BulletCommand::generate)
                        .then(Commands.argument("levels",
                                        IntegerArgumentType.integer(BulletTier.MIN_LEVEL, BulletTier.MAX_LEVEL))
                                .executes(BulletCommand::generate)))
                .then(Commands.literal("give")
                        .then(Commands.argument("targets", EntityArgument.players())
                                .then(Commands.argument("ammoId", StringArgumentType.word())
                                        .then(Commands.argument("level",
                                                        IntegerArgumentType.integer(
                                                                BulletTier.MIN_LEVEL, BulletTier.MAX_LEVEL))
                                                .executes(BulletCommand::give)
                                                .then(Commands.argument("count",
                                                                IntegerArgumentType.integer(
                                                                        BulletItemCatalog.MIN_COUNT,
                                                                        BulletItemCatalog.MAX_COUNT))
                                                        .executes(BulletCommand::give))))))
                .then(Commands.literal("magazine")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.literal("create").executes(BulletCommand::create))
                                .then(Commands.literal("remove").executes(BulletCommand::remove))
                                .then(Commands.literal("capacity")
                                        .then(Commands.argument("capacity",
                                                        IntegerArgumentType.integer(-1, MAX_CAPACITY))
                                                .executes(BulletCommand::capacity)))
                                .then(Commands.literal("ammo")
                                        .then(Commands.literal("add")
                                                .then(Commands.argument("ammoId", StringArgumentType.word())
                                                        .executes(BulletCommand::addAmmo)))
                                        .then(Commands.literal("remove")
                                                .then(Commands.argument("ammoId", StringArgumentType.word())
                                                        .executes(BulletCommand::removeAmmo))))
                                .then(Commands.literal("tag")
                                        .then(Commands.literal("add")
                                                .then(Commands.argument("tag", StringArgumentType.word())
                                                        .executes(BulletCommand::addTag)))
                                        .then(Commands.literal("remove")
                                                .then(Commands.argument("tag", StringArgumentType.word())
                                                        .executes(BulletCommand::removeTag))))));
    }

    // ------------------------------------------------------------------
    // 查看
    // ------------------------------------------------------------------

    private static int listTiers(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        List<BulletTier> tiers = BulletConfig.get().tiers();
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "list.tiers_header", tiers.size()), false);
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "list.tiers_hint"), false);
        if (tiers.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "list.empty"), false);
            return 1;
        }
        for (BulletTier tier : tiers) {
            source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "list.tier_entry",
                    tier.level(), BulletText.formatStat(tier.armorPenetration()),
                    BulletText.multiplier(tier.armorDamageMultiplier()),
                    BulletText.multiplier(tier.fleshDamageMultiplier())), false);
        }
        return 1;
    }

    private static int listMagazines(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        MagazineConfig config = MagazineConfig.get();
        List<MagazineConfig.MagazineRule> rules = config.rules();
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "list.magazines_header",
                rules.size(), String.valueOf(config.defaultAllow())), false);
        if (rules.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "list.empty"), false);
            return 1;
        }
        for (MagazineConfig.MagazineRule rule : rules) {
            source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "list.magazine_entry",
                    rule.id(), rule.capacity(), rule.ammoIds().size(), rule.ammoTags().size()), false);
        }
        return 1;
    }

    private static int reload(CommandContext<CommandSourceStack> ctx) {
        BulletConfig.reload();
        MagazineConfig.reload();
        ctx.getSource().sendSuccess(() -> Component.translatable(LANG_PREFIX + "reload.ok"), true);
        return 1;
    }

    // ------------------------------------------------------------------
    // generate / give（弹级自动生成 + 可获取的分级弹药）
    // ------------------------------------------------------------------

    /**
     * {@code /dn bullet generate [levels]}：按公式生成 1..levels 级分级表并写回
     * {@code bullets.json}，随后热重载（矩阵按新等级数重建）。
     */
    private static int generate(CommandContext<CommandSourceStack> ctx) {
        Integer requested = optionalInt(ctx, "levels");
        int levels = clampGenerateLevels(requested == null ? BulletConfig.DEFAULT_MAX_LEVEL : requested);
        JsonObject json = generateTiers(levels, BulletConfig.get());
        int expected = json.getAsJsonArray("tiers").size();
        Path file = BulletConfig.standardDir().resolve(BulletConfig.BULLETS_FILE);
        JsonConfigWriter.writeJsonNow(file, json);
        // writeJsonNow 内部吞掉 IOException，这里回读确认真的落盘
        JsonObject back = JsonConfigWriter.readJson(file);
        int written = back != null && back.has("tiers") && back.get("tiers").isJsonArray()
                ? back.getAsJsonArray("tiers").size() : -1;
        if (written != expected) {
            ctx.getSource().sendFailure(
                    Component.translatable(LANG_PREFIX + "generate.fail", file.toString()));
            return 0;
        }
        BulletConfig.reload();
        ctx.getSource().sendSuccess(
                () -> Component.translatable(LANG_PREFIX + "generate.ok", expected), true);
        return 1;
    }

    /**
     * {@code /dn bullet give <targets> <ammoId> <level> [count]}：给予分级弹药
     * （等级写入 {@code dn.BulletTier} NBT；物品不存在或不是 TACZ 弹药 → 失败提示）。
     */
    private static int give(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
        String ammoId = StringArgumentType.getString(ctx, "ammoId").trim();
        int level = clampGiveLevel(IntegerArgumentType.getInteger(ctx, "level"));
        Integer requested = optionalInt(ctx, "count");
        int count = clampGiveCount(requested == null ? 1 : requested);
        ItemStack stack = BulletItemCatalog.giveStack(ammoId, level, count);
        if (stack.isEmpty()) {
            ctx.getSource().sendFailure(Component.translatable(LANG_PREFIX + "give.missing", ammoId));
            return 0;
        }
        int handed = 0;
        for (ServerPlayer target : targets) {
            ItemStack copy = stack.copy();
            if (!target.getInventory().add(copy)) {
                target.drop(copy, false);
            }
            handed++;
        }
        // 显式 final：lambda 捕获需要 effectively final
        final int given = handed;
        ctx.getSource().sendSuccess(
                () -> Component.translatable(LANG_PREFIX + "give.ok", ammoId, level, count, given), true);
        return given;
    }

    /**
     * 生成分级表 JSON（纯逻辑，不碰文件/网络，GameTest 可直接断言）。
     *
     * <p>数值公式（W11 起是<b>相对当前枪械伤害的倍率</b>）：穿透 {@code 10×级}、
     * 护甲伤害倍率 {@code 0.5+0.1×(级-1)}、肉伤倍率 {@code 0.6+0.1×(级-1)}；
     * 写盘只用新键 {@code armor_damage_multiplier}/{@code flesh_damage_multiplier}
     * （旧键 {@code armor_damage}/{@code flesh_damage} 只在读取时自动迁移，不再写出）。
     * {@code tiers[].items} 统一为 {@code ["tacz:ammo"]}（只影响「未写 NBT 的普通弹药」的
     * 默认等级，逐发等级仍由 NBT 决定）；矩阵按等级数重建为 N×N（等级差规则同默认表）。</p>
     *
     * @param levels 等级数（夹取到 1..16）
     * @param source 现有配置（{@code null} → 内置默认标量）
     * @return 可直接落盘的完整 {@code bullets.json} 对象
     */
    public static JsonObject generateTiers(int levels, BulletConfig source) {
        int count = clampGenerateLevels(levels);
        JsonObject json = new JsonObject();
        json.addProperty("version", 1);
        json.addProperty("default_level",
                source == null ? BulletConfig.DEFAULT_LEVEL : source.defaultLevel());
        json.addProperty("default_armor_level",
                source == null ? BulletConfig.DEFAULT_ARMOR_LEVEL : source.defaultArmorLevel());
        json.addProperty("headshot_multiplier",
                source == null ? BulletConfig.DEFAULT_HEADSHOT_MULTIPLIER : source.headshotMultiplier());
        json.addProperty("limb_multiplier",
                source == null ? BulletConfig.DEFAULT_LIMB_MULTIPLIER : source.limbMultiplier());
        JsonArray tiers = new JsonArray();
        for (int level = BulletTier.MIN_LEVEL; level <= count; level++) {
            tiers.add(tierJson(level));
        }
        json.add("tiers", tiers);
        JsonArray matrix = new JsonArray();
        for (int ammo = BulletTier.MIN_LEVEL; ammo <= count; ammo++) {
            for (int armor = BulletTier.MIN_LEVEL; armor <= count; armor++) {
                matrix.add(matrixJson(ammo, armor));
            }
        }
        json.add("matrix", matrix);
        return json;
    }

    /**
     * 生成分级表 JSON（标量字段取当前配置）。
     *
     * @param levels 等级数（夹取到 1..16）
     * @return 完整 {@code bullets.json} 对象
     */
    public static JsonObject generateTiers(int levels) {
        return generateTiers(levels, BulletConfig.get());
    }

    /** 分级数夹取（1..16）。 */
    public static int clampGenerateLevels(int levels) {
        return Math.max(BulletTier.MIN_LEVEL, Math.min(BulletTier.MAX_LEVEL, levels));
    }

    /** {@code give} 等级夹取（1..16）。 */
    public static int clampGiveLevel(int level) {
        return BulletTier.clampLevel(level);
    }

    /** {@code give} 数量夹取（1..64）。 */
    public static int clampGiveCount(int count) {
        return Math.max(BulletItemCatalog.MIN_COUNT, Math.min(BulletItemCatalog.MAX_COUNT, count));
    }

    private static JsonObject tierJson(int level) {
        JsonObject tier = new JsonObject();
        tier.addProperty("id", "tier_" + level);
        tier.addProperty("level", level);
        tier.addProperty("armor_penetration", 10.0D * level);
        // W11 需求③：分级数值改为「相对当前枪械伤害的倍率」，不再写固定的 armor_damage/flesh_damage
        tier.addProperty("armor_damage_multiplier", BulletTier.defaultArmorDamageMultiplier(level));
        tier.addProperty("flesh_damage_multiplier", BulletTier.defaultFleshDamageMultiplier(level));
        JsonArray items = new JsonArray();
        items.add("tacz:ammo");
        tier.add("items", items);
        tier.add("tags", new JsonArray());
        return tier;
    }

    private static JsonObject matrixJson(int ammoLevel, int armorLevel) {
        int delta = ammoLevel - armorLevel;
        double flesh;
        double armorDamage;
        if (delta >= 2) {
            flesh = 1.00D;
            armorDamage = 1.00D;
        } else if (delta == 1) {
            flesh = 0.90D;
            armorDamage = 1.00D;
        } else if (delta == 0) {
            flesh = 0.60D;
            armorDamage = 1.67D;
        } else if (delta == -1) {
            flesh = 0.35D;
            armorDamage = 2.00D;
        } else {
            flesh = 0.20D;
            armorDamage = 2.67D;
        }
        JsonObject entry = new JsonObject();
        entry.addProperty("ammo_level", ammoLevel);
        entry.addProperty("armor_level", armorLevel);
        entry.addProperty("flesh_multiplier", flesh);
        entry.addProperty("armor_damage_multiplier", armorDamage);
        return entry;
    }

    /** 可选整数参数（未出现在本次命令中 → {@code null}）。 */
    private static Integer optionalInt(CommandContext<CommandSourceStack> ctx, String name) {
        try {
            return IntegerArgumentType.getInteger(ctx, name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // magazine 编辑
    // ------------------------------------------------------------------

    private static int create(CommandContext<CommandSourceStack> ctx) {
        String id = id(ctx);
        MagazineConfig.MagazineRule existing = find(id);
        int capacity = existing == null ? -1 : existing.capacity();
        List<String> ammoIds = existing == null ? List.of() : existing.ammoIds();
        List<String> tags = existing == null ? List.of() : existing.ammoTags();
        return save(ctx, MagazineConfig.setRule(id, capacity, ammoIds, tags), "create.ok", id);
    }

    private static int remove(CommandContext<CommandSourceStack> ctx) {
        String id = id(ctx);
        if (find(id) == null) {
            ctx.getSource().sendFailure(Component.translatable(LANG_PREFIX + "remove.missing", id));
            return 0;
        }
        return save(ctx, MagazineConfig.removeRule(id), "remove.ok", id);
    }

    private static int capacity(CommandContext<CommandSourceStack> ctx) {
        String id = id(ctx);
        int capacity = IntegerArgumentType.getInteger(ctx, "capacity");
        MagazineConfig.MagazineRule existing = find(id);
        List<String> ammoIds = existing == null ? List.of() : existing.ammoIds();
        List<String> tags = existing == null ? List.of() : existing.ammoTags();
        boolean ok = MagazineConfig.setRule(id, capacity, ammoIds, tags);
        if (!ok) {
            ctx.getSource().sendFailure(Component.translatable(LANG_PREFIX + "save.fail", id));
            return 0;
        }
        if (capacity <= 0) {
            ctx.getSource().sendSuccess(
                    () -> Component.translatable(LANG_PREFIX + "capacity.default", id), true);
        } else {
            ctx.getSource().sendSuccess(
                    () -> Component.translatable(LANG_PREFIX + "capacity.ok", id, capacity), true);
        }
        return 1;
    }

    private static int addAmmo(CommandContext<CommandSourceStack> ctx) {
        return editList(ctx, true, true);
    }

    private static int removeAmmo(CommandContext<CommandSourceStack> ctx) {
        return editList(ctx, false, true);
    }

    private static int addTag(CommandContext<CommandSourceStack> ctx) {
        return editList(ctx, true, false);
    }

    private static int removeTag(CommandContext<CommandSourceStack> ctx) {
        return editList(ctx, false, false);
    }

    private static int editList(CommandContext<CommandSourceStack> ctx, boolean add, boolean ammo) {
        String id = id(ctx);
        String value = StringArgumentType.getString(ctx, ammo ? "ammoId" : "tag");
        MagazineConfig.MagazineRule existing = find(id);
        List<String> ammoIds = new ArrayList<>(existing == null ? List.of() : existing.ammoIds());
        List<String> tags = new ArrayList<>(existing == null ? List.of() : existing.ammoTags());
        List<String> target = ammo ? ammoIds : tags;
        if (add) {
            if (!target.contains(value)) {
                target.add(value);
            }
        } else if (!target.remove(value)) {
            ctx.getSource().sendFailure(Component.translatable(LANG_PREFIX
                    + (ammo ? "ammo.missing" : "tag.missing"), id, value));
            return 0;
        }
        int capacity = existing == null ? -1 : existing.capacity();
        boolean ok = MagazineConfig.setRule(id, capacity, ammoIds, tags);
        if (!ok) {
            ctx.getSource().sendFailure(Component.translatable(LANG_PREFIX + "save.fail", id));
            return 0;
        }
        String key = LANG_PREFIX + (ammo ? (add ? "ammo.added" : "ammo.removed")
                : (add ? "tag.added" : "tag.removed"));
        ctx.getSource().sendSuccess(() -> Component.translatable(key, id, value), true);
        return 1;
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static String id(CommandContext<CommandSourceStack> ctx) {
        return StringArgumentType.getString(ctx, "id").trim();
    }

    private static MagazineConfig.MagazineRule find(String id) {
        return MagazineConfig.get().rule(id);
    }

    private static int save(CommandContext<CommandSourceStack> ctx, boolean ok, String key, String id) {
        if (!ok) {
            ctx.getSource().sendFailure(Component.translatable(LANG_PREFIX + "save.fail", id));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.translatable(LANG_PREFIX + key, id), true);
        return 1;
    }
}
