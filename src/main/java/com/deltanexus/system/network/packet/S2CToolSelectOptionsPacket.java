package com.deltanexus.system.network.packet;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

/**
 * 服务端 -&gt; 客户端：下发「配置辅助物品选择界面」的选项列表（0.6.0Beta W9-B）。
 *
 * <p>用户反馈：绑定器 / 四根标记棒不该再靠管理指令填目标 id，应该「手持右键 → 弹出选择界面」。
 * 选项只能在服务端算（战利品表、撤离点、战局、刷兵器、点位组全是服务端配置），
 * 所以由服务端在 {@code Item#use} 里组好列表，用本包推给客户端；客户端只负责渲染，
 * 点选后用 {@link C2SToolSelectPacket} 回传。</p>
 *
 * <p><b>kind</b> 决定「选完之后做什么」，客户端也据此决定「点选后是否关闭界面」：</p>
 * <ul>
 *   <li>{@link #KIND_LOOT_TABLE}：战利品绑定器的表 id（写 {@code dn.loot_table}，终态）；</li>
 *   <li>{@link #KIND_EXTRACT}：撤离点 id（写 {@code dn.tool.target}，终态）；</li>
 *   <li>{@link #KIND_RAID}：战局 id（写 {@code dn.tool.target}，终态）；</li>
 *   <li>{@link #KIND_SPAWNER}：刷兵器名（写 {@code dn.tool.target}，终态）。</li>
 * </ul>
 *
 * <p>★ B13-A 删爆破后 4 / 5 号（原 {@code KIND_BOMB_SPAWNER} / {@code KIND_BOMB_GROUP}）
 * <b>刻意留空不补</b>：kind 是线上编码，挪号会让旧客户端把「选点位组」当成「选刷兵器」。</p>
 *
 * <p><b>文案</b>：本包只带语言键与配置 id，不带任何写死的显示文本——
 * {@code titleKey} 由客户端 {@code Component.translatable} 解析，
 * 每一行的 {@code labelKey} 为空时客户端直接显示 {@code id}（刷兵器名 / 点位组名 / 战利品表 id
 * 本身就没有独立显示名）。这样服务端不会泄漏中文/英文硬编码，zh_cn 与 en_us 仍可各自翻译。</p>
 *
 * <p><b>注册</b>：由 Lead 在 {@code PacketHandler#register()} 里追加一行
 * {@code s2c(S2CToolSelectOptionsPacket.class, S2CToolSelectOptionsPacket::encode,
 * S2CToolSelectOptionsPacket::decode, S2CToolSelectOptionsPacket::handle);}
 * （本类不能自行注册，{@code PacketHandler} 由主分支统一维护）。</p>
 */
public final class S2CToolSelectOptionsPacket {

    /** 选择战利品表（绑定器）。 */
    public static final int KIND_LOOT_TABLE = 0;

    /** 选择撤离点 id（撤离点标记棒）。 */
    public static final int KIND_EXTRACT = 1;

    /** 选择战局 id（战局出生点标记棒）。 */
    public static final int KIND_RAID = 2;

    /** 选择刷兵器名（刷兵点标记棒）。 */
    public static final int KIND_SPAWNER = 3;

    /** 4 号：原「炸弹安放点第一步」，B13-A 删爆破后留空不补。 */
    public static final int KIND_RESERVED_4 = 4;

    /** 5 号：原「炸弹安放点第二步」，B13-A 删爆破后留空不补。 */
    public static final int KIND_RESERVED_5 = 5;

    /** 单次下发的选项数量上限（防御畸形/恶意包，正常配置远小于该值）。 */
    public static final int MAX_OPTIONS = 512;

    /** 语言键 / id 字符串长度上限。 */
    public static final int MAX_STRING = 256;

    /**
     * 一行选项。
     *
     * @param id       写进物品 NBT 的值（战利品表 id / 撤离点 id / 战局 id / 刷兵器名 / 点位组名）
     * @param labelKey 显示名的语言键；空白时客户端直接显示 {@code id}
     * @param value    行右侧直接显示的当前值（可为空；语言键也会被翻译，数值 / 摘要原样显示）
     */
    public record Option(String id, String labelKey, String value) {

