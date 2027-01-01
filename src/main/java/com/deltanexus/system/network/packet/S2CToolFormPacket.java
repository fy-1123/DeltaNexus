package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ClientPacketRegistry;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket.Option;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

/**
 * 服务端 -&gt; 客户端：下发「单页表单」（33 期）。
 *
 * <p>33 期把撤离点棒 / 世界规则棒 / 刷兵点棒从 32 期的标签页面板改成一张表单：
 * 所有配置项按「行」一次铺开，控件由本包的 {@link Field} 描述（下拉 / 文本框 / 开关 / 按钮 / 信息行）。
 * 服务端把真实配置读出来填成每个字段的当前值；客户端只负责渲染与回传
 * {@link C2SToolFormActionPacket}，任何改动都由服务端校验、写盘后重推一张新表单原地刷新。</p>
 */
public final class S2CToolFormPacket {

    /** 下拉选择框。 */
    public static final int TYPE_SELECT = 0;
    /** 文本框（数字输入）。 */
    public static final int TYPE_TEXT = 1;
    /** 文本框（任意字符串输入，34 期：管理员页撤离点显示名）。 */
    public static final int TYPE_TEXT_STRING = 5;
    /** 开 / 关。 */
    public static final int TYPE_TOGGLE = 2;
    /** 按钮（点一下发 action=button）。 */
    public static final int TYPE_BUTTON = 3;
    /** 只读信息行（标签 + 已拼好的说明文字）。 */
    public static final int TYPE_INFO = 4;

    /** 普通按钮样式。 */
    public static final int STYLE_NORMAL = 0;
    /** 强调按钮样式（如保存）。 */
    public static final int STYLE_ACCENT = 1;
    /** 危险按钮样式（如删除）。 */
    public static final int STYLE_DANGER = 2;

    /** 单次下发的字段数量上限（防御畸形包）。 */
    public static final int MAX_FIELDS = 64;
    /** 单个下拉框的选项数量上限。 */
    public static final int MAX_OPTIONS = S2CToolSelectOptionsPacket.MAX_OPTIONS;
    /** 字符串长度上限。 */
    public static final int MAX_STRING = S2CToolSelectOptionsPacket.MAX_STRING;

    /** 一行的最小跨度（整行）。 */
    public static final int SPAN_FULL = 4;

    /**
     * 表单里的一个字段 / 控件。
     *
     * @param id       字段 id（{@code point} / {@code raid} / {@code enabled}…；回传时用）
     * @param type     {@code TYPE_*} 之一
     * @param span     占一行的宽度（1..4；4 = 整行，2 = 半行，两个半行并排）
     * @param labelKey 标签语言键（按钮则是按钮文字；也可直接是字面量）
     * @param value    当前值（下拉 = 选中项 id；文本 = 文本；开关 = {@code true}/{@code false}；
     *                 信息行 = 说明文字或语言键）
     * @param style    按钮样式（{@code STYLE_*}，其它类型忽略）
     * @param options  下拉选项（其它类型为空表）
     */
    public record Field(String id, int type, int span, String labelKey, String value, int style,
                        List<Option> options) {

        public Field {
            id = id == null ? "" : id;
            labelKey = labelKey == null ? "" : labelKey;
            value = value == null ? "" : value;
            span = Math.max(1, Math.min(SPAN_FULL, span));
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

        /** @return 下拉框字段 */
        public static Field select(String id, int span, String labelKey, String value, List<Option> options) {
            return new Field(id, TYPE_SELECT, span, labelKey, value, STYLE_NORMAL, options);
        }

        /** @return 文本框字段 */
        public static Field text(String id, int span, String labelKey, String value) {
            return new Field(id, TYPE_TEXT, span, labelKey, value, STYLE_NORMAL, List.of());
        }

        /** @return 任意字符串文本框字段（不限制数字） */
        public static Field textString(String id, int span, String labelKey, String value) {
            return new Field(id, TYPE_TEXT_STRING, span, labelKey, value, STYLE_NORMAL, List.of());
        }

        /** @return 开关字段 */
        public static Field toggle(String id, int span, String labelKey, boolean on) {
            return new Field(id, TYPE_TOGGLE, span, labelKey, on ? "true" : "false", STYLE_NORMAL, List.of());
        }

        /** @return 按钮字段 */
        public static Field button(String id, int span, String labelKey, int style) {
            return new Field(id, TYPE_BUTTON, span, labelKey, "", style, List.of());
        }

        /** @return 信息行字段 */
        public static Field info(String id, int span, String labelKey, String value) {
            return new Field(id, TYPE_INFO, span, labelKey, value, STYLE_NORMAL, List.of());
        }
    }

    private final int hand;
    private final String formId;
    private final String titleKey;
    private final String statusKey;
    private final String statusArg;
    private final Field[] fields;

    /**
     * @param hand      手持槽位 ordinal（0 = 主手，1 = 副手）
     * @param formId    表单 id（{@code extract} / {@code rule} / {@code spawner}；回传动作时带回）
     * @param titleKey  表单标题语言键
     * @param statusKey 底部状态行语言键（空 = 不显示状态，只显示操作提示）
     * @param statusArg 状态行参数（可为空）
     * @param fields    字段列表（null 视作空）
     */
    public S2CToolFormPacket(int hand, String formId, String titleKey, String statusKey, String statusArg,
                             List<Field> fields) {
        this.hand = hand;
        this.formId = formId == null ? "" : formId;
        this.titleKey = titleKey == null ? "" : titleKey;
        this.statusKey = statusKey == null ? "" : statusKey;
        this.statusArg = statusArg == null ? "" : statusArg;
        if (fields == null || fields.isEmpty()) {
            this.fields = new Field[0];
        } else {
            int size = Math.min(fields.size(), MAX_FIELDS);
            List<Field> kept = new ArrayList<>(size);
            for (Field field : fields) {
                if (field == null) {
                    continue;
                }
                kept.add(field);
                if (kept.size() >= MAX_FIELDS) {
                    break;
                }
            }
            this.fields = kept.toArray(new Field[0]);
        }
    }

    /**
     * 编码。
     *
     * @param msg 包体
     * @param buf 目标缓冲
     */
    public static void encode(S2CToolFormPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.hand);
        buf.writeUtf(msg.formId, MAX_STRING);
        buf.writeUtf(msg.titleKey, MAX_STRING);
        buf.writeUtf(msg.statusKey, MAX_STRING);
        buf.writeUtf(msg.statusArg, MAX_STRING);
        buf.writeVarInt(msg.fields.length);
        for (Field field : msg.fields) {
            buf.writeUtf(field.id(), MAX_STRING);
            buf.writeVarInt(field.type());
            buf.writeVarInt(field.span());
            buf.writeUtf(field.labelKey(), MAX_STRING);
            buf.writeUtf(field.value(), MAX_STRING);
            buf.writeVarInt(field.style());
            buf.writeVarInt(field.options().size());
            for (Option option : field.options()) {
                buf.writeUtf(option.id(), MAX_STRING);
                buf.writeUtf(option.labelKey(), MAX_STRING);
                buf.writeUtf(option.value(), MAX_STRING);
            }
        }
    }

