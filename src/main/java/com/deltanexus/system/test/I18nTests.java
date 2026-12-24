package com.deltanexus.system.test;

import com.deltanexus.system.DeltaNexus;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 国际化（i18n）回归测试：校验 {@code assets/deltanexus/lang/zh_cn.json} 与 {@code en_us.json}
 * 的<b>键集对称性、空值、占位符数量、核心前缀覆盖、键总数下限、重复键</b>（0.6.0Beta W6-D）。
 *
 * <p>对应方案 §10.4「中英键必须镜像」：任何一侧漏键、键值空白、{@code %s} 数量不一致都会让
 * 客户端出现 {@code %s} 原样显示或键名兜底，因此列为发版门禁。语言文件本身由 Lead 统一维护，
 * 本类只读（jar 内资源，{@link Class#getResourceAsStream}），不写文件。</p>
 *
 * <p>本类还承担<b>审计出口</b>：W5/W6 新增功能前缀（战利品 / 谜题 / 耐力 / 弹道 / 迁移 / 权限类型）
 * 的缺失键以 WARN 日志列出，便于交付时汇总；这些组允许暂时缺失（不阻断测试），
 * 真正阻断的是结构性错误（键集不对称、空值、占位符不匹配、重复键）。</p>
 *
 * <p>结构模板：{@code template = "empty", templateNamespace = "deltanexus"}，使用
 * {@code run/gameteststructures/i18ntests.empty.snbt}（W6 预置）。</p>
 */
public class I18nTests {

    /** 由 {@code DeltaNexus} 构造器调用（接线由 Lead 负责）。 */
    public static void register() {
        GameTestRegistry.register(I18nTests.class);
    }

    /** 中文语言文件（classpath 资源路径）。 */
    private static final String ZH_PATH = "/assets/deltanexus/lang/zh_cn.json";
    /** 英文语言文件（classpath 资源路径）。 */
    private static final String EN_PATH = "/assets/deltanexus/lang/en_us.json";
    /** 0.6.0Beta 基线键总数下限（当前两侧各 552 键，只增不减；删除键会让测试报警）。 */
    private static final int MIN_KEY_COUNT = 552;
    /** 必须存在的核心前缀（各至少 1 键）。 */
    private static final String[] CORE_PREFIXES = {
            "gui.dn.", "msg.dn.", "tooltip.dn.", "item.deltanexus."
    };
    /** W5/W6 新增功能前缀（缺失仅 WARN 记入审计报告，不阻断测试）。 */
    private static final String[] FEATURE_PREFIXES = {
            "gui.dn.loot.", "msg.dn.puzzle.", "gui.dn.status.stamina",
            "msg.dn.migrate.", "msg.dn.permission.type."
    };
    /** i18n 占位符：{@code %s} / {@code %d} / {@code %1$s} 等。 */
    private static final Pattern PLACEHOLDER = Pattern.compile("%(?:\\d+\\$)?[sd]");
    /** 原始文本里每行一个键（仅用于检测 JSON 重复键，Gson 会静默覆盖重复键）。 */
    private static final Pattern RAW_KEY = Pattern.compile("^\\s*\"([^\"]+)\"\\s*:");
    /** 键名中不允许空白。 */
    private static final Pattern WHITESPACE = Pattern.compile("\\s");

    private static String zhRaw;
    private static String enRaw;
    private static Map<String, String> zh;
    private static Map<String, String> en;
    private static String loadError;

    // ------------------------------------------------------------------
    // 1) 文件存在且可解析
    // ------------------------------------------------------------------

    private void run_i18n_lang_files_parse(GameTestHelper helper) {
        if (!ensureLoaded()) {
            helper.fail(loadError);
            return;
        }
        DeltaNexus.LOGGER.info("[DN][i18n] zh_cn.json {} 键，en_us.json {} 键", zh.size(), en.size());
        if (zh.isEmpty() || en.isEmpty()) {
            helper.fail("语言文件解析后为空：zh=" + zh.size() + " en=" + en.size());
            return;
        }
    }

    // ------------------------------------------------------------------
    // 2) 中英键集完全镜射（漏键是本模块发版门禁）
    // ------------------------------------------------------------------

    private void run_i18n_key_sets_match(GameTestHelper helper) {
        if (!ensureLoaded()) {
            helper.fail(loadError);
            return;
        }
        Set<String> onlyZh = new LinkedHashSet<>(zh.keySet());
        onlyZh.removeAll(en.keySet());
        Set<String> onlyEn = new LinkedHashSet<>(en.keySet());
        onlyEn.removeAll(zh.keySet());
        boolean ok = onlyZh.isEmpty() && onlyEn.isEmpty();
        if (ok) {
            return;
        }
        DeltaNexus.LOGGER.warn("[DN][i18n] 仅 zh_cn 有（{} 键）：{}", onlyZh.size(), String.join(", ", onlyZh));
        DeltaNexus.LOGGER.warn("[DN][i18n] 仅 en_us 有（{} 键）：{}", onlyEn.size(), String.join(", ", onlyEn));
        helper.fail("zh/en 键集不一致：仅 zh " + onlyZh.size() + " 键 [" + head(onlyZh, 10)
                + "]，仅 en " + onlyEn.size() + " 键 [" + head(onlyEn, 10) + "]");
    }

    // ------------------------------------------------------------------
    // 3) 不允许空值 / 键名兜底
    // ------------------------------------------------------------------

    private void run_i18n_values_not_empty(GameTestHelper helper) {
        if (!ensureLoaded()) {
            helper.fail(loadError);
            return;
        }
        List<String> blank = new ArrayList<>();
        collectBlank(zh, "zh", blank);
        collectBlank(en, "en", blank);
        if (!blank.isEmpty()) {
            helper.fail("语言值存在空白/键名兜底（共 " + blank.size() + " 项）：" + head(blank, 10));
            return;
        }
    }

    // ------------------------------------------------------------------
    // 4) 占位符数量中英一致（否则 UI 会显示 %s 或缺参）
    // ------------------------------------------------------------------

    private void run_i18n_placeholders_match(GameTestHelper helper) {
        if (!ensureLoaded()) {
            helper.fail(loadError);
            return;
        }
        List<String> mismatched = new ArrayList<>();
        for (Map.Entry<String, String> entry : zh.entrySet()) {
            String other = en.get(entry.getKey());
            if (other == null) {
                continue; // 键集问题由 i18n_key_sets_match 报
            }
            int zhCount = countPlaceholders(entry.getValue());
            int enCount = countPlaceholders(other);
            if (zhCount != enCount) {
                mismatched.add(entry.getKey() + "(zh=" + zhCount + ", en=" + enCount + ")");
            }
        }
        if (!mismatched.isEmpty()) {
            DeltaNexus.LOGGER.warn("[DN][i18n] 占位符不一致（{} 键）：{}", mismatched.size(), String.join(", ", mismatched));
            helper.fail("占位符数量中英不一致（共 " + mismatched.size() + " 键）：" + head(mismatched, 10));
            return;
        }
    }

    // ------------------------------------------------------------------
    // 5) 核心前缀覆盖（gui / msg / tooltip / item）
    // ------------------------------------------------------------------

    private void run_i18n_core_prefixes_present(GameTestHelper helper) {
        if (!ensureLoaded()) {
            helper.fail(loadError);
            return;
        }
        List<String> missing = new ArrayList<>();
        for (String prefix : CORE_PREFIXES) {
            int count = countPrefix(zh, prefix);
            int enCount = countPrefix(en, prefix);
            DeltaNexus.LOGGER.info("[DN][i18n] 前缀 {}：zh {} 键，en {} 键", prefix, count, enCount);
            if (count == 0 || enCount == 0) {
                missing.add(prefix + "(zh=" + count + ", en=" + enCount + ")");
            }
        }
        if (!missing.isEmpty()) {
            helper.fail("核心前缀缺失：" + String.join(", ", missing));
            return;
        }
    }

    // ------------------------------------------------------------------
    // 6) 键总数下限（防止整段语言文件被误删/覆盖）
    // ------------------------------------------------------------------

    private void run_i18n_key_count_floor(GameTestHelper helper) {
        if (!ensureLoaded()) {
            helper.fail(loadError);
            return;
        }
        if (zh.size() < MIN_KEY_COUNT || en.size() < MIN_KEY_COUNT) {
            helper.fail("键总数低于基线 " + MIN_KEY_COUNT + "：zh=" + zh.size() + " en=" + en.size());
            return;
        }
    }

    // ------------------------------------------------------------------
    // 7) 无重复键 + W5/W6 新功能前缀审计（WARN 记日志）
    // ------------------------------------------------------------------

    private void run_i18n_no_duplicate_keys(GameTestHelper helper) {
        if (!ensureLoaded()) {
            helper.fail(loadError);
            return;
        }
        List<String> duplicates = new ArrayList<>();
        collectDuplicates(zhRaw, "zh", duplicates);
        collectDuplicates(enRaw, "en", duplicates);
        // 审计出口：W5/W6 新功能前缀缺失时写 WARN（供交付报告汇总，不阻断测试）
        for (String prefix : FEATURE_PREFIXES) {
            int count = countPrefix(zh, prefix);
            if (count == 0) {
                DeltaNexus.LOGGER.warn("[DN][i18n][审计] 缺失语言键组：{}（需补充中英文案）", prefix);
            } else {
                DeltaNexus.LOGGER.info("[DN][i18n][审计] 语言键组 {}：{} 键", prefix, count);
            }
        }
        if (!duplicates.isEmpty()) {
            helper.fail("语言文件存在重复键（Gson 会静默覆盖，共 " + duplicates.size() + " 项）：" + head(duplicates, 10));
            return;
        }
    }

    // ------------------------------------------------------------------
    // 8) W16 游戏内配置页（/dn config world）界面文案键必须齐备
    // ------------------------------------------------------------------

    /**
     * W16 游戏内配置页需要的固定文案键（少一条界面上就会露出裸键）。
     *
     * <p>★ B12-B（用户 m14724 第 3 条）：原数组里的 {@code msg.dn.config.modularui_missing} 已随
     * ModularUI 一起删除（界面改成自绘，不再有「缺库」这种状态）；同时补上自绘界面新引入的
     * 通用开关文案 {@code gui.dn.cfg.on} / {@code gui.dn.cfg.off}——它们出现在世界规则页每一行
     * 右侧的状态字上，缺了就是满屏裸键。</p>
     */
    private static final String[] W16_CONFIG_KEYS = {
            "msg.dn.config.prefix",
            "msg.dn.config.no_player",
            "gui.dn.cfg.on",
            "gui.dn.cfg.off",
            "msg.dn.config.world.title",
            "msg.dn.config.world.dimension",
            "msg.dn.config.world.hint",
            "msg.dn.config.world.toggle_hint",
            "msg.dn.config.world.set"
    };

    private void run_i18n_w16_config_ui_keys_present(GameTestHelper helper) {
        if (!ensureLoaded()) {
            helper.fail(loadError);
            return;
        }
        List<String> missing = new ArrayList<>();
        for (String key : W16_CONFIG_KEYS) {
            if (!zh.containsKey(key)) {
                missing.add("zh:" + key);
            }
            if (!en.containsKey(key)) {
                missing.add("en:" + key);
            }
        }
        // 16 个功能名复用 tool 选择器的既有键，必须全部存在（界面按 WorldFeature.id() 拼键）
        for (com.deltanexus.system.match.worldrule.WorldFeature feature
                : com.deltanexus.system.match.worldrule.WorldFeature.valuesCopy()) {
            String key = "gui.dn.tool.feature." + feature.id();
            if (!zh.containsKey(key) || !en.containsKey(key)) {
                missing.add("feature:" + key);
            }
        }
        if (!missing.isEmpty()) {
            helper.fail("W16 配置页语言键缺失（共 " + missing.size() + " 项）：" + head(missing, 12));
            return;
        }
    }

    // ------------------------------------------------------------------
    // 资源加载 / 解析工具
    // ------------------------------------------------------------------

    /** 懒加载两份语言文件；失败时把原因写进 {@link #loadError}。 */
    private static synchronized boolean ensureLoaded() {
        if (zh != null && en != null) {
            return true;
        }
        if (loadError != null) {
            return false;
        }
        try {
            zhRaw = readResource(ZH_PATH);
            enRaw = readResource(EN_PATH);
            zh = flatten(zhRaw);
            en = flatten(enRaw);
            return true;
        } catch (RuntimeException e) {
            loadError = "语言文件加载失败：" + e.getMessage();
            DeltaNexus.LOGGER.error("[DN][i18n] {}", loadError, e);
            return false;
        }
    }

    private static String readResource(String path) {
        try (InputStream in = I18nTests.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("classpath 缺少 " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("读取 " + path + " 失败：" + e.getMessage(), e);
        }
    }

    /** 解析并展平为「点号键 → 文案」；嵌套 JSON 也支持（键用 '.' 连接）。 */
    private static Map<String, String> flatten(String raw) {
        JsonElement root = JsonParser.parseString(raw);
        if (!root.isJsonObject()) {
            throw new IllegalStateException("语言文件顶层不是 JSON object");
        }
        Map<String, String> out = new LinkedHashMap<>();
        flattenObject(root.getAsJsonObject(), "", out);
        return out;
    }

    private static void flattenObject(JsonObject object, String prefix, Map<String, String> out) {
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            String key = prefix.isEmpty() ? entry.getKey() : prefix + "." + entry.getKey();
            JsonElement value = entry.getValue();
            if (value.isJsonObject()) {
                flattenObject(value.getAsJsonObject(), key, out);
                continue;
            }
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                throw new IllegalStateException("键 " + key + " 的值不是字符串");
            }
            out.put(key, value.getAsString());
        }
    }

    private static void collectBlank(Map<String, String> lang, String side, List<String> out) {
        for (Map.Entry<String, String> entry : lang.entrySet()) {
            String value = entry.getValue();
            if (value == null || value.isEmpty()) {
                out.add(side + ":" + entry.getKey() + "(空)");
            } else if (value.trim().isEmpty()) {
                // 允许纯空白值：item.deltanexus.blocked_slot 用 " " 做不可见物品名（既有约定）
                DeltaNexus.LOGGER.info("[DN][i18n] {} 键 {} 为纯空白值（允许，仅提示）", side, entry.getKey());
            } else if (WHITESPACE.matcher(entry.getKey()).find()) {
                out.add(side + ":" + entry.getKey() + "(键名含空白)");
            }
        }
    }

    private static int countPlaceholders(String value) {
        int count = 0;
        Matcher matcher = PLACEHOLDER.matcher(value);
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static int countPrefix(Map<String, String> lang, String prefix) {
        int count = 0;
        for (String key : lang.keySet()) {
            if (key.startsWith(prefix)) {
                count++;
            }
        }
        return count;
    }

    private static void collectDuplicates(String raw, String side, List<String> out) {
        Set<String> seen = new LinkedHashSet<>();
        for (String line : raw.split("\n", -1)) {
            Matcher matcher = RAW_KEY.matcher(line);
            if (!matcher.find()) {
                continue;
            }
            String key = matcher.group(1);
            if (!seen.add(key)) {
                out.add(side + ":" + key);
            }
        }
    }

    private static String head(Collection<String> values, int limit) {
        StringBuilder builder = new StringBuilder();
        int index = 0;
        for (String value : values) {
            if (index >= limit) {
                builder.append("…");
                break;
            }
            if (index > 0) {
                builder.append(", ");
            }
            builder.append(value);
            index++;
        }
        return builder.toString();
    }

    // ---------------- 合并后的用例（精简 @GameTest 数量） ----------------

    /** 合并用例：i18n_lang_files_parse / i18n_key_sets_match / i18n_values_not_empty / i18n_placeholders_match / i18n_no_duplicate_keys（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void langFilesIntegrity(GameTestHelper helper) {
        run_i18n_lang_files_parse(helper);
        run_i18n_key_sets_match(helper);
        run_i18n_values_not_empty(helper);
        run_i18n_placeholders_match(helper);
        run_i18n_no_duplicate_keys(helper);
        helper.succeed();
    }

    /** 合并用例：i18n_core_prefixes_present / i18n_key_count_floor / i18n_w16_config_ui_keys_present（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void langCoverage(GameTestHelper helper) {
        run_i18n_core_prefixes_present(helper);
        run_i18n_key_count_floor(helper);
        run_i18n_w16_config_ui_keys_present(helper);
        helper.succeed();
    }
}
