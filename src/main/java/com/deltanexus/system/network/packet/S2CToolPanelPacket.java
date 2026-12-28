package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ClientPacketRegistry;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket.Option;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

/**
 * 服务端 -&gt; 客户端：下发「带标签页的配置棒面板」（32 期）。
 *
 * <p>32 期把需要多级菜单才能改的配置棒（撤离点 / 世界规则 / 刷兵点）改成一层标签页：
 * 每个标签页对应原来的一列选项，服务端一次把全部标签页连同各自的「当前值」与摘要一起的推下来，
 * 客户端只负责画标签栏 + 当前页的列表，点选后用 {@link C2SToolSelectPacket} 回传。
 * 服务端处理完立刻再推一份新面板，面板原地刷新、停在当前标签页。</p>
 *
 * <p>旧的单列表界面仍走 {@link S2CToolSelectOptionsPacket}（战利品绑定器 / 战局棒 /
 * 传送棒 / 试抽棒 / 门卡棒保持原样）。</p>
 */
public final class S2CToolPanelPacket {

    /** 单次下发的标签页数量上限（防御畸形/恶意包）。 */
    public static final int MAX_TABS = 16;

    /** 单个标签页的选项数量上限。 */
    public static final int MAX_OPTIONS = S2CToolSelectOptionsPacket.MAX_OPTIONS;

    /** 语言键 / id 字符串长度上限。 */
    public static final int MAX_STRING = S2CToolSelectOptionsPacket.MAX_STRING;

    /**
     * 一个标签页。
     *
     * @param id       标签页 id（{@code point} / {@code raid} / {@code shape}…，仅用于服务端指定默认页与客户端查找）
     * @param titleKey 标签页标题的语言键
     * @param kind     {@code ToolSelectKinds.KIND_*} / {@code S2CToolSelectOptionsPacket.KIND_*}：点选后做什么
     * @param current  该标签页当前已选值（用于高亮；空串表示未选）
     * @param options  该标签页的选项列表（{@code null} 视作空）
     */
    public record Tab(String id, String titleKey, int kind, String current, List<Option> options) {

        public Tab {
            id = id == null ? "" : id;
            titleKey = titleKey == null ? "" : titleKey;
            current = current == null ? "" : current;
            if (options == null || options.isEmpty()) {
                options = List.of();
            } else {
                int size = Math.min(options.size(), MAX_OPTIONS);
                List<Option> kept = new ArrayList<>(size);
                for (Option option : options) {
                    if (option == null || option.id().isBlank()) {
                        continue;
                    }
                    kept.add(option);
                    if (kept.size() >= MAX_OPTIONS) {
                        break;
                    }
                }
                options = List.copyOf(kept);
            }
        }
    }

    private final int hand;
    private final String titleKey;
    private final String summary;
    private final String activeTab;
    private final Tab[] tabs;

    /**
     * @param hand      手持槽位 ordinal（0 = 主手，1 = 副手）
     * @param titleKey  面板标题的语言键
     * @param summary   面板底栏摘要（可空；服务端已拼好可读文本）
     * @param activeTab 打开时停在哪一页（标签页 id；空或找不到时客户端停第一页）
     * @param tabs      标签页列表（{@code null} 视作空）
     */
    public S2CToolPanelPacket(int hand, String titleKey, String summary, String activeTab, List<Tab> tabs) {
        this.hand = hand;
        this.titleKey = titleKey == null ? "" : titleKey;
        this.summary = summary == null ? "" : summary;
        this.activeTab = activeTab == null ? "" : activeTab;
        if (tabs == null || tabs.isEmpty()) {
            this.tabs = new Tab[0];
        } else {
            int size = Math.min(tabs.size(), MAX_TABS);
            List<Tab> kept = new ArrayList<>(size);
            for (Tab tab : tabs) {
                if (tab == null) {
                    continue;
                }
                kept.add(tab);
                if (kept.size() >= MAX_TABS) {
                    break;
                }
            }
            this.tabs = kept.toArray(new Tab[0]);
        }
    }

    /**
     * 编码。
     *
     * @param msg 包体
     * @param buf 目标缓冲
     */
    public static void encode(S2CToolPanelPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.hand);
        buf.writeUtf(msg.titleKey, MAX_STRING);
        buf.writeUtf(msg.summary, MAX_STRING);
        buf.writeUtf(msg.activeTab, MAX_STRING);
        buf.writeVarInt(msg.tabs.length);
        for (Tab tab : msg.tabs) {
            buf.writeUtf(tab.id(), MAX_STRING);
            buf.writeUtf(tab.titleKey(), MAX_STRING);
            buf.writeVarInt(tab.kind());
            buf.writeUtf(tab.current(), MAX_STRING);
            buf.writeVarInt(tab.options().size());
            for (Option option : tab.options()) {
                buf.writeUtf(option.id(), MAX_STRING);
                buf.writeUtf(option.labelKey(), MAX_STRING);
                buf.writeUtf(option.value(), MAX_STRING);
            }
        }
    }

    /**
     * 解码（数量/长度全部有上限，畸形包不会撑爆内存）。
     *
     * @param buf 源缓冲
     * @return 包体
     */
    public static S2CToolPanelPacket decode(FriendlyByteBuf buf) {
        int hand = buf.readVarInt();
        String titleKey = buf.readUtf(MAX_STRING);
        String summary = buf.readUtf(MAX_STRING);
        String activeTab = buf.readUtf(MAX_STRING);
        int tabCount = Math.min(buf.readVarInt(), MAX_TABS);
        List<Tab> tabs = new ArrayList<>(tabCount);
        for (int t = 0; t < tabCount; t++) {
            String id = buf.readUtf(MAX_STRING);
            String tabTitle = buf.readUtf(MAX_STRING);
            int kind = buf.readVarInt();
            String current = buf.readUtf(MAX_STRING);
            int optionCount = Math.min(buf.readVarInt(), MAX_OPTIONS);
            List<Option> options = new ArrayList<>(optionCount);
            for (int i = 0; i < optionCount; i++) {
                options.add(new Option(buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING)));
            }
            tabs.add(new Tab(id, tabTitle, kind, current, options));
        }
        return new S2CToolPanelPacket(hand, titleKey, summary, activeTab, tabs);
    }

    /**
     * 处理：切到客户端主线程后打开面板界面。
     *
     * @param msg 包体
     * @param ctx 网络上下文
     */
    public static void handle(S2CToolPanelPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientPacketRegistry.dispatch(msg));
    }

    /** @return 手持槽位 ordinal（0 = 主手，1 = 副手） */
    public int hand() {
        return hand;
    }

    /** @return 面板标题语言键 */
    public String titleKey() {
        return titleKey;
    }

    /** @return 底栏摘要（空串 = 不显示摘要行） */
    public String summary() {
        return summary;
    }

    /** @return 打开时停留的标签页 id（空串 = 第一页） */
    public String activeTab() {
        return activeTab;
    }

    /** @return 标签页副本（不可变） */
    public List<Tab> tabs() {
        return List.of(tabs);
    }

    /** @return 标签页数量 */
    public int tabCount() {
        return tabs.length;
    }

    /**
     * 按 id 找标签页。
     *
     * @param id 标签页 id
     * @return 匹配到的标签页；找不到返回 null
     */
    public Tab tab(String id) {
        if (id == null) {
            return null;
        }
        for (Tab tab : tabs) {
            if (id.equals(tab.id())) {
                return tab;
            }
        }
        return null;
    }

}
