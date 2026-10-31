package com.deltanexus.system.loot;

import java.util.UUID;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.container.LootContainerMenu;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkHooks;

/**
 * 战利品方块「右键即搜刮」接线（0.6.0Beta W12：<b>唯一</b>战利品入口）。
 *
 * <p>规则：</p>
 * <ul>
 *   <li>方块被 {@link LootBinding} 绑定（世界存档 {@code deltanexus_loot_links}）后，
 *       玩家右键该方块 → <b>取消原版交互</b>，打开本模组的 54 格战利品容器
 *       （{@link LootContainerMenu}），随后由 {@link LootSearchService} 逐格搜刮；</li>
 *   <li>目标方块<b>不需要是容器</b>（石头 / 泥土 / 玻璃都行，只要非空气、非流体）；
 *       即使它是箱子 / 熔炉，本模组也<b>不读它的物品、不打开原版界面</b>；</li>
 *   <li>未绑定的方块右键 → 什么也不做（不取消事件，原版行为照旧）；</li>
 *   <li>打掉方块<b>不产生</b>任何战利品（{@link LootService#onBlockBreak} 等旧触发入口均为 no-op）。</li>
 * </ul>
 *
 * <p>搜刮协议（{@link LootSearchService} + {@code C2SSearchStartPacket}）只带槽位下标，
 * 服务端靠 {@code player.containerMenu} 反查容器 UUID，因此本类必须<b>先开菜单、再登记</b>
 * {@code UUID → 坐标 / 表 id}，两边才对得上。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID)
public final class LootContainerEvents {

    private LootContainerEvents() {
    }

    /**
     * 右键方块：若该坐标有绑定，取消原版交互并打开本模组的战利品容器。
     *
     * @param event 右键方块事件
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        Level level = event.getLevel();
        if (level == null || level.isClientSide || !(level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        // 手持绑定器时不抢交互（绑定器要自己处理右键选表 / 绑定方块）。
        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (held != null && !held.isEmpty() && held.getItem() instanceof LootBinderItem) {
            return;
        }
        BlockPos pos = event.getPos();
        if (!serves(player, pos)) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        openBoundContainer(player, pos);
    }

    /**
     * 该方块当前能否由战利品容器服务（绑定表存在 + 功能开启 + 方块非空气/非流体）。
     *
     * <p>副作用：绑定表已被删除（悬空绑定）时清除绑定并 warn，返回 {@code false}。</p>
     *
     * @param player 玩家（null → false）
     * @param pos    方块坐标（null → false）
     * @return 是否可右键打开
     */
    public static boolean serves(ServerPlayer player, BlockPos pos) {
        if (player == null || pos == null) {
            return false;
        }
        ServerLevel level = player.serverLevel();
        String tableId = LootBinding.tableAt(level, pos);
        if (tableId == null || tableId.isBlank()) {
            return false;
        }
        if (LootConfig.table(tableId) == null) {
            DeltaNexus.LOGGER.warn("[DN][战利品] 方块 {} 绑定的表 {} 已不存在，清除绑定",
                    pos, tableId);
            LootBinding.unbind(level, pos);
            return false;
        }
        if (!LootService.lootEnabled(player)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        return isServableBlock(state);
    }

    /**
     * @param state 方块状态（可空）
     * @return 是否是可绑定的方块（非空气、非液体、无流体）
     */
    public static boolean isServableBlock(BlockState state) {
        return state != null && !state.isAir() && !state.liquid()
                && state.getFluidState().isEmpty();
    }

    /**
     * 打开绑定方块的战利品容器（{@link LootContainerMenu#SLOTS} 格）。
     *
     * @param player 玩家（null → false）
     * @param pos    已绑定的方块坐标（null → false）
     * @return 是否真的打开了界面
     */
    public static boolean openBoundContainer(ServerPlayer player, BlockPos pos) {
        if (!serves(player, pos)) {
            return false;
        }
        String tableId = LootBinding.tableAt(player.serverLevel(), pos);
        SimpleMenuProvider provider = new SimpleMenuProvider(
                (windowId, inventory, p) -> LootContainerMenu.serverMenu(windowId, inventory, pos,
                        tableId),
                LootContainerMenu.defaultTitle());
        NetworkHooks.openScreen(player, provider, buf -> buf.writeBlockPos(pos));
        // 菜单已开（player.containerMenu 已换成本模组菜单）：此后登记才能与 C2S 搜刮包对上。
        registerSearch(player, pos, tableId);
        return true;
    }

    /**
     * 把「当前打开的菜单」登记成某坐标 + 某表的战利品容器（搜刮协议依赖它）。
     *
     * <p>必须在菜单已经打开之后调用：{@link LootSearchService#containerIdOf(ServerPlayer, BlockPos)}
     * 以 {@code player.containerMenu} 为键。</p>
     *
     * @param player  玩家（null → null）
     * @param pos     方块坐标（null → null）
     * @param tableId 绑定表 id（null / 空白 → 只登记坐标，不登记表）
     * @return 容器 UUID；无法登记返回 {@code null}
     */
    public static UUID registerSearch(ServerPlayer player, BlockPos pos, String tableId) {
        if (player == null || pos == null) {
            return null;
        }
        UUID containerId = LootSearchService.containerIdOf(player, pos);
        if (containerId == null) {
            return null;
        }
        LootSearchService.registerContainer(containerId, pos);
        LootSearchService.registerTableId(containerId, tableId);
        return containerId;
    }

    /**
     * 测试专用：W12 起本类不再持有任何静态待登记状态，只保留调用点兼容。
     */
    public static void clearForTests() {
        DeltaNexus.LOGGER.debug("[DN][战利品] 容器事件无静态状态需要清理");
    }
}
