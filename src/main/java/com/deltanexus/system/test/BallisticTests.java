package com.deltanexus.system.test;

import com.deltanexus.system.ballistic.AmmoTier;
import com.deltanexus.system.ballistic.ArmorTier;
import com.deltanexus.system.ballistic.BallisticArmorNbt;
import com.deltanexus.system.ballistic.BallisticConfig;
import com.deltanexus.system.ballistic.BallisticService;
import com.deltanexus.system.ballistic.BallisticTooltipHandler;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 弹甲系统 GameTest（0.6.0Beta W12 清理版）。
 *
 * <p>W12 删除了旧 W6 弹药/护甲分级子系统（{@code ammo_tiers.json}/{@code armor_tiers.json}/
 * {@code rules.json} + {@code /dn ballistic}）。本类改为覆盖清理后的行为：</p>
 * <ul>
 *   <li>不再生成/读取旧分级文件，{@link BallisticConfig} 的兼容入口是空实现；</li>
 *   <li>护甲等级只认护甲物品 NBT {@code dn.ArmorTier}，多件取最大，越界夹取；</li>
 *   <li>部位倍率 = {@code bullets.json} 基础系数 × 护甲等级部位系数（合成定义恒 1.0）；</li>
 *   <li>按伤害源位置的部位判定、{@link LivingHurtEvent} 叠乘、tooltip 语言键与行渲染；</li>
 *   <li>分级记录（{@link AmmoTier}/{@link ArmorTier}）序列化与夹取——Web 编辑器仍用它校验 JSON 形状。</li>
 * </ul>
 *
 * <p><b>隔离纪律</b>：临时目录建在 {@code build/tmp-w12a-*}，{@code finally} 里递归删除。</p>
 */
public final class BallisticTests {

    /** 临时目录前缀（与 W2/W3/W4 的测试隔离约定一致）。 */
    private static final String TEMP_PREFIX = "tmp-w12a-";

    /** GameTest 需要实例化测试类，因此构造器必须公有（不能是 private）。 */
    public BallisticTests() {
    }

    /** Forge/GameTest 入口：注册本类全部用例。 */
    public static void register() {
        GameTestRegistry.register(BallisticTests.class);
    }

    // ------------------------------------------------------------------
    // 1. 旧分级文件不再生成/读取
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void legacyTierFilesNoLongerWritten(GameTestHelper helper) {
        Path base = tempBase("legacy");
        try {
            BallisticConfig.writeDefaultIfMissing(base);
            check(helper, !Files.exists(base.resolve("ammo_tiers.json")), "W12 不应再写 ammo_tiers.json");
            check(helper, !Files.exists(base.resolve("armor_tiers.json")), "W12 不应再写 armor_tiers.json");
            check(helper, !Files.exists(base.resolve("rules.json")), "W12 不应再写 rules.json");

            BallisticConfig reloaded = BallisticConfig.load(base);
            check(helper, reloaded != null, "load 应返回兼容快照");
            BallisticConfig.reload();
            BallisticConfig.reload(base);
            BallisticConfig.writeDefaultIfMissing();
            check(helper, reloaded.headshotMultiplier() >= 0.0D, "头部倍率不应为负");
            check(helper, reloaded.limbMultiplier() >= 0.0D, "四肢倍率不应为负");
            check(helper, !Files.exists(base.resolve("ammo_tiers.json")),
                    "writeDefaultIfMissing() 无参版本也不应写旧文件");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("legacyTierFilesNoLongerWritten: " + e);
        } finally {
            cleanup(base);
        }
    }

    // ------------------------------------------------------------------
    // 2. 护甲等级只认 NBT dn.ArmorTier
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void armorLevelFromNbtOnly(GameTestHelper helper) {
        try {
            ItemStack chest = new ItemStack(Items.IRON_CHESTPLATE);
            check(helper, BallisticService.armorLevel(chest) == 0, "无 NBT 的铁胸甲不再按物品映射 → 0");
            check(helper, BallisticService.armorTierOf(chest).isEmpty(), "无 NBT 时不应有分级定义");
            check(helper, BallisticService.armorLevel(ItemStack.EMPTY) == 0, "空栈护甲等级应为 0");

            check(helper, BallisticArmorNbt.setArmorTier(chest, 5) == 5, "写入应返回实际等级");
            check(helper, BallisticService.armorLevel(chest) == 5, "NBT 等级应被读出");
            var tier = BallisticService.armorTierOf(chest);
            check(helper, tier.isPresent(), "写了 NBT 应能合成分级定义");
            if (tier.isPresent()) {
                check(helper, tier.get().level() == 5, "分级定义等级错误");
                check(helper, close(tier.get().bodyMultiplier(), 1.0D), "合成分级躯干系数应为 1.0");
            }

            BallisticArmorNbt.setArmorTier(chest, 99);
            check(helper, BallisticArmorNbt.armorTier(chest) == ArmorTier.MAX_LEVEL, "写入应夹到上限");
            check(helper, BallisticService.armorLevel(chest) == ArmorTier.MAX_LEVEL, "读到等级应为上限");

            BallisticArmorNbt.clearArmorTier(chest);
            check(helper, BallisticService.armorLevel(chest) == 0, "清除后应回落 0");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("armorLevelFromNbtOnly: " + e);
        } finally {
            cleanup(null);
        }
    }

