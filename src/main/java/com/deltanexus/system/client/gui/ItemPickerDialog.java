package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.client.compat.TaczVariants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * 通用物品选择弹窗（0.6.19，17 期）：搜索 + 网格 + 滚动，点一个物品返回它的注册 id。
 *
 * <p>不建 {@code EditBox}（弹窗不是 Screen，拿不到 {@code addRenderableWidget}），搜索框由宿主屏幕把
 * {@code keyPressed}/{@code charTyped}/{@code mouseClicked}/{@code mouseScrolled}/{@code render}
 * 转交过来。条目先放 TACZ 变体（带 NBT 的枪 / 弹药 / 配件），再补注册表里的普通物品。</p>
 */
public final class ItemPickerDialog {

    private static final int CELL = 26;
    private static final int PAD = 8;

    private record Entry(ItemStack stack, String itemId, String nbt, String haystack) {
    }

    private final Screen parent;
    private final Component title;
    private final BiConsumer<String, String> onPick;
    private final List<Entry> entries = new ArrayList<>();
    private List<Entry> filtered = List.of();
    private boolean entriesBuilt;

    private boolean open;
    private String query = "";
    private int scroll;
    private int cols = 1;
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private int gridX;
    private int gridY;
    private int gridW;
    private int gridH;
    private boolean draggingScroll;
    private int hoveredIndex = -1;

    public ItemPickerDialog(Screen parent, Component title, BiConsumer<String, String> onPick) {
        this.parent = parent;
        this.title = title;
        this.onPick = onPick;
    }

    public boolean isOpen() {
        return open;
    }

    public void open() {
        open = true;
        query = "";
        scroll = 0;
        draggingScroll = false;
        if (!entriesBuilt) {
            entriesBuilt = true;
            entries.addAll(buildEntries());
        }
        rebuildFiltered();
        ensureLayout();
    }

    public void close() {
        open = false;
        draggingScroll = false;
        hoveredIndex = -1;
    }

    private static List<Entry> buildEntries() {
        List<Entry> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (TaczVariants.Variant v : TaczVariants.all()) {
            ItemStack stack = v.stack();
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            String nbt = v.nbt() == null ? "" : v.nbt();
            if (!seen.add(v.itemId() + "|" + nbt)) {
                continue;
            }
            ItemStack copy = stack.copy();
            copy.setCount(1);
            out.add(new Entry(copy, v.itemId(), nbt, (v.itemId() + " " + nbt + " " + copy.getHoverName().getString())
                    .toLowerCase(Locale.ROOT)));
        }
        for (Item item : ForgeRegistries.ITEMS.getValues()) {
            if (item == Items.AIR) {
                continue;
            }
            ResourceLocation id = ForgeRegistries.ITEMS.getKey(item);
            if (id == null || !seen.add(id + "|")) {
                continue;
            }
            ItemStack stack = new ItemStack(item);
            out.add(new Entry(stack, id.toString(), "", (id + " " + stack.getHoverName().getString())
                    .toLowerCase(Locale.ROOT)));
        }
        out.sort(Comparator.comparing(Entry::itemId).thenComparing(e -> e.stack().getTag() == null
                ? "" : e.stack().getTag().toString()));
        return out;
    }

