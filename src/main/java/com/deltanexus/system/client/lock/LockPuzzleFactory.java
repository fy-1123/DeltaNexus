package com.deltanexus.system.client.lock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * 由「明文密码 + 配置」生成 {@link LockPuzzle}（0.6.0Beta）。
 *
 * <p>纯逻辑、零 Minecraft 依赖。这里是密码锁的<b>难度旋钮集中地</b>：
 * 列数、行数、滚动速度、锁定线位置、提示模式、失误上限。</p>
 *
 * <p>生成的每一列 = 1 条正确文字 + {@code rows - 1} 条干扰文字，共 {@code rows} 条，
 * 顺序由 {@code seed} 决定；同一 {@code (password, settings, seed)} 必然得到同一盘面。</p>
 */
public final class LockPuzzleFactory {

    /** 默认候选字符集：去掉容易看错的 {@code I} / {@code O}。 */
    public static final String DEFAULT_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    /** 默认演示密码（5 列 → D / E / L / T / A）。 */
    public static final String DEFAULT_PASSWORD = "DELTA";

    /** 盘面 id，用于日志与调试。 */
    public static final String PUZZLE_ID = "safe_lock";

    private LockPuzzleFactory() {
    }

    // ------------------------------------------------------------------ 配置

    /**
     * 密码锁的可调参数。所有值都会被 {@link #sanitized()} 夹到安全区间，
     * 因为它们的来源是玩家手改的磁盘配置。
     */
    public record Settings(
            int columns,
            int rows,
            int targetRow,
            LockPuzzle.HintMode hint,
            double rowsPerSecond,
            double speedGainPerColumn,
            double perfectToleranceRows,
            double hitWindowRows,
            int maxMisses,
            int missCooldownMs,
            int autoUnlockMs,
            String alphabet) {

        public static Settings defaults() {
            return new Settings(5, 6, 2, LockPuzzle.HintMode.ACTIVE, 2.2, 0.15, 0.28, 0.5, 0, 800, 60_000,
                    DEFAULT_ALPHABET);
        }

        /** 夹取到合法区间；{@code targetRow} 依赖夹取后的 {@code rows}，故顺序不可颠倒。 */
        public Settings sanitized() {
            int safeRows = clamp(rows, 2, 16);
            int safeColumns = clamp(columns, 1, 12);
            String safeAlphabet = sanitizeAlphabet(alphabet, safeRows);
            double safePerfect = clampFinite(perfectToleranceRows, 0.02, 0.5, 0.28);
            double safeWindow = clampFinite(hitWindowRows, 0.02, 0.5, 0.5);
            if (safePerfect > safeWindow) {
                // PERFECT 容差不能超过判定窗口，否则 GOOD 这一档不存在。
                safePerfect = safeWindow;
            }
            return new Settings(
                    safeColumns,
                    safeRows,
                    clamp(targetRow, 0, safeRows - 1),
                    hint == null ? LockPuzzle.HintMode.ACTIVE : hint,
                    clampFinite(rowsPerSecond, 0.05, 20.0, 2.2),
                    clampFinite(speedGainPerColumn, -0.9, 5.0, 0.15),
                    safePerfect,
                    safeWindow,
                    Math.max(0, maxMisses),
                    clamp(missCooldownMs, 0, 60_000),
                    clamp(autoUnlockMs, 0, 3_600_000),
                    safeAlphabet);
        }
    }

    // ------------------------------------------------------------------ 构建

    /**
     * 按密码生成盘面。
     *
     * @param password 明文密码；按 Unicode 码点切分，不足 {@code columns} 时用字符集补齐，超出则截断
     * @param settings 难度参数（内部会 {@link Settings#sanitized()}）
     * @param seed     盘面随机种子
     */
    public static LockPuzzle build(String password, Settings settings, long seed) {
        Settings cfg = settings.sanitized();
        List<String> pool = symbols(cfg.alphabet());
        Random random = new Random(seed);
        List<String> passwordUnits = normalizePassword(password, cfg.columns(), pool, random);

        List<LockPuzzle.Column> columns = new ArrayList<>(cfg.columns());
        for (int i = 0; i < cfg.columns(); i++) {
            String correct = passwordUnits.get(i);
            List<String> decoys = new ArrayList<>(pool);
            decoys.remove(correct);
            Collections.shuffle(decoys, random);
            List<String> candidates = new ArrayList<>(decoys.subList(0, cfg.rows() - 1));
            int at = random.nextInt(cfg.rows());
            candidates.add(at, correct);
            columns.add(new LockPuzzle.Column(candidates, at));
        }
        return new LockPuzzle(PUZZLE_ID, cfg.rows(), cfg.targetRow(), cfg.hint(),
                cfg.rowsPerSecond(), cfg.speedGainPerColumn(), cfg.perfectToleranceRows(),
                cfg.hitWindowRows(), cfg.maxMisses(), cfg.missCooldownMs(), cfg.autoUnlockMs(),
                columns);
    }

    // ------------------------------------------------------------------ 内部

    /** 按码点切分并去重，保持输入顺序。 */
    private static List<String> symbols(String raw) {
        Set<String> out = new LinkedHashSet<>();
        if (raw != null) {
            raw.codePoints().forEach(cp -> {
                if (!Character.isWhitespace(cp)) {
                    out.add(new String(Character.toChars(cp)));
                }
            });
        }
        return new ArrayList<>(out);
    }

    /** 字符集必须足够撑起 {@code rows} 条互不相同的候选，否则回退默认集。 */
    private static String sanitizeAlphabet(String raw, int rows) {
        List<String> symbols = symbols(raw);
        if (symbols.size() < Math.max(rows, 2)) {
            symbols = symbols(DEFAULT_ALPHABET);
        }
        return String.join("", symbols);
    }

    /** 把密码规整成长度恰为 {@code columns} 的码点列表。 */
    private static List<String> normalizePassword(String password, int columns, List<String> pool, Random random) {
        List<String> units = new ArrayList<>();
        String source = (password == null || password.isBlank()) ? DEFAULT_PASSWORD : password;
        source.toUpperCase(Locale.ROOT).codePoints()
                .filter(cp -> !Character.isWhitespace(cp))
                .forEach(cp -> units.add(new String(Character.toChars(cp))));
        if (units.isEmpty()) {
            units.addAll(symbols(DEFAULT_PASSWORD));
        }
        // 不足则从字符集里补（用 random 保证同 seed 可复现），超出则截断。
        for (int guard = 0; units.size() < columns && guard < 4096; guard++) {
            units.add(pool.get(random.nextInt(pool.size())));
        }
        while (units.size() > columns) {
            units.remove(units.size() - 1);
        }
        return units;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clampFinite(double value, double min, double max, double fallback) {
        if (!Double.isFinite(value)) {
            return fallback;
        }
        return Math.max(min, Math.min(max, value));
    }
}
