package com.deltanexus.system.client.container;

import com.deltanexus.system.client.decrypt.DecryptPuzzle;
import com.deltanexus.system.client.decrypt.DecryptPuzzleSource;
import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;

import java.util.Random;

/**
 * 服务端下发的电脑解密谜题源（0.6.0Beta / W5-D）。
 *
 * <p>与 {@link NetworkLockPuzzleSource} 对称：把 {@link ClientPuzzleState} 里的「挑战种子 + 参数 JSON」
 * 翻译成 {@link DecryptPuzzleSource}，交给既有的 {@code ComputerDecryptScreen} 渲染。
 * 密码的生成规则<b>必须</b>与服务端 {@code PuzzleVerifier} 一致，所以这里刻意复用
 * {@code LocalDecryptPuzzleSource} 的算法：{@code Random(seed)} 逐位 {@code nextInt(10)} 取数字。
 * 只要服务端用同一个 seed 走同一段逻辑，两端就是同一串密码。</p>
 *
 * <p><b>挑战 JSON 约定</b>（与 {@code decrypt_demo.json} 同一套键名，难度旋钮可平铺或放进
 * {@code "settings"} 子对象）：</p>
 * <ul>
 *   <li>{@code password}（可选）——服务端显式指定密码时以它为准（最权威）；</li>
 *   <li>{@code digits}（默认 4）——未指定密码时派生几位；</li>
 *   <li>{@code auto_crack_seconds}（或 {@code auto_crack_ms}，默认 60 秒）；</li>
 *   <li>{@code max_misses}（默认 0，0 表示不限制）。</li>
 * </ul>
 */
public final class NetworkDecryptPuzzleSource implements DecryptPuzzleSource {

    /** 谜题标识，与 LocalDecryptPuzzleSource 保持一致。 */
    public static final String PUZZLE_ID = "computer_decrypt";

    /** 默认位数（与服务端默认配置一致）。 */
    public static final int DEFAULT_DIGITS = 4;
    /** 默认自动破解时长。 */
    public static final int DEFAULT_AUTO_CRACK_MS = 60_000;

    private final long seed;
    private final String password;
    private final int autoCrackMs;
    private final int maxMisses;

    /**
     * 显式构造（测试 / 联调可直接指定参数）。
     *
     * @param seed       谜题种子（须与服务端本次会话一致）
     * @param password   密码（只保留 0-9，由 {@link DecryptPuzzle} 构造器做最终清洗）
     * @param autoCrackMs 自动破解毫秒数，0 表示关闭
     * @param maxMisses  允许错误次数，0 表示不限制
     */
    public NetworkDecryptPuzzleSource(long seed, String password, int autoCrackMs, int maxMisses) {
        this.seed = seed;
        this.password = password == null ? "" : password;
        this.autoCrackMs = ChallengeJson.sanitizeMs(autoCrackMs);
        this.maxMisses = Math.max(0, maxMisses);
    }

    /**
     * 从挑战参数 JSON 构造。
     *
     * @param seed          挑战种子
     * @param challengeJson 挑战参数 JSON；可空（全部走默认值）
     */
    public NetworkDecryptPuzzleSource(long seed, String challengeJson) {
        this(seed,
                parsePassword(seed, challengeJson),
                parseAutoCrackMs(challengeJson),
                parseMaxMisses(challengeJson));
    }

    /** 按当前 {@link ClientPuzzleState} 里的挑战构造。 */
    public static NetworkDecryptPuzzleSource fromState() {
        return new NetworkDecryptPuzzleSource(ClientPuzzleState.seed(), ClientPuzzleState.challengeJson());
    }

    @Override
    public DecryptPuzzle create(long ignoredSeed) {
        // 屏幕内部会用 freshSeed() 调 create；网络谜题必须固定用挑战种子，忽略入参是刻意的。
        return new DecryptPuzzle(PUZZLE_ID, password, autoCrackMs, maxMisses);
    }

    @Override
    public Component label() {
        return Component.translatable("gui.dn.decrypt.source.network");
    }

    @Override
    public Component title() {
        return Component.translatable("gui.dn.decrypt.source.network.title");
    }

    /** 本次挑战的种子（= 密码派生种子）。 */
    public long seed() {
        return seed;
    }

    /** 本次挑战的密码（服务端指定或按种子派生）。 */
    public String password() {
        return password;
    }

    /** 自动破解毫秒数（0 表示关闭）。 */
    public int autoCrackMs() {
        return autoCrackMs;
    }

    /** 允许错误次数（0 表示不限制）。 */
    public int maxMisses() {
        return maxMisses;
    }

    /**
     * 按种子派生密码：与 {@code LocalDecryptPuzzleSource#create(long)} 完全同一算法
     * （{@code Random(seed)} 逐位 {@code nextInt(10)}），保证同 seed 同密码。
     *
     * @param seed   种子
     * @param digits 位数（内部夹到 1..{@link DecryptPuzzle#MAX_DIGITS}）
     */
    public static String derivePassword(long seed, int digits) {
        int count = Math.max(1, Math.min(DecryptPuzzle.MAX_DIGITS, digits));
        Random random = new Random(seed);
        StringBuilder password = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            password.append((char) ('0' + random.nextInt(10)));
        }
        return password.toString();
    }

    // ------------------------------------------------------------------ 解析

    /** 解析密码：优先 JSON 明文，否则按种子派生。 */
    private static String parsePassword(long seed, String challengeJson) {
        JsonObject root = ChallengeJson.parse(challengeJson);
        JsonObject cfg = ChallengeJson.optObject(root, "settings", root);
        String explicit = ChallengeJson.optFirstString(cfg, null, "password", "decrypt_password");
        if (explicit == null) {
            explicit = ChallengeJson.optFirstString(root, null, "password", "decrypt_password");
        }
        if (explicit != null && !explicit.isBlank()) {
            return explicit;
        }
        return derivePassword(seed, ChallengeJson.optInt(cfg, "digits", DEFAULT_DIGITS));
    }

    /** 解析自动破解时长：auto_crack_ms → auto_crack_seconds → 默认 60 秒。 */
    private static int parseAutoCrackMs(String challengeJson) {
        JsonObject root = ChallengeJson.parse(challengeJson);
        JsonObject cfg = ChallengeJson.optObject(root, "settings", root);
        return ChallengeJson.durationMs(cfg, "auto_crack_ms", "auto_crack_seconds", DEFAULT_AUTO_CRACK_MS);
    }

    /** 解析允许错误次数（0 = 不限制）。 */
    private static int parseMaxMisses(String challengeJson) {
        JsonObject root = ChallengeJson.parse(challengeJson);
        JsonObject cfg = ChallengeJson.optObject(root, "settings", root);
        return Math.max(0, ChallengeJson.optInt(cfg, "max_misses", 0));
    }
}