        public Option(String id, String labelKey) {
            this(id, labelKey, "");
        }

        public Option {
            id = id == null ? "" : id;
            labelKey = labelKey == null ? "" : labelKey;
            value = value == null ? "" : value;
        }
    }

    private static final Option[] NO_OPTIONS = new Option[0];

    private final int kind;
    private final int hand;
    private final String titleKey;
    private final String current;
    private final Option[] options;

    /**
     * @param kind     见 {@code KIND_*} 常量
     * @param hand     {@link net.minecraft.world.InteractionHand} 的 ordinal（0 = 主手，1 = 副手）
     * @param titleKey 界面标题的语言键
     * @param current  当前已选值（用于高亮；空串表示未选）
     * @param options  选项列表（{@code null} 视作空）
     */
    public S2CToolSelectOptionsPacket(int kind, int hand, String titleKey, String current,
                                      List<Option> options) {
        this.kind = kind;
        this.hand = hand;
        this.titleKey = titleKey == null ? "" : titleKey;
        this.current = current == null ? "" : current;
        if (options == null || options.isEmpty()) {
            this.options = NO_OPTIONS;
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
            this.options = kept.toArray(new Option[0]);
        }
    }

    /**
     * 编码。
     *
     * @param msg 包体
     * @param buf 目标缓冲
     */
    public static void encode(S2CToolSelectOptionsPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.kind);
        buf.writeVarInt(msg.hand);
        buf.writeUtf(msg.titleKey);
        buf.writeUtf(msg.current);
        buf.writeVarInt(msg.options.length);
        for (Option option : msg.options) {
            buf.writeUtf(option.id(), MAX_STRING);
            buf.writeUtf(option.labelKey(), MAX_STRING);
            buf.writeUtf(option.value(), MAX_STRING);
        }
    }

    /**
     * 解码（数量/长度全部有上限，畸形包不会撑爆内存）。
     *
     * @param buf 源缓冲
     * @return 包体
     */
    public static S2CToolSelectOptionsPacket decode(FriendlyByteBuf buf) {
        int kind = buf.readVarInt();
        int hand = buf.readVarInt();
        String titleKey = buf.readUtf(MAX_STRING);
        String current = buf.readUtf(MAX_STRING);
        int size = Math.min(buf.readVarInt(), MAX_OPTIONS);
        List<Option> options = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            options.add(new Option(buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING)));
        }
        return new S2CToolSelectOptionsPacket(kind, hand, titleKey, current, options);
    }

    /**
     * 处理：切到客户端主线程后打开选择界面。
     *
     * @param msg 包体
     * @param ctx 网络上下文
     */
    public static void handle(S2CToolSelectOptionsPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** @return 选择种类（{@code KIND_*}） */
    public int kind() {
        return kind;
    }

    /** @return 手持槽位 ordinal（0 = 主手，1 = 副手） */
    public int hand() {
        return hand;
    }

    /** @return 界面标题语言键 */
    public String titleKey() {
        return titleKey;
    }

    /** @return 当前已选值（空串 = 未选） */
    public String current() {
        return current;
    }

    /** @return 选项副本（不可变） */
    public List<Option> options() {
        return List.of(options);
    }

    /** @return 选项数量 */
    public int optionCount() {
        return options.length;
    }

    /**
     * @return 该 kind 是否是「第一步」：点选后界面不关，等服务端推下一批选项
     * @deprecated B13-A 删爆破后 W11 这一侧不再有任何中间步骤，判定全在
     *         {@code ToolSelectKinds.isIntermediate(int)}；本方法恒 false，仅为兼容保留。
     */
    @Deprecated
    public boolean isIntermediate() {
        return false;
    }

    /** 客户端处理（专用服务器不加载本类：不 import 任何客户端类型，只在方法体里用全限定名）。 */
    @OnlyIn(Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CToolSelectOptionsPacket msg) {
            net.minecraft.client.Minecraft.getInstance().setScreen(
                    new com.deltanexus.system.client.gui.ToolSelectScreen(msg));
        }
    }
}
