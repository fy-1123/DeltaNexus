package com.deltanexus.system.menu;

import com.deltanexus.system.grid.GearKind;
import com.mojang.datafixers.util.Pair;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

import javax.annotation.Nullable;

/**
 * 战备界面的四个装备槽（B11-5c，用户 m12796「配置头盔，护甲，背包，胸挂的地方呢（类似图2）」）。
 *
 * <p>一个槽要同时兼容两种东西，这是本类存在的唯一理由：</p>
 * <ul>
 *   <li><b>头盔 / 胸甲</b> —— 就是原版盔甲栏。它们不在任何「容器」里，而在
 *       {@link Inventory} 的 armor 段（索引 36..39），必须<b>直接挂 {@code Inventory}</b>
 *       并用 {@code containerSlot = 39 - equipment.getIndex()}（javap 实证：
 *       {@code InventoryMenu} 的盔甲槽正是这么建的，HEAD=39 / CHEST=38 / LEGS=37 / FEET=36）。</li>
 *   <li><b>胸挂 / 背包</b> —— 是本模组 {@link GearKind}，物品本体存在玩家 capability 里，
 *       不在 {@link Inventory} 的任何一段，所以要用 {@link GearEquipContainer} 这层单格适配器。</li>
 * </ul>
 *
 * <p><b>为什么头盔/胸甲不自己造一个容器</b>：走原版 {@code Inventory} 意味着弹甲系统、
 * 附魔、耐久、护甲值、死亡掉落全部照常生效——玩家会看到的就是他自己背包里那两格。
 * 自己包一层等于把同一件物品维护两份状态，迟早不同步。</p>
 *
 * <p><b>为什么 {@code getMaxStackSize()} 恒为 1</b>：四个槽都是「穿一件」的语义。
 * 原版 {@code InventoryMenu$1} 也是这么写的。</p>
 */
public class LoadoutEquipSlot extends Slot {

    private final LoadoutSlot kind;
    private final Player player;

    /** 原版装备位（头盔 / 胸甲）用这个构造器：直接挂玩家 {@link Inventory}。 */
    public LoadoutEquipSlot(Inventory inventory, LoadoutSlot kind, int x, int y) {
        super(inventory, armorIndex(kind), x, y);
        this.kind = kind;
        this.player = inventory.player;
    }

    /** 胸挂 / 背包用这个构造器：挂 {@link GearEquipContainer} 单格适配器。 */
    public LoadoutEquipSlot(Player player, LoadoutSlot kind, int x, int y) {
        super(new GearEquipContainer(player, requireGear(kind)), 0, x, y);
        this.kind = kind;
        this.player = player;
    }

    /**
     * 原版盔甲槽在 {@link Inventory} 里的下标。
     *
     * <p>javap 实证：{@code Inventory} 的 compartments 顺序是 items(0..35) → armor(36..39)
     * → offhand(40)，而 {@code InventoryMenu} 建槽时用 {@code 39 - EquipmentSlot.getIndex()}
     * ——所以 HEAD(index 0) 是 39、CHEST(index 1) 是 38。**不要按 36/37/38/39 的直觉顺序写。**</p>
     */
    private static int armorIndex(LoadoutSlot kind) {
        EquipmentSlot equipment = kind.equipment();
        if (equipment == null) {
            throw new IllegalArgumentException("不是原版装备位：" + kind);
        }
        return 39 - equipment.getIndex();
    }

    private static GearKind requireGear(LoadoutSlot kind) {
        GearKind gear = kind.gear();
        if (gear == null) {
            throw new IllegalArgumentException("不是本模组装备：" + kind);
        }
        return gear;
    }

    public LoadoutSlot kind() {
        return kind;
    }

    /** 这个槽当前装着什么（服务端读真值，客户端读影子）。 */
    public ItemStack equipped() {
        return getItem();
    }

    @Override
    public boolean mayPlace(ItemStack stack) {
        return kind.accepts(stack, player);
    }

    @Override
    public int getMaxStackSize() {
        return 1;
    }

    /**
     * 能不能拿走。
     *
     * <p>原版盔甲位的规矩照抄 {@code InventoryMenu$1}：<b>绑诅咒（Curse of Binding）
     * 且非创造模式</b>时拿不下来。胸挂 / 背包没有附魔语义，随便拿。</p>
     */
    @Override
    public boolean mayPickup(Player who) {
        if (kind.equipment() != null && hasItem() && !who.isCreative()
                && EnchantmentHelper.hasBindingCurse(getItem())) {
            return false;
        }
        return super.mayPickup(who);
    }

    /**
     * 空槽时原版要画的剪影。
     *
     * <p>{@code AbstractContainerScreen.renderSlot} 会读这个值并 {@code gg.blit} 出空槽图标
     * （javap 实证 offset 324 → 378），所以头盔/胸甲槽不用我们手绘剪影。
     * 胸挂 / 背包没有对应的原版贴图，返回 {@code null}，由 {@code renderBg} 的
     * {@code drawSlotBackdrop} 画普通空格。</p>
     */
    @Override
    @Nullable
    public Pair<ResourceLocation, ResourceLocation> getNoItemIcon() {
        EquipmentSlot equipment = kind.equipment();
        if (equipment == null) {
            return null;
        }
        return switch (equipment) {
            case HEAD -> Pair.of(InventoryMenu.BLOCK_ATLAS, InventoryMenu.EMPTY_ARMOR_SLOT_HELMET);
            case CHEST -> Pair.of(InventoryMenu.BLOCK_ATLAS, InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE);
            case LEGS -> Pair.of(InventoryMenu.BLOCK_ATLAS, InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS);
            case FEET -> Pair.of(InventoryMenu.BLOCK_ATLAS, InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS);
            default -> null;
        };
    }

    /**
     * 换装瞬间的副作用。
     *
     * <p>原版 {@code InventoryMenu$1.setByPlayer} 会调 {@code InventoryMenu.onEquipItem}，
     * 但那个方法是 <b>package-private</b>（javap 实证），包外调不到。它内部只做一件事：
     * 若新物品实现了 {@code Equipable}，就转调 <b>public</b> 的
     * {@link Player#onEquipItem(EquipmentSlot, ItemStack, ItemStack)} ——
     * 而那个方法才会播装备音效、发 {@code GameEvent.EQUIP}。</p>
     *
     * <p>所以这里直接调 {@code player.onEquipItem(...)}，参数顺序是
     * <b>(旧, 新)</b>：{@code getItem()} 此刻还没被替换，就是旧的。
     * 胸挂 / 背包不参与原版装备事件（{@code GearEquipContainer.setItem} 自己负责落盘与重推）。</p>
     */
    @Override
    public void setByPlayer(ItemStack stack) {
        EquipmentSlot equipment = kind.equipment();
        if (equipment != null && player != null) {
            player.onEquipItem(equipment, getItem(), stack);
        }
        super.setByPlayer(stack);
    }

    /** 供界面判断「这个槽是不是原版装备位」（决定要不要画空槽剪影之外的额外提示）。 */
    public boolean isVanillaArmor() {
        return kind.equipment() != null;
    }

    /** 供界面读容器（胸挂 / 背包槽才有意义）。 */
    @Nullable
    public Container gearContainer() {
        return kind.gear() != null ? container : null;
    }
}
