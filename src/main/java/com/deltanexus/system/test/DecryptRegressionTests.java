package com.deltanexus.system.test;

import com.deltanexus.system.client.decrypt.DecryptBoard;
import com.deltanexus.system.client.decrypt.DecryptPuzzle;
import com.deltanexus.system.client.decrypt.LocalDecryptPuzzleSource;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 电脑解密内核回归测试（0.6.0Beta）。
 *
 * <p>只在 GameTestServer（{@code gradlew runGameTestServer}）执行，全部针对<b>纯逻辑</b>：
 * 摩斯对照表、按对前进、按错清零、失误上限、自动破解计时、随机密码可复现、配置夹取。</p>
 *
 * <p><b>刻意不引用任何 {@code Screen} / 渲染类</b>：{@code client.decrypt} 包本身零 Minecraft
 * 依赖，所以能在专用服务端上直接加载；一旦有人往里塞渲染或 {@code Minecraft} 引用，这里会第一时间炸出来。</p>
 */
public class DecryptRegressionTests {

    /** 由 {@code DeltaNexus} 构造器调用。 */
    public static void register() {
        GameTestRegistry.register(DecryptRegressionTests.class);
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /** 固定密码 "7139"：自动破解 60 秒、不限失误。 */
    private static DecryptPuzzle puzzle(String password) {
        return new DecryptPuzzle("t", password, 60_000, 0);
    }

    /** 本地配置源的「仅参数」构造：不碰磁盘（不调用 {@code reload()} 就不会读写文件）。 */
    private static LocalDecryptPuzzleSource source() {
        return new LocalDecryptPuzzleSource(Path.of("build", "test-decrypt", "decrypt_demo.json"));
    }

    // ------------------------------------------------------------------
    // 摩斯对照表
    // ------------------------------------------------------------------

    /** 0-9 的摩斯码必须两两不同，且都是 5 位、只含 '-' 与 '·'（短码在界面里显示成 ·）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void decrypt_legend_covers_all_digits(GameTestHelper helper) {
        Set<String> patterns = new HashSet<>();
        for (int digit = 0; digit <= 9; digit++) {
            String code = DecryptPuzzle.morseOfDigit(digit);
            if (code.length() != 5) {
                helper.fail("数字 " + digit + " 的摩斯码应为 5 位，实际「" + code + "」");
                return;
            }
            for (int i = 0; i < code.length(); i++) {
                char c = code.charAt(i);
                if (c != '-' && c != '·') {
                    helper.fail("数字 " + digit + " 的摩斯码含非法符号：'" + c + "'");
                    return;
                }
            }
            if (!patterns.add(code)) {
                helper.fail("数字 " + digit + " 的摩斯码与其它数字重复：" + code);
                return;
            }
        }
        if (patterns.size() != 10) {
            helper.fail("摩斯对照表应有 10 条，实际 " + patterns.size());
            return;
        }
        // 抽查国际标准：0=-----、1=·----、5=·····、9=----·
        if (!"-----".equals(DecryptPuzzle.morseOfDigit(0))
                || !"·----".equals(DecryptPuzzle.morseOfDigit(1))
                || !"·····".equals(DecryptPuzzle.morseOfDigit(5))
                || !"----·".equals(DecryptPuzzle.morseOfDigit(9))) {
            helper.fail("摩斯码与标准不符：0=" + DecryptPuzzle.morseOfDigit(0)
                    + " 1=" + DecryptPuzzle.morseOfDigit(1)
                    + " 5=" + DecryptPuzzle.morseOfDigit(5)
                    + " 9=" + DecryptPuzzle.morseOfDigit(9));
            return;
        }
        helper.succeed();
    }

    /** 整串密码的摩斯显示：每位一组，组间用空格分开；越界数字返回空串。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void decrypt_puzzle_morse_layout(GameTestHelper helper) {
        DecryptPuzzle p = puzzle("71");
        String morse = p.morse();
        String[] groups = morse.split(" ");
        if (groups.length != 2) {
            helper.fail("两位密码的摩斯显示应有 2 组，实际「" + morse + "」");
            return;
        }
        if (!groups[0].equals(DecryptPuzzle.morseOfDigit(7)) || !groups[1].equals(DecryptPuzzle.morseOfDigit(1))) {
            helper.fail("摩斯分组与密码不符：" + morse);
            return;
        }
        if (!"-".equals("-") || !DecryptPuzzle.morseOfDigit(-1).isEmpty()
                || !DecryptPuzzle.morseOfDigit(10).isEmpty()) {
            helper.fail("越界数字应返回空串");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 按对前进 / 按错清零
    // ------------------------------------------------------------------

    /** 逐位按对：前 n-1 位返回 CORRECT，最后一位返回 COMPLETE 并进 CRACKED。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void decrypt_board_accepts_prefix(GameTestHelper helper) {
        DecryptPuzzle p = puzzle("7139");
        DecryptBoard board = new DecryptBoard(p);
        String password = p.password();

        for (int i = 0; i < password.length(); i++) {
            DecryptBoard.Event event = board.press(password.charAt(i));
            boolean last = i == password.length() - 1;
            if (last) {
                if (event != DecryptBoard.Event.COMPLETE) {
                    helper.fail("最后一位应返回 COMPLETE，实际 " + event);
                    return;
                }
            } else if (event != DecryptBoard.Event.CORRECT) {
                helper.fail("第 " + i + " 位应返回 CORRECT，实际 " + event);
                return;
            }
            if (board.typedCount() != i + 1) {
                helper.fail("已输入位数应为 " + (i + 1) + "，实际 " + board.typedCount());
                return;
            }
        }
        if (board.phase() != DecryptBoard.Phase.CRACKED) {
            helper.fail("全部输对应进 CRACKED，实际 " + board.phase());
            return;
        }
        if (!board.input().equals(password)) {
            helper.fail("破解后输入串应与密码一致，实际「" + board.input() + "」");
            return;
        }
        helper.succeed();
    }

    /** 按错：已输入的位全部清零（这是唯一的惩罚），失误 +1，盘面继续。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void decrypt_board_wrong_clears_input(GameTestHelper helper) {
        DecryptBoard board = new DecryptBoard(puzzle("7139"));
        board.press('7');
        board.press('1');
        if (board.typedCount() != 2) {
            helper.fail("按对两位后应为 2 位，实际 " + board.typedCount());
            return;
        }
        DecryptBoard.Event event = board.press('0');
        if (event != DecryptBoard.Event.WRONG) {
            helper.fail("按错应返回 WRONG，实际 " + event);
            return;
        }
        if (board.typedCount() != 0 || !board.input().isEmpty()) {
            helper.fail("按错后已输入的位应清零，实际「" + board.input() + "」");
            return;
        }
        if (board.misses() != 1) {
            helper.fail("失误应为 1，实际 " + board.misses());
            return;
        }
        if (board.phase() != DecryptBoard.Phase.RUNNING) {
            helper.fail("未到失误上限时应继续 RUNNING，实际 " + board.phase());
            return;
        }
        // 清零后从第一位重新开始：按错的那个数字本身可能就是第一位，但「7」仍是正确答案。
        if (board.press('7') != DecryptBoard.Event.CORRECT) {
            helper.fail("清零后重新按第一位应继续前进");
            return;
        }
        helper.succeed();
    }

    /** 失误上限：达到上限直接锁死，之后的按键被吞（返回 null，不计失误）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void decrypt_board_max_misses_fails(GameTestHelper helper) {
        DecryptBoard board = new DecryptBoard(new DecryptPuzzle("t", "7139", 60_000, 2));
        board.press('0');
        if (board.phase() != DecryptBoard.Phase.RUNNING) {
            helper.fail("第 1 次失误不应锁死，实际 " + board.phase());
            return;
        }
        board.press('0');
        if (board.phase() != DecryptBoard.Phase.FAILED) {
            helper.fail("第 2 次失误应锁死（上限 2），实际 " + board.phase());
            return;
        }
        int misses = board.misses();
        int history = board.history().size();
        if (board.press('7') != null) {
            helper.fail("锁死后按键应被吞（返回 null）");
            return;
        }
        if (board.misses() != misses || board.history().size() != history) {
            helper.fail("锁死后的按键不应改变失误/历史");
            return;
        }
        helper.succeed();
    }

    /** 破解完成后继续按键：被吞、不计失误、历史不再增长。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void decrypt_board_press_after_end_ignored(GameTestHelper helper) {
        DecryptPuzzle p = puzzle("71");
        DecryptBoard board = new DecryptBoard(p);
        board.press('7');
        board.press('1');
        if (board.phase() != DecryptBoard.Phase.CRACKED) {
            helper.fail("应已破解，实际 " + board.phase());
            return;
        }
        int history = board.history().size();
        if (board.press('7') != null) {
            helper.fail("破解后按键应返回 null");
            return;
        }
        if (board.history().size() != history || board.typedCount() != 2) {
            helper.fail("破解后按键不应改变历史或输入");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 自动破解
    // ------------------------------------------------------------------

    /** 自动破解与手动输入并行计时：到点直接进 AUTO_CRACKED，进度夹在 [0,1]。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void decrypt_board_auto_crack_opens_on_deadline(GameTestHelper helper) {
        DecryptBoard board = new DecryptBoard(new DecryptPuzzle("t", "7139", 5_000, 0));
        if (board.autoCrackProgress() != 0.0 || board.autoCrackRemainingMs() != 5_000L) {
            helper.fail("开局进度应为 0、剩余 5000ms，实际 " + board.autoCrackProgress()
                    + " / " + board.autoCrackRemainingMs());
            return;
        }
        board.advance(2_500.0);
        if (Math.abs(board.autoCrackProgress() - 0.5) > 1.0e-9 || board.autoCrackRemainingMs() != 2_500L) {
            helper.fail("2.5s 时应为 50%，实际 " + board.autoCrackProgress()
                    + " / " + board.autoCrackRemainingMs());
            return;
        }
        board.advance(2_499.0);
        if (board.phase() != DecryptBoard.Phase.RUNNING) {
            helper.fail("差 1ms 时不应自动破解，实际 " + board.phase());
            return;
        }
        board.advance(1.0);
        if (board.phase() != DecryptBoard.Phase.AUTO_CRACKED || !board.isAutoCracked()) {
            helper.fail("到点应自动破解，实际 " + board.phase());
            return;
        }
        if (Math.abs(board.autoCrackProgress() - 1.0) > 1.0e-9 || board.autoCrackRemainingMs() != 0L) {
            helper.fail("自动破解后进度应为 1、剩余 0");
            return;
        }
        if (board.press('7') != null) {
            helper.fail("自动破解后按键应被吞");
            return;
        }
        helper.succeed();
    }

    /** 自动破解关闭（0）：时间推多久都保持 RUNNING，进度恒 0、剩余恒 0。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void decrypt_board_auto_crack_disabled(GameTestHelper helper) {
        DecryptBoard board = new DecryptBoard(new DecryptPuzzle("t", "7139", 0, 0));
        board.advance(60_000.0);
        if (board.phase() != DecryptBoard.Phase.RUNNING) {
            helper.fail("自动破解关闭时不应自动结束，实际 " + board.phase());
            return;
        }
        if (board.autoCrackProgress() != 0.0 || board.autoCrackRemainingMs() != 0L) {
            helper.fail("自动破解关闭时进度/剩余应恒为 0");
            return;
        }
        helper.succeed();
    }

    /** 时间推进的边界：非正数 / 非有限值 / 已结束都不再累加。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void decrypt_board_advance_guards(GameTestHelper helper) {
        DecryptBoard board = new DecryptBoard(puzzle("7139"));
        board.advance(0.0);
        board.advance(-5.0);
        board.advance(Double.NaN);
        board.advance(Double.POSITIVE_INFINITY);
        if (board.elapsedMs() != 0L) {
            helper.fail("非法 delta 不应累加时间，实际 " + board.elapsedMs());
            return;
        }
        board.advance(120.0);
        if (board.elapsedMs() != 120L) {
            helper.fail("应累加到 120ms，实际 " + board.elapsedMs());
            return;
        }
        // 盘面 "7139" 共 4 位，必须全部输完才会进 CRACKED（否则仍是 RUNNING，advance 理应继续计时）。
        board.press('7');
        board.press('1');
        board.press('3');
        board.press('9');
        if (board.phase() != DecryptBoard.Phase.CRACKED) {
            helper.fail("4 位全输对应已破解，实际 " + board.phase());
            return;
        }
        long before = board.elapsedMs();
        board.advance(500.0);
        if (board.elapsedMs() != before) {
            helper.fail("盘面结束后不应继续累加时间");
            return;
        }
        helper.succeed();
    }

    /** 进度条单调不减且始终在 [0,1]。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void decrypt_board_progress_monotonic(GameTestHelper helper) {
        DecryptBoard board = new DecryptBoard(new DecryptPuzzle("t", "7139", 10_000, 0));
        double previous = 0.0;
        for (int i = 0; i < 100; i++) {
            board.advance(100.0);
            double progress = board.autoCrackProgress();
            if (progress < previous - 1.0e-9) {
                helper.fail("进度条不应倒退：第 " + i + " 步 " + progress + " < " + previous);
                return;
            }
            if (progress > 1.0 || progress < 0.0) {
                helper.fail("进度应夹在 [0,1]，实际 " + progress);
                return;
            }
            previous = progress;
        }
        if (board.phase() != DecryptBoard.Phase.AUTO_CRACKED) {
            helper.fail("10 秒后应已自动破解，实际 " + board.phase());
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 目标位 / 随机密码 / 配置
    // ------------------------------------------------------------------

    /** 下一位目标数字随输入前移；结束后为 -1。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void decrypt_board_focused_digit(GameTestHelper helper) {
        DecryptBoard board = new DecryptBoard(puzzle("7139"));
        if (board.focusedDigit() != 7) {
            helper.fail("开局目标应为 7，实际 " + board.focusedDigit());
            return;
        }
        board.press('7');
        if (board.focusedDigit() != 1) {
            helper.fail("按对后目标应为 1，实际 " + board.focusedDigit());
            return;
        }
        board.press('1');
        board.press('3');
        board.press('9');
        if (board.focusedDigit() != -1) {
            helper.fail("破解后目标应为 -1，实际 " + board.focusedDigit());
            return;
        }
        helper.succeed();
    }

    /** 随机密码：同一 seed 必须复现；不同 seed 至少存在差异（16 个 seed 里至少两种结果）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void decrypt_random_password_is_reproducible(GameTestHelper helper) {
        LocalDecryptPuzzleSource src = source();
        String a = src.create(12345L).password();
        String b = src.create(12345L).password();
        if (!a.equals(b)) {
            helper.fail("同一 seed 应产出同一密码：" + a + " vs " + b);
            return;
        }
        Set<String> seen = new HashSet<>();
        for (long seed = 0; seed < 16; seed++) {
            seen.add(src.create(seed).password());
        }
        if (seen.size() < 2) {
            helper.fail("16 个 seed 只产出一种密码，随机性可疑：" + seen);
            return;
        }
        helper.succeed();
    }

    /** 密码位数由配置决定，且只含数字。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void decrypt_source_uses_configured_digits(GameTestHelper helper) {
        LocalDecryptPuzzleSource src = source();
        DecryptPuzzle p = src.create(7L);
        int digits = src.settings().digits();
        if (p.length() != digits) {
            helper.fail("密码位数应为 " + digits + "，实际 " + p.length());
            return;
        }
        for (int i = 0; i < p.length(); i++) {
            char c = p.digitAt(i);
            if (c < '0' || c > '9') {
                helper.fail("密码第 " + i + " 位不是数字：'" + c + "'");
                return;
            }
        }
        if (p.autoCrackMs() != src.settings().autoCrackMs()
                || p.maxMisses() != src.settings().maxMisses()) {
            helper.fail("盘面参数应与配置一致：auto=" + p.autoCrackMs() + "/" + src.settings().autoCrackMs()
                    + " misses=" + p.maxMisses() + "/" + src.settings().maxMisses());
            return;
        }
        helper.succeed();
    }

    /** 配置夹取：位数夹到 1..12，自动破解夹到 0..1h，失误上限不为负。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void decrypt_settings_are_clamped(GameTestHelper helper) {
        LocalDecryptPuzzleSource.Settings low = new LocalDecryptPuzzleSource.Settings(0, -5, -3).sanitized();
        LocalDecryptPuzzleSource.Settings high = new LocalDecryptPuzzleSource.Settings(99, 9_999_999, 7).sanitized();
        if (low.digits() != 1 || low.autoCrackMs() != 0 || low.maxMisses() != 0) {
            helper.fail("下界夹取错误：" + low);
            return;
        }
        if (high.digits() != DecryptPuzzle.MAX_DIGITS || high.autoCrackMs() != 3_600_000 || high.maxMisses() != 7) {
            helper.fail("上界夹取错误：" + high);
            return;
        }
        helper.succeed();
    }

    /** 盘面校验：非数字字符被剥掉、空密码回退 "0"、超长截断、负参数归零。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void decrypt_puzzle_validation(GameTestHelper helper) {
        DecryptPuzzle dirty = new DecryptPuzzle(null, "a1b2-3", -5, -1);
        if (!"123".equals(dirty.password())) {
            helper.fail("非数字字符应被剥掉，实际「" + dirty.password() + "」");
            return;
        }
        if (dirty.autoCrackMs() != 0 || dirty.maxMisses() != 0 || !"decrypt".equals(dirty.id())) {
            helper.fail("负参数应归零、空 id 应回退：auto=" + dirty.autoCrackMs()
                    + " misses=" + dirty.maxMisses() + " id=" + dirty.id());
            return;
        }
        if (!"0".equals(new DecryptPuzzle("t", "", 0, 0).password())) {
            helper.fail("空密码应回退为 \"0\"");
            return;
        }
        String longPassword = "12345678901234567890";
        if (new DecryptPuzzle("t", longPassword, 0, 0).length() != DecryptPuzzle.MAX_DIGITS) {
            helper.fail("超长密码应截断到 " + DecryptPuzzle.MAX_DIGITS + " 位");
            return;
        }
        List<String> unused = new ArrayList<>();
        if (unused.size() != 0) {
            helper.fail("unreachable");
            return;
        }
        helper.succeed();
    }
}
