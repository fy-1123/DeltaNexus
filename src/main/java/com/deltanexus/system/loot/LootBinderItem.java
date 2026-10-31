package com.deltanexus.system.loot;

import java.util.List;

import javax.annotation.Nullable;

import com.deltanexus.system.tool.ToolSelectionService;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 「战利品绑定器」物品（0.6.0Beta W9，v3）。
 *
 * <p>手持右键<b>任意</b>非空气 / 非流体方块，把物品自身 NBT 里的
 * {@value LootBinding#ITEM_TABLE_KEY} 绑到该方块（世界存档 {@link LootLinkData}，
 * 见 {@link LootBinding}）。绑定不再要求方块有方块实体——绑定信息与方块类型无关。</p>
 *
 * <p>表 id 的来源（W9-B 用户反馈后）：<b>手持右键</b>弹出「选择战利品表」界面，
 * 列表来自 {@code LootConfig.tableIds()}，点选即写进物品 NBT（服务端校验在
 * {@link com.deltanexus.system.tool.ToolSelectionService}）。<b>潜行右键方块</b> = 重新选表
 * （不绑定）；已选表时直接右键方块 = 绑定。{@code /dn loot binder <表id>} 保留为管理员兜底。</p>
 *
 * <p><b>语言键</b>：</p>
 * <ul>
 *   <li>{@code item.deltanexus.loot_binder}：物品名（注册名 {@code loot_binder} 时自动生效）；</li>
 *   <li>{@code tooltip.deltanexus.loot_binder}：未指定表时的提示；</li>
 *   <li>{@code tooltip.deltanexus.loot_binder.table}：已指定表时的提示（参数 = 表 id）；</li>
 *   <li>{@code tooltip.deltanexus.loot_binder.hint}（{@link #KEY_TOOLTIP_SELECT}）：右键选择提示；</li>
 *   <li>{@code msg.dn.loot.bind.ok} / {@code no_table} / {@code unknown} / {@code invalid}：绑定反馈
 *       （{@code invalid} 为空气 / 流体等不可绑定方块）。</li>
 * </ul>
 */
public class LootBinderItem extends Item {

    /** 成功反馈语言键（参数 = 表 id）。 */
    public static final String MSG_OK = "msg.dn.loot.bind.ok";

    /** 绑定器自身没有指定表 id 的反馈键。 */
    public static final String MSG_NO_TABLE = "msg.dn.loot.bind.no_table";

    /** 绑定器指定的表不存在 / 写入失败的反馈键（参数 = 表 id）。 */
    public static final String MSG_UNKNOWN = "msg.dn.loot.bind.unknown";

    /** 目标方块是空气 / 流体的反馈键（v3：绑定器不再要求方块实体）。 */
    public static final String MSG_INVALID_BLOCK = "msg.dn.loot.bind.invalid";

    /** tooltip 里的「右键选择」提示键（用户反馈 #10）。 */
    public static final String KEY_TOOLTIP_SELECT = "tooltip.deltanexus.loot_binder.hint";

    public LootBinderItem(Properties properties) {
        super(properties);
    }

    /**
     * 手持右键（不点方块）：打开「选择战利品表」界面（用户反馈：不再靠
     * {@code /dn loot binder <表id>} 填表 id）。
     *
     * <p>列表由服务端算（{@code LootConfig.tableIds()}），客户端只负责渲染与回传；
     * 点选后由 {@link com.deltanexus.system.tool.ToolSelectionService} 校验并写
     * {@value LootBinding#ITEM_TABLE_KEY}。{@code /dn loot binder <id>} 保留为管理员兜底。</p>
     */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level != null && !level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            ToolSelectionService.openFor(serverPlayer, hand);
        }
        return InteractionResultHolder.sidedSuccess(stack, level != null && level.isClientSide);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        if (level.isClientSide) {
            // 逻辑全在服务端；客户端返回 SUCCESS 避免重复发包
            return InteractionResult.SUCCESS;
        }
        if (!(context.getPlayer() instanceof ServerPlayer player) || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }
        String tableId = tableIdOf(context.getItemInHand());
        // 潜行右键方块 = 重新选表（此时不绑定）；未选表直接右键方块也弹选择界面
        if (player.isSecondaryUseActive() || tableId == null) {
            ToolSelectionService.openFor(player, context.getHand());
            return InteractionResult.SUCCESS;
        }
        BlockPos pos = context.getClickedPos();
        BlockState state = level.getBlockState(pos);
        if (!isBindable(state)) {
            player.displayClientMessage(Component.translatable(MSG_INVALID_BLOCK), true);
            return InteractionResult.PASS;
        }
        if (!LootBinding.bind(serverLevel, pos, tableId)) {
            player.displayClientMessage(Component.translatable(MSG_UNKNOWN, tableId), true);
            return InteractionResult.PASS;
        }
        player.displayClientMessage(Component.translatable(MSG_OK, tableId), true);
        return InteractionResult.SUCCESS;
    }

    /**
     * 判断方块能否被绑定：空气、流体方块（含水方块不算）、{@code liquid()} 方块除外。
     *
     * @param state 方块状态（null → false）
     * @return 是否可绑定
     */
    public static boolean isBindable(@Nullable BlockState state) {
        if (state == null) {
            return false;
        }
        if (state.isAir()) {
            return false;
        }
        if (state.liquid()) {
            return false;
        }
        // 含水的固体方块（如含水楼梯）允许绑定；纯流体方块已由 liquid() 排除。
        return state.getFluidState().isEmpty();
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip,
                                TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        String tableId = tableIdOf(stack);
        if (tableId == null) {
            tooltip.add(Component.translatable("tooltip.deltanexus.loot_binder"));
        } else {
            tooltip.add(Component.translatable("tooltip.deltanexus.loot_binder.table", tableId));
        }
        // 用户反馈 #10：必须让人知道「右键就能选」，而不是只剩 /dn loot binder
        tooltip.add(Component.translatable(KEY_TOOLTIP_SELECT).withStyle(ChatFormatting.DARK_GRAY));
    }

    /**
     * 读取绑定器物品自身的表 id。
     *
     * @param stack 绑定器物品（可为 null / 空）
     * @return 表 id；未指定返回 {@code null}
     */
    @Nullable
    public static String tableIdOf(ItemStack stack) {
        return LootBinding.itemTableId(stack);
    }

    /**
     * 给绑定器物品写入表 id（用于 {@code /dn loot binder <表id>} 之类的一次性生成）。
     *
     * @param stack   绑定器物品（null / 空 / 表不存在 → 原样返回）
     * @param tableId 表 id
     * @return 同一个 stack（便于链式调用）
     */
    public static ItemStack withTable(ItemStack stack, String tableId) {
        return LootBinding.itemWithTable(stack, tableId);
    }
}
