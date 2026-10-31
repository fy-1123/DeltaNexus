package com.deltanexus.system.container;

import com.deltanexus.system.client.decrypt.DecryptPuzzle;
import com.deltanexus.system.client.lock.LockPuzzle;
import com.deltanexus.system.client.lock.LockPuzzleFactory;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Random;

/**
 * 解谜答案校验（0.6.0Beta W5-C，服务端权威）。
 *
 * <p><b>核心原则：客户端与服务端必须用同一套确定性算法。</b>服务端把「seed + 谜题参数」下发给客户端，
 * 客户端据此本地生成盘面并解谜；服务端从不相信客户端上报的「已完成」，而是用同一算法重算一遍标准答案再比对。
 * 因此这里的输出必须与客户端生成逻辑逐位一致：</p>
 * <ul>
 *     <li>电脑解密：{@code Random(seed).nextInt(10)} 逐位生成 {@code digits} 位数字串——
 *         与 {@code client/decrypt/LocalDecryptPuzzleSource#create(long)} 完全一致。</li>
 *     <li>保险箱密码锁：{@link LockPuzzleFactory#build(String, LockPuzzleFactory.Settings, long)} 生成的盘面，
 *         每列正确文字按列序拼接即为答案——客户端直接从同一 {@code LockPuzzle} 读取 {@code Column#correct()}。</li>
 * </ul>
 *
 * <p><b>答案格式约定（须与 W5-D 客户端对齐）</b>：</p>
 * <ul>
 *     <li>电脑解密：纯数字串，如 {@code "0427"}；</li>
 *     <li>保险箱：每列正确文字按列序直接拼接，如 {@code "DELTA"}，大写、无分隔符。</li>
 * </ul>
 * <p>比对前服务端会做宽容归一化（去空白、转大写），但<b>不做</b>任何「近似/纠错」匹配。</p>
 *
 * <p>本类零 Minecraft 依赖、无状态、线程安全。</p>
 */
public final class PuzzleVerifier {

    /** 电脑解密位数下限。 */
    private static final int MIN_DIGITS = 1;
    /** 保险箱列数上限（与 {@link LockPuzzleFactory.Settings} 夹取区间一致）。 */
    private static final int MAX_LOCK_COLUMNS = 12;

    private PuzzleVerifier() {
    }

    // ------------------------------------------------------------------
    // 对外入口
    // ------------------------------------------------------------------

    /**
     * 校验玩家提交的答案。
     *
     * @param kind      解谜类型（不能为 null，null 视为电脑解密）
     * @param seed      会话下发时使用的种子
     * @param challenge 会话下发时使用的谜题参数 JSON（null 时按内置默认参数）
     * @param answer    客户端上报的答案（可含空白）
     * @return 答案正确返回 true；{@code answer} 为空、答案为空或算法参数非法返回 false
     */
    public static boolean verify(PuzzleContainerConfig.PuzzleKind kind, long seed, JsonObject challenge, String answer) {
        // kind 未知/为 null 时一律拒绝：避免「null 被当成电脑解密」而误放行。
        if (kind == null) {
            return false;
        }
        String normalized = normalizeAnswer(answer);
        if (normalized.isEmpty()) {
            return false;
        }
        String expected = expectedAnswer(kind, seed, challenge);
        return !expected.isEmpty() && expected.equals(normalized);
    }

    /**
     * 按「seed + 谜题参数」重算标准答案（服务端权威实现）。
     *
     * @param kind      解谜类型（null 视为电脑解密）
     * @param seed      会话种子
     * @param challenge 谜题参数 JSON（null 时按内置默认参数）
     * @return 标准答案（电脑解密为数字串；保险箱为各列正确文字拼接）；参数非法时返回空串
     */
    public static String expectedAnswer(PuzzleContainerConfig.PuzzleKind kind, long seed, JsonObject challenge) {
        if (kind == PuzzleContainerConfig.PuzzleKind.SAFE_LOCK) {
            return expectedLockAnswer(seed, challenge);
        }
        return expectedDecryptAnswer(seed, challenge);
    }

