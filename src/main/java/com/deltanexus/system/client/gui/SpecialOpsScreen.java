package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.common.FormatUtil;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SCompleteMissingItemsPacket;
import com.deltanexus.system.network.packet.C2SOpenSpecialOpsPacket;
import com.deltanexus.system.network.packet.C2SUpgradeSafeBoxPacket;
import com.deltanexus.system.network.packet.C2SUpgradeWarehousePacket;
import com.deltanexus.system.network.packet.SyncWarehousePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraftforge.registries.ForgeRegistries;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * 特勤处（2.0.2Alpha）：仓库/安全箱升级独立界面（从仓库 GUI 中分离）。
 *
 * <p>全屏深色主题，左右两张升级卡片：左侧仓库升级、右侧安全箱升级；
 * 每张卡片含等级进度头、货币行、材料网格（滚轮滚动）、升级按钮；
 * 数据来自 {@link SyncWarehousePacket}（打开时请求，升级后服务端回包实时刷新）。</p>
 */
public class SpecialOpsScreen extends Screen implements DnScreenFeedback {

    private static final ResourceLocation SLOT = ResourceLocation.fromNamespaceAndPath(DeltaNexus.MODID, "textures/gui/slot.png");

    // ---------------- 主题配色（与仓库界面一致） ----------------
    // 配色常量与面板/标题/按钮绘制统一在 DnPanelTheme（与交易行界面共用，勿再生产本地副本）
    private static final int MAT_CELL_W = 58;
    private static final int MAT_CELL_H = 22;

    private SyncWarehousePacket sync;
    /** 卡片区域（init 时计算）。 */
    private int cardX, cardY, cardW, cardH;
    private int matCols, matRows;
    private int whScroll = 0;
    private int safeScroll = 0;
    /** 升级按钮热区（左右卡片各一个）。 */
    private int whBtnX, whBtnY, safeBtnX, safeBtnY, btnW, btnH = 20;
    /** 补全缺失材料按钮热区（左右卡片各一个，与升级按钮同排）。 */
    private int whFillX, whFillY, safeFillX, safeFillY, fillW;

    /** 悬停物品 tooltip（渲染时填充，render 末尾绘制）。 */
    private ItemStack hoverStack = ItemStack.EMPTY;
    private int hoverX, hoverY;
    private List<Component> hoverLines;

    public SpecialOpsScreen() {
        super(Component.translatable("gui.dn.special.title"));
    }

    /** 打开特勤处（仓库界面按钮 / /dn open special）：本地打开 + 向服务端请求数据。 */
    public static void open() {
        Minecraft.getInstance().setScreen(new SpecialOpsScreen());
        PacketHandler.sendToServer(new C2SOpenSpecialOpsPacket());
    }

    /** 同步包到达：实时刷新（升级后无需重开）。 */
    public void onSync(SyncWarehousePacket packet) {
        this.sync = packet;
    }

    @Override
    protected void init() {
        super.init();
        this.sync = WarehouseScreen.lastSync;

        // 两张升级卡片并排居中（每张宽 300）；0.6.16（15期）：内容让出顶栏 + 子标签栏
        int navTop = DnShellNav.barHeight() + DnShellNav.subBarHeight();
        cardW = 300;
        cardH = Math.max(220, height - navTop - 48);
        cardX = Math.max(8, (width - cardW * 2 - 24) / 2);
        cardY = Math.max(navTop + 8, navTop + (height - navTop - cardH) / 2);
        matCols = Math.max(3, (cardW - 20) / MAT_CELL_W);
        matRows = Math.max(2, (cardH - 130) / MAT_CELL_H);
        // 底排两个按钮：「补全缺失材料」+「升级」（各占一半宽度，8px 间距）
        int innerW = cardW - 20;
        int gap = 8;
        fillW = (innerW - gap) / 2;
        btnW = innerW - fillW - gap;
        int left1 = cardX + 10;
        int left2 = cardX + cardW + 24 + 10;
        whFillX = left1;
        safeFillX = left2;
        whBtnX = left1 + fillW + gap;
        safeBtnX = left2 + fillW + gap;
        whBtnY = cardY + cardH - 30;
        safeBtnY = whBtnY;
        whFillY = whBtnY;
        safeFillY = whBtnY;
    }

    // ==================================================================
    // 主题绘制辅助统一在 DnPanelTheme（见该类：drawPanel / drawTitle / drawButton / inRect）
    // ==================================================================

