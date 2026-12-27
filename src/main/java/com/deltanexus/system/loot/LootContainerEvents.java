package com.deltanexus.system.loot;

import java.util.UUID;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.container.LootContainerMenu;
import com.deltanexus.system.container.PuzzleContainerConfig;
import com.deltanexus.system.container.PuzzleSessionService;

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
 *   <li>方块被 {@link LootBinding} 绑定（绑定数据存在方块自己的方块实体里，见
 *       {@link LootBindingCapability}）后，玩家右键该方块 → <b>取消原版交互</b>，
 *       按该方块的 {@code open_mode} 走：{@code direct} 直接开本模组的 54 格战利品容器
 *       （{@link LootContainerMenu}）；{@code lock} / {@code decrypt} 先下发解谜挑战，
 *       解对后才开（{@link PuzzleSessionService#openForLoot}）；</li>
 *   <li>目标方块<b>必须是带方块实体</b>的方块（绑定数据要挂在方块实体上）；
 *       即使它是箱子 / 熔炉，本模组也<b>不读它的物品、不打开原版界面</b>；</li>
 *   <li>未绑定的方块右键 → 什么也不做（不取消事件，原版行为照旧）；</li>
 *   <li>打掉方块 / 打开原版容器 / 击杀实体 / 撤离<b>都不产生</b>任何战利品：旧触发入口
 *       已在 W19 全部删除，战利品只有「右键绑定容器并逐格搜刮」一条路径。</li>
 * </ul>
 *
 * <p>W21 起开箱流程全在服务端：{@link LootSearchService#beginLoot} 在菜单打开后一次性掷表、
 * 把结果铺进容器（未揭开的格放占位物品），之后由 {@link LootSearchService#tick} 到点换成真物品。
 * 客户端不再发包、不再有长按与进度条，只负责把容器内容画出来。</p>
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
        // 手持绑定器：这是「绑方块」操作，绝不能打开目标方块的原版界面
        // （用户反馈 m00976：绑定工具右键容器变成了打开容器）。
        // 绑定原本写在 LootBinderItem#useOn，而原版 ServerPlayerGameMode#useItemOn 的顺序是
        // RightClickBlock(41) → onItemUseFirst(128) → BlockState#use(259，箱子在这里 openMenu)
        // → useOn(349)，所以「右键箱子」永远先开箱子。这里在第一步就拦下并直接做绑定。
        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (held != null && !held.isEmpty() && held.getItem() instanceof LootBinderItem) {
            InteractionResult result = LootBinderItem.useOnBlock(
                    player, serverLevel, event.getPos(), held, InteractionHand.MAIN_HAND);
            // 只有真正「消费掉了」才取消事件；点不可绑定的方块时让原版照常处理（例如开箱子）
            if (result == InteractionResult.SUCCESS) {
                event.setCanceled(true);
                event.setCancellationResult(result);
            }
            return;
        }
        BlockPos pos = event.getPos();
        // 29期：战利品表自动绑定——方块绑定的表里 auto_bind 列了这个方块 id（或方块标签）时，
        // 第一次右键就自动绑定并打开，不再需要手持绑定器逐只手绑
        tryAutoBind(player, serverLevel, pos);
        if (!serves(player, pos)) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        openBoundContainer(player, pos);
    }

    /**
     * 方块还没有绑定、但方块 id（或方块标签）被某张战利品表的 {@code auto_bind} 声明时，
     * 立即把该方块绑定到那张表（只对开启了战利品功能的玩家生效；已手动绑定的方块不覆盖）。
     *
     * @param player 右键的玩家
     * @param level  方块所在服务端世界
     * @param pos    方块坐标
     */
    private static void tryAutoBind(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (player == null || level == null || pos == null) {
            return;
        }
        String bound = LootBinding.tableAt(level, pos);
        if (bound != null && !bound.isBlank()) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        // 只有带方块实体的方块才能承载绑定（capability 挂在方块实体上）
        if (!LootBinding.isBindableState(state)) {
            return;
        }
        if (!LootService.lootEnabled(player)) {
            return;
        }
        String tableId = LootConfig.autoBindTableFor(state);
        if (tableId.isEmpty() || LootConfig.table(tableId) == null) {
            return;
        }
        if (LootBinding.bind(level, pos, tableId)) {
            net.minecraft.resources.ResourceLocation blockId =
                    net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(state.getBlock());
            DeltaNexus.LOGGER.info("[DN][战利品] 方块 {}（{}）按 auto_bind 自动绑定到表 {}",
                    pos, blockId == null ? "?" : blockId, tableId);
        }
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
     * @return 是否是可被战利品容器服务的方块（非空气、非液体、无流体、<b>且带方块实体</b>）
     */
    public static boolean isServableBlock(BlockState state) {
        return state != null && !state.isAir() && !state.liquid()
                && state.getFluidState().isEmpty()
                && state.hasBlockEntity();
    }

    /**
     * 打开绑定方块的战利品容器（{@link LootContainerMenu#SLOTS} 格）。
     *
     * <p>按方块上的 {@code open_mode} 分流：</p>
     * <ul>
     *     <li>{@link LootOpenMode#DIRECT}：直接开容器（老行为）；</li>
     *     <li>{@link LootOpenMode#LOCK}：先下发保险箱转盘挑战，解对后才开；</li>
     *     <li>{@link LootOpenMode#DECRYPT}：先下发电脑解密挑战，解对后才开。</li>
     * </ul>
     *
     * @param player 玩家（null → false）
     * @param pos    已绑定的方块坐标（null → false）
     * @return 是否真的打开了界面（lock / decrypt 模式下「已下发挑战」也算 true）
     */
    public static boolean openBoundContainer(ServerPlayer player, BlockPos pos) {
        if (!serves(player, pos)) {
            return false;
        }
        ServerLevel level = player.serverLevel();
        String tableId = LootBinding.tableAt(level, pos);
        // 冷却中「照常开界面」，只是里面没有可搜的东西（用户 m07644「搜空了也要可以打开」）。
        // 演进史：W19（m01413）冷却时直接拦人只给提示 → W22（m07096）有剩货时放行 →
        // 现在一律放行，冷却只决定「里面有没有东西」，不再决定「能不能打开」。
        // 提示由 LootSearchService#beginLoot 统一发（它知道该容器还有没有剩货）。
        LootOpenMode mode = LootBinding.openModeAt(level, pos);
        if (mode != LootOpenMode.DIRECT) {
            PuzzleContainerConfig.PuzzleKind kind = mode == LootOpenMode.LOCK
                    ? PuzzleContainerConfig.PuzzleKind.SAFE_LOCK
                    : PuzzleContainerConfig.PuzzleKind.COMPUTER_DECRYPT;
            PuzzleContainerConfig.Entry entry = PuzzleContainerConfig.defaultEntry(tableId, kind);
            return PuzzleSessionService.openForLoot(player, pos, kind, tableId, entry) != null;
        }
        openLootMenu(player, pos, tableId);
        return true;
    }

    /**
     * 直接打开战利品容器菜单（不做解谜，{@code open_mode = direct} 与解谜通过后的统一出口）。
     *
     * @param player  玩家（null → false）
     * @param pos     方块坐标（null → false）
     * @param tableId 绑定表 id
     * @return 是否打开了界面
     */
    public static boolean openLootMenu(ServerPlayer player, BlockPos pos, String tableId) {
        if (player == null || pos == null || tableId == null || tableId.isBlank()) {
            return false;
        }
        SimpleMenuProvider provider = new SimpleMenuProvider(
                (windowId, inventory, p) -> LootContainerMenu.serverMenu(windowId, inventory, pos,
                        tableId),
                LootContainerMenu.titleFor(tableId));
        NetworkHooks.openScreen(player, provider, buf -> buf.writeBlockPos(pos));
        // 菜单已开（player.containerMenu 已换成本模组菜单）：此刻才能登记容器、掷表、铺占位。
        // W21（用户 m05417「要和插件的效果一样」）：开箱即整表掷一次 → 未揭开的格铺占位物品，
        // 之后由 LootSearchService#tick 到点逐个换成真物品；真物品留在槽里由玩家自己拿。
        LootSearchService.beginLoot(player, pos, tableId, System.currentTimeMillis());
        return true;
    }

    /**
     * 把「当前打开的菜单」登记成某坐标 + 某表的战利品容器（解谜通过后开箱路径依赖它）。
     *
     * <p>必须在菜单已经打开之后调用：{@link LootSearchService#containerIdOf(ServerPlayer, BlockPos)}
     * 以 {@code player.containerMenu} 为键。</p>
     *
     * <p>W21 起本方法只登记映射、<b>不掷表也不铺占位</b>；开箱揭格一律走
     * {@link LootSearchService#beginLoot}。</p>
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