    /**
     * 电脑解密标准答案：与 W5-D {@code NetworkDecryptPuzzleSource} 口径完全一致。
     *
     * <p><b>密码来源有两条（与客户端解析顺序相同）</b>：</p>
     * <ol>
     *     <li>挑战 JSON 里显式给了 {@code password} / {@code decrypt_password}（可平铺或放在
     *         {@code "settings"} 子对象）→ 以它为准，只保留 0-9、超长截断（同
     *         {@link DecryptPuzzle} 构造器的清洗规则）；</li>
     *     <li>没给 → 按 {@code Random(seed).nextInt(10)} 逐位派生 {@code digits} 位
     *         （与 {@code LocalDecryptPuzzleSource#create(long)} / 客户端 {@code derivePassword} 同一算法）。</li>
     * </ol>
     *
     * @param seed      会话种子
     * @param challenge 谜题参数 JSON（读取 {@code digits}，夹取 1..{@link DecryptPuzzle#MAX_DIGITS}）
     * @return 数字串答案；异常时返回空串
     */
    public static String expectedDecryptAnswer(long seed, JsonObject challenge) {
        try {
            JsonObject cfg = settingsOrRoot(challenge);
            String explicit = firstString(cfg, "password", "decrypt_password");
            if (explicit == null) {
                explicit = firstString(challenge, "password", "decrypt_password");
            }
            if (explicit != null && !explicit.isBlank()) {
                return sanitizeDigits(explicit);
            }
            int digits = clamp(intOr(cfg, "digits", intOr(challenge, "digits", 4)), MIN_DIGITS, DecryptPuzzle.MAX_DIGITS);
            Random random = new Random(seed);
            StringBuilder password = new StringBuilder(digits);
            for (int i = 0; i < digits; i++) {
                password.append((char) ('0' + random.nextInt(10)));
            }
            return password.toString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    /**
     * 保险箱标准答案：密码取自挑战 JSON（W5-D 约定 {@code password}/{@code lock_password}/{@code code}），
     * 缺省回退 {@link LockPuzzleFactory#DEFAULT_PASSWORD}；然后用密码锁工厂按同一 seed 复现盘面，
     * 取每列正确文字按列序拼接（与客户端 {@code NetworkLockPuzzleSource#expectedAnswer()} 同一口径）。
     *
     * @param seed      会话种子
     * @param challenge 谜题参数 JSON（可为 null，按默认参数）
     * @return 各列正确文字按列序拼接；异常时返回空串
     */
    public static String expectedLockAnswer(long seed, JsonObject challenge) {
        try {
            String password = lockPassword(challenge);
            LockPuzzle puzzle = LockPuzzleFactory.build(password, lockSettings(challenge), seed);
            StringBuilder answer = new StringBuilder();
            for (int i = 0; i < puzzle.columnCount(); i++) {
                answer.append(puzzle.columns().get(i).correct());
            }
            return answer.toString().toUpperCase(java.util.Locale.ROOT);
        } catch (RuntimeException e) {
            return "";
        }
    }

    /**
     * 从挑战 JSON 取保险箱明文密码（平铺或 {@code settings} 子对象；三种兼容键名）。
     *
     * @param challenge 谜题参数 JSON（可为 null）
     * @return 明文密码；缺省返回 {@link LockPuzzleFactory#DEFAULT_PASSWORD}
     */
    public static String lockPassword(JsonObject challenge) {
        String password = firstString(settingsOrRoot(challenge), "password", "lock_password", "code");
        if (password == null) {
            password = firstString(challenge, "password", "lock_password", "code");
        }
        if (password == null || password.isBlank()) {
            return LockPuzzleFactory.DEFAULT_PASSWORD;
        }
        // 密码锁明文统一规整：去首尾空白 + 转大写（LockPuzzleFactory 内部按大写字符板比对）。
        return password.trim().toUpperCase(java.util.Locale.ROOT);
    }

    /**
     * 从挑战参数 JSON 构造密码锁参数（字段缺失/非法回落默认值，最后统一 {@code sanitized()}）。
     *
     * @param challenge 谜题参数 JSON（可为 null）
     * @return 合法参数，永不 null
     */
    public static LockPuzzleFactory.Settings lockSettings(JsonObject challenge) {
        LockPuzzleFactory.Settings defaults = LockPuzzleFactory.Settings.defaults();
        if (challenge == null) {
            return defaults;
        }
        JsonObject cfg = settingsOrRoot(challenge);
        try {
            return new LockPuzzleFactory.Settings(
                    clamp(intOr(cfg, "columns", defaults.columns()), 1, MAX_LOCK_COLUMNS),
                    clamp(intOr(cfg, "rows", defaults.rows()), 2, 16),
                    intOr(cfg, "target_row", defaults.targetRow()),
                    LockPuzzle.HintMode.parse(str(cfg, "hint", defaults.hint().name())),
                    doubleOr(cfg, "rows_per_second", defaults.rowsPerSecond()),
                    doubleOr(cfg, "speed_gain_per_column", defaults.speedGainPerColumn()),
                    doubleOr(cfg, "perfect_tolerance_rows", defaults.perfectToleranceRows()),
                    doubleOr(cfg, "hit_window_rows", defaults.hitWindowRows()),
                    intOr(cfg, "max_misses", defaults.maxMisses()),
                    intOr(cfg, "miss_cooldown_ms", defaults.missCooldownMs()),
                    intOr(cfg, "auto_unlock_ms", defaults.autoUnlockMs()),
                    str(cfg, "alphabet", defaults.alphabet())
            ).sanitized();
        } catch (RuntimeException e) {
            return defaults;
        }
    }

    /**
     * 答案归一化：去空白、转大写（电脑解密的数字不受影响；保险箱候选字符集本身是大写）。
     *
     * @param answer 原始答案（可为 null）
     * @return 归一化结果，null 返回空串
     */
    public static String normalizeAnswer(String answer) {
        if (answer == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(answer.length());
        answer.codePoints()
                .filter(cp -> !Character.isWhitespace(cp))
                .forEach(cp -> out.appendCodePoint(cp));
        return out.toString().toUpperCase(java.util.Locale.ROOT);
    }

    // ------------------------------------------------------------------
    // 容错读取（本类独立实现，避免依赖配置类私有工具）
    // ------------------------------------------------------------------

    /**
     * 取「难度参数对象」：挑战 JSON 有 {@code settings} 子对象时用它，否则用根对象。
     *
     * <p>与 W5-D {@code ChallengeJson#optObject(root, "settings", root)} 完全同一策略，
     * 使「难度旋钮平铺」与「难度旋钮放 settings 子对象」两种写法两端都认。</p>
     *
     * @param challenge 挑战 JSON（可为 null）
     * @return 含难度参数的对象；入参 null 时返回空对象
     */
    private static JsonObject settingsOrRoot(JsonObject challenge) {
        if (challenge == null) {
            return new JsonObject();
        }
        JsonElement settings = challenge.get("settings");
        if (settings != null && settings.isJsonObject()) {
            return settings.getAsJsonObject();
        }
        return challenge;
    }

    /**
     * 按顺序尝试多个键名取第一个非空字符串。
     *
     * @param json 对象（可为 null）
     * @param keys 候选键名
     * @return 第一个非空值；都没有返回 null
     */
    private static String firstString(JsonObject json, String... keys) {
        if (json == null) {
            return null;
        }
        for (String key : keys) {
            JsonElement element = json.get(key);
            if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
                continue;
            }
            try {
                String value = element.getAsString();
                if (value != null && !value.isBlank()) {
                    return value.trim();
                }
            } catch (RuntimeException e) {
                return null;
            }
        }
        return null;
    }

    /**
     * 按客户端 {@link DecryptPuzzle} 构造器规则清洗显式密码：只保留 0-9、超长截断到 12 位、空串回退 "0"。
     *
     * @param password 原始密码（非 null）
     * @return 清洗后的数字串
     */
    private static String sanitizeDigits(String password) {
        StringBuilder out = new StringBuilder(password.length());
        for (int i = 0; i < password.length() && out.length() < DecryptPuzzle.MAX_DIGITS; i++) {
            char c = password.charAt(i);
            if (c >= '0' && c <= '9') {
                out.append(c);
            }
        }
        return out.isEmpty() ? "0" : out.toString();
    }

    private static String str(JsonObject json, String key, String fallback) {
        if (json == null) {
            return fallback;
        }
        JsonElement element = json.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return fallback;
        }
        try {
            String value = element.getAsString();
            return value == null || value.isBlank() ? fallback : value.trim();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static int intOr(JsonObject json, String key, int fallback) {
        if (json == null) {
            return fallback;
        }
        JsonElement element = json.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return element.getAsInt();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static double doubleOr(JsonObject json, String key, double fallback) {
        if (json == null) {
            return fallback;
        }
        JsonElement element = json.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return fallback;
        }
        try {
            double value = element.getAsDouble();
            return Double.isFinite(value) ? value : fallback;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