    private void rebuildFiltered() {
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            filtered = entries;
            scroll = 0;
            return;
        }
        String[] terms = q.split("\\s+");
        List<Entry> next = new ArrayList<>();
        for (Entry e : entries) {
            boolean hit = true;
            for (String term : terms) {
                if (!e.haystack().contains(term)) {
                    hit = false;
                    break;
                }
            }
            if (hit) {
                next.add(e);
            }
        }
        filtered = next;
        scroll = 0;
    }

    private void ensureLayout() {
        int sw = parent.width;
        int sh = parent.height;
        panelW = Math.max(160, Math.min(380, sw - 24));
        panelH = Math.max(120, Math.min(260, sh - 24));
        panelX = (sw - panelW) / 2;
        panelY = (sh - panelH) / 2;
        gridX = panelX + PAD;
        gridY = panelY + 22 + 2 + 14 + 4;
        gridW = panelW - PAD * 2;
        gridH = Math.max(CELL, panelY + panelH - PAD - gridY);
        cols = Math.max(1, gridW / CELL);
    }

    private int totalRows() {
        return (filtered.size() + cols - 1) / cols;
    }

    private int maxScroll() {
        return Math.max(0, totalRows() * CELL - gridH);
    }

    private int entryAt(double mouseX, double mouseY) {
        if (mouseX < gridX || mouseX >= gridX + gridW || mouseY < gridY || mouseY >= gridY + gridH) {
            return -1;
        }
        int col = (int) ((mouseX - gridX) / CELL);
        int row = (int) ((mouseY - gridY + scroll) / CELL);
        if (col < 0 || col >= cols || row < 0) {
            return -1;
        }
        int index = row * cols + col;
        return index >= 0 && index < filtered.size() ? index : -1;
    }

    public void render(GuiGraphics gg, int mouseX, int mouseY) {
        if (!open) {
            return;
        }
        ensureLayout();
        var font = Minecraft.getInstance().font;
        gg.fill(0, 0, parent.width, parent.height, DnTokens.SCRIM);
        DnConfigChrome.glassPanel(gg, panelX, panelY, panelW, panelH);
        DnConfigChrome.glassTitle(gg, font, panelX, panelY, panelW, 22, title);

        int sx = panelX + PAD;
        int sy = panelY + 24;
        int sw = panelW - PAD * 2;
        gg.fill(sx, sy, sx + sw, sy + 14, DnTokens.BG_RAISED);
        gg.renderOutline(sx, sy, sw, 14, DnTokens.BORDER_STRONG);
        String shown = query.isEmpty()
                ? DnConfigChrome.text("gui.dn.item_picker.search", "搜索物品 id / 名称…") : query;
        DnUiTheme.drawString(gg, font, DnConfigChrome.ellipsize(font, shown, sw - 6), sx + 3, sy + 3,
                query.isEmpty() ? DnTokens.TEXT_FAINT : DnTokens.TEXT_PRIMARY);

        scroll = Math.max(0, Math.min(scroll, maxScroll()));
        hoveredIndex = entryAt(mouseX, mouseY);
        gg.enableScissor(gridX, gridY, gridX + gridW, gridY + gridH);
        int firstRow = scroll / CELL;
        int lastRow = Math.min(totalRows() - 1, (scroll + gridH) / CELL);
        for (int row = firstRow; row <= lastRow; row++) {
            for (int col = 0; col < cols; col++) {
                int index = row * cols + col;
                if (index >= filtered.size()) {
                    break;
                }
                int x = gridX + col * CELL;
                int y = gridY + row * CELL - scroll;
                boolean hovered = index == hoveredIndex;
                gg.fill(x + 1, y + 1, x + CELL - 1, y + CELL - 1, hovered ? DnTokens.GLASS_CARD_HOVER : DnTokens.BG_RAISED);
                gg.renderItem(filtered.get(index).stack(), x + (CELL - 16) / 2, y + (CELL - 16) / 2);
                if (hovered) {
                    gg.renderOutline(x + 1, y + 1, CELL - 2, CELL - 2, DnTokens.ACCENT);
                }
            }
        }
        gg.disableScissor();

        DnConfigChrome.glassScrollbar(gg, panelX + panelW - 5, gridY, gridH, totalRows() * CELL, scroll, draggingScroll);

        if (filtered.isEmpty()) {
            DnUiTheme.drawString(gg, font, DnConfigChrome.text("gui.dn.item_picker.empty", "没有匹配的物品"),
                    gridX + 4, gridY + 6, DnTokens.TEXT_MUTED);
        }
        DnUiTheme.drawString(gg, font, String.format(DnConfigChrome.text("gui.dn.item_picker.count", "共 %s 项"),
                filtered.size()), panelX + PAD, panelY + panelH - 12, DnTokens.TEXT_FAINT);

        if (hoveredIndex >= 0 && !draggingScroll) {
            gg.renderTooltip(font, filtered.get(hoveredIndex).stack(), mouseX, mouseY);
        }
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!open) {
            return false;
        }
        ensureLayout();
        if (button == 0) {
            int barX = panelX + panelW - 8;
            if (mouseX >= barX && mouseX <= barX + 7 && mouseY >= gridY && mouseY <= gridY + gridH
                    && maxScroll() > 0) {
                draggingScroll = true;
                scrollFromMouse((int) mouseY);
                return true;
            }
            int index = entryAt(mouseX, mouseY);
            if (index >= 0) {
                Entry picked = filtered.get(index);
                close();
                onPick.accept(picked.itemId(), picked.nbt());
                return true;
            }
        }
        if (mouseX < panelX || mouseX > panelX + panelW || mouseY < panelY
                || mouseY > panelY + panelH) {
            // 30 期：面板外点击一律关闭（此前只有搜索词为空时才关，行为不一致）
            close();
        }
        return true;
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (!open) {
            return false;
        }
        ensureLayout();
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.round(delta * 3 * CELL)));
        return true;
    }

    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!open) {
            return false;
        }
        if (draggingScroll) {
            scrollFromMouse((int) mouseY);
        }
        return true;
    }

    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (!open) {
            return false;
        }
        draggingScroll = false;
        return true;
    }

    private void scrollFromMouse(int mouseY) {
        int thumbH = Math.max(16, gridH * Math.min(1, gridH / Math.max(1, totalRows() * CELL)));
        int travel = Math.max(1, gridH - thumbH);
        int rel = Math.max(0, Math.min(travel, mouseY - gridY - thumbH / 2));
        scroll = (int) Math.round(maxScroll() * (rel / (double) travel));
    }

    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!open) {
            return false;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            close();
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE) {
            if (!query.isEmpty()) {
                query = query.substring(0, query.length() - 1);
                rebuildFiltered();
            }
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) {
            if (query.isEmpty()) {
                return true;
            }
            if (hoveredIndex >= 0 && hoveredIndex < filtered.size()) {
                Entry picked = filtered.get(hoveredIndex);
                close();
                onPick.accept(picked.itemId(), picked.nbt());
            } else if (!filtered.isEmpty()) {
                Entry picked = filtered.get(0);
                close();
                onPick.accept(picked.itemId(), picked.nbt());
            }
            return true;
        }
        return true;
    }

    public boolean charTyped(char codePoint, int modifiers) {
        if (!open) {
            return false;
        }
        if (codePoint >= 32 && codePoint != 127 && query.length() < 64) {
            query = query + codePoint;
            rebuildFiltered();
        }
        return true;
    }
}
