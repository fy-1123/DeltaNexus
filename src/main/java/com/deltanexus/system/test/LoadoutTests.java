package com.deltanexus.system.test;

import com.deltanexus.system.capability.PlayerDataImpl;
import com.deltanexus.system.menu.LoadoutSlot;
import com.deltanexus.system.network.packet.C2SLoadoutBuyPacket;
import com.deltanexus.system.network.packet.S2CLoadoutStatePacket;
import com.deltanexus.system.server.LoadoutService;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/**
 * 行前战备用例（0.6.0Beta B11c，用户 m08885 第 4 条）。
 *
 * <p>覆盖三块不依赖玩家实体的部分：<b>快照的存档往返</b>（{@link PlayerDataImpl} 的
 * {@code last_loadout}）、<b>两个新包的字节往返</b>（{@link S2CLoadoutStatePacket} /
 * {@link C2SLoadoutBuyPacket}）、以及 <b>{@link LoadoutService.Result} 的判定语义</b>。</p>
 *
 * <p>为什么不测 {@code saveCurrent} / {@code applyLast} 的完整链路：那两个方法要
 * {@code ServerPlayer} 的 capability、要真实仓库与真实装备，而 GameTest 的假玩家没有连接对象
 * （改坐标只能用 {@code setPos}）。这类链路只能在真实客户端里手测——已经在
 * {@code docs/STATUS.md} 的待办里记着了，不能靠「编译过了」当验收。</p>
 */
public class LoadoutTests {

    public static void register() {
        GameTestRegistry.register(LoadoutTests.class);
    }

    // ------------------------------------------------------------------
    // 快照持久化（last_loadout）
    // ------------------------------------------------------------------

