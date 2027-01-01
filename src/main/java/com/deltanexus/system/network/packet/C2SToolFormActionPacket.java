package com.deltanexus.system.network.packet;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

/**
 * 客户端 -&gt; 服务端：单页表单上的操作（33 期）。
 *
 * <p>对应 {@link S2CToolFormPacket}。动作：</p>
 * <ul>
 *   <li>{@code set}：下拉框选了某项（{@code field} = 字段 id，{@code value} = 选项 id）；</li>
 *   <li>{@code toggle}：开关切换（{@code field} = 字段 id，{@code value} = 新状态 true/false）；</li>
 *   <li>{@code save}：文本框回车 / 点保存（{@code values} = 所有文本框的 字段-&gt;内容）；</li>
 *   <li>{@code button}：按钮按下（{@code field} = 按钮 id）；</li>
 *   <li>{@code close}：界面关闭通知（服务端只做必要的收尾，不回推表单）。</li>
 * </ul>
 */
public final class C2SToolFormActionPacket {

    /** 字段 / 选项 / 文本长度上限。 */
    public static final int MAX_STRING = S2CToolSelectOptionsPacket.MAX_STRING;
    /** 一次随带的文本框键值对数量上限。 */
    public static final int MAX_VALUES = 32;

    public static final String ACTION_SET = "set";
    public static final String ACTION_TOGGLE = "toggle";
    public static final String ACTION_SAVE = "save";
    public static final String ACTION_BUTTON = "button";
    public static final String ACTION_CLOSE = "close";

    /**
     * 一个文本框的键值对。
     *
     * @param key   字段 id
     * @param value 输入内容
     */
    public record Pair(String key, String value) {
        public Pair {
            key = key == null ? "" : key;
            value = value == null ? "" : value;
        }
    }

    public final int hand;
    public final String formId;
    public final String action;
    public final String field;
    public final String value;
    public final List<Pair> values;

    /**
     * @param hand   手持槽位 ordinal
     * @param formId 表单 id（{@code extract} / {@code rule} / {@code spawner}）
     * @param action 动作（{@code ACTION_*}）
     * @param field  字段 / 按钮 id
     * @param value  值
     * @param values 文本字段键值对（可空）
     */
    public C2SToolFormActionPacket(int hand, String formId, String action, String field, String value,
                                   List<Pair> values) {
        this.hand = hand;
        this.formId = formId == null ? "" : formId;
        this.action = action == null ? "" : action;
        this.field = field == null ? "" : field;
        this.value = value == null ? "" : value;
        if (values == null || values.isEmpty()) {
            this.values = List.of();
        } else {
            List<Pair> kept = new ArrayList<>(Math.min(values.size(), MAX_VALUES));
            for (Pair pair : values) {
                if (pair == null || pair.key().isBlank()) {
                    continue;
                }
                kept.add(pair);
                if (kept.size() >= MAX_VALUES) {
                    break;
                }
            }
            this.values = List.copyOf(kept);
        }
    }

    /** 只带单个字段动作的便捷构造。 */
    public C2SToolFormActionPacket(int hand, String formId, String action, String field, String value) {
        this(hand, formId, action, field, value, List.of());
    }

    /**
     * 编码。
     *
     * @param msg 包体
     * @param buf 目标缓冲
     */
    public static void encode(C2SToolFormActionPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.hand);
        buf.writeUtf(msg.formId, MAX_STRING);
        buf.writeUtf(msg.action, MAX_STRING);
        buf.writeUtf(msg.field, MAX_STRING);
        buf.writeUtf(msg.value, MAX_STRING);
        buf.writeVarInt(msg.values.size());
        for (Pair pair : msg.values) {
            buf.writeUtf(pair.key(), MAX_STRING);
            buf.writeUtf(pair.value(), MAX_STRING);
        }
    }

    /**
     * 解码。
     *
     * @param buf 源缓冲
     * @return 包体
     */
    public static C2SToolFormActionPacket decode(FriendlyByteBuf buf) {
        int hand = buf.readVarInt();
        String formId = buf.readUtf(MAX_STRING);
        String action = buf.readUtf(MAX_STRING);
        String field = buf.readUtf(MAX_STRING);
        String value = buf.readUtf(MAX_STRING);
        int count = Math.min(buf.readVarInt(), MAX_VALUES);
        List<Pair> values = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            values.add(new Pair(buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING)));
        }
        return new C2SToolFormActionPacket(hand, formId, action, field, value, values);
    }

    /** 31期 P2：业务逻辑在 ToolHandlers，这里只负责编解码与转发。 */
    public static void handle(C2SToolFormActionPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }

    /** @return 文本字段键值表里 key 对应的值；没有返回 null */
    public String valueOf(String key) {
        if (key == null) {
            return null;
        }
        for (Pair pair : values) {
            if (key.equals(pair.key())) {
                return pair.value();
            }
        }
        return null;
    }
}
