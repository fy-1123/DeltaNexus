package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.grid.InventoryGridHandler;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SRequestSafeBoxPacket;
import com.deltanexus.system.network.packet.C2SSafeBoxClickPacket;
import com.deltanexus.system.network.packet.SyncSafeBoxPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.SlotItemHandler;
import com.deltanexus.system.common.DnUiLayout;

/**
 * 安全箱数据同步与渲染（1.1.0Alpha；2.0.8Alpha UI 重构）。
 *
 * <p>职责：</p>
 * <ul>
 *   <li>数据同步：接收 {@link SyncSafeBoxPacket}，维护 {@link #lastState()}，
 *       并把影子容器注册为「客户端安全箱容器」供网格引擎识别；</li>
 *   <li>背包界面支持：dn 背包（{@link BackpackScreen}，中列安全箱面板）与
 *       原版背包（{@link InventoryScreen}，右侧覆盖层，白名单/关闭替换场景）
 *       打开时请求状态，安全箱物品渲染与点击命中判定共用本类的公共方法。</li>
 * </ul>
 *
 * <p>交互（服务端权威）：左键 = 光标与槽位交换/合并；Shift+左键 = 整体移入背包；
 * 未解锁槽位点击无效（服务端拒绝）。无权使用仓库的玩家收到 allowed=false，不渲染。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT)
public final class SafeBoxOverlay {

    /** 服务端同步状态（allowed=false 或 null 时不渲染）。 */
    private static volatile SyncSafeBoxPacket state;

    /** 覆盖层安全箱影子容器（网格尺寸计算用；仅客户端）。 */
    private static final ItemStackHandler OVERLAY_SAFE = new ItemStackHandler(9);
    private static final Slot[] FAKE_SLOTS = new Slot[9];

    static {
        for (int i = 0; i < 9; i++) {
            FAKE_SLOTS[i] = new SlotItemHandler(OVERLAY_SAFE, i, 0, 0);
        }
    }

    private SafeBoxOverlay() {
    }

    /** 服务端状态到达：缓存；背包界面打开时同步光标栈（点击交互后立即反映）。 */
    public static void receive(SyncSafeBoxPacket packet) {
        state = packet;
        // 格式背包（2.0.0Alpha）：覆盖层影子容器注册为「客户端安全箱容器」供网格渲染识别
        InventoryGridHandler.CLIENT_SAFE_HANDLER = OVERLAY_SAFE;
        // 2.0.4Alpha：同步客户端安全箱宽度（修复 2x3 物品在覆盖层渲染异常：宽度残留旧值导致回退 1x1）
        InventoryGridHandler.CLIENT_SAFE_WIDTH = safeWidth(packet);
        Minecraft mc = Minecraft.getInstance();
        // 光标栈同步：只在「包里的光标栈确实属于当前这个菜单」时套用（0.5.0Beta）。
        // 旧实现无条件套用，而服务端在容器/仓库界面下打包的是空栈，于是客户端光标上
        // 正在拿着的物品会被抹掉——看起来就像物品凭空消失。
        if (mc.player != null && mc.player.containerMenu != null
                && packet.carriedMenuId >= 0
                && mc.player.containerMenu.containerId == packet.carriedMenuId
                && (isVanillaInventory(mc.screen) || mc.screen instanceof BackpackScreen
                        || mc.screen instanceof DnContainerScreen || mc.screen instanceof WarehouseScreen)) {
            mc.player.containerMenu.setCarried(packet.carried == null ? ItemStack.EMPTY : packet.carried);
        }
    }

    /**
     * 精确判定原版生存背包界面：CreativeModeInventoryScreen 继承 InventoryScreen，
     * instanceof 会误匹配创造模式（需求 1：创造界面必须保持原版，禁止覆盖层）。
     */
    private static boolean isVanillaInventory(net.minecraft.client.gui.screens.Screen screen) {
        return screen != null && screen.getClass() == InventoryScreen.class;
    }

    /** 覆盖层是否对该界面生效：原版背包未加入白名单时才渲染（白名单 = 完全原版体验）。
     *  2.1Alpha：玩家功能被禁用（featuresEnabled=false）时不渲染安全箱。 */
    private static boolean overlayEnabled(net.minecraft.client.gui.screens.Screen screen) {
        if (!com.deltanexus.system.config.ClientUiConfig.featuresEnabled()) {
            return false;
        }
        if (!isVanillaInventory(screen)) {
            return false;
        }
        // 2.0.10Alpha 创造模式修复：按 E 时 InventoryScreen 是创造界面的「跳板」
        // （containerTick 检测 hasInfiniteItems 后自动切换为 CreativeModeInventoryScreen），
        // 跳板帧内不渲染覆盖层，避免闪现
        Minecraft mc = Minecraft.getInstance();
        if (mc.gameMode != null && mc.gameMode.hasInfiniteItems()) {
            return false;
        }
        return !com.deltanexus.system.config.ClientUiConfig.isVanillaUi(screen.getClass());
    }

    /** 最近一次安全箱状态（安全箱面板读取尺寸/等级用；可能为 null）。 */
    public static SyncSafeBoxPacket lastState() {
        return state;
    }

    /** 安全箱显示宽度（1~3，状态无效时回退 1，防御非法数据）。 */
    public static int safeWidth(SyncSafeBoxPacket st) {
        return st == null ? 1 : Math.max(1, Math.min(3, st.width));
    }

    /** 安全箱显示高度（1~3，状态无效时回退 1，防御非法数据）。 */
    public static int safeHeight(SyncSafeBoxPacket st) {
        return st == null ? 1 : Math.max(1, Math.min(3, st.height));
    }

    /** 安全箱标题文本（2.1Alpha：被禁用时显示「安全箱被禁用」提示）。 */
    public static String safeTitle(SyncSafeBoxPacket st) {
        if (st == null) {
            return Component.translatable("gui.dn.safe_box").getString();
        }
        if (!st.allowed) {
            return Component.translatable("gui.dn.safe_box_disabled").getString();
        }
        // 30 期：" Lv" 硬编码改走 lang（gui.dn.safe_box_title = "%s Lv%s"）。
        return Component.translatable("gui.dn.safe_box_title",
                Component.translatable("gui.dn.safe_box").getString(), st.safeLevel).getString();
    }

    /** 安全箱是否可用（状态已同步且未被禁用；被禁用时不渲染任何格子）。 */
    public static boolean safeAllowed(SyncSafeBoxPacket st) {
        return st != null && st.allowed;
    }

    /** 打开背包/容器/仓库界面（dn / 原版）：请求一次安全箱状态（精确匹配，排除创造模式子类）。
     *  2.1Alpha：玩家功能被禁用时不请求（界面已恢复原版且不渲染安全箱）。 */
    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!com.deltanexus.system.config.ClientUiConfig.featuresEnabled()) {
            return;
        }
        if (event.getScreen().getClass() == InventoryScreen.class
                || event.getScreen() instanceof BackpackScreen
                || event.getScreen() instanceof DnContainerScreen
                || event.getScreen() instanceof WarehouseScreen) {
            // 格式背包（2.0.0Alpha）：菜单关闭后重置客户端安全箱容器指向覆盖层影子容器
            InventoryGridHandler.CLIENT_SAFE_HANDLER = OVERLAY_SAFE;
            PacketHandler.sendToServer(new C2SRequestSafeBoxPacket());
        }
    }

    // ==================================================================
    // 公共渲染与命中判定（dn 背包中列面板 / 原版背包右侧覆盖层共用）
    // ==================================================================

    /**
     * 渲染安全箱网格物品（调用方自画面板底图）。<b>不再画悬停提示</b>——
     * 提示必须画在裁剪区之外、且在所有网格物品之后，见 {@link #renderSafeBoxTooltip}。
     * NPE 预防：状态未同步/字段缺失时静默跳过。
     */
    public static void renderSafeBoxGrid(GuiGraphics gg, int x, int y, int w, int h, double mx, double my) {
        SyncSafeBoxPacket s = state;
        if (s == null || !s.allowed || s.items == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        for (int i = 0; i < w * h && i < FAKE_SLOTS.length; i++) {
            int sx = x + (i % w) * DnUiLayout.SLOT_PITCH;
            int sy = y + (i / w) * DnUiLayout.SLOT_PITCH;
            ItemStack stack = i < s.items.length ? s.items[i] : ItemStack.EMPTY;
            if (stack.isEmpty()) {
                continue;
            }
            if (InventoryGridHandler.isSlave(stack)) {
                // 占位物：白色半透明墙（铺满 18px 格框，与容器界面一致）
                gg.pose().pushPose();
                gg.pose().translate(0, 0, 350);
                gg.fill(sx - 1, sy - 1, sx + 17, sy + 17,
                        DnTokens.withAlpha(DnTokens.TEXT_PRIMARY, 0xAA));
                gg.pose().popPose();
            } else {
                InventoryGridHandler.ItemDim dim = InventoryGridHandler.getActualDim(
                        stack, FAKE_SLOTS[i], false, mc.player);
                // 超宽回退 1x1（与容器界面一致）
                if ((i % w) + dim.w() > w) {
                    dim = new InventoryGridHandler.ItemDim(1, 1);
                }
                if (dim.is1x1()) {
                    // 2.0.5Alpha：1x1 物品同样按类着色（类色墙 + 图标）
                    if (com.deltanexus.system.grid.GridClassConfig.isClassed(stack)) {
                        GridClientRendering.renderGridStack(gg, stack, sx, sy,
                                new InventoryGridHandler.ItemDim(1, 1), false,
                                com.deltanexus.system.grid.GridClassConfig.bgOf(stack));
                    } else {
                        gg.renderItem(stack, sx, sy);
                        gg.renderItemDecorations(mc.font, stack, sx, sy);
                    }
                } else {
                    boolean rotated = InventoryGridHandler.isRotated(stack);
                    GridClientRendering.renderGridStack(gg, stack, sx, sy, dim, rotated);
                }
            }
        }
    }

    /**
     * 安全箱网格的悬停金框（与胸挂 / 背包 / 物品栏 / 仓库同一套）。
     *
     * <p>安全箱不是菜单槽位（背包中列是同步网格、原版背包是覆盖层），无法走
     * {@code hoveredSlot}，故在此按坐标命中：dn 背包中列面板与原版背包覆盖层共用本方法。</p>
     */
    public static void renderSafeBoxHover(GuiGraphics gg, int x, int y, int w, int h, double mx, double my) {
        SyncSafeBoxPacket s = state;
        if (s == null || !s.allowed) {
            return;
        }
        int idx = safeSlotAt(mx, my, x, y, w, h);
        if (idx < 0) {
            return;
        }
        DnUiTheme.drawSlotHover(gg, x + (idx % w) * DnUiLayout.SLOT_PITCH,
                y + (idx / w) * DnUiLayout.SLOT_PITCH);
    }

    /**
     * 安全箱悬停提示（0.5.0Beta 修复「安全箱里的提示框下面和右边被裁掉」）。
     *
     * <p>旧实现在 {@link #renderSafeBoxGrid} 内部就地画提示，而该调用点在背包/容器界面的
     * <b>裁剪区（scissor）之内</b>，且提示以格子左上角为锚点——于是提示框右半边与下半边
     * 被裁掉，看起来「显示不全」。现在：提示由调用方在关闭裁剪之后、所有网格物品之后调用，
     * 并以鼠标位置为锚点。</p>
     */
    public static void renderSafeBoxTooltip(GuiGraphics gg, int x, int y, int w, int h,
                                           double mouseX, double mouseY) {
        SyncSafeBoxPacket s = state;
        if (s == null || !s.allowed || s.items == null) {
            return;
        }
        int idx = safeSlotAt(mouseX, mouseY, x, y, w, h);
        if (idx < 0 || idx >= s.items.length) {
            return;
        }
        ItemStack stack = s.items[idx];
        if (stack.isEmpty() || InventoryGridHandler.isSlave(stack)) {
            return;
        }
        // 再抬一层 z：安全箱覆盖层可能压在网格大图标（z≈550）附近，而提示自身只有 z≈400
        gg.pose().pushPose();
        gg.pose().translate(0, 0, 1000);
        gg.renderTooltip(Minecraft.getInstance().font, stack, (int) mouseX, (int) mouseY);
        gg.pose().popPose();
    }

    /** 安全箱网格命中判定：返回槽位序号（0~8），未命中返回 -1。 */
    public static int safeSlotAt(double mx, double my, int x, int y, int w, int h) {
        for (int i = 0; i < w * h; i++) {
            int sx = x + (i % w) * DnUiLayout.SLOT_PITCH;
            int sy = y + (i / w) * DnUiLayout.SLOT_PITCH;
            if (mx >= sx && mx < sx + DnUiLayout.SLOT_PITCH && my >= sy && my < sy + DnUiLayout.SLOT_PITCH) {
                return i;
            }
        }
        return -1;
    }

    // ==================================================================
    // 原版背包界面右侧覆盖层（白名单/关闭替换场景）
    // ==================================================================

    /** 覆盖层网格区域（屏幕坐标）：x, y, 宽, 高；状态未知返回 null。
     *  2.1Alpha：被禁用（allowed=false）时仍返回区域（用于渲染「安全箱被禁用」提示面板）。 */
    private static int[] boxRect() {
        SyncSafeBoxPacket s = state;
        if (s == null) {
            return null;
        }
        Minecraft mc = Minecraft.getInstance();
        int w = safeWidth(s);
        int h = safeHeight(s);
        // 30 期：窄 / 矮窗口下夹回屏幕内（面板画在 x-8 .. x-8+pw、y-26 .. y-26+ph）。
        // 注意 onRender / onMousePressed 都用本方法，命中区与画面自动一致。
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int pw = w * DnUiLayout.SLOT_PITCH + 16;
        int ph = h * DnUiLayout.SLOT_PITCH + 26 + 8;
        int x = sw - w * DnUiLayout.SLOT_PITCH - 14 - 72;
        x = Math.max(8, Math.min(sw - pw + 8, x));
        int y = sh / 2 - h * DnUiLayout.SLOT_PITCH / 2 - 6 + 27;
        y = Math.max(26, Math.min(sh - ph + 26, y));
        return new int[]{x, y, w, h};
    }

    /** 渲染覆盖层（原版背包打开、未加白名单时；2.1Alpha：禁用时显示红色「安全箱被禁用」提示，
     *  不渲染任何格子；正常时渲染格子与物品）。 */
    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        if (!overlayEnabled(event.getScreen())) {
            return;
        }
        int[] r = boxRect();
        if (r == null) {
            return;
        }
        SyncSafeBoxPacket s = state;
        GuiGraphics gg = event.getGuiGraphics();
        int x = r[0];
        int y = r[1];
        int w = r[2];
        int h = r[3];
        int pw = w * DnUiLayout.SLOT_PITCH + 16;
        int ph = h * DnUiLayout.SLOT_PITCH + 26 + 8;
        // 面板 + 标题（禁用时红色「安全箱被禁用」提示；照抄 sakura 面板样式）
        DnUiTheme.drawPanel(gg, Minecraft.getInstance().font, x - 8, y - 26, pw, ph,
                Component.literal(safeTitle(s)),
                s != null && !s.allowed ? DnUiTheme.TEXT_WARNING : DnUiTheme.SECTION_TEXT);
        if (s == null || !s.allowed) {
            // 被禁用 → 不渲染任何安全箱格子
            return;
        }
        // 槽位（仅已解锁行列）
        for (int i = 0; i < w * h; i++) {
            DnUiTheme.drawSlotFrame(gg, x + (i % w) * DnUiLayout.SLOT_PITCH, y + (i / w) * DnUiLayout.SLOT_PITCH);
        }
        // 物品 + 悬停提示（与 dn 背包共用）：提示在物品之后、无裁剪区，锚点为鼠标
        Minecraft mc = Minecraft.getInstance();
        double mx = mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / mc.getWindow().getScreenWidth();
        double my = mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / mc.getWindow().getScreenHeight();
        renderSafeBoxGrid(gg, x, y, w, h, mx, my);
        renderSafeBoxHover(gg, x, y, w, h, mx, my);
        renderSafeBoxTooltip(gg, x, y, w, h, mx, my);
    }

    /** 点击交互：仅拦截安全箱网格区域内的左键点击（禁用时不拦截），其余交给原版界面。 */
    @SubscribeEvent
    public static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() != 0) {
            return;
        }
        if (!overlayEnabled(Minecraft.getInstance().screen)) {
            return;
        }
        if (!safeAllowed(state)) {
            return; // 2.1Alpha：被禁用时不拦截点击（安全箱格子不渲染）
        }
        int[] r = boxRect();
        if (r == null) {
            return;
        }
        int idx = safeSlotAt(event.getMouseX(), event.getMouseY(), r[0], r[1], r[2], r[3]);
        if (idx >= 0) {
            int action = Screen.hasShiftDown()
                    ? C2SSafeBoxClickPacket.ACTION_SHIFT
                    : C2SSafeBoxClickPacket.ACTION_CLICK;
            PacketHandler.sendToServer(new C2SSafeBoxClickPacket(idx, action));
            event.setCanceled(true);
        }
    }
}
