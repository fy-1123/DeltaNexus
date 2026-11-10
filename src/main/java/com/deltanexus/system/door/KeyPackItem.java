package com.deltanexus.system.door;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkHooks;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 钥匙包（0.6.0Beta B2，{@code docs/0.6.0REBUILD-PLAN.md} §5 第 2 条「方案 C」）。
 *
 * <p>独立容器物品：右键打开 9 格只读/可写界面，内容存在物品自身 NBT 的
 * {@value #KEY_SLOTS} 列表里（{@code ContainerHelper.saveAllItems} 格式）。</p>
 *
 * <p><b>死亡不掉</b>：见 {@link DoorEvents} 的 {@code LivingDeathEvent} 处理——
 * 钥匙包物品在玩家死亡时从掉落列表里摘掉并塞回尸体背包，避免「死一次丢全套卡」。</p>
 *
 * <p><b>战局内只读</b>（§5 第 22 条）：是否可写由 {@link DoorKeyPackService#editable(Player)}
 * 判定；只读时槽位的 {@code mayPlace}/{@code mayPickup} 一律 false，但<b>刷卡照常生效</b>
 * ——玩家能取卡出门，不能改包。</p>
 */
public class KeyPackItem extends Item {

    /** NBT 里存物品列表的键。 */
    public static final String KEY_SLOTS = "deltanexus.keypack.items";

    /** 钥匙包格数（9 格 = 一行，够放三种卡 + 备用）。 */
    public static final int SLOTS = 9;

    public KeyPackItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }
        if (player instanceof ServerPlayer serverPlayer) {
            NetworkHooks.openScreen(serverPlayer,
                    new net.minecraft.world.SimpleMenuProvider(
                            (windowId, inventory, p) -> new KeyPackMenu(windowId, inventory, stack, hand),
                            Component.translatable("container.deltanexus.keypack")),
                    buf -> {
                        buf.writeBoolean(hand == InteractionHand.OFF_HAND);
                    });
        }
        return InteractionResultHolder.sidedSuccess(stack, false);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        int used = usedSlots(stack);
        tooltip.add(Component.translatable("tooltip.deltanexus.keypack.count", used, SLOTS)
                .withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("tooltip.deltanexus.keypack.hint")
                .withStyle(ChatFormatting.DARK_GRAY));
    }

    /** @return 已放了几格 */
    public static int usedSlots(ItemStack pack) {
        ListTag list = listOf(pack);
        int used = 0;
        for (int i = 0; i < list.size(); i++) {
            if (!list.getCompound(i).isEmpty()) {
                used++;
            }
        }
        return used;
    }

    /** @return NBT 里的物品列表（不存在时返回空表，不写盘） */
    public static ListTag listOf(ItemStack pack) {
        if (pack == null || pack.isEmpty()) {
            return new ListTag();
        }
        CompoundTag tag = pack.getTag();
        if (tag == null || !tag.contains(KEY_SLOTS, net.minecraft.nbt.Tag.TAG_LIST)) {
            return new ListTag();
        }
        return tag.getList(KEY_SLOTS, net.minecraft.nbt.Tag.TAG_COMPOUND);
    }

    /**
     * 把列表写回物品 NBT（空表时删键，保持物品 NBT 干净）。
     *
     * @param pack 钥匙包
     * @param list 列表
     */
    public static void setList(ItemStack pack, ListTag list) {
        if (pack == null || pack.isEmpty()) {
            return;
        }
        if (list == null || list.isEmpty()) {
            CompoundTag tag = pack.getTag();
            if (tag != null) {
                tag.remove(KEY_SLOTS);
            }
            return;
        }
        pack.getOrCreateTag().put(KEY_SLOTS, list);
    }

    /** @return 默认钥匙包物品堆（未注册时返回空栈，测试环境安全） */
    public static ItemStack create() {
        try {
            Item item = DoorItems.KEY_PACK.get();
            return item == null ? ItemStack.EMPTY : new ItemStack(item);
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 钥匙包物品未注册：{}", e.getMessage());
            return ItemStack.EMPTY;
        }
    }

    /** @return 是不是钥匙包 */
    public static boolean isKeyPack(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        try {
            return DoorItems.KEY_PACK.isPresent() && stack.getItem() == DoorItems.KEY_PACK.get();
        } catch (RuntimeException e) {
            return false;
        }
    }
}