    // ------------------------------------------------------------------
    // 3. 实体护甲等级取四件最大值
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void victimArmorLevelTakesMaxAcrossSlots(GameTestHelper helper) {
        try {
            Zombie zombie = spawnZombie(helper);
            check(helper, BallisticService.armorLevel(zombie) == 0, "无护甲实体应为 0 级");

            ItemStack helmet = new ItemStack(Items.IRON_HELMET);
            BallisticArmorNbt.setArmorTier(helmet, 2);
            ItemStack chest = new ItemStack(Items.IRON_CHESTPLATE);
            BallisticArmorNbt.setArmorTier(chest, 5);
            zombie.setItemSlot(EquipmentSlot.HEAD, helmet);
            zombie.setItemSlot(EquipmentSlot.CHEST, chest);
            check(helper, BallisticService.armorLevel(zombie) == 5, "应取四件中的最大等级 5");
            check(helper, BallisticService.armorLevel((Zombie) null) == 0, "null 实体应为 0 级");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("victimArmorLevelTakesMaxAcrossSlots: " + e);
        } finally {
            cleanup(null);
        }
    }

    // ------------------------------------------------------------------
    // 4. 部位倍率：bullets.json 基础系数 × 护甲部位系数
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bodyPartMultiplierUsesConfiguredBase(GameTestHelper helper) {
        try {
            double head = BallisticConfig.get().headshotMultiplier();
            double limb = BallisticConfig.get().limbMultiplier();
            check(helper, close(BallisticService.bodyPartMultiplier(null, BallisticService.HitPart.BODY), 1.0D),
                    "躯干倍率应恒为 1.0");
            check(helper, close(BallisticService.bodyPartMultiplier(null, BallisticService.HitPart.HEAD), head),
                    "头部倍率应等于配置基础系数");
            check(helper, close(BallisticService.bodyPartMultiplier(null, BallisticService.HitPart.LIMB), limb),
                    "四肢倍率应等于配置基础系数");
            check(helper, close(BallisticService.bodyPartMultiplier(null, (BallisticService.HitPart) null), 1.0D),
                    "null 部位应按躯干");

            Zombie zombie = spawnZombie(helper);
            ItemStack chest = new ItemStack(Items.IRON_CHESTPLATE);
            BallisticArmorNbt.setArmorTier(chest, 3);
            zombie.setItemSlot(EquipmentSlot.CHEST, chest);
            check(helper, close(BallisticService.bodyPartMultiplier(zombie, BallisticService.HitPart.BODY), 1.0D),
                    "NBT 护甲合成的躯干系数为 1.0");
            check(helper, close(BallisticService.bodyPartMultiplier(zombie, BallisticService.HitPart.HEAD), head),
                    "NBT 护甲合成的头部系数为 1.0，倍率仍等于基础系数");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("bodyPartMultiplierUsesConfiguredBase: " + e);
        } finally {
            cleanup(null);
        }
    }

    // ------------------------------------------------------------------
    // 5. 按伤害源位置判定部位
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void hitPartFromDamageSourcePosition(GameTestHelper helper) {
        try {
            Zombie zombie = spawnZombie(helper);
            double height = zombie.getBbHeight();
            double feet = zombie.getY();
            DamageSource generic = helper.getLevel().damageSources().generic();
            DamageSource noPosition = new DamageSource(generic.typeHolder());

            check(helper, BallisticService.hitPart(zombie, noPosition) == BallisticService.HitPart.BODY,
                    "无位置伤害源应按躯干");
            check(helper, BallisticService.hitPart(zombie,
                            positioned(generic, feet + height * 0.9D)) == BallisticService.HitPart.HEAD,
                    "0.9 身高处应为头部");
            check(helper, BallisticService.hitPart(zombie,
                            positioned(generic, feet + height * 0.6D)) == BallisticService.HitPart.BODY,
                    "0.6 身高处应为躯干");
            check(helper, BallisticService.hitPart(zombie,
                            positioned(generic, feet + height * 0.1D)) == BallisticService.HitPart.LIMB,
                    "0.1 身高处应为四肢");
            check(helper, BallisticService.hitPart(null, generic) == BallisticService.HitPart.BODY,
                    "null 受害者应按躯干");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("hitPartFromDamageSourcePosition: " + e);
        } finally {
            cleanup(null);
        }
    }

