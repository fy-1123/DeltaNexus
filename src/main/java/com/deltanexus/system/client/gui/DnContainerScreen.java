package com.deltanexus.system.client.gui;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ClientUiConfig;
import com.deltanexus.system.container.LootContainerMenu;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.DispenserScreen;
import net.minecraft.client.gui.screens.inventory.HopperScreen;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * dn 通用容器界面（0.5.0Beta 类塔克夫三列布局）：箱子/木桶/潜影盒/发射器/漏斗的皮肤。
 *
 * <p>完全复用原版容器 Menu（服务端逻辑、容器 id、点击协议零改动），只重排槽位坐标：</p>
 * <ul>
 *   <li>左列 —— 盔甲 4 / 快捷栏 9 / 副手 1（本模式菜单里没有盔甲与副手槽，
 *       因此自绘并走覆盖槽通道，与原版箱子界面相比是纯增益）；</li>
 *   <li>中列 —— 口袋 5 / 胸挂 / 背包 / 安全箱；</li>
 *   <li>右列 —— 容器网格（列数由原版槽位坐标自动推断：箱子 9 / 发射器 3 / 漏斗 5）。</li>
 * </ul>
 *
 * <p>白名单（双端并集）命中的界面类保持原版；{@code replaceContainerScreen=false} 全局关闭。
 * 创造模式玩家开箱同样替换（容器界面无 InventoryScreen 跳板问题）。</p>
 *
 * <p><b>搜刮表现（W21 重写，用户 m05417「要和插件的效果一样」）</b>：旧的「长按 0.1 秒 +
 * 进度条 + 客户端自行画已揭示物品」整套已删除。现在战利品容器是<b>服务端权威的真实容器</b>：
 * 未揭开的格子由服务端铺占位物品（{@code deltanexus:loot_search_item}，拿不走），到点换成真物品，
 * 槽位同步走原版 {@code broadcastChanges}。客户端只做一件事：给「还是占位物品」的格子压一层暗色，
 * 让「还没摸到」与「已经摸到」一眼可分。</p>
 *
 * <p><b>为什么不再画底部提示行</b>（用户 m11649「优化掉不需要的文本：压暗的格子…」）：
 * 压暗本身已经把状态说清楚了，再补一行「被压暗的格子会自动揭开」属于重复解释；面板底部那行
 * 还挤占了物品栏上方的留白。所以整行删掉，{@code gui.dn.loot.hint} 语言键一并移除。</p>
 *
 * <p><b>不发任何包、没有长按、没有进度条、没有文字提示</b>。</p>
 */
public class DnContainerScreen extends DnInventoryScreen {

    private final int columns;

    /** 容器槽位缓存（30 期：菜单槽表创建后不再变，避免 renderBg / 压暗层每帧 new 列表）。 */
    private List<Integer> containerSlotsCache;
    private int containerSlotsCacheSize = -1;

    /**
     * 参与搜刮表现绘制的容器槽位上限（0..53）。
     *
     * <p>战利品容器固定 54 格；更大的容器（理论上）只前 54 格画压暗。</p>
     */
    private static final int SEARCH_MAX_SLOT = 54;

    public DnContainerScreen(AbstractContainerMenu menu, Player player, Component title, int columns) {
        super(menu, player.getInventory(), title);
        this.columns = Math.max(1, columns);
    }

    /** 由原版容器界面构造替换界面（拦截器与兜底替换共用；列数自动推断）。 */
    public static DnContainerScreen of(AbstractContainerScreen<?> source, Player player) {
        AbstractContainerMenu menu = source.getMenu();
        return new DnContainerScreen(menu, player, source.getTitle(), detectColumns(menu, player));
    }

    /** 容器列数：原版槽位坐标里不同 x 的个数（箱子 9 / 发射器 3 / 漏斗 5）。 */
    private static int detectColumns(AbstractContainerMenu menu, Player player) {
        if (menu == null || player == null) {
            return 9;
        }
        TreeSet<Integer> xs = new TreeSet<>();
        for (Slot slot : menu.slots) {
            if (slot != null && slot.container != player.getInventory()) {
                xs.add(slot.x);
            }
        }
        return xs.isEmpty() ? 9 : xs.size();
    }

