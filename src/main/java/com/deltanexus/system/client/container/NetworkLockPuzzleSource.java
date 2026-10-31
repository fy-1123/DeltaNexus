package com.deltanexus.system.client.container;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.lock.LockPuzzle;
import com.deltanexus.system.client.lock.LockPuzzleFactory;
import com.deltanexus.system.client.lock.LockPuzzleSource;
import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;

/**
 * 服务端下发的保险箱密码锁谜题源（0.6.0Beta / W5-D）。
 *
 * <p>挑战由 {@code S2CPuzzleChallengePacket} → {@link ClientPuzzleState#setChallenge(int, long, String, String)}
 * 落到客户端；本类把这个「挑战参数 JSON + 种子」翻译成 {@link LockPuzzleSource}，交给既有的
 * {@code SafeLockScreen} 渲染。盘面本身仍然由 {@link LockPuzzleFactory} 生成——<b>不自己造规则</b>，
 * 这样只要服务端 {@code PuzzleVerifier} 用同一组
 * {@code (password, settings, seed)} 调用同一个工厂，两端必然得到同一盘面、同一答案。</p>
 *
 * <p><b>挑战 JSON 约定</b>（字段名与 {@code lock_demo.json} 一致；难度旋钮既可平铺，也可放在
 * {@code "settings"} 子对象里）：</p>
 * <ul>
 *   <li>{@code password}（必需；兼容 {@code lock_password} / {@code code}）——明文密码；</li>
 *   <li>可选：{@code columns} / {@code rows} / {@code target_row} / {@code hint} /
 *       {@code rows_per_second} / {@code speed_gain_per_column} / {@code perfect_tolerance_rows} /
 *       {@code hit_window_rows} / {@code max_misses} / {@code miss_cooldown_ms} /
 *       {@code auto_unlock_seconds}（或 {@code auto_unlock_ms}）/ {@code alphabet}。</li>
 * </ul>
 *
 * <p>缺 {@code password} 时回退到 {@link LockPuzzleFactory#DEFAULT_PASSWORD} 并打一条警告日志：
 * 这种降级只用于「服务端漏发字段」时界面仍然可开，不代表两端答案一定一致。</p>
 */
public final class NetworkLockPuzzleSource implements LockPuzzleSource {

    /** 挑战参数里密码的首选键名（W5-C 约定）。 */
    public static final String KEY_PASSWORD = "password";
    /** 密码兼容键名。 */
    public static final String KEY_LOCK_PASSWORD = "lock_password";
    /** 密码兼容键名。 */
    public static final String KEY_CODE = "code";
    /** 难度旋钮子对象键名（可省略，省略时从根对象平铺读取）。 */
    public static final String KEY_SETTINGS = "settings";

    private final long seed;
    private final String password;
    private final LockPuzzleFactory.Settings settings;

    /**
     * 显式构造（测试 / 联调可直接指定参数）。
     *
     * @param seed     谜题种子（必须与服务端本次会话的种子一致）
     * @param password 明文密码
     * @param settings 难度旋钮；内部会 {@link LockPuzzleFactory.Settings#sanitized()} 夹取
     */
    public NetworkLockPuzzleSource(long seed, String password, LockPuzzleFactory.Settings settings) {
        this.seed = seed;
        this.password = password == null ? "" : password;
        this.settings = settings == null
                ? LockPuzzleFactory.Settings.defaults()
                : settings.sanitized();
    }

    /**
     * 从挑战参数 JSON 构造（{@code ClientPuzzleState.setChallenge} 下发的原始文本）。
     *
     * @param seed          挑战种子
     * @param challengeJson 挑战参数 JSON；可空（全部走默认值）
     */
    public NetworkLockPuzzleSource(long seed, String challengeJson) {
        this(seed, parsePassword(challengeJson), parseSettings(challengeJson));
    }

    /** 按当前 {@link ClientPuzzleState} 里的挑战构造（协议 handler 之外访问状态时用）。 */
    public static NetworkLockPuzzleSource fromState() {
        return new NetworkLockPuzzleSource(ClientPuzzleState.seed(), ClientPuzzleState.challengeJson());
    }

