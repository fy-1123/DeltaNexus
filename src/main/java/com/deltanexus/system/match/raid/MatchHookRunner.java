package com.deltanexus.system.match.raid;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 指令钩子占位符渲染器（0.6.0Beta W2-B，纯逻辑，无 Minecraft 依赖）。
 *
 * <p>职责：把 {@code hooks} 配置里的模板字符串（见方案 §2.3）替换成可执行指令文本，
 * 例如 {@code "say %player% 进入了 %match%"} → {@code "say Steve 进入了 factory"}。
 *
 * <p><b>本类刻意不执行命令</b>：真正下发由 Lead 在服务端接线（{@code dispatchServerCommand}）。
 * 这样渲染逻辑可以完全脱离服务器在 GameTest 里断言，也避免"配置里写错指令就炸服务端"。</p>
 *
 * <p>支持的占位符：{@code %player% %match% %team% %dimension% %x% %y% %z% %value%}。
 * 未知占位符（如 {@code %nope%}）原样保留；null 入参渲染为空串（避免把 "null" 塞进指令）。
 * 替换是单趟扫描，占位符替换结果里再出现 {@code %} 不会被二次替换。</p>
 *
 * <p>坐标格式化：整数值输出不带小数点（{@code 64}），小数最多保留 3 位并去掉末尾 0
 * （{@code 100.5}），非有限值按 {@code 0} 输出，保证拼出来的指令参数始终合法。</p>
 *
 * <p>线程模型：无状态静态工具，任何线程可安全调用。</p>
 */
public final class MatchHookRunner {

    /** 玩家名占位符。 */
    public static final String PH_PLAYER = "%player%";
    /** 战局 id 占位符。 */
    public static final String PH_MATCH = "%match%";
    /** 队伍 id 占位符。 */
    public static final String PH_TEAM = "%team%";
    /** 维度 id 占位符。 */
    public static final String PH_DIMENSION = "%dimension%";
    /** 坐标 X 占位符。 */
    public static final String PH_X = "%x%";
    /** 坐标 Y 占位符。 */
    public static final String PH_Y = "%y%";
    /** 坐标 Z 占位符。 */
    public static final String PH_Z = "%z%";
    /** 数值（准入价值/带出价值）占位符。 */
    public static final String PH_VALUE = "%value%";

    private MatchHookRunner() {
    }

    /**
     * 渲染单条模板。
     *
     * @param template  模板（可为 null，返回空串）
     * @param playerName 玩家名（null 渲染为空串）
     * @param matchId   战局 id（null 渲染为空串）
     * @param teamId    队伍 id（null 渲染为空串）
     * @param dimension 维度 id（null 渲染为空串）
     * @param x         坐标 X
     * @param y         坐标 Y
     * @param z         坐标 Z
     * @param value     数值
     * @return 渲染结果（永不为 null）
     */
    public static String render(String template, String playerName, String matchId, String teamId,
                                String dimension, double x, double y, double z, long value) {
        if (template == null) {
            return "";
        }
        if (template.isEmpty()) {
            return template;
        }
        StringBuilder out = new StringBuilder(template.length() + 16);
        int cursor = 0;
        while (cursor < template.length()) {
            int start = template.indexOf('%', cursor);
            if (start < 0) {
                out.append(template, cursor, template.length());
                break;
            }
            out.append(template, cursor, start);
            int end = template.indexOf('%', start + 1);
            if (end < 0) {
                // 落单的 '%'：原样输出剩余内容。
                out.append(template, start, template.length());
                break;
            }
            String token = template.substring(start, end + 1);
            String replaced = replacement(token, playerName, matchId, teamId, dimension, x, y, z, value);
            out.append(replaced != null ? replaced : token);
            cursor = end + 1;
        }
        return out.toString();
    }

    /**
     * 批量渲染（保持顺序；null 模板跳过，避免把空指令丢给命令分发器）。
     *
     * @param templates  模板列表（可为 null）
     * @param playerName 玩家名
     * @param matchId    战局 id
     * @param teamId     队伍 id
     * @param dimension  维度 id
     * @param x          坐标 X
     * @param y          坐标 Y
     * @param z          坐标 Z
     * @param value      数值
     * @return 渲染结果列表（不可变，永不为 null）
     */
    public static List<String> renderAll(List<String> templates, String playerName, String matchId, String teamId,
                                         String dimension, double x, double y, double z, long value) {
        if (templates == null || templates.isEmpty()) {
            return List.of();
        }
        List<String> rendered = new ArrayList<>(templates.size());
        for (String template : templates) {
            if (template == null) {
                continue;
            }
            rendered.add(render(template, playerName, matchId, teamId, dimension, x, y, z, value));
        }
        return List.copyOf(rendered);
    }

    /** @return 占位符对应的替换文本；非已知占位符返回 null。 */
    private static String replacement(String token, String playerName, String matchId, String teamId,
                                      String dimension, double x, double y, double z, long value) {
        return switch (token) {
            case PH_PLAYER -> safe(playerName);
            case PH_MATCH -> safe(matchId);
            case PH_TEAM -> safe(teamId);
            case PH_DIMENSION -> safe(dimension);
            case PH_X -> formatCoordinate(x);
            case PH_Y -> formatCoordinate(y);
            case PH_Z -> formatCoordinate(z);
            case PH_VALUE -> Long.toString(value);
            default -> null;
        };
    }

    /** @return 非 null 字符串；null → 空串。 */
    private static String safe(String value) {
        return value == null ? "" : value;
    }

    /**
     * 把坐标格式化成指令参数：整数不带小数点，小数最多 3 位且去掉末尾 0。
     *
     * @param value 坐标
     * @return 格式化后的文本（永不为 null）
     */
    static String formatCoordinate(double value) {
        if (!Double.isFinite(value)) {
            return "0";
        }
        if (value == Math.rint(value) && Math.abs(value) < 1.0E15D) {
            return Long.toString((long) value);
        }
        String text = String.format(Locale.ROOT, "%.3f", value);
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == '0') {
            end--;
        }
        if (end > 0 && text.charAt(end - 1) == '.') {
            end--;
        }
        return text.substring(0, end);
    }
}
