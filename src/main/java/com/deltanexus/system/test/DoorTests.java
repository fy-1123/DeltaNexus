package com.deltanexus.system.test;

import com.deltanexus.system.door.DoorCardDef;
import com.deltanexus.system.door.DoorCards;
import com.deltanexus.system.door.DoorEntry;
import com.deltanexus.system.door.DoorStateService;
import com.deltanexus.system.door.DoorWorldStore;
import com.deltanexus.system.door.KeyPackItem;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * 门禁子系统回归测试（0.6.0Beta B2）。
 *
 * <p>只测<b>纯逻辑与 NBT/JSON 往返</b>，不碰真实存档：{@link DoorWorldStore} 全部指向
 * {@code build/tmp-doortest-*} 临时目录（照 {@code ConfigPathTests} 的做法）。</p>
 *
 * <p>覆盖：</p>
 * <ol>
 *   <li>门键生成与卡匹配（大小写不敏感）；</li>
 *   <li>卡种类解析与耐久上限；</li>
 *   <li>门/卡 JSON 往返（写盘 → 新实例读回）；</li>
 *   <li>战局级共享门状态（A 开 → B 也能过；按战局分桶；结束即清）；</li>
 *   <li>卡的 NBT 读写与剩余次数；</li>
 *   <li>钥匙包 NBT 列表往返与已用格数；</li>
 *   <li>真实门方块的开关与「上半块归一到下半块」。</li>
 * </ol>
 */
public class DoorTests {

    /** 由 {@code DeltaNexus} 构造器调用。 */
    public static void register() {
        GameTestRegistry.register(DoorTests.class);
    }

