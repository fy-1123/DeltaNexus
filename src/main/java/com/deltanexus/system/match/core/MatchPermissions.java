package com.deltanexus.system.match.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * 「战局内禁用权限」的九类规则（0.6.0Beta B3，{@code docs/0.6.0REBUILD-PLAN.md} §5 第 6/7/15/22 条）。
 *
 * <p>这是 {@code server/PermissionManager} 之外的<b>第二个维度</b>：权限表回答「这个人能不能用仓库」，
 * 本类回答「<b>进了战局之后</b>还能不能用仓库」。两层是「与」关系，本类只能收紧、不能放宽。</p>
 *
 * <p><b>为什么单独一个类而不是塞进 PermissionManager</b>：权限表是玩家级、按名字存
 * {@code permissions.json}；本规则是战局级、按战局定义存 {@code match/global.json} 与
 * {@code match/raids/*.json}。两者的生命周期、写盘位置、热重载路径都不同，混在一个类里
 * 会让「战局覆盖」这一层无处安放。</p>
 *
 * <p><b>九类与 {@code PermissionManager.TYPE_KEYS} 一一对应且顺序一致</b>：这样指令侧
 * 「{@code /dn perm set <玩家> warehouse deny}」与「{@code /dn perm match set warehouse deny}」
 * 用的是同一个 id，管理员不用记两套名字。</p>
 *
 * <p><b>本类零 Minecraft 依赖</b>（不 import 任何 {@code net.minecraft.*}），
 * 与 {@code MatchInstance} 的「纯逻辑」定位一致：GameTest 与专用服务端都能直接断言。</p>
 */
public final class MatchPermissions {

    /** {@code match/global.json} 与 {@code match/raids/*.json} 里的子对象键。 */
    public static final String JSON_KEY = "match_permissions";

    /** 仓库。 */
    public static final int WAREHOUSE = 0;
    /** 配方工作台。 */
    public static final int WORKBENCH = 1;
    /** 特勤处。 */
    public static final int SPECIAL = 2;
    /** 安全箱。 */
    public static final int SAFE_BOX = 3;
    /** 交易行。 */
    public static final int TRADE = 4;
    /** 胸挂/背包装备容器。 */
    public static final int GEAR = 5;
    /** 进入战局（战局内无意义，保留位以对齐九类）。 */
    public static final int MATCH_PLAY = 6;
    /** 战局管理命令（战局内无意义，保留位以对齐九类）。 */
    public static final int MATCH_ADMIN = 7;
    /** 钥匙包编辑（§5 第 22 条：战局内默认只读）。 */
    public static final int KEY_PACK_EDIT = 8;

    /** 类型数量。 */
    public static final int COUNT = 9;

    /** 类型键（顺序 = 上列下标 = {@code PermissionManager.TYPE_KEYS}）。 */
    public static final String[] KEYS = {
            "warehouse", "workbench", "special", "safe_box", "trade", "gear",
            "match_play", "match_admin", "key_pack_edit"
    };

    /**
     * 出厂默认：战局内<b>禁止</b>四类（仓库 / 工作台 / 交易行 / 钥匙包编辑），其余允许。
     *
     * <p>与 §5 第 6 条逐字一致。索引顺序见上列常量。</p>
     */
    private static final boolean[] FACTORY_ALLOWED = {
            false, false, true, true, false, true, true, true, false
    };

    private MatchPermissions() {
    }

    /** @return 出厂默认的一份拷贝（调用方可随意改）。 */
    public static boolean[] factoryAllowed() {
        return FACTORY_ALLOWED.clone();
    }

    /**
     * 战局内是否允许某一类（出厂默认值）。
     *
     * @param index 类型下标（越界返回 {@code false}，即默认收紧）
     */
    public static boolean factoryAllows(int index) {
        return index >= 0 && index < COUNT && FACTORY_ALLOWED[index];
    }

    /**
     * 全局规则：{@code match/global.json} 的 {@code match_permissions} 子对象。
     *
     * @param allowed 长度 {@link #COUNT} 的布尔数组，{@code true} = 战局内允许；越界/长度不符按出厂默认逐位补齐
     */
    public record Global(boolean[] allowed) {

        /** 紧凑构造器：复制 + 补齐，保证不可变且长度恒为 {@link #COUNT}。 */
        public Global {
            boolean[] copy = new boolean[COUNT];
            for (int i = 0; i < COUNT; i++) {
                copy[i] = allowed != null && i < allowed.length ? allowed[i] : FACTORY_ALLOWED[i];
            }
            allowed = copy;
        }

        /** @return 出厂默认（禁仓库/工作台/交易行/钥匙包编辑）。 */
        public static Global defaults() {
            return new Global(FACTORY_ALLOWED);
        }

        /**
         * @param index 类型下标
         * @return 战局内是否允许；越界返回 {@code false}
         */
        public boolean allows(int index) {
            return index >= 0 && index < COUNT && allowed[index];
        }
    }

    /**
     * 战局覆盖：{@code match/raids/*.json} 的 {@code match_permissions} 子对象。
     *
     * <p>三态：{@code null} = 跟随全局，{@code true}/{@code false} = 本战局强制。</p>
     *
     * @param allowed 长度 {@link #COUNT} 的 {@code Boolean} 数组；越界/长度不符按 {@code null} 补齐
     */
    public record Override(Boolean[] allowed) {

        /** 空覆盖（全部跟随全局）。 */
        public static final Override EMPTY = new Override(new Boolean[COUNT]);

        /** 紧凑构造器：复制 + 补齐，保证不可变且长度恒为 {@link #COUNT}。 */
        public Override {
            Boolean[] copy = new Boolean[COUNT];
            for (int i = 0; i < COUNT; i++) {
                copy[i] = allowed != null && i < allowed.length ? allowed[i] : null;
            }
            allowed = copy;
        }

        /**
         * @param index 类型下标
         * @return 覆盖值；未覆盖或越界返回 {@code null}
         */
        public Boolean at(int index) {
            return index >= 0 && index < COUNT ? allowed[index] : null;
        }

        /** @return 一个都没覆盖（等价于 {@link #EMPTY}）。 */
        public boolean isEmpty() {
            for (Boolean value : allowed) {
                if (value != null) {
                    return false;
                }
            }
            return true;
        }

        /**
         * @param index 类型下标
         * @param value 覆盖值（{@code null} = 取消覆盖）
         * @return 新实例（不可变，原实例不变）
         */
        public Override with(int index, Boolean value) {
            if (index < 0 || index >= COUNT) {
                return this;
            }
            Boolean[] copy = allowed.clone();
            copy[index] = value;
            return new Override(copy);
        }
    }

    /**
     * 解析出某一类的最终结果：战局覆盖优先，其次全局，最后出厂默认。
     *
     * @param global  全局规则（{@code null} → 出厂默认）
     * @param override 战局覆盖（{@code null} → 无覆盖）
     * @param index   类型下标
     * @return 战局内是否允许
     */
    public static boolean allows(Global global, Override override, int index) {
        Boolean local = override == null ? null : override.at(index);
        if (local != null) {
            return local;
        }
        return global != null ? global.allows(index) : factoryAllows(index);
    }

    /**
     * @param key 类型键（如 {@code warehouse}）
     * @return 下标；未知返回 {@code -1}
     */
    public static int indexOf(String key) {
        if (key == null) {
            return -1;
        }
        String normalized = key.trim().toLowerCase(java.util.Locale.ROOT);
        for (int i = 0; i < COUNT; i++) {
            if (KEYS[i].equals(normalized)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * @param index 类型下标
     * @return 类型键；越界返回 {@code "?"}
     */
    public static String keyOf(int index) {
        return index >= 0 && index < COUNT ? KEYS[index] : "?";
    }

    // ------------------------------------------------------------------
    // JSON
    // ------------------------------------------------------------------

    /**
     * 解析全局规则（缺键逐位回落出厂默认，不抛异常）。
     *
     * @param json {@code match_permissions} 子对象（可为 null）
     * @return 全局规则
     */
    public static Global globalFromJson(JsonObject json) {
        boolean[] values = new boolean[COUNT];
        for (int i = 0; i < COUNT; i++) {
            values[i] = boolOr(json, KEYS[i], FACTORY_ALLOWED[i]);
        }
        return new Global(values);
    }

    /**
     * 解析战局覆盖（缺键 = 跟随全局）。
     *
     * @param json {@code match_permissions} 子对象（可为 null / 空）
     * @return 覆盖规则
     */
    public static Override overrideFromJson(JsonObject json) {
        if (json == null) {
            return Override.EMPTY;
        }
        Boolean[] values = new Boolean[COUNT];
        boolean any = false;
        for (int i = 0; i < COUNT; i++) {
            Boolean parsed = boolOrNull(json, KEYS[i]);
            values[i] = parsed;
            any |= parsed != null;
        }
        return any ? new Override(values) : Override.EMPTY;
    }

    /**
     * 写出全局规则（九键全写）。
     *
     * @param global 全局规则
     * @return JSON 子对象
     */
    public static JsonObject globalToJson(Global global) {
        JsonObject json = new JsonObject();
        Global source = global == null ? Global.defaults() : global;
        for (int i = 0; i < COUNT; i++) {
            json.addProperty(KEYS[i], source.allows(i));
        }
        return json;
    }

    /**
     * 写出战局覆盖（<b>只写已覆盖的键</b>，未覆盖的不写，这样全局改动才能传下去）。
     *
     * @param override 覆盖规则（可为 null）
     * @return JSON 子对象（可能为空对象）
     */
    public static JsonObject overrideToJson(Override override) {
        JsonObject json = new JsonObject();
        if (override == null) {
            return json;
        }
        for (int i = 0; i < COUNT; i++) {
            Boolean value = override.at(i);
            if (value != null) {
                json.addProperty(KEYS[i], value);
            }
        }
        return json;
    }

    private static boolean boolOr(JsonObject json, String key, boolean fallback) {
        Boolean value = boolOrNull(json, key);
        return value == null ? fallback : value;
    }

    private static Boolean boolOrNull(JsonObject json, String key) {
        if (json == null) {
            return null;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()) {
                return element.getAsBoolean();
            }
        } catch (RuntimeException ignored) {
            // 类型不符按「未配置」处理
        }
        return null;
    }
}
