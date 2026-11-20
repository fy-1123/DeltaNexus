package com.deltanexus.system.menu;

import com.deltanexus.system.client.GearClientState;
import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.server.GearService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * 把「穿在身上的胸挂 / 背包」包成一个单格 {@link Container}，好让战备界面能给它挂一个
 * 真正的 {@link net.minecraft.world.inventory.Slot}（B11-5c，用户 m12796
 * 「配置头盔，护甲，背包，胸挂的地方呢」）。
 *
 * <p><b>为什么需要这一层</b>：胸挂和背包的内容存在物品 NBT 里，而那件物品本身存在玩家的
 * capability（{@code IPlayerData.getEquipped}）里——它既不在 {@code Inventory} 的任何一段，
 * 也不是某个方块实体。原版槽位只认 {@link Container}，所以这里做一个只有 1 格、
 * 每次读写都<b>现场取</b>当前装备的薄适配器。</p>
 *
 * <p><b>每次读写都现场取，不缓存引用</b>：装备物品本体可能在两次点击之间被别的路径换掉
 * （{@code /dn} 指令、死亡掉落、另一个界面），拿旧引用写回会把内容写到一件已经不在身上的
 * 物品里。这与 {@link LoadoutMenu#serverView} 的落盘回调是同一条纪律。</p>
 *
 * <p><b>客户端走 {@link GearClientState}</b>：客户端没有 capability，只能读服务端推过来的
 * 影子（{@code SyncGearPacket}）。写永远只在服务端发生——{@link #setItem} 里判
 * {@code ServerPlayer}，客户端那侧即使被调用也只更新本地影子，不会假装落盘。</p>
 */
public class GearEquipContainer implements Container {

    private final Player player;
    private final GearKind kind;

    public GearEquipContainer(Player player, GearKind kind) {
        this.player = player;
        this.kind = kind;
    }

    /** 当前穿着的那一件（客户端读影子，服务端读 capability）。 */
    public ItemStack current() {
        if (player == null) {
            return ItemStack.EMPTY;
        }
        if (player.level().isClientSide()) {
            return GearClientState.equipped(kind);
        }
        return GearService.equipped(player, kind);
    }

    public GearKind kind() {
        return kind;
    }

    @Override
    public int getContainerSize() {
        return 1;
    }

    @Override
    public boolean isEmpty() {
        return current().isEmpty();
    }

    @Override
    public ItemStack getItem(int slot) {
        return slot == 0 ? current() : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int count) {
        if (slot != 0 || count <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack cur = current();
        if (cur.isEmpty()) {
            return ItemStack.EMPTY;
        }
        // 装备是「一件」的概念，不存在部分取出：要么整件拿走，要么什么都不动。
        setItem(0, ItemStack.EMPTY);
        return cur.copy();
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        if (slot != 0) {
            return ItemStack.EMPTY;
        }
        ItemStack cur = current();
        if (!cur.isEmpty()) {
            setItem(0, ItemStack.EMPTY);
        }
        return cur;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot != 0 || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        ItemStack next = stack == null ? ItemStack.EMPTY : stack.copyWithCount(1);
        GearService.setEquipped(serverPlayer, kind, next);
        // 换装会改变「这一件里面有什么」，客户端那侧的网格视图必须跟着重推一次。
        GearService.sendSync(serverPlayer, kind);
    }

    @Override
    public void setChanged() {
        // 落盘已在 setItem 里做完，这里没有额外状态要标记。
    }

    /**
     * 清空 = 卸下这一件。
     *
     * <p>{@link Container} 的抽象方法，原版关菜单、销毁容器时会调它；不实现会直接编译不过。
     * 语义与 {@code setItem(0, EMPTY)} 一致，所以复用同一条路径（客户端那侧也会被拦住）。</p>
     */
    @Override
    public void clearContent() {
        setItem(0, ItemStack.EMPTY);
    }

    @Override
    public boolean stillValid(Player who) {
        // 战备是随身界面，不依附方块；玩家对象还在就有效（与 LoadoutMenu.stillValid 同一条纪律）。
        return who != null;
    }
}