    // ------------------------------------------------------------------
    // 1) 门键
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void door_entry_key_and_accepts(GameTestHelper helper) {
        DoorEntry entry = new DoorEntry("minecraft:overworld", 10, 64, -3,
                List.of("red_key", "Blue_Key"), false);
        check(helper, "minecraft:overworld|10,64,-3".equals(entry.key()),
                "门键格式不对：" + entry.key());
        check(helper, DoorEntry.keyOf("minecraft:overworld", new BlockPos(10, 64, -3)).equals(entry.key()),
                "keyOf(BlockPos) 与 key() 不一致");
        check(helper, entry.accepts("RED_KEY"), "认卡应大小写不敏感");
        check(helper, entry.accepts("blue_key"), "认卡应大小写不敏感");
        check(helper, !entry.accepts("yellow_key"), "没配的卡不该认");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 2) 卡种类
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void door_card_kinds_parse(GameTestHelper helper) {
        check(helper, DoorCardDef.Kind.parse("permanent") == DoorCardDef.Kind.PERMANENT, "permanent 解析失败");
        check(helper, DoorCardDef.Kind.parse("ONCE") == DoorCardDef.Kind.ONCE, "ONCE 应大小写不敏感");
        check(helper, DoorCardDef.Kind.parse("durable") == DoorCardDef.Kind.DURABLE, "durable 解析失败");
        check(helper, DoorCardDef.Kind.parse("nope") == null, "未知种类应返回 null");

        DoorCardDef durable = new DoorCardDef("k", "", DoorCardDef.Kind.DURABLE, 5, "minecraft:iron_ingot");
        check(helper, durable.maxUses() == 5, "耐久卡上限应为 5，实际 " + durable.maxUses());
        DoorCardDef once = new DoorCardDef("k", "", DoorCardDef.Kind.ONCE, 5, "minecraft:paper");
        check(helper, once.maxUses() == 1, "一次性卡上限应为 1，实际 " + once.maxUses());
        check(helper, "k".equals(once.label()), "没显示名时应回落到 id");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 3) JSON 往返
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 400)
    public void door_store_roundtrip(GameTestHelper helper) {
        Path base = null;
        try {
            base = tempBase("roundtrip");
            DoorWorldStore store = new DoorWorldStore(base);
            store.putCard(new DoorCardDef("red_key", "红卡", DoorCardDef.Kind.PERMANENT, 1, "minecraft:iron_ingot"));
            store.putCard(new DoorCardDef("yellow_key", "", DoorCardDef.Kind.DURABLE, 7, "minecraft:gold_ingot"));
            store.putDoor(new DoorEntry("minecraft:overworld", 1, 2, 3, List.of("red_key"), true));
            store.saveNow();
            check(helper, Files.exists(store.doorsPath()), "doors.json 没写出来：" + store.doorsPath());

            DoorWorldStore reloaded = new DoorWorldStore(base);
            reloaded.load();
            check(helper, reloaded.cardCount() == 2, "读回的卡数应为 2，实际 " + reloaded.cardCount());
            check(helper, reloaded.doorCount() == 1, "读回的门数应为 1，实际 " + reloaded.doorCount());

            DoorEntry door = reloaded.doorAt("minecraft:overworld", 1, 2, 3);
            check(helper, door != null, "按坐标查不到读回的门");
            if (door != null) {
                check(helper, door.onceOnly, "once_only 没读回来");
                check(helper, door.cards.size() == 1 && door.cards.get(0).equals("red_key"),
                        "认卡列表没读回来：" + door.cards);
            }
            DoorCardDef yellow = reloaded.card("yellow_key");
            check(helper, yellow != null, "yellow_key 没读回来");
            if (yellow != null) {
                check(helper, yellow.kind == DoorCardDef.Kind.DURABLE, "耐久种类没读回来");
                check(helper, yellow.maxUses() == 7, "耐久次数没读回来，实际 " + yellow.maxUses());
                check(helper, "minecraft:gold_ingot".equals(yellow.itemId),
                        "外壳物品没读回来：" + yellow.itemId);
            }
            check(helper, reloaded.removeDoor("minecraft:overworld", 1, 2, 3), "删除门应成功");
            check(helper, reloaded.removeDoor("minecraft:overworld", 1, 2, 3) == false, "重复删除应返回 false");
            helper.succeed();
        } catch (RuntimeException e) {
            helper.fail("门禁 JSON 往返抛异常：" + e);
        } finally {
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 4) 战局级共享状态
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void door_state_shared_per_raid(GameTestHelper helper) {
        DoorStateService.clearAll();
        String key = DoorEntry.keyOf("minecraft:overworld", new BlockPos(5, 6, 7));
        try {
            check(helper, !DoorStateService.isOpened("raid-a", key), "新战局不该有已开的门");
            DoorStateService.markOpened("raid-a", key);
            // 战局级共享：同一战局的任何玩家查都是「已开」
            check(helper, DoorStateService.isOpened("raid-a", key), "同战局应共享已开状态");
            check(helper, !DoorStateService.isOpened("raid-b", key), "别的战局不该共享");
            check(helper, DoorStateService.openedCount("raid-a") == 1,
                    "raid-a 应有 1 扇，实际 " + DoorStateService.openedCount("raid-a"));
            check(helper, DoorStateService.clearForRaid("raid-a") == 1, "clearForRaid 应清掉 1 扇");
            check(helper, !DoorStateService.isOpened("raid-a", key), "清完后不该还是已开");
            check(helper, DoorStateService.clearForRaid("raid-a") == 0, "重复清应返回 0");
        } finally {
            DoorStateService.clearAll();
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 5) 卡 NBT
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void door_card_nbt_roundtrip(GameTestHelper helper) {
        DoorCardDef durable = new DoorCardDef("yellow_key", "", DoorCardDef.Kind.DURABLE, 3, "minecraft:gold_ingot");
        ItemStack stack = DoorCards.create(durable, 1);
        check(helper, !stack.isEmpty(), "造卡失败（外壳物品没解析到？）");
        check(helper, "yellow_key".equals(DoorCards.cardIdOf(stack)),
                "卡 id 没写进去：" + DoorCards.cardIdOf(stack));
        check(helper, DoorCards.isCard(stack), "isCard 应为 true");
        check(helper, DoorCards.usesOf(stack, 0) == 3, "耐久应写满 3，实际 " + DoorCards.usesOf(stack, 0));
        check(helper, DoorCards.hasUsesLeft(stack, durable), "还有 3 次应算有剩");

        DoorCards.setUses(stack, 0);
        check(helper, !DoorCards.hasUsesLeft(stack, durable), "0 次应算没剩");

        // 一次性 / 永久卡不写耐久键
        DoorCardDef once = new DoorCardDef("blue_key", "", DoorCardDef.Kind.ONCE, 1, "minecraft:paper");
        ItemStack onceStack = DoorCards.create(once, 4);
        check(helper, onceStack.getCount() == 4, "一次性卡应能整组造，实际 " + onceStack.getCount());
        CompoundTag tag = onceStack.getTag();
        check(helper, tag == null || !tag.contains(DoorCards.KEY_USES), "一次性卡不该写耐久键");
        check(helper, DoorCards.hasUsesLeft(onceStack, once), "一次性卡恒有剩");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 6) 钥匙包 NBT
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void door_keypack_nbt_roundtrip(GameTestHelper helper) {
        ItemStack pack = KeyPackItem.create();
        check(helper, !pack.isEmpty(), "钥匙包没注册？");
        check(helper, KeyPackItem.usedSlots(pack) == 0, "新包应 0 格占用");

        DoorCardDef red = new DoorCardDef("red_key", "", DoorCardDef.Kind.PERMANENT, 1, "minecraft:iron_ingot");
        ListTag list = new ListTag();
        list.add(DoorCards.create(red, 1).save(new CompoundTag()));
        list.add(new ItemStack(Items.PAPER).save(new CompoundTag()));
        KeyPackItem.setList(pack, list);
        check(helper, KeyPackItem.usedSlots(pack) == 2, "应有 2 格占用，实际 " + KeyPackItem.usedSlots(pack));
        check(helper, KeyPackItem.listOf(pack).size() == 2, "列表应有 2 项");

        KeyPackItem.setList(pack, new ListTag());
        CompoundTag tag = pack.getTag();
        check(helper, tag == null || !tag.contains(KeyPackItem.KEY_SLOTS),
                "空列表应把 NBT 键删掉，保持物品干净");
        check(helper, KeyPackItem.usedSlots(pack) == 0, "清空后应 0 格");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 7) 真实门方块
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 300)
    public void door_block_toggles_and_lower_half(GameTestHelper helper) {
        BlockPos rel = new BlockPos(2, 2, 2);
        BlockPos abs = helper.absolutePos(rel);
        // 门要立在实心方块上，否则原版会把它当成不合法状态
        helper.setBlock(rel.below(), Blocks.STONE.defaultBlockState());
        helper.setBlock(rel, Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        helper.setBlock(rel.above(), Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));

        check(helper, DoorStateService.isDoor(helper.getBlockState(rel)), "放下去的应是门");
        check(helper, DoorStateService.lowerHalf(helper.getLevel(), abs) != null, "下半块归一不该返回 null");
        check(helper, abs.equals(DoorStateService.lowerHalf(helper.getLevel(), abs)),
                "下半块自己归一应还是自己");
        BlockPos upperAbs = abs.above();
        check(helper, abs.equals(DoorStateService.lowerHalf(helper.getLevel(), upperAbs)),
                "上半块应归一到下半块");

        check(helper, !DoorStateService.isDoor(helper.getBlockState(rel.below())), "石头不该算门");
        check(helper, DoorStateService.lowerHalf(helper.getLevel(), helper.absolutePos(rel.below())) == null,
                "非门方块归一应返回 null");

        check(helper, DoorStateService.setDoorOpen(helper.getLevel(), abs, true), "开门应真的改了状态");
        BlockState open = helper.getBlockState(rel);
        check(helper, open.getValue(DoorBlock.OPEN), "开门后 OPEN 应为 true");
        check(helper, !DoorStateService.setDoorOpen(helper.getLevel(), abs, true),
                "已经是开着的，再开应返回 false（setOpen 自带幂等）");
        check(helper, DoorStateService.setDoorOpen(helper.getLevel(), abs, false), "关门应成功");
        check(helper, !helper.getBlockState(rel).getValue(DoorBlock.OPEN), "关门后 OPEN 应为 false");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static Path tempBase(String name) {
        Path base = Path.of("build", "tmp-doortest-" + name + "-" + System.nanoTime());
        try {
            Files.createDirectories(base);
        } catch (IOException e) {
            throw new IllegalStateException("无法创建临时目录 " + base, e);
        }
        return base;
    }

    private static void deleteTree(Path base) {
        if (base == null || !Files.exists(base)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(base)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // 临时目录清理失败不影响测试结论
                }
            });
        } catch (IOException ignored) {
            // 同上
        }
    }
}
