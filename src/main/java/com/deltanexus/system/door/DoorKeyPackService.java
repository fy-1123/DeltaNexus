package com.deltanexus.system.door;

import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.core.MatchPermissions;
import com.deltanexus.system.server.DnGate;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * 钥匙包的「战局内只读」判定 + 卡来源查找（0.6.0Beta B2）。
 *
 * <p>两件事：</p>
 * <ol>
 *   <li>{@link #editable(Player)}——{@code docs/0.6.0REBUILD-PLAN.md} §5 第 22 条：
 *       战局内默认谁都不能改钥匙包，管理员在 {@code permissions.json} 放开
 *       {@code key_pack_edit} 才能救场；</li>
 *   <li>{@link #consumeCardFor}——§5 第 8 条的 <b>6 级查找顺序</b>：
 *       ①钥匙包·永久 ②背包·永久 ③钥匙包·一次性 ④背包·一次性 ⑤钥匙包·耐久 ⑥背包·耐久。</li>
 * </ol>
 *
 * <p><b>为什么永久优先</b>：先找不消耗的，玩家的卡才不会被白白扣掉
 * （{@code REF-KEYACCESS.md} §9.3 反面教材：锁定槽吞卡）。</p>
 *
 * <p><b>为什么钥匙包要先于背包</b>：包里的卡是「专门带进来的」，背包里的可能是顺手捡的。</p>
 */
public final class DoorKeyPackService {

    private DoorKeyPackService() {
    }

    /**
     * 钥匙包现在能不能改。
     *
     * <p>B3（§5 第 22 条）把判定拆成两条路：</p>
     * <ol>
     *   <li><b>管理员救场</b>：{@code permissions.json} 里给某人<b>显式</b>写了
     *       {@code key_pack_edit}（覆盖值非 {@code null}）就按它走 —— 这是文档里写死的救场入口，
     *       不能因为战局默认表而失效；</li>
     *   <li><b>战局内禁用表</b>：否则按 {@link com.deltanexus.system.match.core.MatchPermissions}
     *       判定（出厂默认 {@code key_pack_edit=false} = 战局内只读）。</li>
     * </ol>
     *
     * @param player 玩家（可空）
     * @return 可改返回 true
     */
    public static boolean editable(@Nullable Player player) {
        if (player == null) {
            return false;
        }
        if (player.level() == null || player.level().isClientSide) {
            // 客户端不做权威判定，按可编辑渲染（服务端槽位会拒绝，界面不会错乱）
            return true;
        }
        Optional<MatchInstance> match = MatchManager.byPlayer(player.getUUID());
        if (match.isEmpty()) {
            return true;
        }
        // 权限判定只对服务端玩家有意义（getOverride / 战局查表都要 ServerPlayer）
        if (player instanceof ServerPlayer serverPlayer) {
            Boolean override = PermissionManager.getOverride(
                    serverPlayer.getGameProfile().getName(), PermissionManager.TYPE_KEY_PACK_EDIT);
            if (override != null) {
                return override;
            }
            return DnGate.inMatchAllowed(serverPlayer, MatchPermissions.KEY_PACK_EDIT);
        }
        return true;
    }

    /**
     * 按 6 级顺序找一张能开门的卡，<b>找到就当场消耗</b>。
     *
     * @param player     玩家
     * @param door       门登记项
     * @param cardLookup 卡定义查询（{@link DoorWorldStore#card}；null → 只按 id 匹配、按永久卡处理）
     * @return 用掉的卡 id；没卡返回 {@code null}
     */
    @Nullable
    public static String consumeCardFor(Player player, DoorEntry door,
                                        @Nullable Function<String, DoorCardDef> cardLookup) {
        CardRef ref = locate(player, door, cardLookup);
        if (ref == null) {
            return null;
        }
        ref.consume();
        return ref.cardId;
    }

    /**
     * 只查不消耗（给「有没有资格开门」这类只读判定用）。
     *
     * @param player     玩家
     * @param door       门登记项
     * @param cardLookup 卡定义查询
     * @return 能用的卡 id；没有返回 {@code null}
     */
    @Nullable
    public static String peekCardFor(Player player, DoorEntry door,
                                     @Nullable Function<String, DoorCardDef> cardLookup) {
        CardRef ref = locate(player, door, cardLookup);
        return ref == null ? null : ref.cardId;
    }

    /**
     * 在玩家的钥匙包里找某张卡（只读查询）。
     *
     * @param player 玩家
     * @param cardId 卡 id
     * @return 卡在包里的副本；没有返回 {@code null}
     */
    @Nullable
    public static ItemStack cardInKeyPacks(Player player, String cardId) {
        if (player == null || cardId == null) {
            return null;
        }
        for (ItemStack pack : keyPacks(player)) {
            ListTag list = KeyPackItem.listOf(pack);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag tag = list.getCompound(i);
                if (tag.isEmpty()) {
                    continue;
                }
                ItemStack card = ItemStack.of(tag);
                String id = DoorCards.cardIdOf(card);
                if (id != null && id.equalsIgnoreCase(cardId)) {
                    return card;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // 6 级查找
    // ------------------------------------------------------------------

    @Nullable
    private static CardRef locate(Player player, DoorEntry door, @Nullable Function<String, DoorCardDef> cardLookup) {
        if (player == null || door == null || door.cards.isEmpty()) {
            return null;
        }
        for (DoorCardDef.Kind kind : List.of(DoorCardDef.Kind.PERMANENT,
                DoorCardDef.Kind.ONCE, DoorCardDef.Kind.DURABLE)) {
            if (door.onceOnly && kind != DoorCardDef.Kind.ONCE) {
                continue;
            }
            for (boolean inPack : new boolean[]{true, false}) {
                for (String cardId : door.cards) {
                    DoorCardDef def = cardLookup == null ? null : cardLookup.apply(cardId);
                    DoorCardDef.Kind effective = def == null ? DoorCardDef.Kind.PERMANENT : def.kind;
                    if (effective != kind) {
                        continue;
                    }
                    CardRef ref = inPack ? inPacks(player, cardId, def) : inInventory(player, cardId, def);
                    if (ref != null) {
                        return ref;
                    }
                }
            }
        }
        return null;
    }

    /** 在钥匙包里找；命中返回可写回的引用。 */
    @Nullable
    private static CardRef inPacks(Player player, String cardId, @Nullable DoorCardDef def) {
        for (ItemStack pack : keyPacks(player)) {
            ListTag list = KeyPackItem.listOf(pack);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag tag = list.getCompound(i);
                if (tag.isEmpty()) {
                    continue;
                }
                ItemStack card = ItemStack.of(tag);
                if (!matches(card, cardId, def)) {
                    continue;
                }
                return new CardRef(cardId, pack, i, def, card);
            }
        }
        return null;
    }

    /** 在背包里找（返回真实物品堆引用，直接改即可）。 */
    @Nullable
    private static CardRef inInventory(Player player, String cardId, @Nullable DoorCardDef def) {
        for (int i = 0; i < player.getInventory().items.size(); i++) {
            ItemStack stack = player.getInventory().items.get(i);
            if (matches(stack, cardId, def)) {
                return new CardRef(cardId, null, -1, def, stack);
            }
        }
        ItemStack off = player.getOffhandItem();
        if (matches(off, cardId, def)) {
            return new CardRef(cardId, null, -1, def, off);
        }
        return null;
    }

    /** 收集玩家身上所有钥匙包（主手 / 副手 / 背包），去重。 */
    private static List<ItemStack> keyPacks(Player player) {
        List<ItemStack> packs = new ArrayList<>();
        if (player == null) {
            return packs;
        }
        addPack(packs, player.getMainHandItem());
        addPack(packs, player.getOffhandItem());
        for (ItemStack stack : player.getInventory().items) {
            addPack(packs, stack);
        }
        return packs;
    }

    private static void addPack(List<ItemStack> packs, ItemStack stack) {
        if (!KeyPackItem.isKeyPack(stack)) {
            return;
        }
        for (ItemStack existing : packs) {
            if (existing == stack) {
                return;
            }
        }
        packs.add(stack);
    }

    private static boolean matches(ItemStack stack, String cardId, @Nullable DoorCardDef def) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        String id = DoorCards.cardIdOf(stack);
        if (id == null || !id.equalsIgnoreCase(cardId)) {
            return false;
        }
        return DoorCards.hasUsesLeft(stack, def);
    }

    // ------------------------------------------------------------------
    // 消耗
    // ------------------------------------------------------------------

    /**
     * 一张卡的引用。
     *
     * <p>钥匙包里的卡只存在于 NBT 列表，{@code ItemStack.of(tag)} 拿到的是<b>副本</b>——
     * 改副本不会落盘。所以这里记住「哪个包、第几位」，消耗后把改好的副本写回列表，
     * 再 {@link KeyPackItem#setList} 落盘。背包里的卡直接改引用即可。</p>
     */
    private static final class CardRef {

        private final String cardId;
        @Nullable
        private final ItemStack pack;
        private final int index;
        @Nullable
        private final DoorCardDef def;
        private final ItemStack card;

        private CardRef(String cardId, @Nullable ItemStack pack, int index,
                        @Nullable DoorCardDef def, ItemStack card) {
            this.cardId = cardId;
            this.pack = pack;
            this.index = index;
            this.def = def;
            this.card = card;
        }

        private void consume() {
            DoorCardDef.Kind kind = def == null ? DoorCardDef.Kind.PERMANENT : def.kind;
            switch (kind) {
                case ONCE -> {
                    // 一次性卡：整组只消耗 1 个（REF-KEYACCESS §9.1 第 6 条），不是清空整组
                    if (card.getCount() > 1) {
                        card.shrink(1);
                    } else {
                        card.setCount(0);
                    }
                }
                case DURABLE -> {
                    int left = DoorCards.usesOf(card, def.maxUses()) - 1;
                    DoorCards.setUses(card, Math.max(0, left));
                    if (left <= 0) {
                        card.setCount(0);
                    }
                }
                case PERMANENT -> {
                    // 无限次，不动
                }
            }
            writeBack();
        }

        private void writeBack() {
            if (pack == null || index < 0) {
                return;
            }
            ListTag list = KeyPackItem.listOf(pack);
            if (index >= list.size()) {
                return;
            }
            if (card.isEmpty()) {
                list.remove(index);
            } else {
                list.set(index, card.save(new CompoundTag()));
            }
            KeyPackItem.setList(pack, list);
        }
    }
}