    // ==================================================================
    // 渲染
    // ==================================================================

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        renderBackground(gg);
        // 0.6.16（15期）：常驻顶栏 + 特勤处子标签（设施升级 / 制作台）
        DnShellNav.renderSubBar(gg, font, width, DnShellNav.SUB_OPS, mouseX, mouseY);

        if (sync == null) {
            DnUiTheme.drawCenteredString(gg, font, Component.translatable("gui.dn.workbench_ui.loading").getString(),
                    width / 2, height / 2, DnPanelTheme.TEXT_DIM);
            DnShellNav.render(gg, font, width, this, DnShellNav.SPECIAL, mouseX, mouseY);
            return;
        }

        // 左侧：仓库升级卡片
        DnPanelTheme.drawPanel(gg, cardX, cardY, cardW, cardH);
        DnPanelTheme.drawTitle(gg, font, cardX, cardY, cardW,
                Component.translatable("gui.dn.special.warehouse_level",
                        Component.translatable("gui.dn.special.warehouse").getString(),
                        Component.translatable("gui.dn.special.level_short", sync.warehouseLevel).getString()).getString(),
                DnPanelTheme.GOLD);
        renderCard(gg, cardX, cardY, mouseX, mouseY,
                sync.nextLevel, sync.nextCostMoney, sync.nextMaterials,
                whScroll, true, whBtnX, whBtnY, whFillX);

        // 右侧：安全箱升级卡片
        int sx = cardX + cardW + 24;
        DnPanelTheme.drawPanel(gg, sx, cardY, cardW, cardH);
        DnPanelTheme.drawTitle(gg, font, sx, cardY, cardW,
                Component.translatable("gui.dn.special.safe_level",
                        Component.translatable("gui.dn.special.safe").getString(),
                        Component.translatable("gui.dn.special.level_short", sync.safeLevel).getString(),
                        sync.safeHeight, sync.safeWidth).getString(),
                DnPanelTheme.GOLD);
        renderCard(gg, sx, cardY, mouseX, mouseY,
                sync.safeNextLevel, sync.safeNextCostMoney, sync.safeNextMaterials,
                safeScroll, false, safeBtnX, safeBtnY, safeFillX);

        // 悬停物品 tooltip
        if (hoverStack != null && !hoverStack.isEmpty() && hoverLines != null) {
            List<net.minecraft.util.FormattedCharSequence> lines = hoverLines.stream()
                    .map(Component::getVisualOrderText)
                    .toList();
            gg.renderTooltip(font, lines, hoverX, hoverY);
        }
        hoverStack = ItemStack.EMPTY;
        hoverLines = null;

