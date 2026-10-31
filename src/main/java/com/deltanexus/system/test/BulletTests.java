package com.deltanexus.system.test;

import com.deltanexus.system.bullet.AmmoPlan;
import com.deltanexus.system.bullet.BulletAmmoNbt;
import com.deltanexus.system.bullet.BulletConfig;
import com.deltanexus.system.bullet.BulletItemCatalog;
import com.deltanexus.system.bullet.BulletMath;
import com.deltanexus.system.bullet.BulletReloadQueue;
import com.deltanexus.system.bullet.BulletService;
import com.deltanexus.system.bullet.BulletTaczAccess;
import com.deltanexus.system.bullet.BulletTier;
import com.deltanexus.system.bullet.BulletText;
import com.deltanexus.system.bullet.MagazineConfig;
import com.deltanexus.system.client.ClientBulletState;
import com.deltanexus.system.compat.TaczRuntime;
import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.server.BulletCommand;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

/**
 * 子弹分级 / 混合弹夹 GameTest（W7 模块四）。
 *
 * <p>覆盖：{@code bullets.json} / {@code magazines.json} 默认文件与装载、坏 JSON 回落、
 * 等级与数值夹取、默认伤害矩阵（同级/高级打低级/低级打高级/打肉体）、
 * {@link BulletMath} 结算、{@link AmmoPlan} 换弹推演与槽位重排、弹匣包含关系规则、
 * 逐发等级 NBT 生命周期、客户端子弹等级状态机。</p>
 *
 * <p><b>隔离纪律</b>：临时目录建在 {@code build/tmp-w7bullet-*}，每个用例先注入临时目录，
 * {@code finally} 里清理缓存并删除目录，绝不读写真实 config。</p>
 */
public final class BulletTests {

    private static final String TEMP_PREFIX = "tmp-w7bullet-";

    /** GameTest 需要实例化测试类，构造器必须公有。 */
    public BulletTests() {
    }

    /** Forge/GameTest 入口：注册本类全部用例。 */
    public static void register() {
        GameTestRegistry.register(BulletTests.class);
    }

