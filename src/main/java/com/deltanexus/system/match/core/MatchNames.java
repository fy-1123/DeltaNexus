package com.deltanexus.system.match.core;

/**
 * 战局名称解析（0.6.0Beta W12）。
 *
 * <p>W12 起 UI <b>不再把战局名当翻译键</b>：{@code display_name} 就是配置里的字面量，直接显示。
 * 但历史配置（W2/W4 的 {@code writeDefaultExample}）写的是旧翻译键——形如
 * {@code match.<id>}、{@code match.raid.<id>.name}、{@code match.bomb.<id>.name}——
 * 这类值现在既翻译不出东西，又不能原样显示，所以统一<b>回退到战局 id</b>，避免列表里出现空白行。</p>
 *
 * <p>判定规则（需求④）：</p>
 * <ul>
 *   <li>空白 → 回退 id；</li>
 *   <li>以 {@value #LEGACY_PREFIX} 开头 → 回退 id；</li>
 *   <li>以 {@value #LEGACY_SUFFIX} 结尾 → 回退 id；</li>
 *   <li>其它一律按字面量返回（可能是中文、英文、带空格的词组，都合法）。</li>
 * </ul>
 */
public final class MatchNames {

    /** 旧翻译键前缀（{@code MatchDefinition} 未配置 display_name 时的默认值）。 */
    public static final String LEGACY_PREFIX = "match.";

    /** 旧翻译键后缀（W2/W4 示例配置写出的 {@code match.raid.<id>.name} 形态）。 */
    public static final String LEGACY_SUFFIX = ".name";

    private MatchNames() {
    }

    /**
     * 解析展示名称。
     *
     * @param configured 配置里的 {@code display_name}（可空）
     * @param id         战局 id（回退值，可空）
     * @return 可直接显示的文本，永不 null
     */
    public static String displayName(String configured, String id) {
        String safeId = id == null ? "" : id.trim();
        if (configured == null) {
            return safeId;
        }
        String text = configured.trim();
        if (text.isEmpty() || looksLikeTranslationKey(text)) {
            return safeId;
        }
        return text;
    }

    /**
     * 判断一个名称是否「看起来仍是旧翻译键」。
     *
     * @param text 名称（可空）
     * @return true = 是旧翻译键（应回退 id）；null/空白也算 true
     */
    public static boolean looksLikeTranslationKey(String text) {
        if (text == null) {
            return true;
        }
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return true;
        }
        return trimmed.startsWith(LEGACY_PREFIX) || trimmed.endsWith(LEGACY_SUFFIX);
    }

    /**
     * 局域网/日志用的短名称：优先字面量，回退 id。
     *
     * @param entry 大厅条目（可空）
     * @return 名称；null 条目返回空串
     */
    public static String displayName(MatchLobbyEntry entry) {
        if (entry == null) {
            return "";
        }
        return displayName(entry.displayName(), entry.id());
    }
}