        super.render(gg, mouseX, mouseY, partialTick);
        DnShellNav.render(gg, font, width, this, DnShellNav.SPECIAL, mouseX, mouseY);
    }

    /** 渲染一张升级卡片（等级头 + 货币行 + 材料网格 + 升级/补全按钮）。 */
    private void renderCard(GuiGraphics gg, int x, int y, int mouseX, int mouseY,
                            int nextLevel, int nextCost, List<SyncWarehousePacket.Material> materials,
                            int scroll, boolean warehouse, int btnX, int btnY, int fillX) {
        if (nextLevel <= 0) {
            DnUiTheme.drawCenteredString(gg, font, Component.translatable("gui.dn.warehouse.maxed").getString(),
                    x + cardW / 2, y + 40, DnPanelTheme.TEXT_DIM);
            return;
        }
        // 30 期：原 "§7Lv…§r ➜ §eLv…" 色码串改成分段绘制，颜色全部走 DnTokens；Lv / 箭头文案走 lang。
        String lvFrom = Component.translatable("gui.dn.special.level_short", nextLevel - 1).getString();
        String lvArrow = " " + Component.translatable("gui.dn.special.level_arrow").getString() + " ";
        String lvTo = Component.translatable("gui.dn.special.level_short", nextLevel).getString();
        int lvWidth = font.width(lvFrom) + font.width(lvArrow) + font.width(lvTo);
        int lvX = x + (cardW - lvWidth) / 2;
        gg.drawString(font, lvFrom, lvX, y + 26, DnTokens.TEXT_MUTED, false);
        gg.drawString(font, lvArrow, lvX + font.width(lvFrom), y + 26, DnTokens.TEXT_SECONDARY, false);
        gg.drawString(font, lvTo, lvX + font.width(lvFrom) + font.width(lvArrow), y + 26, DnTokens.ACCENT, false);

        // 货币行
        int cy = y + 44;
        if (sync.currencyUsable) {
            if ("item".equals(sync.currencyType)) {
                ItemStack money = itemStackOf(sync.currencyItem, "");
                if (!money.isEmpty()) {
                    gg.renderItem(money, x + 12, cy);
                }
                String text = FormatUtil.compactNeed(sync.currencyCount, nextCost);
                gg.drawString(font, text, x + 34, cy + 4, needColor(sync.currencyCount, nextCost), false);
                if (!money.isEmpty() && isHovered(x + 12, cy, 16, 16, mouseX, mouseY)) {
                    setHover(money, x + 12, cy,
                            Component.literal(FormatUtil.compactNeed(sync.currencyCount, nextCost))
                                    .withStyle(st -> st.withColor(DnTokens.TEXT_MUTED)));
                }
            } else {
                String text = currencyLabel() + ": " + FormatUtil.compactNeed(sync.currencyCount, nextCost);
                gg.drawString(font, text, x + 14, cy + 4, needColor(sync.currencyCount, nextCost), false);
            }
        } else {
            gg.drawString(font, Component.translatable("gui.dn.currency.unavailable").getString(),
                    x + 14, cy + 4, DnTokens.DANGER, false);
        }

        // 材料网格
        int gy = cy + 24;
        int perPage = matCols * matRows;
        int maxScroll = Math.max(0, materials.size() - perPage);
        int s = Math.max(0, Math.min(maxScroll, scroll));
        String matTitle = Component.translatable("gui.dn.warehouse.materials").getString()
                + " " + (materials.size() > perPage ? (s + 1) + "-" + Math.min(materials.size(), s + perPage) + "/" : "") + materials.size();
        gg.drawString(font, matTitle, x + 12, gy, DnPanelTheme.GOLD, false);
        gy += 12;

        int gridBottom = gy + matRows * MAT_CELL_H;
        for (int i = 0; i < perPage; i++) {
            int idx = s + i;
            if (idx >= materials.size()) {
                break;
            }
            SyncWarehousePacket.Material m = materials.get(idx);
            int col = i % matCols;
            int row = i / matCols;
            int mx = x + 10 + col * MAT_CELL_W;
            int my = gy + row * MAT_CELL_H;
            boolean hov = isHovered(mx, my, MAT_CELL_W - 2, MAT_CELL_H - 2, mouseX, mouseY);
            gg.fill(mx, my, mx + MAT_CELL_W - 2, my + MAT_CELL_H - 2, hov ? DnPanelTheme.CELL_HOVER : DnPanelTheme.CELL_BG);
            gg.renderOutline(mx, my, MAT_CELL_W - 2, MAT_CELL_H - 2, DnPanelTheme.PANEL_BORDER_OUT);
            ItemStack stack = itemStackOf(m.itemId, m.nbt);
            if (!stack.isEmpty()) {
                gg.renderItem(stack, mx + 2, my + 2);
            }
            gg.drawString(font, FormatUtil.compactNeed(m.held, m.needed), mx + 21, my + 6,
                    needColor(m.held, m.needed), false);
            if (!stack.isEmpty() && hov) {
                Component needLine = Component.translatable("gui.dn.warehouse.material_need",
                        FormatUtil.compact(m.held), FormatUtil.compact(m.needed))
                        .withStyle(st -> st.withColor(DnTokens.TEXT_MUTED));
                if (m.nbt != null && !m.nbt.isBlank()) {
                    setHover(stack, mx + 2, my + 2, needLine, Component.translatable(
                            "gui.dn.warehouse.material_nbt", m.matchMode)
                                    .withStyle(st -> st.withColor(DnTokens.TEXT_MUTED)));
                } else {
                    setHover(stack, mx + 2, my + 2, needLine);
                }
            }
        }
        if (materials.size() > perPage) {
            DnUiTheme.drawCenteredString(gg, font, Component.translatable("gui.dn.warehouse.material_scroll").getString(),
                    x + cardW / 2, gridBottom + 2, DnPanelTheme.TEXT_DIM);
        }

        // 升级按钮 + 补全缺失材料按钮（同排）
        boolean hovBtn = isHovered(btnX, btnY, btnW, btnH, mouseX, mouseY);
        DnPanelTheme.drawButton(gg, font, btnX, btnY, btnW, btnH,
                Component.translatable(warehouse ? "gui.dn.warehouse.upgrade" : "gui.dn.safe.upgrade").getString(),
                hovBtn, true, DnPanelTheme.ACCENT);
        boolean canFill = hasMissing(materials);
        boolean hovFill = isHovered(fillX, btnY, fillW, btnH, mouseX, mouseY);
        DnPanelTheme.drawButton(gg, font, fillX, btnY, fillW, btnH,
                Component.translatable("gui.dn.special.complete_missing").getString(),
                hovFill, canFill, canFill ? DnPanelTheme.GOLD : DnPanelTheme.TEXT_DIM);
    }

    /** 材料列表中是否存在未满足（持有 < 需要）的条目。 */
    private static boolean hasMissing(List<SyncWarehousePacket.Material> materials) {
        if (materials == null) {
            return false;
        }
        for (SyncWarehousePacket.Material m : materials) {
            if (m.held < m.needed) {
                return true;
            }
        }
        return false;
    }

    // ==================================================================
    // 交互
    // ==================================================================

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // 0.6.16（15期）：顶栏 / 子标签优先消费点击
        if (DnShellNav.mouseClickedSubBar(this, DnShellNav.SUB_OPS, mouseX, mouseY, button)) {
            return true;
        }
        if (DnShellNav.mouseClicked(this, DnShellNav.SPECIAL, mouseX, mouseY, button)) {
            return true;
        }
        if (sync != null) {
            if (sync.nextLevel > 0 && isHovered(whBtnX, whBtnY, btnW, btnH, mouseX, mouseY)) {
                PacketHandler.sendToServer(new C2SUpgradeWarehousePacket());
                return true;
            }
            if (sync.safeNextLevel > 0 && isHovered(safeBtnX, safeBtnY, btnW, btnH, mouseX, mouseY)) {
                PacketHandler.sendToServer(new C2SUpgradeSafeBoxPacket());
                return true;
            }
            // 补全缺失材料（从交易行买入，仅在有缺失时可用）
            if (sync.nextLevel > 0 && hasMissing(sync.nextMaterials)
                    && isHovered(whFillX, whFillY, fillW, btnH, mouseX, mouseY)) {
                PacketHandler.sendToServer(new C2SCompleteMissingItemsPacket(false));
                return true;
            }
            if (sync.safeNextLevel > 0 && hasMissing(sync.safeNextMaterials)
                    && isHovered(safeFillX, safeFillY, fillW, btnH, mouseX, mouseY)) {
                PacketHandler.sendToServer(new C2SCompleteMissingItemsPacket(true));
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (mouseY < DnShellNav.barHeight() + DnShellNav.subBarHeight()) {
            return false;
        }
        int step = delta > 0 ? -1 : 1;
        int perPage = matCols * matRows;
        // 材料区滚轮（按鼠标所在卡片）
        if (mouseX >= cardX && mouseX < cardX + cardW
                && mouseY >= cardY && mouseY < cardY + cardH) {
            int max = Math.max(0, sync == null ? 0 : sync.nextMaterials.size() - perPage);
            whScroll = Math.max(0, Math.min(max, whScroll + step));
            return true;
        }
        if (sync != null && mouseX >= cardX + cardW + 24 && mouseX < cardX + cardW + 24 + cardW
                && mouseY >= cardY && mouseY < cardY + cardH) {
            int max = Math.max(0, sync.safeNextMaterials.size() - perPage);
            safeScroll = Math.max(0, Math.min(max, safeScroll + step));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            // 0.6.16（15期）：特勤处 ESC 退回上一层（开始游戏首页）
            DnShellNav.openTab(DnShellNav.MATCH, this);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ==================================================================
    // 工具
    // ==================================================================

    /** 悬停信息：{@code extra} 每一项是一整行（保留各自的样式颜色，不再拆换行字符串）。 */
    private void setHover(ItemStack stack, int x, int y, Component... extra) {
        hoverStack = stack;
        hoverX = x;
        hoverY = y;
        List<Component> lines = new ArrayList<>(stack.getTooltipLines(
                Minecraft.getInstance().player, TooltipFlag.Default.NORMAL));
        for (Component line : extra) {
            if (line != null) {
                lines.add(line);
            }
        }
        hoverLines = lines;
    }

    private String currencyLabel() {
        if (sync == null) {
            return "";
        }
        return DnUiTheme.currencyLabel(sync.currencyType);
    }

    private static ItemStack itemStackOf(String itemId, String nbt) {
        var item = ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(itemId));
        if (item == null) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = new ItemStack(item);
        if (nbt != null && !nbt.isBlank()) {
            net.minecraft.nbt.CompoundTag tag = com.deltanexus.system.common.NbtMatcher.parseTag(nbt);
            if (tag != null) {
                stack.setTag(tag);
            }
        }
        return stack;
    }

    private static int needColor(long held, long needed) {
        return held >= needed ? DnTokens.SUCCESS : DnTokens.DANGER;
    }

    private static boolean isHovered(int x, int y, int w, int h, double mx, double my) {
        return DnUiTheme.inRect(mx, my, x, y, w, h);
    }
}