    @Override
    public LockPuzzle create(long ignoredSeed) {
        // 注意：屏幕内部会用 freshSeed() 调用 create，但网络谜题必须固定用本次挑战的种子，
        // 否则「同 seed 同盘面」的约定就断了。忽略入参是刻意的，不是笔误。
        return LockPuzzleFactory.build(password, settings, seed);
    }

    @Override
    public Component label() {
        return Component.translatable("gui.dn.lock.source.network");
    }

    @Override
    public Component title() {
        return Component.translatable("gui.dn.lock.source.network.title");
    }

    /** 本次挑战的种子（= 盘面种子）。 */
    public long seed() {
        return seed;
    }

    /** 本次挑战的明文密码。 */
    public String password() {
        return password;
    }

    /** 本次挑战夹取后的难度参数。 */
    public LockPuzzleFactory.Settings settings() {
        return settings;
    }

    /**
     * 本谜题的正确读法：每列正确文字按列序拼接（服务端答案的约定形式）。
     *
     * <p>抽成公开方法是为了让「解出后回传答案」与「界面展示」共用同一口径，避免两处各拼一遍。</p>
     */
    public String expectedAnswer() {
        LockPuzzle puzzle = create(seed);
        StringBuilder answer = new StringBuilder(puzzle.columnCount());
        for (int column = 0; column < puzzle.columnCount(); column++) {
            answer.append(puzzle.requiredText(column));
        }
        return answer.toString();
    }

    // ------------------------------------------------------------------ 解析

    /** 解析密码：password → lock_password → code → 默认密码（并警告）。 */
    private static String parsePassword(String challengeJson) {
        JsonObject root = ChallengeJson.parse(challengeJson);
        JsonObject settings = ChallengeJson.optObject(root, KEY_SETTINGS, root);
        String password = ChallengeJson.optFirstString(settings, null, KEY_PASSWORD, KEY_LOCK_PASSWORD, KEY_CODE);
        if (password == null) {
            password = ChallengeJson.optFirstString(root, null, KEY_PASSWORD, KEY_LOCK_PASSWORD, KEY_CODE);
        }
        if (password == null || password.isBlank()) {
            DeltaNexus.LOGGER.warn("[DN-Puzzle] 锁挑战参数缺少 password 字段，回退默认密码（两端答案可能不一致）");
            return LockPuzzleFactory.DEFAULT_PASSWORD;
        }
        return password;
    }

    /** 解析难度旋钮：缺省逐项回退 {@link LockPuzzleFactory.Settings#defaults()}。 */
    private static LockPuzzleFactory.Settings parseSettings(String challengeJson) {
        JsonObject root = ChallengeJson.parse(challengeJson);
        JsonObject cfg = ChallengeJson.optObject(root, KEY_SETTINGS, root);
        LockPuzzleFactory.Settings defaults = LockPuzzleFactory.Settings.defaults();
        LockPuzzleFactory.Settings settings = new LockPuzzleFactory.Settings(
                ChallengeJson.optInt(cfg, "columns", defaults.columns()),
                ChallengeJson.optInt(cfg, "rows", defaults.rows()),
                ChallengeJson.optInt(cfg, "target_row", defaults.targetRow()),
                LockPuzzle.HintMode.parse(ChallengeJson.optString(cfg, "hint", defaults.hint().name())),
                ChallengeJson.optDouble(cfg, "rows_per_second", defaults.rowsPerSecond()),
                ChallengeJson.optDouble(cfg, "speed_gain_per_column", defaults.speedGainPerColumn()),
                ChallengeJson.optDouble(cfg, "perfect_tolerance_rows", defaults.perfectToleranceRows()),
                ChallengeJson.optDouble(cfg, "hit_window_rows", defaults.hitWindowRows()),
                ChallengeJson.optInt(cfg, "max_misses", defaults.maxMisses()),
                ChallengeJson.optInt(cfg, "miss_cooldown_ms", defaults.missCooldownMs()),
                ChallengeJson.durationMs(cfg, "auto_unlock_ms", "auto_unlock_seconds", defaults.autoUnlockMs()),
                ChallengeJson.optString(cfg, "alphabet", defaults.alphabet()));
        return settings.sanitized();
    }
}