    // ------------------------------------------------------------------
    // 6. LivingHurtEvent 叠乘（apply 不改事件 / onLivingHurt 写回）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void livingHurtEventAppliesMultiplier(GameTestHelper helper) {
        try {
            Zombie zombie = spawnZombie(helper);
            DamageSource generic = helper.getLevel().damageSources().generic();
            DamageSource bodySource = positioned(generic, zombie.getY() + zombie.getBbHeight() * 0.6D);
            DamageSource headSource = positioned(generic, zombie.getY() + zombie.getBbHeight() * 0.9D);
            double head = BallisticConfig.get().headshotMultiplier();

            LivingHurtEvent bodyEvent = new LivingHurtEvent(zombie, bodySource, 10.0F);
            double applied = BallisticService.apply(bodyEvent);
            check(helper, close(bodyEvent.getAmount(), 10.0D), "apply 不应修改事件伤害");
            check(helper, close(applied, 10.0D), "躯干叠乘应为 10 × 1.0 = 10.0");

            BallisticService.onLivingHurt(bodyEvent);
            check(helper, close(bodyEvent.getAmount(), 10.0D), "onLivingHurt 躯干伤害应保持 10.0");

            LivingHurtEvent headEvent = new LivingHurtEvent(zombie, headSource, 10.0F);
            BallisticService.onLivingHurt(headEvent);
            check(helper, close(headEvent.getAmount(), 10.0D * head),
                    "onLivingHurt 头部伤害应为 10 × 基础头部系数");

            BallisticService.onLivingHurt(null);
            LivingHurtEvent zero = new LivingHurtEvent(zombie, bodySource, 0.0F);
            BallisticService.onLivingHurt(zero);
            check(helper, close(zero.getAmount(), 0.0D), "零伤害事件不应被改变");
            check(helper, close(BallisticService.apply(null), 0.0D), "null 事件应返回 0");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("livingHurtEventAppliesMultiplier: " + e);
        } finally {
            cleanup(null);
        }
    }

    // ------------------------------------------------------------------
    // 7. resolveMultiplier 只返回护甲躯干系数（穿透矩阵归 W11 BulletMath）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void resolveMultiplierIsArmorBodyFactorOnly(GameTestHelper helper) {
        try {
            Zombie zombie = spawnZombie(helper);
            ItemStack arrow = new ItemStack(Items.ARROW);
            check(helper, close(BallisticService.resolveMultiplier(null, null, arrow, arrow), 1.0D),
                    "无护甲时应为中性 1.0");
            check(helper, close(BallisticService.resolveMultiplier(null, null, ItemStack.EMPTY, ItemStack.EMPTY), 1.0D),
                    "空武器/空弹药也应 1.0");

            ItemStack chest = new ItemStack(Items.IRON_CHESTPLATE);
            BallisticArmorNbt.setArmorTier(chest, 4);
            zombie.setItemSlot(EquipmentSlot.CHEST, chest);
            check(helper, close(BallisticService.resolveMultiplier(null, zombie, arrow, arrow), 1.0D),
                    "NBT 护甲合成的躯干系数为 1.0");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("resolveMultiplierIsArmorBodyFactorOnly: " + e);
        } finally {
            cleanup(null);
        }
    }

    // ------------------------------------------------------------------
    // 8. tooltip 语言键与行渲染（护甲行只认 NBT）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void tooltipKeysAndLines(GameTestHelper helper) {
        try {
            check(helper, "tooltip.dn.ballistic.ammo".equals(BallisticTooltipHandler.KEY_AMMO),
                    "弹药 tooltip 语言键不符");
            check(helper, "tooltip.dn.ballistic.armor".equals(BallisticTooltipHandler.KEY_ARMOR),
                    "护甲 tooltip 语言键不符");
            check(helper, "0".equals(BallisticTooltipHandler.formatTier(0)), "0 级应显示 0");
            check(helper, "I".equals(BallisticTooltipHandler.formatTier(1)), "1 级应显示 I");
            check(helper, "IV".equals(BallisticTooltipHandler.formatTier(4)), "4 级应显示 IV");
            check(helper, "20".equals(BallisticTooltipHandler.formatTier(20)), "超罗马范围应显示十进制");

            Component line = BallisticTooltipHandler.armorLine(2);
            check(helper, line.getContents() instanceof TranslatableContents, "护甲提示行应为可翻译组件");
            if (line.getContents() instanceof TranslatableContents contents) {
                check(helper, BallisticTooltipHandler.KEY_ARMOR.equals(contents.getKey()), "护甲提示行语言键不符");
            }

            ItemStack plain = new ItemStack(Items.IRON_CHESTPLATE);
            List<Component> none = new ArrayList<>();
            BallisticTooltipHandler.onItemTooltip(new ItemTooltipEvent(plain, null, none, TooltipFlag.Default.NORMAL));
            check(helper, none.isEmpty(), "无 NBT 的护甲不应再追加分级行");

            ItemStack tagged = new ItemStack(Items.IRON_CHESTPLATE);
            BallisticArmorNbt.setArmorTier(tagged, 3);
            List<Component> tooltip = new ArrayList<>();
            BallisticTooltipHandler.onItemTooltip(new ItemTooltipEvent(tagged, null, tooltip,
                    TooltipFlag.Default.NORMAL));
            check(helper, tooltip.size() == 1, "写了 NBT 的护甲应追加 1 行，实际 " + tooltip.size());
            if (tooltip.size() == 1 && tooltip.get(0).getContents() instanceof TranslatableContents contents) {
                check(helper, BallisticTooltipHandler.KEY_ARMOR.equals(contents.getKey()), "渲染行语言键不符");
            }

            List<Component> stick = new ArrayList<>();
            BallisticTooltipHandler.onItemTooltip(new ItemTooltipEvent(new ItemStack(Items.STICK),
                    null, stick, TooltipFlag.Default.NORMAL));
            check(helper, stick.isEmpty(), "非护甲物品不应追加提示行");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("tooltipKeysAndLines: " + e);
        } finally {
            cleanup(null);
        }
    }

    // ------------------------------------------------------------------
    // 9. 分级记录序列化/夹取（Web 编辑器仍校验旧 JSON 形状）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void tierSerializationClamping(GameTestHelper helper) {
        try {
            AmmoTier ammo = new AmmoTier("ammo_x", 3, List.of("a:b"), List.of("c:d"));
            AmmoTier ammoBack = AmmoTier.fromJson(ammo.toJson());
            check(helper, ammoBack != null, "弹药分级序列化失败");
            if (ammoBack != null) {
                check(helper, ammo.id().equals(ammoBack.id()) && ammo.level() == ammoBack.level(),
                        "弹药分级 id/level 往返不一致");
                check(helper, ammo.items().equals(ammoBack.items()) && ammo.tags().equals(ammoBack.tags()),
                        "弹药分级 items/tags 往返不一致");
            }
            check(helper, AmmoTier.fromJson(null) == null, "null JSON 应返回 null");
            check(helper, AmmoTier.clampLevel(99) == AmmoTier.MAX_LEVEL, "弹药等级应夹取到上限");
            check(helper, AmmoTier.clampLevel(-3) == 0, "弹药等级负值应夹取为 0");

            ArmorTier armor = new ArmorTier("armor_x", 99, List.of(), List.of(), 0.0D, 50.0D, -1.0D);
            check(helper, armor.level() == ArmorTier.MAX_LEVEL, "护甲分级应夹取到上限");
            check(helper, close(armor.headMultiplier(), 0.0D), "护甲头部系数负/零应夹取为 0");
            check(helper, close(armor.bodyMultiplier(), ArmorTier.MAX_PART_MULTIPLIER), "护甲躯干系数应夹取到上限");
            check(helper, close(armor.limbMultiplier(), 0.0D), "护甲四肢系数应夹取为 0");
            ArmorTier armorBack = ArmorTier.fromJson(armor.toJson());
            check(helper, armorBack != null && armorBack.level() == armor.level(), "护甲分级 level 往返不一致");
            check(helper, ArmorTier.fromJson(null) == null, "null JSON 应返回 null");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("tierSerializationClamping: " + e);
        } finally {
            cleanup(null);
        }
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static boolean close(double actual, double expected) {
        return Math.abs(actual - expected) < 1.0E-6D;
    }

    private static Zombie spawnZombie(GameTestHelper helper) {
        Zombie zombie = EntityType.ZOMBIE.create(helper.getLevel());
        if (zombie == null) {
            throw new AssertionError("无法创建测试僵尸实体");
        }
        zombie.moveTo(0.0D, 64.0D, 0.0D);
        return zombie;
    }

    private static DamageSource positioned(DamageSource base, double y) {
        return new DamageSource(base.typeHolder(), new Vec3(0.0D, y, 0.0D));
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
        BallisticConfig.clearForTests();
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
