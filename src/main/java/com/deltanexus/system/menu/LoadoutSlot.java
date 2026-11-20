package com.deltanexus.system.menu;

import com.deltanexus.system.grid.GearConfig;
import com.deltanexus.system.grid.GearKind;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * 战备界面左侧的四个装备槽（B11-5c，用户 m12796「配置头盔，护甲，背包，胸挂的地方呢」）。
 *
 * <p><b>为什么头盔和胸甲走原版装备槽</b>（用户 m12835 拍板「用原版装备槽（HEAD / CHEST）」）：
 * 它们本来就是原版 {@code ArmorItem}，穿在身上就是原版盔甲栏。走原版
 * {@link EquipmentSlot} 意味着弹甲系统、附魔、耐久、护甲值全部照常生效，不需要在
 * {@link GearKind} 里新开种类，也不会出现「模组的头盔和原版头盔是两套东西」这种割裂。</p>
 *
 * <p>胸挂和背包则是本模组自己的 {@link GearKind}——它们是<b>能装东西的容器</b>，
 * 不是原版的装备概念，所以装备槽只负责把那个容器物品「穿上」。</p>
 *
 * <p><b>枚举顺序就是菜单里的槽位下标</b>（HEAD=0 / CHEST=1 / RIG=2 / BACKPACK=3），
 * 这样 {@link LoadoutMenu#equipSlotAt(int)} 和交易面板的筛选都能直接用 {@link #ordinal()}。
 * 改动顺序会同时改掉服务端槽位表与客户端高亮，别随手重排。</p>
 */
public enum LoadoutSlot {

    /** 头盔：原版 {@code EquipmentSlot.HEAD}。 */
    HEAD("gui.dn.loadout.equip.head", EquipmentSlot.HEAD, null),
    /** 胸甲：原版 {@code EquipmentSlot.CHEST}。 */
    CHEST("gui.dn.loadout.equip.chest", EquipmentSlot.CHEST, null),
    /** 胸挂：本模组的 {@link GearKind#RIG}。 */
    RIG("gui.dn.gear.rig", null, GearKind.RIG),
    /** 背包：本模组的 {@link GearKind#BACKPACK}。 */
    BACKPACK("gui.dn.gear.backpack", null, GearKind.BACKPACK);

    private final String labelKey;
    @Nullable
    private final EquipmentSlot equipment;
    @Nullable
    private final GearKind gear;

    LoadoutSlot(String labelKey, @Nullable EquipmentSlot equipment, @Nullable GearKind gear) {
        this.labelKey = labelKey;
        this.equipment = equipment;
        this.gear = gear;
    }

    /** 槽位名字的翻译键（`gui.dn.loadout.equip.head` 等）。 */
    public String labelKey() {
        return labelKey;
    }

    /** 原版装备位；胸挂 / 背包为 null。 */
    @Nullable
    public EquipmentSlot equipment() {
        return equipment;
    }

    /** 本模组的装备种类；头盔 / 胸甲为 null。 */
    @Nullable
    public GearKind gear() {
        return gear;
    }

    /**
     * 这件物品能不能放进这个槽。
     *
     * <p>原版装备位走 {@link ItemStack#canEquip}——它是 Forge 往 {@code ItemStack} 上
     * 注入的默认方法，内部对原版盔甲调 {@code Mob.getEquipmentSlotForItem}、对
     * {@code ArmorItem} 调 {@code type.getSlot()}，两条路都正确。**不要**改成
     * {@code item.getEquipmentSlot()}：那个无参版在 {@code Item} 上不存在（javap 实证），
     * 而且默认返回 null。</p>
     *
     * <p>胸挂 / 背包走 {@link GearConfig#kindOf}，配置在 {@code grid/gear.json}。
     * 那份配置当前可能是空的——所以交易面板筛选后列表为空时，要额外提示
     * 「还没有物品被登记成胸挂/背包」，而不是让玩家以为筛选坏了。</p>
     */
    public boolean accepts(ItemStack stack, @Nullable Player player) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (equipment != null) {
            return stack.canEquip(equipment, player);
        }
        return gear != null && GearConfig.kindOf(stack.getItem()) == gear;
    }
}