    /** 容器槽位 = 不属于玩家背包的菜单槽（原版容器菜单把它们排在最前面）。 */
    @Override
    protected List<Integer> rightColumnSlots() {
        AbstractContainerMenu m = this.menu;
        if (m == null) {
            return List.of();
        }
        if (containerSlotsCache != null && containerSlotsCacheSize == m.slots.size()) {
            return containerSlotsCache;
        }
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < m.slots.size(); i++) {
            Slot s = m.slots.get(i);
            if (s != null && s.container != playerInv) {
                out.add(i);
            }
        }
        containerSlotsCache = out;
        containerSlotsCacheSize = m.slots.size();
        return out;
    }

    @Override
    protected int rightColumnColumns() {
        return columns;
    }

    // ------------------------------------------------------------------ 搜刮表现（W21）

    /**
     * 在容器网格上叠加「正在揭格」表现。
     *
     * <p>槽位内容本身由原版槽位渲染画出来（真物品与占位物品都在容器里），这里只补一层压暗与
     * 一行提示。压暗的判定依据是<b>槽位里的物品是不是占位物品</b>
     * （{@link LootContainerMenu.LootSlot#isPlaceholder}），与「能不能拿」用的是同一条规则，
     * 所以画面上暗掉的格子正好就是拿不走的格子。</p>
     */
    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        super.render(gg, mouseX, mouseY, partialTick);
        if (!containerMode()) {
            return;
        }
        gg.pose().pushPose();
        gg.pose().scale(uiScale, uiScale, 1.0F);
        drawSearchOverlay(gg);
        gg.pose().popPose();
    }

    /**
     * 绘制搜刮覆盖层（调用方已把 pose 缩放到 uiScale）。
     *
     * <p>本层必须画在 {@code super.render()} 之后才能盖住槽位里的占位物品；悬浮提示不受影响：
     * {@link DnInventoryScreen#renderTooltip} 故意留空，提示统一由 {@link DnTooltipPass}
     * 在 {@code ScreenEvent.Render.Post} 以 z+{@code TOOLTIP_Z} 绘制，晚于本层，始终在最上面。</p>
     */
    private void drawSearchOverlay(GuiGraphics gg) {
        List<Integer> slots = rightColumnSlots();
        int limit = Math.min(SEARCH_MAX_SLOT, slots.size());
        for (int n = 0; n < limit; n++) {
            int menuIndex = slots.get(n);
            Slot slot = menu.slots.get(menuIndex);
            if (slot == null || slot.x < -1000 || slot.y < -1000) {
                continue;
            }
            ItemStack stack = slot.getItem();
            if (!LootContainerMenu.LootSlot.isPlaceholder(stack)) {
                continue;
            }
            // 还是占位物品：压一层暗色 + 细描边，表示「这一格还没摸到」
            gg.fill(slot.x, slot.y, slot.x + 16, slot.y + 16,
                    DnUiTheme.worldColor(DnUiTheme.WORLD_BACKGROUND));
            gg.renderOutline(slot.x, slot.y, 16, 16, DnUiTheme.EDGE_DARK);
        }
    }

    /**
     * 容器界面替换拦截器：原版纯槽位容器界面打开时替换为 dn 三列布局。
     *
     * <p>替换范围（1.20.1 类名）：箱子/木桶（ContainerScreen，含大箱子——与单箱同类
     * 无法区分）/潜影盒（ShulkerBoxScreen，直接继承 AbstractContainerScreen，
     * 非 ContainerScreen 子类）/发射器与投掷器（DispenserScreen）/
     * 漏斗（HopperScreen）——均为纯槽位容器，复用原版 Menu 后全部交互
     * （点击/shift/拖拽/数字键）走标准协议。熔炉等工作台类界面有进度条等特殊渲染，不替换。</p>
     */
    @Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT)
    public static final class Opener {

        private Opener() {
        }

        @SubscribeEvent
        public static void onScreenOpen(ScreenEvent.Opening event) {
            Screen s = event.getNewScreen();
            if (!(s instanceof ContainerScreen || s instanceof ShulkerBoxScreen
                    || s instanceof DispenserScreen || s instanceof HopperScreen)) {
                return;
            }
            String reason = null;
            // 玩家功能被禁用（featuresEnabled=false）→ 所有界面恢复原版
            if (!ClientUiConfig.featuresEnabled()) {
                reason = "功能被禁用";
            } else if (ClientUiConfig.isVanillaUi(s.getClass())) {
                reason = "白名单命中";                        // 大小箱子同为 ContainerScreen，白名单同时影响两者
            } else if (!ClientUiConfig.replaceContainerScreen()) {
                reason = "replaceContainerScreen=false";
            } else {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player == null) {
                    reason = "无玩家上下文";
                } else if (mc.gameMode != null && mc.gameMode.hasInfiniteItems()) {
                    // 创造模式：与原版 containerTick 判定一致（hasInfiniteItems），
                    // 放行原版容器界面
                    reason = "创造模式，保持原版容器界面";
                } else if (!(s instanceof AbstractContainerScreen<?> acs)) {
                    reason = "非容器界面";
                } else {
                    try {
                        event.setNewScreen(DnContainerScreen.of(acs, mc.player));
                        // 诊断日志：确认拦截生效（含大箱子/潜影盒的实际类名）
                        DeltaNexus.LOGGER.info("[DN] 容器界面已替换: {} -> DnContainerScreen",
                                s.getClass().getSimpleName());
                        return;
                    } catch (Exception e) {
                        DeltaNexus.LOGGER.warn("[DN] 容器界面替换失败，保持原版: {}", e.toString());
                        return;
                    }
                }
            }
            // 诊断日志：记录跳过原因（白名单/开关/上下文），便于排查「该替换未替换」类问题
            DeltaNexus.LOGGER.info("[DN] 容器界面保持原版：{}，{}",
                    s.getClass().getSimpleName(), reason);
        }
    }
}