    /**
     * 解码（数量 / 长度全部有上限）。
     *
     * @param buf 源缓冲
     * @return 包体
     */
    public static S2CToolFormPacket decode(FriendlyByteBuf buf) {
        int hand = buf.readVarInt();
        String formId = buf.readUtf(MAX_STRING);
        String titleKey = buf.readUtf(MAX_STRING);
        String statusKey = buf.readUtf(MAX_STRING);
        String statusArg = buf.readUtf(MAX_STRING);
        int count = Math.min(buf.readVarInt(), MAX_FIELDS);
        List<Field> fields = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String id = buf.readUtf(MAX_STRING);
            int type = buf.readVarInt();
            int span = buf.readVarInt();
            String labelKey = buf.readUtf(MAX_STRING);
            String value = buf.readUtf(MAX_STRING);
            int style = buf.readVarInt();
            int optionCount = Math.min(buf.readVarInt(), MAX_OPTIONS);
            List<Option> options = new ArrayList<>(optionCount);
            for (int o = 0; o < optionCount; o++) {
                options.add(new Option(buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING),
                        buf.readUtf(MAX_STRING)));
            }
            fields.add(new Field(id, type, span, labelKey, value, style, options));
        }
        return new S2CToolFormPacket(hand, formId, titleKey, statusKey, statusArg, fields);
    }

    /**
     * 处理：切到客户端主线程后交给已登记的界面处理逻辑。
     *
     * @param msg 包体
     * @param ctx 网络上下文
     */
    public static void handle(S2CToolFormPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientPacketRegistry.dispatch(msg));
    }

    /** @return 手持槽位 ordinal */
    public int hand() {
        return hand;
    }

    /** @return 表单 id（extract / rule / spawner） */
    public String formId() {
        return formId;
    }

    /** @return 标题语言键 */
    public String titleKey() {
        return titleKey;
    }

    /** @return 状态行语言键（空 = 无状态） */
    public String statusKey() {
        return statusKey;
    }

    /** @return 状态行参数 */
    public String statusArg() {
        return statusArg;
    }

    /** @return 字段副本（不可变） */
    public List<Field> fields() {
        return List.of(fields);
    }

    /** @return 字段数量 */
    public int fieldCount() {
        return fields.length;
    }

    /**
     * 按 id 找字段。
     *
     * @param id 字段 id
     * @return 字段；找不到返回 null
     */
    public Field field(String id) {
        if (id == null) {
            return null;
        }
        for (Field field : fields) {
            if (id.equals(field.id())) {
                return field;
            }
        }
        return null;
    }
}
