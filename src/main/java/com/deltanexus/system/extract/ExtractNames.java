package com.deltanexus.system.extract;

/**
 * 撤离点显示名解析（W14 体验优化）。
 *
 * <p>W13 起所有界面显示名统一按「配置里写的就是给人看的字面量」处理：
 * {@code points.json} 的 {@code display_name} 直接显示；只有旧配置里遗留的翻译键
 * （{@code match.extract.<id>} 或 {@code *.name}）才回退成撤离点 id。</p>
 *
 * <p>纯静态、无 Minecraft 依赖，服务端消息与客户端 HUD 共用同一套规则。</p>
 */
public final class ExtractNames {

    /** 旧版翻译键前缀（仅用于识别并回退，不再生成）。 */
    public static final String LEGACY_PREFIX = "match.extract.";

    /** 旧版翻译键后缀。 */
    public static final String LEGACY_SUFFIX = ".name";

    private ExtractNames() {
    }

    /**
     * 解析显示名：空白 → id；旧翻译键 → id；其它按字面量原样返回。
     *
     * @param configured 配置里的 display_name（可为 null）
     * @param id         撤离点 id（可为 null）
     * @return 可直接显示的文本（永不 null）
     */
    public static String resolve(String configured, String id) {
        String safeId = id == null ? "" : id.trim();
        String text = configured == null ? "" : configured.trim();
        if (text.isEmpty() || looksLikeTranslationKey(text)) {
            return safeId;
        }
        return text;
    }

    /**
     * 新建/默认配置使用的显示名：直接用 id 作为字面量。
     *
     * @param id 撤离点 id（可为 null）
     * @return 缺省显示名（id 为空时给「未命名撤离点」）
     */
    public static String defaultName(String id) {
        String safeId = id == null ? "" : id.trim();
        return safeId.isEmpty() ? "未命名撤离点" : safeId;
    }

    /**
     * 可读名（0.6.30，28 期反馈）：优先用配置里给人看的 {@code display_name}；
     * 若它就是 id（旧配置 / 新建缺省，例如 {@code extract_1}），按「撤离点 N」兜底，
     * 避免选择界面与提示里只出现一串裸 id。
     *
     * @param configured 配置里的 display_name（可为 null）
     * @param id         撤离点 id（可为 null）
     * @return 可直接显示的文本（id 为空时返回空串）
     */
    public static String readable(String configured, String id) {
        String safeId = id == null ? "" : id.trim();
        String resolved = resolve(configured, safeId);
        if (resolved.isEmpty()) {
            return "";
        }
        if (!resolved.equals(safeId)) {
            return resolved;
        }
        if (safeId.startsWith("extract_") && safeId.length() > "extract_".length()) {
            return "撤离点 " + safeId.substring("extract_".length());
        }
        return "撤离点 " + safeId;
    }

    /**
     * @param text 配置文本（可为 null）
     * @return 是否旧版翻译键（{@code match.extract.} 前缀或 {@code .name} 后缀）
     */
    public static boolean looksLikeTranslationKey(String text) {
        if (text == null) {
            return false;
        }
        String trimmed = text.trim();
        return trimmed.startsWith(LEGACY_PREFIX) || trimmed.endsWith(LEGACY_SUFFIX);
    }
}