    /**
     * 快照必须原样穿过 {@code serializeNBT → deserializeNBT}。
     *
     * <p>这条是「保存了起装、退出游戏再进来，按钮还是灰的」这类 bug 的唯一防线：
     * 快照存在 capability 里，登出写盘、登入读盘，中间任何一环漏掉键就丢。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lastLoadoutSurvivesNbtRoundTrip(GameTestHelper helper) {
        PlayerDataImpl data = new PlayerDataImpl();

        if (!data.getLastLoadout().isEmpty()) {
            helper.fail("新玩家不该有起装快照");
        }

        CompoundTag snapshot = new CompoundTag();
        snapshot.putInt(LoadoutService.KEY_VERSION, LoadoutService.SNAPSHOT_VERSION);
        snapshot.putString("rig", "胸挂占位");
        ListTag pockets = new ListTag();
        for (int i = 0; i < LoadoutService.POCKETS; i++) {
            CompoundTag slot = new CompoundTag();
            slot.putInt("slot", i);
            pockets.add(slot);
        }
        snapshot.put(LoadoutService.KEY_POCKETS, pockets);
        ListTag hotbar = new ListTag();
        for (int i = 0; i < LoadoutService.HOTBAR; i++) {
            hotbar.add(new CompoundTag());
        }
        snapshot.put(LoadoutService.KEY_HOTBAR, hotbar);
        data.setLastLoadout(snapshot);

        CompoundTag saved = data.serializeNBT();
        if (!saved.contains("last_loadout", Tag.TAG_COMPOUND)) {
            helper.fail("快照非空时必须写进存档（键 last_loadout）");
        }

        PlayerDataImpl reloaded = new PlayerDataImpl();
        reloaded.deserializeNBT(saved);
        CompoundTag back = reloaded.getLastLoadout();
        if (back.isEmpty()) {
            helper.fail("读档后快照丢失");
        }
        if (back.getInt(LoadoutService.KEY_VERSION) != LoadoutService.SNAPSHOT_VERSION) {
            helper.fail("快照版本号没读回来：" + back.getInt(LoadoutService.KEY_VERSION));
        }
        if (!back.getString("rig").equals("胸挂占位")) {
            helper.fail("胸挂段没读回来：" + back.getString("rig"));
        }
        if (back.getList(LoadoutService.KEY_POCKETS, Tag.TAG_COMPOUND).size() != LoadoutService.POCKETS) {
            helper.fail("口袋段条数不对："
                    + back.getList(LoadoutService.KEY_POCKETS, Tag.TAG_COMPOUND).size());
        }
        if (back.getList(LoadoutService.KEY_HOTBAR, Tag.TAG_COMPOUND).size() != LoadoutService.HOTBAR) {
            helper.fail("快捷栏段条数不对："
                    + back.getList(LoadoutService.KEY_HOTBAR, Tag.TAG_COMPOUND).size());
        }
        helper.succeed();
    }

    /** 空快照不该落盘；读写都必须是副本（否则「读」会变成「改存档」）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lastLoadoutIsEmptyAndDefensive(GameTestHelper helper) {
        PlayerDataImpl data = new PlayerDataImpl();

        // ① 空快照不写键——存档里多一个空 compound 会让「没存过」与「存过但空」混在一起
        if (data.serializeNBT().contains("last_loadout", Tag.TAG_COMPOUND)) {
            helper.fail("从没保存过时不该写 last_loadout 键");
        }

        // ② 存进去之后再取出，改取出的那份不能影响内部
        CompoundTag snapshot = new CompoundTag();
        snapshot.putString("rig", "原件");
        data.setLastLoadout(snapshot);
        CompoundTag first = data.getLastLoadout();
        first.putString("rig", "被改了");
        if (!data.getLastLoadout().getString("rig").equals("原件")) {
            helper.fail("getLastLoadout 必须返回副本，否则界面读一下就改坏了存档");
        }

        // ③ 传进去之后改原对象，同样不能影响内部
        CompoundTag second = new CompoundTag();
        second.putString("rig", "第二份");
        data.setLastLoadout(second);
        second.putString("rig", "又被改了");
        if (!data.getLastLoadout().getString("rig").equals("第二份")) {
            helper.fail("setLastLoadout 必须存副本，否则调用方后续改对象会污染存档");
        }

        // ④ null 归一成空 tag，不能 NPE
        data.setLastLoadout(null);
        if (!data.getLastLoadout().isEmpty()) {
            helper.fail("setLastLoadout(null) 应归一成空 tag");
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 网络包往返
    // ------------------------------------------------------------------

    /** 战备状态回执：字段对称 + 缺失清单超长要截断（不截断就是客户端崩）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void loadoutStatePacketRoundTrips(GameTestHelper helper) {
        List<String> missing = new ArrayList<>();
        for (int i = 0; i < S2CLoadoutStatePacket.MAX_MISSING + 8; i++) {
            missing.add("物品" + i);
        }
        S2CLoadoutStatePacket msg =
                S2CLoadoutStatePacket.of(true, 7, missing);

        net.minecraft.network.FriendlyByteBuf buf =
                new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            S2CLoadoutStatePacket.encode(msg, buf);
            S2CLoadoutStatePacket decoded = S2CLoadoutStatePacket.decode(buf);

            if (!decoded.hasSnapshot) {
                helper.fail("hasSnapshot 丢失");
            }
            if (decoded.restored != 7) {
                helper.fail("restored 应为 7，实际 " + decoded.restored);
            }
            if (decoded.missing.size() != S2CLoadoutStatePacket.MAX_MISSING) {
                helper.fail("缺失清单应截断到 " + S2CLoadoutStatePacket.MAX_MISSING
                        + " 条，实际 " + decoded.missing.size());
            }
            if (!decoded.missing.get(0).equals("物品0")) {
                helper.fail("缺失清单首项不对：" + decoded.missing.get(0));
            }
            if (buf.readableBytes() != 0) {
                helper.fail("encode/decode 不对称，还剩 " + buf.readableBytes() + " 字节");
            }
        } finally {
            buf.release();
        }
        helper.succeed();
    }

    /** 快捷购买包：数量夹在 1..64，三个字段对称，负数槽位（RIG/BACKPACK）也要能过网。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void loadoutBuyPacketClampsQty(GameTestHelper helper) {
        // ① 数量夹取
        if (new C2SLoadoutBuyPacket("gun", 0, 3).qty != 1) {
            helper.fail("qty=0 应夹到 1");
        }
        if (new C2SLoadoutBuyPacket("gun", -5, 3).qty != 1) {
            helper.fail("qty 为负应夹到 1");
        }
        if (new C2SLoadoutBuyPacket("gun", 999, 3).qty != C2SLoadoutBuyPacket.MAX_QTY) {
            helper.fail("qty 超限应夹到 " + C2SLoadoutBuyPacket.MAX_QTY);
        }
        if (!new C2SLoadoutBuyPacket(null, 1, 0).goodId.isEmpty()) {
            helper.fail("goodId 为 null 应归一成空串");
        }

        // ② 五个字段过网（含负数的 RIG / BACKPACK / HEAD / CHEST 哨兵）
        int[] slots = {LoadoutService.SLOT_AUTO, LoadoutService.SLOT_RIG,
                LoadoutService.SLOT_BACKPACK, LoadoutService.SLOT_HEAD,
                LoadoutService.SLOT_CHEST, 0, 13};
        for (int slot : slots) {
            C2SLoadoutBuyPacket msg = new C2SLoadoutBuyPacket("ammo_762", 12, slot);
            net.minecraft.network.FriendlyByteBuf buf =
                    new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
            try {
                C2SLoadoutBuyPacket.encode(msg, buf);
                C2SLoadoutBuyPacket decoded = C2SLoadoutBuyPacket.decode(buf);
                if (!decoded.goodId.equals("ammo_762")) {
                    helper.fail("goodId 丢失：" + decoded.goodId);
                }
                if (decoded.qty != 12) {
                    helper.fail("qty 应为 12，实际 " + decoded.qty);
                }
                if (decoded.targetSlot != slot) {
                    helper.fail("targetSlot 应为 " + slot + "，实际 " + decoded.targetSlot);
                }
                if (buf.readableBytes() != 0) {
                    helper.fail("targetSlot=" + slot + " 时 encode/decode 不对称，剩 "
                            + buf.readableBytes() + " 字节");
                }
            } finally {
                buf.release();
            }
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // Result 语义
    // ------------------------------------------------------------------

    /**
     * 「上次起装」的三种结局必须能被界面分清。
     *
     * <p>最容易写错的是 {@code failed()}：<b>「从没保存过」不算失败</b>，
     * 否则新玩家点一下就看到红字。而「存过但一件都没搬回来」必须算失败——
     * 那是仓库里真没东西，静默通过等于骗人。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void loadoutResultSemantics(GameTestHelper helper) {
        // ① 没存过：不算失败、不算缺
        LoadoutService.Result none = new LoadoutService.Result(0, List.of(), false);
        if (none.failed()) {
            helper.fail("从没保存过时 failed() 必须为 false（否则新玩家一点就吃红字）");
        }
        if (none.anyMissing()) {
            helper.fail("从没保存过时不该有缺失清单");
        }

        // ② 存过但一件没搬回：必须算失败
        LoadoutService.Result all = new LoadoutService.Result(0, List.of("M4A1"), true);
        if (!all.failed()) {
            helper.fail("存过但一件没搬回来必须算失败");
        }
        if (!all.anyMissing()) {
            helper.fail("应记下缺失的物品名");
        }

        // ③ 部分成功：不算失败，但要报缺
        LoadoutService.Result part = new LoadoutService.Result(3, List.of("弹匣"), true);
        if (part.failed()) {
            helper.fail("搬回了一部分就不算失败");
        }
        if (!part.anyMissing()) {
            helper.fail("部分成功时缺失清单不能丢");
        }

        // ④ 全成功：既不失败也不缺
        LoadoutService.Result ok = new LoadoutService.Result(5, List.of(), true);
        if (ok.failed() || ok.anyMissing()) {
            helper.fail("全部搬回时不该报失败或缺失");
        }
        helper.succeed();
    }

    /**
     * 五个槽位哨兵必须互不相同，且不落进 0..13 的背包槽位区间（否则会被当成具体槽位）。
     *
     * <p>B11-5c 加了 {@link LoadoutService#SLOT_HEAD} / {@link LoadoutService#SLOT_CHEST}
     * （用户 m12796「交易行是在点击头盔，护甲，背包，胸挂检查所有符合指定类型的商品」）——
     * 买到的头盔要能直接戴到原版头盔位，所以哨兵表从三个扩到五个。这条断言的意义在于：
     * 只要有人新加哨兵却重了值，或者把某个哨兵写成非负数，这里立刻红。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void loadoutSlotSentinelsDoNotCollide(GameTestHelper helper) {
        int[] sentinels = {LoadoutService.SLOT_AUTO, LoadoutService.SLOT_RIG,
                LoadoutService.SLOT_BACKPACK, LoadoutService.SLOT_HEAD,
                LoadoutService.SLOT_CHEST};
        // ① 两两互不相同
        for (int i = 0; i < sentinels.length; i++) {
            for (int j = i + 1; j < sentinels.length; j++) {
                if (sentinels[i] == sentinels[j]) {
                    helper.fail("槽位哨兵重复了：" + sentinels[i]);
                }
            }
        }
        // ② 全为负数，且不落进 0..13 的真实背包槽位区间
        for (int s : sentinels) {
            if (s >= 0) {
                helper.fail("哨兵必须是负数（0..13 是真实背包槽位）：" + s);
            }
            if (s >= -1 && s <= 13 && s != LoadoutService.SLOT_AUTO) {
                helper.fail("哨兵落进了背包槽位区间：" + s);
            }
        }
        // ③ 除 SLOT_AUTO 外，其余必须严格小于 -1，否则会和「自动选格」混淆
        if (LoadoutService.SLOT_RIG > -1 || LoadoutService.SLOT_BACKPACK > -1
                || LoadoutService.SLOT_HEAD > -1 || LoadoutService.SLOT_CHEST > -1) {
            helper.fail("RIG / BACKPACK / HEAD / CHEST 哨兵必须小于 -1，否则会和 SLOT_AUTO 混淆");
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 四个装备槽（B11-5c）
    // ------------------------------------------------------------------

    /**
     * 装备槽枚举的<b>顺序与归属</b>必须钉死。
     *
     * <p>两个理由，缺一都会在真机上表现为「点头盔结果高亮到胸挂」：</p>
     * <ol>
     *   <li>{@code LoadoutMenu} 把四个装备槽<b>最先</b> {@code addSlot}，所以菜单下标
     *       {@code 0..3} 直接等于 {@link LoadoutSlot#ordinal()}——重排枚举会同时改掉服务端的
     *       槽位表与客户端的点击归属。</li>
     *   <li>头盔/胸甲走<b>原版</b> {@code EquipmentSlot}（用户 m12835 拍板），
     *       胸挂/背包走本模组 {@code GearKind}；两者必须一一对应，不能有一个既不是原版也不是
     *       {@code GearKind} 的槽（那样的槽永远收不进任何东西）。</li>
     * </ol>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void loadoutSlotEnumOrderIsStable(GameTestHelper helper) {
        LoadoutSlot[] all = LoadoutSlot.values();
        if (all.length != 4) {
            helper.fail("装备槽应为 4 个（头盔 / 护甲 / 胸挂 / 背包），实际 " + all.length);
        }
        if (all[0] != LoadoutSlot.HEAD || all[1] != LoadoutSlot.CHEST
                || all[2] != LoadoutSlot.RIG || all[3] != LoadoutSlot.BACKPACK) {
            helper.fail("装备槽枚举顺序变了——菜单下标 0..3 与它对映，重排会错位");
        }
        for (LoadoutSlot kind : all) {
            if (kind.labelKey() == null || kind.labelKey().isBlank()) {
                helper.fail(kind + " 缺语言键");
            }
            boolean vanilla = kind.equipment() != null;
            boolean geared = kind.gear() != null;
            if (vanilla == geared) {
                helper.fail(kind + " 必须且只能有一个归属（原版装备位 或 GearKind）");
            }
            if (vanilla && !kind.equipment().isArmor()) {
                helper.fail(kind + " 挂的原版装备位不是护甲位：" + kind.equipment());
            }
        }
        if (LoadoutSlot.HEAD.equipment() != net.minecraft.world.entity.EquipmentSlot.HEAD
                || LoadoutSlot.CHEST.equipment() != net.minecraft.world.entity.EquipmentSlot.CHEST) {
            helper.fail("头盔 / 护甲必须对应原版 HEAD / CHEST");
        }
        if (LoadoutSlot.RIG.gear() != com.deltanexus.system.grid.GearKind.RIG
                || LoadoutSlot.BACKPACK.gear() != com.deltanexus.system.grid.GearKind.BACKPACK) {
            helper.fail("胸挂 / 背包必须对应 GearKind.RIG / GearKind.BACKPACK");
        }
        // 空栈永远收不进任何槽（拖空手不该点亮任何槽）
        for (LoadoutSlot kind : all) {
            if (kind.accepts(net.minecraft.world.item.ItemStack.EMPTY, null)) {
                helper.fail(kind + " 不该接受空栈");
            }
        }
        helper.succeed();
    }
}
