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
 * <p>手持右键<b>带方块实体</b>的方块，把物品自身 NBT 里的
 * {@value LootBinding#ITEM_TABLE_KEY} 绑到该方块（数据写进该方块自己的方块实体，
 * 见 {@link LootBinding} 与 {@link LootBindingCapability}）。0.6.0 重建计划 B1 起
 * 绑定数据挂在方块实体上，因此石头/泥土/玻璃这类没有方块实体的方块<b>不再可绑</b>。</p>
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

    /** 该方块已经绑定同一张表的反馈键（参数 = 表 id）。 */
    public static final String MSG_ALREADY = "msg.dn.loot.bind.already";

    /** tooltip 里的「右键选择」提示键（用户反馈 #10）。 */
    public static final String KEY_TOOLTIP_SELECT = "tooltip.deltanexus.loot_binder.hint";

    /** tooltip 里的「潜行右键打开配置页」提示键（W19：配置页的物品入口）。 */
    public static final String KEY_TOOLTIP_CONFIG = "tooltip.deltanexus.loot_binder.config";

    public LootBinderItem(Properties properties) {
        super(properties);
    }

    /**
     * 手持右键（不点方块）。
     *
     * <ul>
     *   <li><b>潜行右键</b>（W19）：打开「战利品表级配置」页，并默认选中物品身上这张表
     *       （用户 m03289 要求配置页要有物品入口，不能只靠记指令）；</li>
     *   <li>普通右键：打开「选择战利品表」界面（列表由服务端算，点选后写
     *       {@value LootBinding#ITEM_TABLE_KEY}）。</li>
     * </ul>
     *
     * <p><b>为什么配置页要靠网络包转一手</b>：本方法在<b>服务端</b>执行，而 ModularUI 的
     * {@code ClientGUI.open(...)} 只能在客户端线程调用；服务端只能发
     * {@code S2COpenLootConfigPacket} 让客户端自己开界面。</p>
     */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level != null && !level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            if (player.isSecondaryUseActive()) {
                // 潜行 = 打开配置页（带上当前表 id，界面打开时直接选中它）
                com.deltanexus.system.network.PacketHandler.sendToPlayer(serverPlayer,
                        new com.deltanexus.system.network.packet.S2COpenLootConfigPacket(tableIdOf(stack)));
            } else {
                ToolSelectionService.openFor(serverPlayer, hand);
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level != null && level.isClientSide);
    }

    /**
     * 客户端消费右键，服务端交给事件层处理。
     *
     * <p><b>绑定逻辑统一在 {@link LootContainerEvents#onRightClickBlock} 里做</b>，不在物品回调里。
     * 原版 {@code ServerPlayerGameMode.useItemOn} 的真实顺序（javap 1.20.1-47.4.10 字节码确认）：
     * </p>
     * <ol>
     *   <li>{@code ForgeHooks.onRightClickBlock}（offset 41）—— 事件被取消就直接 return；</li>
     *   <li>{@code ItemStack.onItemUseFirst}（offset 128）—— 返回值非 {@code PASS} 就 return；</li>
     *   <li>{@code BlockState.use}（offset 259）—— 箱子/熔炉<b>在这里</b>{@code openMenu}；</li>
     *   <li>{@code ItemStack.useOn}（offset 349）。</li>
     * </ol>
     * <p>绑定原本写在 {@link #useOn}（第 4 步），排在箱子 {@code openMenu} 之后，所以永远开箱子、
     * 绑不上（用户反馈 m00976）。现在提前到第 1 步：事件里直接做绑定并在成功时取消事件，
     * 箱子根本走不到 {@code BlockState.use}。本方法因此对服务端只返回 {@code PASS}，
     * 不再重复处理（否则「不可绑定的方块」会提示两次）。</p>
     *
     * @param stack   物品
     * @param context 使用上下文
     * @return 客户端 {@code SUCCESS}（本地消费，避免客户端自己开箱子）；服务端 {@code PASS}
     */
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Level level = context.getLevel();
        return level != null && level.isClientSide
                ? InteractionResult.SUCCESS : InteractionResult.PASS;
    }

    /**
     * @param context 使用上下文
     * @return 客户端 {@code SUCCESS}；服务端 {@code PASS}（绑定见
     *         {@link LootContainerEvents#onRightClickBlock}）
     */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        return level != null && level.isClientSide
                ? InteractionResult.SUCCESS : InteractionResult.PASS;
    }

    /**
     * 绑定动作的唯一入口，由 {@link LootContainerEvents#onRightClickBlock} 调用。
     *
     * <p>用户反馈 m00976：手持绑定器右键箱子必须<b>绑方块</b>，不能打开箱子。绑定原本写在
     * {@link #useOn}（原版 {@code useItemOn} 的第 4 步），排在箱子 {@code openMenu}
     * （第 3 步 {@code BlockState#use}）之后，所以永远先开箱子、绑不上。现在提到
     * {@code RightClickBlock} 事件（第 1 步），成功时把事件取消，箱子走不到第 3 步。</p>
     *
     * <p>物品的 {@link #onItemUseFirst} / {@link #useOn} 因此<b>不再做绑定</b>（否则
     * 「不可绑定的方块」会被提示两次）；它们只负责让客户端消费这次右键。</p>
     *
     * @param player      服务端玩家
     * @param serverLevel 目标维度
     * @param pos         点击的方块坐标
     * @param stack       手持的绑定器物品
     * @param hand        交互手
     * @return {@link InteractionResult#SUCCESS} = 已消费这次右键（方块不再交互）；
     *         {@link InteractionResult#PASS} = 交给原版继续（例如点了不可绑定的方块）
     */
    public static InteractionResult useOnBlock(ServerPlayer player, ServerLevel serverLevel,
                                               BlockPos pos, ItemStack stack, InteractionHand hand) {
        if (player == null || serverLevel == null || pos == null || stack == null) {
            return InteractionResult.PASS;
        }
        String tableId = tableIdOf(stack);
        // 潜行右键方块 = 重新选表（此时不绑定）；未选表直接右键方块也弹选择界面
        if (player.isSecondaryUseActive() || tableId == null) {
            ToolSelectionService.openFor(player, hand);
            return InteractionResult.SUCCESS;
        }
        BlockState state = serverLevel.getBlockState(pos);
        if (!isBindable(state)) {
            player.displayClientMessage(Component.translatable(MSG_INVALID_BLOCK), true);
            return InteractionResult.PASS;
        }
        // 已经绑成同一张表：按幂等成功处理（旧实现会误报「表不存在」）
        if (tableId.equals(LootBinding.tableAt(serverLevel, pos))) {
            player.displayClientMessage(Component.translatable(MSG_ALREADY, tableId), true);
            return InteractionResult.SUCCESS;
        }
        if (!LootBinding.bind(serverLevel, pos, tableId)) {
            player.displayClientMessage(Component.translatable(MSG_UNKNOWN, tableId), true);
            return InteractionResult.PASS;
        }
        player.displayClientMessage(Component.translatable(MSG_OK, tableId), true);
        return InteractionResult.SUCCESS;
    }

    /**
     * 判断方块能否被绑定：<b>必须带方块实体</b>（绑定数据挂在方块实体上）。
     *
     * <p>0.6.0 重建计划 B1：旧版允许石头/泥土/玻璃这类无方块实体的方块（数据存世界存档级
     * {@code SavedData}）；改成 capability 后没有承载位置，因此不再支持。空气/流体由
     * {@code hasBlockEntity()} 天然排除（它们没有方块实体）。</p>
     *
     * @param state 方块状态（null → false）
     * @return 是否可绑定
     */
    public static boolean isBindable(@Nullable BlockState state) {
        return LootBinding.isBindableState(state);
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
        // W19：配置页的物品入口（潜行右键），不能只靠记 /dn config loot
        tooltip.add(Component.translatable(KEY_TOOLTIP_CONFIG).withStyle(ChatFormatting.DARK_GRAY));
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
