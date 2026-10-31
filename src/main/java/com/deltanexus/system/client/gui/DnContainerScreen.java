package com.deltanexus.system.client.gui;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.loot.ClientLootSearchState;
import com.deltanexus.system.config.ClientUiConfig;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SSearchCancelPacket;
import com.deltanexus.system.network.packet.C2SSearchStartPacket;
import net.minecraft.Util;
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
 * <p><b>搜索覆盖层（0.6.0Beta / W5-D）</b>：容器网格上叠加战利品搜索表现——未揭示的容器槽压暗，
 * 当前搜索槽底部画金色进度条；在槽位上按住左键满 {@value #SEARCH_HOLD_MS} 毫秒发
 * {@code C2SSearchStartPacket}，松开/移出槽位发 {@code C2SSearchCancelPacket}。
 * 覆盖层只在 {@link ClientLootSearchState#hasAny()} 为真时出现，协议口径的槽位下标是
 * <b>菜单槽下标</b>（与服务端 {@code slotCountOf = player.containerMenu.slots.size()} 一致）。</p>
 */
public class DnContainerScreen extends DnInventoryScreen {

    private final int columns;

    /** 按住多久才真正开始搜索（毫秒）：短于这个时长仍按普通点击（拿取/放下）处理。 */
    private static final long SEARCH_HOLD_MS = 100L;
    /**
     * 参与搜索的容器槽位上限（0..53）。
     *
     * <p>箱子/木桶 27 格、电脑/保险箱 54 格；更大的容器（理论上）只前 54 格可搜。</p>
     */
    private static final int SEARCH_MAX_SLOT = 54;

    /** 按住左键的**菜单槽下标**（{@code menu.slots} 下标；-1 表示没有按住）。 */
    private int searchPressSlot = ClientLootSearchState.NO_SLOT;
    /** 按下时刻（{@link Util#getMillis()}）。 */
    private long searchPressMs;
    /** 本次按住是否已发出搜索开始包（避免 tick 里重复发包）。 */
    private boolean searchSent;
    /** 最近一次鼠标的原始 GUI 坐标（未除以 uiScale），用于 tick 判断是否移出槽位。 */
    private double searchMouseX = Double.NaN;
    private double searchMouseY = Double.NaN;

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
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < m.slots.size(); i++) {
            Slot s = m.slots.get(i);
            if (s != null && s.container != playerInv) {
                out.add(i);
            }
        }
        return out;
    }

    @Override
    protected int rightColumnColumns() {
        return columns;
    }

    // ------------------------------------------------------------------ 搜索 UI（W5-D）

    /**
     * 在容器网格上叠加「搜索」表现：未揭示的槽位压暗 + 当前搜索槽位底部画进度条。
     *
     * <p>只在 {@link ClientLootSearchState#hasAny()} 为真时绘制——服务端没下发任何搜索状态时，
     * 容器界面与原来完全一致（不影响普通箱子）。覆盖层画在父类渲染之后，
     * 坐标沿用父类的 {@code uiScale} 缩放，因此与真实槽位位置严丝合缝。</p>
     */
    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        // AbstractContainerScreen#tick() 是 final 不能覆盖，用每帧 render 做「按住 100ms」的计时
        // （渲染在主线程、每帧一次，足够精确且不会在关屏后继续跑）。
        updateSearchHold();
        super.render(gg, mouseX, mouseY, partialTick);
        if (!containerMode() || !ClientLootSearchState.hasAny()) {
            return;
        }
        gg.pose().pushPose();
        gg.pose().scale(uiScale, uiScale, 1.0F);
        drawSearchOverlay(gg);
        gg.pose().popPose();
    }

    /** 每帧检查按住时长：超过 {@link #SEARCH_HOLD_MS} 且仍指向同一槽位则开始搜索。 */
    private void updateSearchHold() {
        if (searchPressSlot == ClientLootSearchState.NO_SLOT) {
            return;
        }
        if (!pointerOnSlot(searchPressSlot)) {
            cancelSearch();
            return;
        }
        if (!searchSent && Util.getMillis() - searchPressMs >= SEARCH_HOLD_MS) {
            searchSent = true;
            PacketHandler.sendToServer(new C2SSearchStartPacket(searchPressSlot));
        }
    }

    /** 绘制搜索覆盖层（调用方已把 pose 缩放到 uiScale）。 */
    private void drawSearchOverlay(GuiGraphics gg) {
        List<Integer> slots = rightColumnSlots();
        int limit = Math.min(SEARCH_MAX_SLOT, slots.size());
        for (int n = 0; n < limit; n++) {
            // 协议里的槽位下标是**菜单槽下标**（W5-B slotCountOf = menu.slots.size()），与 rightColumnSlots() 同口径
            int menuIndex = slots.get(n);
            Slot slot = menu.slots.get(menuIndex);
            if (slot == null || slot.x < -1000 || slot.y < -1000) {
                continue;
            }
            if (ClientLootSearchState.isRevealed(menuIndex)) {
                continue;
            }
            // 未揭示：压暗 + 描边，具体物品由服务端下发（未搜索前玩家看不到真实内容）
            gg.fill(slot.x, slot.y, slot.x + 16, slot.y + 16,
                    DnUiTheme.worldColor(DnUiTheme.WORLD_BACKGROUND));
            gg.renderOutline(slot.x, slot.y, 16, 16, DnUiTheme.EDGE_DARK);
            float progress = ClientLootSearchState.progressOf(menuIndex);
            if (progress > 0.0F) {
                int barWidth = Math.max(1, Math.round(16.0F * progress));
                gg.fill(slot.x, slot.y + 14, slot.x + 16, slot.y + 16, DnUiTheme.EDGE_DARK);
                gg.fill(slot.x, slot.y + 14, slot.x + barWidth, slot.y + 16, DnUiTheme.HOVER_BORDER);
            }
        }
        Component hint = ClientLootSearchState.slotIndex() == ClientLootSearchState.NO_SLOT
                ? Component.translatable("gui.dn.loot.hint")
                : Component.translatable("gui.dn.loot.searching");
        DnUiTheme.drawTacticalLabel(gg, this.font, hint,
                containerPanelX + 6, panelsTopY + mainPanelH - 14, 190);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        boolean handled = super.mouseClicked(mouseX, mouseY, button);
        if (button == 0 && containerMode()) {
            int slotIndex = containerSlotAt(mouseX / safeScale(), mouseY / safeScale());
            if (slotIndex != ClientLootSearchState.NO_SLOT) {
                searchPressSlot = slotIndex;
                searchPressMs = Util.getMillis();
                searchSent = false;
                searchMouseX = mouseX;
                searchMouseY = mouseY;
            }
        }
        return handled;
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        searchMouseX = mouseX;
        searchMouseY = mouseY;
        super.mouseMoved(mouseX, mouseY);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        // 拖拽期间不会有 mouseMoved，这里同步坐标，保证「移出槽位即取消」仍然生效
        searchMouseX = mouseX;
        searchMouseY = mouseY;
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0) {
            // 松开即取消：搜索需要持续按住，避免误触后一直扣除进度
            cancelSearch();
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void removed() {
        cancelSearch();
        if (containerMode()) {
            // 关闭容器即清空本地搜索缓存：重开容器时以服务端重新下发的揭示状态为准
            ClientLootSearchState.clear();
        }
        super.removed();
    }

    /** 取消按住中的搜索（已开始则发取消包）。 */
    private void cancelSearch() {
        if (searchSent) {
            searchSent = false;
            PacketHandler.sendToServer(new C2SSearchCancelPacket());
        }
        searchPressSlot = ClientLootSearchState.NO_SLOT;
        searchPressMs = 0L;
        searchMouseX = Double.NaN;
        searchMouseY = Double.NaN;
    }

    /**
     * 视图坐标（已除以 uiScale）命中的容器槽**菜单下标**；未命中返回 -1。
     *
     * <p>返回值直接作为 {@code C2SSearchStartPacket.slotIndex}：W5-B 用
     * {@code player.containerMenu.slots.size()} 当槽位总数，即协议口径是菜单槽下标，
     * 不是「容器第几格」。</p>
     */
    private int containerSlotAt(double viewX, double viewY) {
        if (!containerMode()) {
            return ClientLootSearchState.NO_SLOT;
        }
        List<Integer> slots = rightColumnSlots();
        int limit = Math.min(SEARCH_MAX_SLOT, slots.size());
        for (int n = 0; n < limit; n++) {
            int menuIndex = slots.get(n);
            Slot slot = menu.slots.get(menuIndex);
            if (slot == null || slot.x < -1000 || slot.y < -1000) {
                continue;
            }
            if (DnUiTheme.inRect(viewX, viewY, slot.x, slot.y, 16, 16)) {
                return menuIndex;
            }
        }
        return ClientLootSearchState.NO_SLOT;
    }

    /** 鼠标当前是否仍停在指定菜单下标对应的容器槽上（按住搜索期间移出即取消）。 */
    private boolean pointerOnSlot(int menuIndex) {
        if (Double.isNaN(searchMouseX) || Double.isNaN(searchMouseY)) {
            return false;
        }
        List<Integer> slots = rightColumnSlots();
        int limit = Math.min(SEARCH_MAX_SLOT, slots.size());
        for (int n = 0; n < limit; n++) {
            if (slots.get(n) != menuIndex) {
                continue;
            }
            Slot slot = menu.slots.get(menuIndex);
            if (slot == null || slot.x < -1000 || slot.y < -1000) {
                return false;
            }
            return DnUiTheme.inRect(searchMouseX / safeScale(), searchMouseY / safeScale(),
                    slot.x, slot.y, 16, 16);
        }
        return false;
    }

    /** 父类缩放倍率的安全取值（避免除零）。 */
    private float safeScale() {
        return uiScale <= 0.0F ? 1.0F : uiScale;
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