    // ------------------------------------------------------------------
    // 1. 默认文件与装载
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void defaultFilesWrittenAndLoaded(GameTestHelper helper) {
        Path base = tempBase("defaults");
        try {
            BulletConfig.writeDefaultIfMissing(base);
            MagazineConfig.writeDefaultIfMissing(base);
            check(helper, Files.exists(base.resolve(BulletConfig.BULLETS_FILE)), "缺少默认 bullets.json");
            check(helper, Files.exists(base.resolve(MagazineConfig.MAGAZINES_FILE)), "缺少默认 magazines.json");

            BulletConfig config = BulletConfig.load(base);
            check(helper, config.tiers().size() == 6, "默认子弹分级应为 6，实际 " + config.tiers().size());
            check(helper, config.defaultLevel() == 1, "默认子弹等级应为 1");
            check(helper, close(config.headshotMultiplier(), 1.5D), "爆头倍率默认 1.5");
            check(helper, close(config.limbMultiplier(), 0.75D), "肢体倍率默认 0.75");
            check(helper, config.tierByLevel(3).armorPenetration() == 30.0D, "3 级穿透应为 30");
            // W11 需求③：分级数值是「相对当前枪械伤害的倍率」
            check(helper, close(config.tierByLevel(1).fleshDamageMultiplier(), 0.6D), "1 级肉伤倍率应为 0.6");
            check(helper, close(config.tierByLevel(1).armorDamageMultiplier(), 0.5D), "1 级护甲倍率应为 0.5");
            check(helper, close(config.tierByLevel(3).fleshDamageMultiplier(), 0.8D), "3 级肉伤倍率应为 0.8");
            check(helper, close(config.tierByLevel(3).armorDamageMultiplier(), 0.7D), "3 级护甲倍率应为 0.7");
            check(helper, close(config.tierByLevel(6).fleshDamageMultiplier(), 1.1D), "6 级肉伤倍率应为 1.1");
            check(helper, close(config.tierByLevel(6).armorDamageMultiplier(), 1.0D), "6 级护甲倍率应为 1.0");
            check(helper, config.tierByLevel(0).level() == BulletTier.MIN_LEVEL, "等级 0 应夹到最低级");

            MagazineConfig magazines = MagazineConfig.load(base);
            check(helper, magazines.rules().isEmpty(), "默认为空弹匣规则表");
            check(helper, magazines.defaultAllow(), "默认未命中规则应放行");
        } finally {
            cleanup(base);
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 2. 等级 / 数值夹取与 JSON 往返
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void tierClampAndJsonRoundTrip(GameTestHelper helper) {
        check(helper, BulletTier.clampLevel(0) == BulletTier.MIN_LEVEL, "等级 0 应夹到最低级");
        check(helper, BulletTier.clampLevel(99) == BulletTier.MAX_LEVEL, "等级 99 应夹到最高级");
        check(helper, close(BulletTier.clampStat(-5.0D), 0.0D), "数值负数应夹到 0");
        check(helper, close(BulletTier.clampStat(1.0E9D), BulletTier.MAX_STAT), "数值超上限应夹取");

        JsonObject json = new JsonObject();
        json.addProperty("id", "ap");
        json.addProperty("level", 99);
        json.addProperty("armor_penetration", 45.0D);
        json.addProperty("armor_damage_multiplier", 0.05D);
        json.addProperty("flesh_damage_multiplier", 1.25D);
        json.addProperty("unknown_field", "ignored");
        JsonArray items = new JsonArray();
        items.add("tacz:ammo");
        json.add("items", items);
        BulletTier tier = BulletTier.fromJson(json);
        check(helper, tier.level() == BulletTier.MAX_LEVEL, "反序列化应夹取等级");
        check(helper, close(tier.armorPenetration(), 45.0D), "穿透应保留");
        check(helper, close(tier.armorDamageMultiplier(), 0.05D), "护甲倍率应保留");
        check(helper, close(tier.fleshDamageMultiplier(), 1.25D), "肉伤倍率应保留");
        check(helper, "ap".equals(tier.id()), "id 应保留");

        JsonObject back = tier.toJson();
        // W11 需求③：新文件只写倍率键，绝不回写旧键
        check(helper, !back.has("armor_damage"), "toJson 不得再写旧键 armor_damage");
        check(helper, !back.has("flesh_damage"), "toJson 不得再写旧键 flesh_damage");
        BulletTier again = BulletTier.fromJson(back);
        check(helper, again.equals(tier), "JSON 往返应完全一致");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 2b. 旧键迁移（W11 需求③）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void legacyTierKeysMigrate(GameTestHelper helper) {
        // armor_damage 旧语义是「固定护甲伤害」，基准 3.0 → 倍率 = 旧值 / 3.0
        // flesh_damage 旧语义是「固定肉伤」，基准 20.0 → 倍率 = 旧值 / 20.0
        JsonObject legacy = new JsonObject();
        legacy.addProperty("id", "old");
        legacy.addProperty("level", 2);
        legacy.addProperty("armor_penetration", 20.0D);
        legacy.addProperty("armor_damage", 3.6D);
        legacy.addProperty("flesh_damage", 50.0D);
        BulletTier tier = BulletTier.fromJson(legacy);
        check(helper, close(tier.armorDamageMultiplier(), 3.6D / 3.0D), "旧 armor_damage 应按 /3 迁移");
        check(helper, close(tier.fleshDamageMultiplier(), 2.5D), "旧 flesh_damage 应按 /20 迁移");
        check(helper, !tier.toJson().has("armor_damage"), "迁移后不得再写旧键");

        // 旧值缺失 / 为负 → 不产生负倍率
        JsonObject negative = new JsonObject();
        negative.addProperty("level", 2);
        negative.addProperty("armor_damage", -6.0D);
        negative.addProperty("flesh_damage", -20.0D);
        BulletTier clamped = BulletTier.fromJson(negative);
        check(helper, close(clamped.armorDamageMultiplier(), 0.0D), "旧值负数应夹到 0");
        check(helper, close(clamped.fleshDamageMultiplier(), 0.0D), "旧值负数应夹到 0");

        // 新键优先于旧键
        JsonObject both = new JsonObject();
        both.addProperty("level", 2);
        both.addProperty("armor_damage", 3.0D);
        both.addProperty("armor_damage_multiplier", 0.9D);
        both.addProperty("flesh_damage", 20.0D);
        both.addProperty("flesh_damage_multiplier", 1.4D);
        BulletTier mixed = BulletTier.fromJson(both);
        check(helper, close(mixed.armorDamageMultiplier(), 0.9D), "新键应优先");
        check(helper, close(mixed.fleshDamageMultiplier(), 1.4D), "新键应优先");

        // 整份配置读盘也要迁移：写一份只含旧键的 bullets.json
        Path base = tempBase("legacy");
        try {
            Files.createDirectories(base);
            JsonObject file = new JsonObject();
            file.addProperty("version", 1);
            file.addProperty("default_level", 1);
            file.addProperty("default_armor_level", 0);
            JsonArray tiers = new JsonArray();
            JsonObject onlyLegacy = new JsonObject();
            onlyLegacy.addProperty("id", "tier_4");
            onlyLegacy.addProperty("level", 4);
            onlyLegacy.addProperty("armor_penetration", 40.0D);
            onlyLegacy.addProperty("armor_damage", 3.0D);
            onlyLegacy.addProperty("flesh_damage", 60.0D);
            tiers.add(onlyLegacy);
            file.add("tiers", tiers);
            JsonConfigWriter.writeJsonNow(base.resolve(BulletConfig.BULLETS_FILE), file);
            BulletConfig config = BulletConfig.load(base);
            check(helper, close(config.tierByLevel(4).armorDamageMultiplier(), 1.0D),
                    "读盘旧 armor_damage 3.0 应迁移为 ×1.0");
            check(helper, close(config.tierByLevel(4).fleshDamageMultiplier(), 3.0D),
                    "读盘旧 flesh_damage 60 应迁移为 ×3.0");
        } catch (IOException e) {
            check(helper, false, "写临时 bullets.json 失败：" + e);
        } finally {
            cleanup(base);
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 3. 默认伤害矩阵（四组合）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void matrixDefaultCombinations(GameTestHelper helper) {
        Path base = tempBase("matrix");
        try {
            BulletConfig.writeDefaultIfMissing(base);
            BulletConfig config = BulletConfig.load(base);
            // 高级弹打低级甲（Δ≥2）
            check(helper, close(config.fleshMultiplier(6, 1), 1.00D), "高级弹打低级甲肉伤倍率应为 1.0");
            check(helper, close(config.armorDamageMultiplier(6, 1), 1.00D), "高级弹打低级甲护甲伤害倍率应为 1.0");
            // 同等级（Δ=0）
            check(helper, close(config.fleshMultiplier(3, 3), 0.60D), "同级肉伤倍率应为 0.6");
            check(helper, close(config.armorDamageMultiplier(3, 3), 1.67D), "同级护甲伤害倍率应为 1.67");
            // 低级弹打高级甲（Δ≤-2）
            check(helper, close(config.fleshMultiplier(1, 6), 0.20D), "低级弹打高级甲肉伤倍率应为 0.2");
            check(helper, close(config.armorDamageMultiplier(1, 6), 2.67D), "低级弹打高级甲护甲伤害倍率应为 2.67");
            // 打肉体（无甲）
            check(helper, close(config.fleshMultiplier(2, 0), 1.00D), "无护甲肉伤倍率应为 1.0");
            check(helper, close(config.armorDamageMultiplier(2, 0), 0.0D), "无护甲不应扣护甲耐久");
        } finally {
            cleanup(base);
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 4. BulletMath 结算
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void bulletMathResolve(GameTestHelper helper) {
        Path base = tempBase("math");
        try {
            BulletConfig.writeDefaultIfMissing(base);
            BulletConfig config = BulletConfig.load(base);

            // W11 需求③：护甲耐久伤害 = round(基础伤害 × tier.护甲倍率 × 矩阵护甲倍率)
            // 6 级弹（护甲倍率 1.0）打 1 级甲（矩阵 1.0），基础 100 → 100
            BulletMath.Result full = BulletMath.resolve(config, 6, 1, 100.0F);
            check(helper, close(full.fleshMultiplier(), 1.1D), "完全穿透肉伤倍率应为 1.1（tier 1.1 × 矩阵 1.0）");
            check(helper, full.armorDurability() == 100, "完全穿透护甲耐久应为 100，实际 " + full.armorDurability());
            check(helper, BulletMath.fullPenetration(6, 1), "Δ≥2 应判为完全穿透");

            // 1 级弹（护甲倍率 0.5）打 6 级甲（矩阵 2.67），基础 100：
            // 100 × 0.5 × 2.67 = 133.5（double 舍入后恰为 133.5）→ round = 134
            BulletMath.Result under = BulletMath.resolve(config, 1, 6, 100.0F);
            check(helper, close(under.fleshMultiplier(), 0.12D), "被挡肉伤倍率应为 0.12（0.6 × 0.2）");
            check(helper, under.armorDurability() == 134, "被挡护甲耐久应为 134，实际 " + under.armorDurability());
            check(helper, BulletMath.underPenetration(1, 6), "Δ≤-2 应判为被挡");
            check(helper, BulletMath.sameLevel(3, 3), "同级判定");
            check(helper, BulletMath.fleshOnly(0), "无甲应判为纯肉体");

            // 打肉体：3 级弹（肉伤倍率 0.8）× 矩阵 1.0 = 0.8，基础 100 → 肉伤 80，不扣护甲
            BulletMath.Result flesh = BulletMath.resolve(config, 3, 0, 100.0F);
            check(helper, flesh.armorDurability() == 0, "打肉体不应扣护甲耐久");
            check(helper, close(flesh.fleshMultiplier(), 0.8D), "打肉体肉伤倍率应为 0.8");
            check(helper, close(BulletMath.fleshDamage(100.0F, flesh.fleshMultiplier()), 80.0D),
                    "最终肉伤 = 基础 × 肉伤倍率");
            check(helper, close(BulletMath.fleshDamage(100.0F, 0.6D), 60.0D), "肉伤缩放应为 60");

            // 旧签名 = baseAmount 1（兼容旧调用/展示）
            BulletMath.Result legacy = BulletMath.resolve(config, 6, 1);
            check(helper, close(legacy.fleshMultiplier(), 1.1D), "旧签名肉伤倍率应与新签名一致");
            check(helper, legacy.armorDurability() == 1, "旧签名护甲耐久应为 round(1×1.0×1.0)=1");

            // 异常基础伤害：NaN/负值不能变成负数护甲耐久或负数肉伤
            check(helper, BulletMath.resolve(config, 6, 1, Float.NaN).armorDurability() == 0,
                    "NaN 基础伤害不应扣护甲耐久");
            check(helper, BulletMath.fleshDamage(-5.0F, 1.0D) == 0.0F, "负基础伤害肉伤应为 0");
            check(helper, BulletMath.resolve(config, 6, 1, 1.0E9F).armorDurability()
                    == BulletMath.MAX_ARMOR_DURABILITY, "护甲耐久伤害应夹到上限");
        } finally {
            cleanup(base);
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 4b. 倍率展示格式（W11 需求③④⑤，HUD/轮盘/tooltip/指令共用）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void bulletTextMultiplierFormat(GameTestHelper helper) {
        check(helper, "×0.6".equals(BulletText.multiplier(0.6D)), "0.6 应显示 ×0.6");
        check(helper, "×1.2".equals(BulletText.multiplier(1.2D)), "1.2 应显示 ×1.2");
        check(helper, "×2.0".equals(BulletText.multiplier(2.0D)), "整数倍率应保留一位小数");
        check(helper, "×1.25".equals(BulletText.multiplier(1.25D)), "两位小数应保留");
        check(helper, "×0.0".equals(BulletText.multiplier(-1.0D)), "负倍率按 0 显示");
        check(helper, "×0.0".equals(BulletText.multiplier(Double.NaN)), "NaN 按 0 显示");
        check(helper, "30".equals(BulletText.formatStat(30.0D)), "整数数值不带小数");
        check(helper, "30.50".equals(BulletText.formatStat(30.5D)), "非整数数值保留两位");

        BulletTier tier = new BulletTier("t", 3, 30.0D, 0.8D, 1.2D, List.of(), List.of());
        check(helper, "肉伤 ×1.2 / 护甲 ×0.8".equals(BulletText.multiplierSummary(tier)),
                "倍率摘要格式应为「肉伤 ×1.2 / 护甲 ×0.8」，实际 " + BulletText.multiplierSummary(tier));
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 4c. 无枪门禁的纯逻辑（W11 需求②）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void reloadKeyGateWithoutGun(GameTestHelper helper) {
        // 按键门禁（client/bullet/BulletReloadKeyHandler）的判据就是 BulletTaczAccess.isGun：
        // 主手不是 TACZ 枪 → press/release/tick 全部 no-op，不长按开轮盘、不发选级包。
        // 这里只断言可在专用服务端运行的纯谓词；客户端 Minecraft 依赖无法在 GameTest 里加载。
        check(helper, !BulletTaczAccess.isGun(null), "null 不应被判为 TACZ 枪");
        check(helper, !BulletTaczAccess.isGun(ItemStack.EMPTY), "空手不应被判为 TACZ 枪");
        check(helper, !BulletTaczAccess.isGun(new ItemStack(Items.ARROW)), "箭矢不应被判为 TACZ 枪");
        check(helper, !BulletTaczAccess.isAmmo(new ItemStack(Items.ARROW)),
                "箭矢不应被判为 TACZ 弹药（客户端不会因此发选级包）");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 5. AmmoPlan 换弹推演
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void ammoPlanReloadOrder(GameTestHelper helper) {
        List<AmmoPlan.AmmoSlot> slots = List.of(
                new AmmoPlan.AmmoSlot(0, 2, 1, false),
                new AmmoPlan.AmmoSlot(1, 3, 3, false),
                new AmmoPlan.AmmoSlot(2, 1, 3, false));
        // 不干预：按槽位顺序，先 1 级再 3 级
        AmmoPlan.Plan raw = AmmoPlan.planReload(slots, 4, 0);
        check(helper, raw.levels().equals(List.of(1, 1, 3, 3)), "顺序消耗应为 [1,1,3,3]，实际 " + raw.levels());
        check(helper, raw.orderedSlots().equals(List.of(0, 1)),
                "参与消耗的槽位应为 0,1（凑够 4 发后不再取第 3 槽）");
        check(helper, raw.count() == 4, "计划发数应为 4");

        // 选中 3 级：3 级堆提前
        AmmoPlan.Plan selected = AmmoPlan.planReload(slots, 4, 3);
        check(helper, selected.levels().equals(List.of(3, 3, 3, 3)), "选中 3 级应优先消耗，实际 " + selected.levels());

        // 重排后的顺序
        List<AmmoPlan.AmmoSlot> reordered = AmmoPlan.reorderForSelection(slots, 3);
        check(helper, reordered.get(0).slot() == 1 && reordered.get(1).slot() == 2,
                "3 级堆应被提前");

        // 交换指令：应用后应得到与 reorderForSelection 相同的槽位顺序
        List<AmmoPlan.AmmoSlot> copy = new java.util.ArrayList<>(slots);
        for (AmmoPlan.Swap swap : AmmoPlan.swapsForSelection(slots, 3)) {
            int from = indexOfSlot(copy, swap.from());
            int to = indexOfSlot(copy, swap.to());
            check(helper, from >= 0 && to >= 0, "交换指令应指向真实弹药槽");
            AmmoPlan.AmmoSlot tmp = copy.get(from);
            copy.set(from, copy.get(to));
            copy.set(to, tmp);
        }
        for (int i = 0; i < copy.size(); i++) {
            check(helper, copy.get(i).slot() == reordered.get(i).slot(),
                    "交换后槽位顺序应与重排结果一致（第 " + i + " 位）");
        }

        // 弹药不足：只推演实际可用发数
        AmmoPlan.Plan shortPlan = AmmoPlan.planReload(slots, 9, 0);
        check(helper, shortPlan.count() == 6, "最多只能消耗 6 发，实际 " + shortPlan.count());
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 6. 弹匣包含关系与编辑
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void magazineRulesAcceptAndEdit(GameTestHelper helper) {
        Path base = tempBase("magazine");
        try {
            JsonObject json = new JsonObject();
            json.addProperty("version", 1);
            json.addProperty("default_allow", true);
            JsonArray array = new JsonArray();
            JsonObject rule = new JsonObject();
            rule.addProperty("id", "tacz:mag_extended");
            rule.addProperty("capacity", 45);
            JsonArray ammoIds = new JsonArray();
            ammoIds.add("tacz:ammo_762");
            rule.add("ammo_ids", ammoIds);
            array.add(rule);
            json.add("magazines", array);
            JsonConfigWriter.writeJsonNow(base.resolve(MagazineConfig.MAGAZINES_FILE), json);

            MagazineConfig config = MagazineConfig.load(base);
            check(helper, config.capacityOf("tacz:mag_extended") == 45, "容量覆盖应为 45");
            check(helper, config.accepts("tacz:mag_extended", "tacz:ammo_762", null), "白名单弹药应接受");
            check(helper, !config.accepts("tacz:mag_extended", "tacz:ammo_556", null), "白名单外弹药应拒绝");
            check(helper, config.accepts("tacz:mag_other", "tacz:ammo_556", null), "未命中规则应走默认放行");
            check(helper, config.magazinesFor("tacz:ammo_762", null).size() == 1, "反查弹匣应有 1 条");

            // 管理员编辑：新增 → 落盘 → 删除
            check(helper, MagazineConfig.setRule("tacz:mag_small", 10, List.of(), List.of("tacz:ammo")),
                    "新增弹匣规则应写盘成功");
            check(helper, Files.exists(base.resolve(MagazineConfig.MAGAZINES_FILE)), "写盘后文件应存在");
            MagazineConfig reloaded = MagazineConfig.load(base);
            check(helper, reloaded.capacityOf("tacz:mag_small") == 10, "新增规则应被重新装载");
            check(helper, MagazineConfig.removeRule("tacz:mag_small"), "删除弹匣规则应成功");
            check(helper, !MagazineConfig.removeRule("tacz:mag_small"), "重复删除应返回 false");
        } finally {
            cleanup(base);
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 7. 坏 JSON 回落
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void brokenJsonFallsBackToDefaults(GameTestHelper helper) {
        Path base = tempBase("broken");
        try {
            Files.createDirectories(base);
            Files.writeString(base.resolve(BulletConfig.BULLETS_FILE), "{ not json !!");
            Files.writeString(base.resolve(MagazineConfig.MAGAZINES_FILE), "{ not json !!");
            BulletConfig config = BulletConfig.load(base);
            check(helper, config.tiers().size() == 6, "坏 JSON 应回落到默认分级，实际 " + config.tiers().size());
            MagazineConfig magazines = MagazineConfig.load(base);
            check(helper, magazines.rules().isEmpty(), "坏 JSON 应回落到空规则表");
        } catch (IOException e) {
            helper.fail("写入坏 JSON 失败：" + e);
        } finally {
            cleanup(base);
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 8. 逐发等级 NBT 生命周期
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void magazineLevelsNbtLifecycle(GameTestHelper helper) {
        ItemStack gun = new ItemStack(Items.PAPER);
        check(helper, BulletAmmoNbt.magazineLevels(gun).isEmpty(), "初始弹匣等级列表应为空");

        BulletAmmoNbt.pushMagazineLevel(gun, 1);
        BulletAmmoNbt.pushMagazineLevel(gun, 2);
        BulletAmmoNbt.pushMagazineLevel(gun, 3);
        check(helper, BulletAmmoNbt.magazineLevels(gun).equals(List.of(1, 2, 3)), "逐发等级应为 [1,2,3]");
        check(helper, BulletAmmoNbt.peekFrontMagazineLevel(gun) == 1, "首发生效等级应为 1");
        check(helper, BulletAmmoNbt.removeFrontMagazineLevel(gun) == 1, "应弹出 1 级");
        check(helper, BulletAmmoNbt.magazineLevels(gun).equals(List.of(2, 3)), "弹出后应为 [2,3]");

        BulletAmmoNbt.syncMagazineLevels(gun, 4, 1);
        check(helper, BulletAmmoNbt.magazineLevels(gun).equals(List.of(2, 3, 1, 1)), "补齐后应为 [2,3,1,1]");
        BulletAmmoNbt.syncMagazineLevels(gun, 1, 1);
        check(helper, BulletAmmoNbt.magazineLevels(gun).equals(List.of(2)), "截断后应为 [2]");

        BulletAmmoNbt.setMagazineLevels(gun, List.of(4, 4));
        check(helper, BulletAmmoNbt.magazineLevels(gun).equals(List.of(4, 4)), "整表写入应为 [4,4]");
        BulletAmmoNbt.clearMagazineLevels(gun);
        check(helper, BulletAmmoNbt.magazineLevels(gun).isEmpty(), "清空后应为空");

        ItemStack ammo = new ItemStack(Items.ARROW);
        check(helper, !BulletAmmoNbt.hasExplicitAmmoLevel(ammo), "初始弹药无显式等级");
        check(helper, BulletAmmoNbt.ammoLevel(ammo) >= BulletTier.MIN_LEVEL,
                "未标记弹药应回落到配置默认等级（≥1）");
        BulletAmmoNbt.setAmmoLevel(ammo, 5);
        check(helper, BulletAmmoNbt.hasExplicitAmmoLevel(ammo), "标记后应有显式等级");
        check(helper, BulletAmmoNbt.ammoLevel(ammo) == 5, "弹药等级应为 5");
        BulletAmmoNbt.setAmmoLevel(ammo, 99);
        check(helper, BulletAmmoNbt.ammoLevel(ammo) == BulletTier.MAX_LEVEL, "弹药等级应夹取");

        Entity arrow = EntityType.ARROW.create(helper.getLevel());
        if (arrow == null) {
            helper.fail("无法创建测试实体");
            return;
        }
        BulletAmmoNbt.setBulletLevel(arrow, 7);
        check(helper, BulletAmmoNbt.bulletLevel(arrow) == 7, "子弹实体等级应为 7");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 9. 客户端子弹等级状态机
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void clientBulletStateCycle(GameTestHelper helper) {
        ClientBulletState.clear();
        check(helper, !ClientBulletState.hasLevels(), "初始应无可用等级");
        ClientBulletState.update(2, new int[]{5, 2, 3, 5, 0, -1});
        check(helper, ClientBulletState.hasLevels(), "更新后应有可用等级");
        check(helper, ClientBulletState.selectedLevel() == 2, "选中等级应为 2");
        int[] levels = ClientBulletState.availableLevels();
        check(helper, levels.length == 3, "可用等级应去重为 3 个，实际 " + levels.length);
        check(helper, levels[0] == 2 && levels[1] == 3 && levels[2] == 5, "可用等级应升序");
        check(helper, ClientBulletState.nextLevel(2) == 3, "2 级下一级应为 3");
        check(helper, ClientBulletState.nextLevel(5) == 2, "5 级下一级应回卷到 2");
        check(helper, ClientBulletState.nextLevel(9) == 2, "当前等级不在集合时应取第一个");
        ClientBulletState.update(4, new int[]{4});
        check(helper, ClientBulletState.nextLevel(4) == 4, "仅一个等级时循环不变");
        ClientBulletState.clear();
        check(helper, !ClientBulletState.hasLevels(), "清空后应无可用等级");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 10. 分级弹药目录：NBT 等级 / 夹取
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void catalogTieredStackNbt(GameTestHelper helper) {
        check(helper, BulletItemCatalog.tiered(ItemStack.EMPTY, 3).isEmpty(), "空物品应返回空栈");
        check(helper, BulletItemCatalog.tiered(null, 3).isEmpty(), "null 物品应返回空栈");

        ItemStack base = new ItemStack(Items.ARROW, 16);
        ItemStack tier5 = BulletItemCatalog.tiered(base, 5);
        check(helper, tier5.getItem() == Items.ARROW, "分级弹药应保持原 item id");
        check(helper, tier5.getCount() == 16, "分级弹药应保持原数量");
        check(helper, BulletAmmoNbt.hasExplicitAmmoLevel(tier5), "应写入 dn.BulletTier");
        check(helper, BulletAmmoNbt.ammoLevel(tier5) == 5, "等级应为 5");
        check(helper, !BulletAmmoNbt.hasExplicitAmmoLevel(base), "原物品不应被修改");

        check(helper, BulletAmmoNbt.ammoLevel(BulletItemCatalog.tiered(base, 0)) == 1, "等级 0 应夹到 1");
        check(helper, BulletAmmoNbt.ammoLevel(BulletItemCatalog.tiered(base, 99)) == 16, "等级 99 应夹到 16");

        List<ItemStack> many = BulletItemCatalog.tiered(base, new int[]{2, 7, 7});
        check(helper, many.size() == 3, "等级列表应逐项生成 3 个");
        check(helper, BulletAmmoNbt.ammoLevel(many.get(1)) == 7, "第二个应为 7 级");
        check(helper, BulletItemCatalog.tiered(base, new int[0]).isEmpty(), "空等级列表应返回空");

        check(helper, BulletItemCatalog.stackForId("minecraft:arrow").getItem() == Items.ARROW,
                "合法 id 应解析出物品");
        check(helper, BulletItemCatalog.stackForId("tacz:not_installed").isEmpty(), "未知 id 应为空栈");
        check(helper, BulletItemCatalog.stackForId("不是 id").isEmpty(), "非法 id 应为空栈");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 11. 创造页条目编排（纯逻辑：空 / 多 id / 未知 / 数量）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void catalogCreateTabEntries(GameTestHelper helper) {
        check(helper, BulletItemCatalog.createTabEntries(List.of(), 6, 0).isEmpty(), "空 id 列表应无条目");
        check(helper, BulletItemCatalog.createTabEntries(null, 6, 0).isEmpty(), "null id 列表应无条目");

        List<ItemStack> entries = BulletItemCatalog.createTabEntries(
                List.of("minecraft:arrow", "minecraft:paper"), 3, 0);
        check(helper, entries.size() == 6, "2 个 id × 3 级应为 6 条，实际 " + entries.size());
        check(helper, entries.get(0).getItem() == Items.ARROW, "首条应为箭矢 1 级");
        check(helper, entries.get(2).getItem() == Items.ARROW, "第 3 条仍应为箭矢");
        check(helper, entries.get(3).getItem() == Items.PAPER, "第 4 条应为纸（外层按 id）");
        for (int level = 1; level <= 3; level++) {
            ItemStack stack = entries.get(level - 1);
            check(helper, BulletAmmoNbt.ammoLevel(stack) == level, "内层等级应升序，第 " + level + " 条");
            check(helper, stack.getCount() == 64, "countPerEntry<=0 应取整组数量");
        }

        List<ItemStack> fixed = BulletItemCatalog.createTabEntries(List.of("minecraft:arrow"), 2, 3);
        check(helper, fixed.size() == 2 && fixed.get(0).getCount() == 3, "指定数量应生效");

        List<ItemStack> dedup = BulletItemCatalog.createTabEntries(
                List.of("minecraft:arrow", "minecraft:arrow", "tacz:missing_ammo"), 2, 0);
        check(helper, dedup.size() == 2, "重复 id 与未知 id 都只保留一份有效条目");

        check(helper, BulletItemCatalog.createTabEntries(List.of("minecraft:arrow"), 0, 0).size() == 1,
                "maxLevel 0 应夹到 1 级");
        check(helper, BulletItemCatalog.createTabEntries(List.of("minecraft:arrow"), 99, 0).size() == 16,
                "maxLevel 99 应夹到 16 级");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 12. /dn bullet generate 的纯逻辑部分
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void commandGenerateTiersJson(GameTestHelper helper) {
        Path base = tempBase("generate");
        try {
            BulletConfig config = BulletConfig.load(base);
            JsonObject json = BulletCommand.generateTiers(4, config);
            JsonArray tiers = json.getAsJsonArray("tiers");
            check(helper, tiers.size() == 4, "应生成 4 级，实际 " + tiers.size());
            check(helper, close(json.get("headshot_multiplier").getAsDouble(), 1.5D), "标量应沿用配置");
            check(helper, close(json.get("limb_multiplier").getAsDouble(), 0.75D), "肢体倍率应沿用配置");

            JsonObject tier3 = tiers.get(2).getAsJsonObject();
            check(helper, tier3.get("id").getAsString().equals("tier_3"), "id 应为 tier_3");
            check(helper, tier3.get("level").getAsInt() == 3, "level 应为 3");
            check(helper, close(tier3.get("armor_penetration").getAsDouble(), 30.0D), "穿透 10×级");
            // W11 需求③：生成文件写倍率键（旧键 armor_damage/flesh_damage 不再出现）
            check(helper, !tier3.has("armor_damage"), "生成文件不得写旧键 armor_damage");
            check(helper, !tier3.has("flesh_damage"), "生成文件不得写旧键 flesh_damage");
            check(helper, close(tier3.get("armor_damage_multiplier").getAsDouble(), 0.7D),
                    "护甲倍率 0.5+0.1×(级-1)");
            check(helper, close(tier3.get("flesh_damage_multiplier").getAsDouble(), 0.8D),
                    "肉伤倍率 0.6+0.1×(级-1)");
            check(helper, tier3.getAsJsonArray("items").get(0).getAsString().equals("tacz:ammo"),
                    "items 应默认 tacz:ammo");

            check(helper, json.getAsJsonArray("matrix").size() == 16, "矩阵应为 4×4");
            check(helper, BulletCommand.generateTiers(0, config).getAsJsonArray("tiers").size() == 1,
                    "levels 0 应夹到 1 级");
            check(helper, BulletCommand.generateTiers(99, config).getAsJsonArray("tiers").size() == 16,
                    "levels 99 应夹到 16 级");

            JsonConfigWriter.writeJsonNow(base.resolve(BulletConfig.BULLETS_FILE), json);
            BulletConfig reloaded = BulletConfig.load(base);
            check(helper, reloaded.tiers().size() == 4, "落盘后应能回读 4 级");
            check(helper, close(reloaded.tierByLevel(4).fleshDamageMultiplier(), 0.9D),
                    "回读 4 级肉伤倍率应为 0.9");
            check(helper, close(reloaded.tierByLevel(4).armorDamageMultiplier(), 0.8D),
                    "回读 4 级护甲倍率应为 0.8");
            check(helper, reloaded.maxLevel() == 6, "maxLevel 下限仍为 6");
            check(helper, close(reloaded.fleshMultiplier(4, 4), 0.60D), "矩阵应按等级差重建");
        } finally {
            cleanup(base);
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 13. /dn bullet give 参数夹取
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void commandGiveClamp(GameTestHelper helper) {
        check(helper, BulletCommand.clampGiveLevel(0) == 1, "等级 0 应夹到 1");
        check(helper, BulletCommand.clampGiveLevel(-7) == 1, "负等级应夹到 1");
        check(helper, BulletCommand.clampGiveLevel(99) == 16, "等级 99 应夹到 16");
        check(helper, BulletCommand.clampGiveLevel(16) == 16, "等级 16 应保留");

        check(helper, BulletCommand.clampGiveCount(0) == 1, "数量 0 应夹到 1");
        check(helper, BulletCommand.clampGiveCount(-3) == 1, "负数量应夹到 1");
        check(helper, BulletCommand.clampGiveCount(999) == 64, "数量上限应夹到 64");
        check(helper, BulletCommand.clampGiveCount(64) == 64, "数量 64 应保留");
        check(helper, BulletItemCatalog.MIN_COUNT == 1 && BulletItemCatalog.MAX_COUNT == 64,
                "给予边界应为 1..64");

        check(helper, BulletCommand.clampGenerateLevels(0) == 1, "生成级数 0 应夹到 1");
        check(helper, BulletCommand.clampGenerateLevels(99) == 16, "生成级数上限 16");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 14. 无 TACZ 时的目录行为（不崩溃 / 空清单 / 不可给予）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void catalogWithoutTacz(GameTestHelper helper) {
        Path base = tempBase("catalog");
        try {
            BulletConfig.load(base);
            if (TaczRuntime.taczLoaded()) {
                // 环境里装了 TACZ：只验证调用不抛异常，具体清单交给集成环境
                check(helper, BulletItemCatalog.ammoItemIds() != null, "弹药清单不应为 null");
                check(helper, BulletItemCatalog.iconStack() != null, "创造页图标不应为 null");
                helper.succeed();
                return;
            }
            check(helper, BulletItemCatalog.ammoItemIds().isEmpty(), "未装 TACZ 时弹药清单应为空");
            check(helper, BulletItemCatalog.tabEntries().isEmpty(), "未装 TACZ 时创造页应为空");
            check(helper, !BulletItemCatalog.isTaczAmmo("minecraft:arrow"), "原版物品不是 TACZ 弹药");
            check(helper, BulletItemCatalog.giveStack("minecraft:arrow", 3, 8).isEmpty(),
                    "非 TACZ 弹药不应可给予");
            check(helper, BulletItemCatalog.iconStack().getItem() == Items.ARROW,
                    "无弹药时图标应回落箭矢");
        } finally {
            cleanup(base);
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 15. 弹药 id 规范化（纯逻辑，W7 收尾：真实弹种 AmmoId 口径）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void catalogNormalizeAmmoId(GameTestHelper helper) {
        check(helper, "tacz:308".equals(BulletItemCatalog.normalizeAmmoId("308")),
                "省略命名空间应补 tacz:");
        check(helper, "tacz:308".equals(BulletItemCatalog.normalizeAmmoId("  tacz:308  ")),
                "首尾空白应 trim");
        check(helper, "other:mag".equals(BulletItemCatalog.normalizeAmmoId("other:mag")),
                "其它命名空间应原样保留");
        check(helper, BulletItemCatalog.normalizeAmmoId(null) == null, "null 应返回 null");
        check(helper, BulletItemCatalog.normalizeAmmoId("") == null, "空串应返回 null");
        check(helper, BulletItemCatalog.normalizeAmmoId("   ") == null, "全空白应返回 null");
        check(helper, BulletItemCatalog.normalizeAmmoId("bad id") == null, "非法 id 应返回 null");
        check(helper, BulletItemCatalog.normalizeAmmoId("tacz:") == null, "缺路径应返回 null");

        check(helper, BulletItemCatalog.ammoIds() != null, "弹药 id 清单不应为 null");
        check(helper, BulletItemCatalog.ammoStack("tacz:definitely_missing", 1, 1).isEmpty(),
                "未知弹种应返回空栈");
        check(helper, BulletItemCatalog.giveStack("not_a_real_ammo_id", 1, 1).isEmpty(),
                "未知 id 不应可给予");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 16. W10 需求①：压弹时长配置与耗时公式
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void reloadTimingConfigAndFormula(GameTestHelper helper) {
        Path base = tempBase("reloadtime");
        try {
            BulletConfig.writeDefaultIfMissing(base);
            BulletConfig config = BulletConfig.load(base);
            check(helper, close(config.reloadTimeMultiplier(), 1.0D), "压弹倍率默认应为 1.0");
            check(helper, config.reloadKeyHoldMs() == BulletConfig.DEFAULT_RELOAD_KEY_HOLD_MS,
                    "长按阈值默认应为 300ms，实际 " + config.reloadKeyHoldMs());
            check(helper, config.reloadKeyHoldMs() >= BulletConfig.MIN_RELOAD_KEY_HOLD_MS
                            && config.reloadKeyHoldMs() <= BulletConfig.MAX_RELOAD_KEY_HOLD_MS,
                    "长按阈值应夹在 100..2000");

            // 2000ms 换弹 ÷ 30 发弹容量 × 1.0 ⇒ 每发 67ms（四舍五入）
            check(helper, BulletReloadQueue.delayMs(2000L, 30, 1.0D) == 67L,
                    "每发压弹耗时应为 67ms，实际 " + BulletReloadQueue.delayMs(2000L, 30, 1.0D));
            check(helper, BulletReloadQueue.delayMs(2000L, 30, 2.0D) == 133L, "倍率 2.0 时应翻倍");
            check(helper, BulletReloadQueue.delayMs(2500L, 8, 1.0D) == 313L, "2.5s/8 发应为 313ms");
            // 退化输入 ⇒ 0ms（即时装填，等价旧行为）
            check(helper, BulletReloadQueue.delayMs(2000L, 0, 1.0D) == 0L, "弹容量 0 应即时");
            check(helper, BulletReloadQueue.delayMs(0L, 30, 1.0D) == 0L, "换弹时长 0 应即时");
            check(helper, BulletReloadQueue.delayMs(-5L, 30, 1.0D) == 0L, "负换弹时长应即时");
            check(helper, BulletReloadQueue.delayMs(2000L, 30, 0.0D) == 0L, "倍率 0 应即时");
            check(helper, BulletReloadQueue.delayMs(2000L, 30, Double.NaN) == 0L, "非法倍率应即时");
            // 上限夹取
            check(helper, BulletReloadQueue.delayMs(30000L, 1, 20.0D) == BulletReloadQueue.MAX_DELAY_MS,
                    "超长耗时应夹到 60s");

            // 自定义倍率写盘生效；长按阈值低于下限应被夹取
            JsonObject json = new JsonObject();
            json.addProperty("reload_time_multiplier", 3.5D);
            json.addProperty("reload_key_hold_ms", 50);
            JsonConfigWriter.writeJsonNow(base.resolve(BulletConfig.BULLETS_FILE), json);
            BulletConfig custom = BulletConfig.load(base);
            check(helper, close(custom.reloadTimeMultiplier(), 3.5D), "自定义压弹倍率应生效");
            check(helper, custom.reloadKeyHoldMs() == BulletConfig.MIN_RELOAD_KEY_HOLD_MS,
                    "过低的长按阈值应夹到下限 100ms");
        } catch (Exception e) {
            helper.fail("reloadTimingConfigAndFormula: " + e);
        } finally {
            cleanup(base);
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 17. W10 需求②：原版弹药等级映射（vanilla_ammo_levels）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void vanillaAmmoLevelMapping(GameTestHelper helper) {
        Path base = tempBase("vanillaammo");
        try {
            BulletConfig.writeDefaultIfMissing(base);
            BulletConfig defaults = BulletConfig.load(base);
            check(helper, defaults.vanillaAmmoLevels().isEmpty(), "默认映射表应为空");
            check(helper, defaults.vanillaAmmoLevel("minecraft:arrow") == 0, "未配置的物品应返回 0");
            check(helper, defaults.defaultLevelOf("minecraft:arrow", java.util.Set.of())
                            == defaults.defaultLevel(),
                    "空映射时未标记弹药应回落到默认等级");

            JsonObject json = new JsonObject();
            JsonObject map = new JsonObject();
            map.addProperty("minecraft:arrow", 4);
            map.addProperty("  MineCraft:Snowball  ", 99);
            json.add("vanilla_ammo_levels", map);
            JsonConfigWriter.writeJsonNow(base.resolve(BulletConfig.BULLETS_FILE), json);
            BulletConfig config = BulletConfig.load(base);

            check(helper, config.vanillaAmmoLevel("minecraft:arrow") == 4, "映射 4 级应生效");
            check(helper, config.defaultLevelOf("minecraft:arrow", java.util.Set.of()) == 4,
                    "未写 NBT 的弹药应按映射取等级");
            check(helper, config.vanillaAmmoLevel("minecraft:snowball") == config.maxLevel(),
                    "映射键应归一化（小写/去空白）且等级夹到 max_level");
            check(helper, config.defaultLevelOf("minecraft:dirt", java.util.Set.of()) == config.defaultLevel(),
                    "未映射物品应回落默认等级");

            // 唯一入口 BulletAmmoNbt.ammoLevel：显式 NBT 优先于映射表
            ItemStack arrow = new ItemStack(Items.ARROW);
            check(helper, BulletAmmoNbt.ammoLevel(arrow) == 4, "无 NBT 的箭应按映射为 4 级");
            BulletAmmoNbt.setAmmoLevel(arrow, 6);
            check(helper, BulletAmmoNbt.ammoLevel(arrow) == 6, "显式 NBT 应优先于映射表");
        } catch (Exception e) {
            helper.fail("vanillaAmmoLevelMapping: " + e);
        } finally {
            cleanup(base);
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 18. W10 需求①③：客户端压弹进度与轮盘等级
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void clientReloadProgressAndWheel(GameTestHelper helper) {
        ClientBulletState.clear();
        check(helper, !ClientBulletState.isReloading(), "初始不应在压弹");
        ClientBulletState.setReloadProgress(600);
        check(helper, ClientBulletState.isReloading(), "设置进度后应处于压弹状态");
        check(helper, ClientBulletState.reloadTotalMs() == 600, "压弹总耗时应为 600ms");
        check(helper, ClientBulletState.remainingReloadMs() <= 600, "剩余时间不应超过总耗时");
        check(helper, ClientBulletState.reloadProgress() >= 0.0F
                && ClientBulletState.reloadProgress() <= 1.0F, "进度应落在 0..1");
        ClientBulletState.setReloadProgress(0);
        check(helper, !ClientBulletState.isReloading(), "总耗时 0 表示压弹结束");
        check(helper, ClientBulletState.remainingReloadMs() == 0, "结束后剩余时间应为 0");

        ClientBulletState.update(1, new int[]{1, 2, 3});
        int[] wheel = ClientBulletState.wheelLevels(3);
        check(helper, wheel.length == 3 && wheel[0] == 1 && wheel[2] == 3, "轮盘应列出 1..3");
        check(helper, ClientBulletState.highestAvailable() == 3, "最高可用等级应为 3");

        ClientBulletState.update(9, new int[]{9});
        int[] wide = ClientBulletState.wheelLevels(3);
        check(helper, wide.length == 9, "配置外更高等级也应可选中，实际 " + wide.length);
        check(helper, ClientBulletState.highestAvailable() == 9, "最高可用等级应为 9");
        ClientBulletState.clear();
        check(helper, ClientBulletState.highestAvailable() == 0, "清空后最高可用等级应为 0");
        check(helper, !ClientBulletState.isReloading(), "清空后不应残留压弹进度");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 19. W13 #7：弹种 × 等级独立倍率（同等级多条 tier 用 items 区分弹种）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void tierForItemLevelIndependentMultipliers(GameTestHelper helper) {
        Path base = tempBase("tierfor");
        try {
            JsonObject json = new JsonObject();
            json.addProperty("version", 1);
            json.addProperty("default_level", 1);
            JsonArray tiers = new JsonArray();
            // 同一等级 3 的两条 tier，用 items 区分弹种，数值完全独立
            tiers.add(tierJson("t_9mm_3", 3, 0.8D, 0.7D, "tacz:ammo_9mm"));
            tiers.add(tierJson("t_556_3", 3, 1.4D, 1.3D, "tacz:ammo_556"));
            tiers.add(tierJson("t_556_1", 1, 0.2D, 0.3D, "tacz:ammo_556"));
            json.add("tiers", tiers);
            JsonConfigWriter.writeJsonNow(base.resolve(BulletConfig.BULLETS_FILE), json);
            BulletConfig config = BulletConfig.load(base);

            check(helper, config.tiers().size() == 3, "同一等级允许存在多条 tier，实际 " + config.tiers().size());
            check(helper, close(config.tierFor("tacz:ammo_9mm", 3).fleshDamageMultiplier(), 0.8D),
                    "9mm 3 级肉伤倍率应为独立配置 0.8");
            check(helper, close(config.tierFor("tacz:ammo_556", 3).fleshDamageMultiplier(), 1.4D),
                    "5.56 3 级肉伤倍率应为独立配置 1.4");
            check(helper, close(config.tierFor("tacz:ammo_556", 3).armorDamageMultiplier(), 1.3D),
                    "5.56 3 级护甲倍率应为独立配置 1.3");
            check(helper, "t_556_3".equals(config.tierFor("tacz:ammo_556", 3).id()),
                    "同等级不同弹种应解析到各自 tier");

            // 结算层面：同一等级、不同弹种 → 肉伤 / 护甲耐久都不同
            BulletMath.Result nine = BulletMath.resolve(config, "tacz:ammo_9mm", 3, 0, 100.0F);
            BulletMath.Result five = BulletMath.resolve(config, "tacz:ammo_556", 3, 0, 100.0F);
            check(helper, close(nine.fleshMultiplier(), 0.8D), "9mm 打肉体肉伤倍率应为 0.8");
            check(helper, close(five.fleshMultiplier(), 1.4D), "5.56 打肉体肉伤倍率应为 1.4");
            BulletMath.Result nineArmor = BulletMath.resolve(config, "tacz:ammo_9mm", 3, 3, 100.0F);
            BulletMath.Result fiveArmor = BulletMath.resolve(config, "tacz:ammo_556", 3, 3, 100.0F);
            // 100 × 0.7 × 1.67 = 116.9 → 117；100 × 1.3 × 1.67 = 217.1 → 217
            check(helper, nineArmor.armorDurability() == 117,
                    "9mm 护甲耐久应为 117，实际 " + nineArmor.armorDurability());
            check(helper, fiveArmor.armorDurability() == 217,
                    "5.56 护甲耐久应为 217，实际 " + fiveArmor.armorDurability());
            // 旧签名（不传弹种）仍按等级全局第一条，不崩
            BulletMath.Result legacy = BulletMath.resolve(config, 3, 3, 100.0F);
            check(helper, close(legacy.fleshMultiplier(), 0.8D * 0.60D),
                    "不传弹种时应回退按等级全局第一条（9mm 0.8×0.6）");
        } catch (Exception e) {
            helper.fail("tierForItemLevelIndependentMultipliers: " + e);
        } finally {
            cleanup(base);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void tierForFallbackChain(GameTestHelper helper) {
        Path base = tempBase("tierfallback");
        try {
            JsonObject json = new JsonObject();
            json.addProperty("version", 1);
            json.addProperty("default_level", 1);
            JsonArray tiers = new JsonArray();
            tiers.add(tierJson("t_9mm_3", 3, 0.8D, 0.7D, "tacz:ammo_9mm"));
            tiers.add(tierJson("t_556_3", 3, 1.4D, 1.3D, "tacz:ammo_556"));
            tiers.add(tierJson("t_556_1", 1, 0.2D, 0.3D, "tacz:ammo_556"));
            json.add("tiers", tiers);
            JsonConfigWriter.writeJsonNow(base.resolve(BulletConfig.BULLETS_FILE), json);
            BulletConfig config = BulletConfig.load(base);

            // ① 精确 (物品, 等级)
            check(helper, "t_556_3".equals(config.tierFor("tacz:ammo_556", 3).id()), "精确匹配应优先");
            // ② 该物品的默认等级（ammo_556 首条出现是 3 级；查 2 级时回落到它的 3 级）
            check(helper, "t_556_3".equals(config.tierFor("tacz:ammo_556", 2).id()),
                    "物品默认等级兜底应命中 5.56 的 3 级，实际 "
                            + config.tierFor("tacz:ammo_556", 2).id());
            check(helper, config.tierFor("tacz:ammo_556", 2).level() == 3, "物品默认等级应为 3");
            // ③ 全局按等级第一条（未配置该物品）
            check(helper, "t_9mm_3".equals(config.tierFor("other:ammo", 3).id()),
                    "未知物品应按等级全局第一条");
            check(helper, "t_556_1".equals(config.tierFor(null, 1).id()), "空弹种应按等级全局第一条");
            // 等级夹取
            check(helper, config.tierFor("tacz:ammo_556", 99).level() == 3,
                    "等级应夹到 16 后按物品默认等级回落（5.56 只有 1/3 级）");
            // 弹种 → 等级列表
            check(helper, config.tiersFor("TACZ:Ammo_556").size() == 2, "弹种查询应大小写不敏感");
            check(helper, config.tiersFor("other:ammo").isEmpty(), "未配置弹种应返回空列表");

            // 旧配置（默认文件：每级一条，items=[tacz:ammo]）语义不变
            Path legacyBase = tempBase("tierlegacy");
            try {
                BulletConfig.writeDefaultIfMissing(legacyBase);
                BulletConfig legacy = BulletConfig.load(legacyBase);
                check(helper, legacy.tierFor("tacz:ammo", 4).equals(legacy.tierByLevel(4)),
                        "旧配置 tierFor 应与 tierByLevel 一致");
                check(helper, legacy.tierFor("minecraft:arrow", 4).equals(legacy.tierByLevel(4)),
                        "旧配置未知弹种仍按等级解析");
                check(helper, legacy.tierFor("", 4).equals(legacy.tierByLevel(4)), "空弹种走旧语义");
            } finally {
                cleanup(legacyBase);
            }
        } catch (Exception e) {
            helper.fail("tierForFallbackChain: " + e);
        } finally {
            cleanup(base);
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 19b. W13 #7：逐发弹种 NBT（弹药 / 弹匣并行列表 / 弹丸实体）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void magazineAmmoNbtLifecycle(GameTestHelper helper) {
        ItemStack ammo = new ItemStack(Items.ARROW);
        // 旧弹药没有 dn.BulletAmmo：用物品注册名兜底
        check(helper, !BulletAmmoNbt.hasExplicitAmmoId(ammo), "旧弹药不应有显式弹种");
        check(helper, "minecraft:arrow".equals(BulletAmmoNbt.ammoId(ammo)),
                "缺少弹种标签时应回落到物品注册名，实际 " + BulletAmmoNbt.ammoId(ammo));
        BulletAmmoNbt.setAmmoId(ammo, "  TACZ:Ammo_9mm  ");
        check(helper, BulletAmmoNbt.hasExplicitAmmoId(ammo), "写入后应有显式弹种");
        check(helper, "tacz:ammo_9mm".equals(BulletAmmoNbt.ammoId(ammo)), "弹种应归一化");
        BulletAmmoNbt.setAmmoLevel(ammo, 3);
        check(helper, BulletAmmoNbt.ammoLevel(ammo) == 3, "弹种与等级应能共存");
        BulletAmmoNbt.setAmmoId(ammo, "");
        check(helper, !BulletAmmoNbt.hasExplicitAmmoId(ammo), "空串应移除弹种标签");
        check(helper, BulletAmmoNbt.ammoLevel(ammo) == 3, "移除弹种不应影响等级");
        check(helper, "minecraft:arrow".equals(BulletAmmoNbt.ammoId(ammo)), "移除后应回落注册名");

        ItemStack gun = new ItemStack(Items.PAPER);
        BulletAmmoNbt.pushMagazineLevel(gun, 3);
        BulletAmmoNbt.pushMagazineAmmo(gun, "tacz:ammo_9mm");
        BulletAmmoNbt.pushMagazineLevel(gun, 3);
        BulletAmmoNbt.pushMagazineAmmo(gun, "tacz:ammo_556");
        check(helper, BulletAmmoNbt.magazineLevels(gun).equals(List.of(3, 3)), "同等级两发应都在");
        check(helper, BulletAmmoNbt.alignedMagazineAmmoIds(gun)
                        .equals(List.of("tacz:ammo_9mm", "tacz:ammo_556")),
                "并行弹种列表应与等级同序：" + BulletAmmoNbt.alignedMagazineAmmoIds(gun));
        check(helper, BulletAmmoNbt.removeFrontMagazineLevel(gun) == 3, "弹出首发生效等级");
        check(helper, "tacz:ammo_9mm".equals(BulletAmmoNbt.removeFrontMagazineAmmo(gun)),
                "弹出首发生效弹种");
        check(helper, BulletAmmoNbt.alignedMagazineAmmoIds(gun).equals(List.of("tacz:ammo_556")),
                "弹出后弹种列表应同步缩短");

        // 旧存档：只有 dn.MagLevels，没有 dn.MagAmmo → 用空串对齐，不崩不缺结算
        BulletAmmoNbt.setMagazineLevels(gun, List.of(1, 2, 3));
        List<String> aligned = BulletAmmoNbt.alignedMagazineAmmoIds(gun);
        check(helper, aligned.size() == 3, "旧存档弹种列表应按等级数量补齐，实际 " + aligned.size());
        check(helper, aligned.get(1).isEmpty() && aligned.get(2).isEmpty(),
                "缺失的逐发弹种应为空串（按等级回落结算）");
        BulletAmmoNbt.syncMagazineAmmo(gun, 2, "tacz:ammo_556");
        check(helper, BulletAmmoNbt.alignedMagazineAmmoIds(gun)
                        .equals(List.of("tacz:ammo_556", "tacz:ammo_556")),
                "syncMagazineAmmo 应截断/补齐，实际 " + BulletAmmoNbt.alignedMagazineAmmoIds(gun));
        BulletAmmoNbt.pushMagazineAmmo(gun, null);
        check(helper, BulletAmmoNbt.alignedMagazineAmmoIds(gun).get(2).isEmpty(), "null 弹种应按空串写入");
        BulletAmmoNbt.clearMagazineAmmo(gun);
        check(helper, BulletAmmoNbt.magazineAmmoIds(gun).isEmpty(), "清空后逐发弹种应为空");
        check(helper, BulletAmmoNbt.alignedMagazineAmmoIds(gun).size() == 2,
                "清空逐发弹种后仍按等级数量补齐");

        Entity arrow = EntityType.ARROW.create(helper.getLevel());
        if (arrow == null) {
            helper.fail("无法创建测试实体");
            return;
        }
        check(helper, BulletAmmoNbt.bulletAmmoId(arrow).isEmpty(), "初始弹丸实体无弹种标记");
        BulletAmmoNbt.setBulletAmmoId(arrow, "TACZ:Ammo_556");
        check(helper, "tacz:ammo_556".equals(BulletAmmoNbt.bulletAmmoId(arrow)), "弹丸实体弹种应归一化");
        BulletAmmoNbt.setBulletAmmoId(arrow, "");
        check(helper, BulletAmmoNbt.bulletAmmoId(arrow).isEmpty(), "空串应移除弹丸实体弹种");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 19c. W13 #7：按弹种选择/装填的纯逻辑（AmmoPlan）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void ammoPlanSelectByAmmoId(GameTestHelper helper) {
        List<AmmoPlan.AmmoSlot> slots = List.of(
                new AmmoPlan.AmmoSlot(0, 2, 3, "", false),
                new AmmoPlan.AmmoSlot(1, 2, 3, "tacz:ammo_556", false),
                new AmmoPlan.AmmoSlot(2, 2, 1, "tacz:ammo_9mm", false));
        // 选中 5.56（同等级 3 的另一弹种）：弹种优先于等级，0 号旧数据不被提到前面
        List<AmmoPlan.AmmoSlot> reordered = AmmoPlan.reorderForSelection(slots, "tacz:ammo_556", 3);
        check(helper, reordered.get(0).slot() == 1, "选中弹种应排到最前，实际槽 " + reordered.get(0).slot());
        check(helper, reordered.get(1).slot() == 0, "其余保持原槽位顺序");

        AmmoPlan.Plan plan = AmmoPlan.planReload(slots, 3, "tacz:ammo_556", 3);
        check(helper, plan.levels().equals(List.of(3, 3, 3)), "计划等级都应为 3，实际 " + plan.levels());
        check(helper, "tacz:ammo_556".equals(plan.ammoIdAt(0)),
                "前两发应是选中弹种，实际 " + plan.ammoIdAt(0));
        check(helper, "tacz:ammo_556".equals(plan.ammoIdAt(1)), "选中弹种应优先消耗满");
        check(helper, "".equals(plan.ammoIdAt(2)), "不足时才兜底其它弹药，实际 " + plan.ammoIdAt(2));
        check(helper, plan.count() == 3, "计划发数应为 3");
        check(helper, plan.orderedSlots().equals(List.of(1, 0)), "参消耗槽应为 [1,0]");

        // 旧签名（只按等级）：行为与 W12 完全一致
        AmmoPlan.Plan legacy = AmmoPlan.planReload(slots, 2, 3);
        check(helper, legacy.levels().equals(List.of(3, 3)), "旧签名仍按等级优先，实际 " + legacy.levels());
        // 按等级重排后 0 号槽（2 发 3 级）在最前，2 发正好耗尽该槽 → 只消耗槽 0
        check(helper, legacy.orderedSlots().equals(List.of(0)), "旧签名参消耗槽应为 [0]");

        // 选中不存在弹种 / 空弹种：退回按等级，不丢计划
        check(helper, AmmoPlan.reorderForSelection(slots, "tacz:missing", 3).get(0).slot() == 0,
                "选中不存在的弹种时应按等级兜底");
        check(helper, AmmoPlan.reorderForSelection(slots, null, 1).get(0).slot() == 2,
                "空弹种应按等级选择");

        // 交换指令应用后与重排顺序一致
        List<AmmoPlan.AmmoSlot> copy = new java.util.ArrayList<>(slots);
        for (AmmoPlan.Swap swap : AmmoPlan.swapsForSelection(slots, "tacz:ammo_556", 3)) {
            int from = indexOfSlot(copy, swap.from());
            int to = indexOfSlot(copy, swap.to());
            check(helper, from >= 0 && to >= 0, "交换指令应指向真实弹药槽");
            AmmoPlan.AmmoSlot tmp = copy.get(from);
            copy.set(from, copy.get(to));
            copy.set(to, tmp);
        }
        for (int i = 0; i < copy.size(); i++) {
            check(helper, copy.get(i).slot() == reordered.get(i).slot(),
                    "交换后槽位顺序应与重排结果一致（第 " + i + " 位）");
        }
        // 兼容旧构造器（无弹种）
        AmmoPlan.AmmoSlot oldCtor = new AmmoPlan.AmmoSlot(4, 5, 2, false);
        check(helper, oldCtor.ammoId().isEmpty(), "旧构造器弹种应为空串");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 19d. W13 #7：服务端选择弹种 + 客户端可用弹种列表
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void serviceAndClientAmmoSelection(GameTestHelper helper) {
        BulletService.clearForTests();
        java.util.UUID playerId = java.util.UUID.randomUUID();
        check(helper, BulletService.selectedLevel(playerId) == BulletConfig.get().defaultLevel(),
                "初始选中等级应为配置默认等级");
        check(helper, BulletService.selectedAmmoId(playerId).isEmpty(), "初始选中弹种应为空");
        BulletService.selectAmmo(playerId, "  TACZ:Ammo_556  ", 3);
        check(helper, BulletService.selectedLevel(playerId) == 3, "选中等级应为 3");
        check(helper, "tacz:ammo_556".equals(BulletService.selectedAmmoId(playerId)),
                "选中弹种应归一化");
        BulletService.setSelectedLevel(playerId, 2);
        check(helper, "tacz:ammo_556".equals(BulletService.selectedAmmoId(playerId)),
                "只改等级时应保留选中弹种");
        BulletService.selectAmmo(playerId, "", 99);
        check(helper, BulletService.selectedAmmoId(playerId).isEmpty(), "空弹种应清除选中弹种");
        check(helper, BulletService.selectedLevel(playerId) == BulletTier.MAX_LEVEL, "等级应夹取");
        BulletService.clearPlayer(playerId);
        check(helper, BulletService.selectedLevel(playerId) == BulletConfig.get().defaultLevel(),
                "清理后应回落默认等级");

        // 客户端：可用弹种列表（同等级不同弹种各自一条）
        ClientBulletState.clear();
        ClientBulletState.update(3, "tacz:ammo_556",
                new int[]{1, 3, 3},
                new String[]{"tacz:ammo_9mm", "tacz:ammo_556", "tacz:ammo_9mm"},
                new int[]{1, 3, 3});
        List<ClientBulletState.AmmoEntry> entries = ClientBulletState.availableAmmoEntries();
        check(helper, entries.size() == 3, "同等级不同弹种应各占一条，实际 " + entries.size());
        check(helper, "tacz:ammo_556".equals(ClientBulletState.selectedAmmoId()),
                "客户端选中的弹种应为 5.56");
        ClientBulletState.AmmoEntry next = ClientBulletState.nextAmmoEntry();
        check(helper, next != null, "应能算出下一个可选弹种");
        check(helper, next.level() == 3, "下一个应仍是 3 级，实际 " + next.level());
        check(helper, "tacz:ammo_9mm".equals(next.ammoId()), "同等级的另一个弹种应可被切到，实际 "
                + next.ammoId());
        ClientBulletState.AmmoEntry highest = ClientBulletState.highestAmmoEntry();
        check(helper, highest != null && highest.level() == 3, "最高可用弹种等级应为 3");

        // 旧包（只有等级）：客户端回退到「按等级」列表
        ClientBulletState.update(2, new int[]{2, 3});
        check(helper, ClientBulletState.availableAmmoEntries().isEmpty(), "无弹种数据时应为空");
        List<ClientBulletState.AmmoEntry> wheel = ClientBulletState.wheelEntries(3);
        check(helper, wheel.size() == 3, "无弹种数据时轮盘应回退为 1..3，实际 " + wheel.size());
        check(helper, wheel.get(0).ammoId().isEmpty() && wheel.get(0).level() == 1,
                "回退条目弹种为空、等级从 1 起");
        ClientBulletState.AmmoEntry nextLevelOnly = ClientBulletState.nextAmmoEntry();
        check(helper, nextLevelOnly != null && nextLevelOnly.level() == 3,
                "按等级回退时下一个应为 3 级，实际 " + (nextLevelOnly == null ? "null" : nextLevelOnly.level()));
        ClientBulletState.clear();
        check(helper, ClientBulletState.nextAmmoEntry() == null, "清空后应无下一个可选");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static int indexOfSlot(List<AmmoPlan.AmmoSlot> slots, int slot) {
        for (int i = 0; i < slots.size(); i++) {
            if (slots.get(i).slot() == slot) {
                return i;
            }
        }
        return -1;
    }

    /** W13 #7 用：构造一条 tier JSON（items 区分弹种）。 */
    private static JsonObject tierJson(String id, int level, double fleshMultiplier,
                                       double armorMultiplier, String... items) {
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("level", level);
        json.addProperty("armor_penetration", 10.0D * level);
        json.addProperty("flesh_damage_multiplier", fleshMultiplier);
        json.addProperty("armor_damage_multiplier", armorMultiplier);
        JsonArray array = new JsonArray();
        for (String item : items) {
            array.add(item);
        }
        json.add("items", array);
        return json;
    }

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static boolean close(double actual, double expected) {
        return Math.abs(actual - expected) < 1.0E-6D;
    }

    private static Path tempBase(String name) {
        try {
            Path build = Path.of("build");
            Files.createDirectories(build);
            return Files.createTempDirectory(build, TEMP_PREFIX + name + "-");
        } catch (IOException e) {
            throw new IllegalStateException("无法创建测试临时目录", e);
        }
    }

    private static void cleanup(Path base) {
        BulletConfig.clearForTests();
        MagazineConfig.clearForTests();
        ClientBulletState.clear();
        if (base == null) {
            return;
        }
        try (var stream = Files.walk(base)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 清理失败不影响测试结论
                }
            });
        } catch (IOException ignored) {
            // 清理失败不影响测试结论
        }
    }
}
