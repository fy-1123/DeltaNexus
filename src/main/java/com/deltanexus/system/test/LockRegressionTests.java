package com.deltanexus.system.test;

import com.deltanexus.system.client.lock.LockBoard;
import com.deltanexus.system.client.lock.LockPuzzle;
import com.deltanexus.system.client.lock.LockPuzzleFactory;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 保险箱密码锁内核回归测试（0.6.0Beta）。
 *
 * <p>只在 GameTestServer（{@code gradlew runGameTestServer}）执行，全部针对<b>纯逻辑</b>：
 * 环形窗口的双射性、判定（命中 / 误按 / 完美）、失误上限、固定列冻结、工厂生成、
 * 配置夹取与盘面校验。</p>
 *
 * <p><b>刻意不引用任何 {@code Screen} / 客户端类</b>：{@code LockBoard} 一族位于
 * {@code client.lock} 包下，但本身零 Minecraft 依赖，所以能在专用服务端上直接加载。
 * 一旦有人往这些类里塞进渲染或 {@code Minecraft} 引用，这里会第一时间炸出来。</p>
 */
public class LockRegressionTests {

    /** 由 {@code DeltaNexus} 构造器调用。 */
    public static void register() {
        GameTestRegistry.register(LockRegressionTests.class);
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /** 默认演示盘面（5 列 × 6 行，密码 DELTA），固定 seed 以保证可复现。 */
    private static LockPuzzle demo() {
        return LockPuzzleFactory.build(
                LockPuzzleFactory.DEFAULT_PASSWORD, LockPuzzleFactory.Settings.defaults(), 20240601L);
    }

    /** 构造一份只改动关键旋钮的配置，其余取默认：判定窗口 0.5 行、无按错冷却、关闭自动解锁。 */
    private static LockPuzzleFactory.Settings cfg(int columns, int rows, LockPuzzle.HintMode hint,
                                                  double speed, double gain, double tolerance, int maxMisses) {
        return cfgEx(columns, rows, hint, speed, gain, tolerance, 0.5, maxMisses, 0, 0);
    }

    /** 全旋钮版本：判定窗口 / 失误上限 / 按错冷却 / 自动解锁计时都可指定。 */
    private static LockPuzzleFactory.Settings cfgEx(int columns, int rows, LockPuzzle.HintMode hint,
                                                    double speed, double gain, double tolerance, double hitWindow,
                                                    int maxMisses, int cooldownMs, int autoUnlockMs) {
        return new LockPuzzleFactory.Settings(
                columns, rows, 2, hint, speed, gain, tolerance, hitWindow,
                maxMisses, cooldownMs, autoUnlockMs, LockPuzzleFactory.DEFAULT_ALPHABET);
    }

    /**
     * 以 1 毫秒步长推进，直到第 {@code column} 列的正确文字压在锁定线上。
     *
     * @return 消耗的毫秒数；60 秒内没等到返回 {@code -1}
     */
    private static long advanceOntoBand(LockBoard board, int column) {
        for (long t = 0; t < 60_000L; t++) {
            if (board.textOnBand(column).equals(board.puzzle().requiredText(column))) {
                return t;
            }
            board.advance(1.0);
        }
        return -1L;
    }

    /** 自左向右依次在锁定线上按下，返回按键历史。 */
    private static List<LockBoard.Hit> playAll(LockBoard board) {
        List<LockBoard.Hit> log = new ArrayList<>();
        for (int c = 0; c < board.puzzle().columnCount(); c++) {
            advanceOntoBand(board, c);
            log.add(board.press(0.0));
        }
        return log;
    }

    // ------------------------------------------------------------------
    // 环形窗口
    // ------------------------------------------------------------------

    /**
     * 环形长度 == 窗口高度，因此任意时刻每列每条候选都恰好可见一次。
     * 这是「按锁定线上显示的文字判定」能成立的前提。
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_band_window_is_bijection(GameTestHelper helper) {
        LockPuzzle puzzle = demo();
        LockBoard board = new LockBoard(puzzle, 7L);
        // 推进到非整数相位：验证「最近取整」不会让两条候选抢同一行。
        board.advance(317.0);

        for (int c = 0; c < puzzle.columnCount(); c++) {
            Set<String> visible = new HashSet<>();
            for (int row = 0; row < puzzle.rows(); row++) {
                visible.add(board.candidateAt(c, row));
            }
            if (visible.size() != puzzle.rows()) {
                helper.fail("第 " + c + " 列窗口内候选重复：可见 " + visible.size() + " 条，应为 " + puzzle.rows());
                return;
            }
            if (!visible.equals(new HashSet<>(puzzle.columns().get(c).candidates()))) {
                helper.fail("第 " + c + " 列窗口内容与环上候选集合不一致：" + visible);
                return;
            }
        }
        helper.succeed();
    }

    /** 开局不能让正确文字恰好压在锁定线上，否则玩家零操作白得一列。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_never_starts_solved(GameTestHelper helper) {
        LockPuzzle puzzle = demo();
        for (long seed = 0L; seed < 64L; seed++) {
            LockBoard board = new LockBoard(puzzle, seed);
            for (int c = 0; c < puzzle.columnCount(); c++) {
                if (board.textOnBand(c).equals(puzzle.requiredText(c))) {
                    helper.fail("seed=" + seed + " 开局第 " + c + " 列的正确文字已压在锁定线上");
                    return;
                }
            }
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 判定
    // ------------------------------------------------------------------

    /** 正确文字在锁定线上时按下：判对、固定本列、游标右移、不记失误。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_press_on_band_hits(GameTestHelper helper) {
        LockPuzzle puzzle = demo();
        LockBoard board = new LockBoard(puzzle, 42L);
        long waited = advanceOntoBand(board, 0);
        if (waited < 0L) {
            helper.fail("60 秒内第 0 列的正确文字没有经过锁定线（速度 " + puzzle.speedOf(0) + " 行/秒）");
            return;
        }

        LockBoard.Hit hit = board.press(0.0);
        if (hit == null || hit == LockBoard.Hit.WRONG) {
            helper.fail("等待 " + waited + "ms 后正确文字已在锁定线上，按下却判为 " + hit);
            return;
        }
        if (!board.isLocked(0)) {
            helper.fail("命中后第 0 列应被固定");
            return;
        }
        if (board.lockedCount() != 1 || board.activeColumn() != 1) {
            helper.fail("命中后应固定 1 列并把游标右移到 1，实际 固定=" + board.lockedCount()
                    + " 游标=" + board.activeColumn());
            return;
        }
        if (board.missCount() != 0) {
            helper.fail("命中不应记失误，实际 " + board.missCount());
            return;
        }
        if (board.phase() != LockBoard.Phase.RUNNING) {
            helper.fail("还有 4 列未固定，状态应为 RUNNING，实际 " + board.phase());
            return;
        }
        helper.succeed();
    }

    /** 误按：记一次失误、本列不固定、游标不动，且本列继续滚动（惩罚就是再等一圈）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_press_off_band_misses(GameTestHelper helper) {
        LockPuzzle puzzle = demo();
        LockBoard board = new LockBoard(puzzle, 11L);

        LockBoard.Hit hit = board.press();
        if (hit != LockBoard.Hit.WRONG) {
            helper.fail("开局正确文字不在锁定线上，按下应判 WRONG，实际 " + hit);
            return;
        }
        if (board.missCount() != 1 || !board.wasMissed(0)) {
            helper.fail("误按后应记 1 次失误并标记第 0 列，实际 失误=" + board.missCount());
            return;
        }
        if (board.isLocked(0) || board.lockedCount() != 0 || board.activeColumn() != 0) {
            helper.fail("误按不应固定任何列、游标不应移动，实际 游标=" + board.activeColumn());
            return;
        }
        double before = board.scroll(0);
        board.advance(500.0);
        if (board.scroll(0) == before) {
            helper.fail("误按后本列应继续滚动");
            return;
        }
        helper.succeed();
    }

    /** 五列依次固定后开锁；开锁后按下返回 null。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_full_sequence_opens(GameTestHelper helper) {
        LockBoard board = new LockBoard(demo(), 2024L);
        LockPuzzle puzzle = board.puzzle();

        for (int c = 0; c < puzzle.columnCount(); c++) {
            if (advanceOntoBand(board, c) < 0L) {
                helper.fail("第 " + c + " 列 60 秒内等不到正确文字（速度 " + puzzle.speedOf(c) + " 行/秒）");
                return;
            }
            if (board.activeColumn() != c) {
                helper.fail("处理第 " + c + " 列时游标应在 " + c + "，实际 " + board.activeColumn());
                return;
            }
            LockBoard.Hit hit = board.press(0.0);
            if (hit == null || hit == LockBoard.Hit.WRONG) {
                helper.fail("第 " + c + " 列在锁定线上按下却判为 " + hit);
                return;
            }
        }

        if (board.phase() != LockBoard.Phase.OPENED) {
            helper.fail("五列全部固定后应开锁，实际 " + board.phase());
            return;
        }
        if (board.lockedCount() != puzzle.columnCount()) {
            helper.fail("已固定列数应为 " + puzzle.columnCount() + "，实际 " + board.lockedCount());
            return;
        }
        if (board.press() != null) {
            helper.fail("开锁后按下应返回 null");
            return;
        }
        if (board.msSinceLastHit() != Long.MAX_VALUE) {
            helper.fail("结束后 msSinceLastHit 应返回 MAX_VALUE");
            return;
        }
        helper.succeed();
    }

    /** 失误上限耗尽 → FAILED，此后时间与输入都不再推进。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_max_misses_fails(GameTestHelper helper) {
        LockBoard board = new LockBoard(
                LockPuzzleFactory.build("CAT", cfg(3, 6, LockPuzzle.HintMode.ACTIVE, 2.2, 0.15, 0.28, 2), 99L), 5L);

        if (board.press() != LockBoard.Hit.WRONG) {
            helper.fail("开局按下应判 WRONG");
            return;
        }
        if (board.phase() != LockBoard.Phase.RUNNING) {
            helper.fail("上限为 2 时第 1 次失误不应直接失败，实际 " + board.phase());
            return;
        }
        if (board.press() != LockBoard.Hit.WRONG) {
            helper.fail("第 2 次按下应判 WRONG");
            return;
        }
        if (board.phase() != LockBoard.Phase.FAILED) {
            helper.fail("达到失误上限后应进入 FAILED，实际 " + board.phase());
            return;
        }
        if (board.press() != null) {
            helper.fail("FAILED 后按下应返回 null");
            return;
        }
        double frozen = board.scroll(0);
        long elapsed = board.elapsedMs();
        board.advance(1000.0);
        if (board.scroll(0) != frozen || board.elapsedMs() != elapsed) {
            helper.fail("FAILED 后时间与滚动都不应再推进");
            return;
        }
        helper.succeed();
    }

    /** 固定后的列必须冻结；未固定的列继续滚动。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_locked_columns_freeze(GameTestHelper helper) {        LockBoard board = new LockBoard(demo(), 21L);
        if (advanceOntoBand(board, 0) < 0L) {
            helper.fail("第 0 列等不到正确文字");
            return;
        }
        if (board.press(0.0) == LockBoard.Hit.WRONG) {
            helper.fail("锁定线上按下不应判错");
            return;
        }
        double lockedScroll = board.scroll(0);
        double freeScroll = board.scroll(1);
        board.advance(700.0);
        if (board.scroll(0) != lockedScroll) {
            helper.fail("已固定的第 0 列不应继续滚动");
            return;
        }
        if (board.scroll(1) == freeScroll) {
            helper.fail("未固定的第 1 列应继续滚动");
            return;
        }
        helper.succeed();
    }

    /** 容差决定 GOOD/PERFECT：容差覆盖残差时必为 PERFECT，容差 0 时按实际残差判定。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_tolerance_drives_perfect(GameTestHelper helper) {
        // 锁定线上那条候选的残差恒 ≤ 0.5 行，所以容差 0.5 必然 PERFECT。
        LockBoard loose = new LockBoard(LockPuzzleFactory.build(
                "Q", cfg(1, 6, LockPuzzle.HintMode.ACTIVE, 2.2, 0.0, 0.5, 0), 4L), 4L);
        if (advanceOntoBand(loose, 0) < 0L) {
            helper.fail("宽松容差盘面等不到正确文字");
            return;
        }
        LockBoard.Hit looseHit = loose.press(0.0);
        if (looseHit != LockBoard.Hit.PERFECT) {
            helper.fail("容差 0.5 行时应判 PERFECT，实际 " + looseHit);
            return;
        }

        LockBoard strict = new LockBoard(LockPuzzleFactory.build(
                "Q", cfg(1, 6, LockPuzzle.HintMode.ACTIVE, 2.2, 0.0, 0.0, 0), 4L), 4L);
        if (advanceOntoBand(strict, 0) < 0L) {
            helper.fail("零容差盘面等不到正确文字");
            return;
        }
        int correctIndex = strict.puzzle().columns().get(0).correctIndex();
        double residual = strict.distanceToBand(0, correctIndex);
        LockBoard.Hit expect = residual <= 0.0 ? LockBoard.Hit.PERFECT : LockBoard.Hit.GOOD;
        LockBoard.Hit strictHit = strict.press(0.0);
        if (strictHit != expect) {
            helper.fail("容差 0 时残差 " + residual + " 行应判 " + expect + "，实际 " + strictHit);
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 盘面生成
    // ------------------------------------------------------------------

    /** 密码按列落到各列的目标文字上，且每列候选互不相同、数量等于行数。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_factory_password_columns(GameTestHelper helper) {
        LockPuzzle puzzle = LockPuzzleFactory.build("DELTA", LockPuzzleFactory.Settings.defaults(), 1L);
        if (puzzle.columnCount() != 5 || puzzle.rows() != 6) {
            helper.fail("默认盘面应为 5 列 × 6 行，实际 " + puzzle.columnCount() + " × " + puzzle.rows());
            return;
        }
        String expected = "DELTA";
        for (int i = 0; i < puzzle.columnCount(); i++) {
            LockPuzzle.Column column = puzzle.columns().get(i);
            String want = String.valueOf(expected.charAt(i));
            if (!puzzle.requiredText(i).equals(want)) {
                helper.fail("第 " + i + " 列目标应为 " + want + "，实际 " + puzzle.requiredText(i));
                return;
            }
            if (column.size() != puzzle.rows()) {
                helper.fail("第 " + i + " 列候选数应为 " + puzzle.rows() + "，实际 " + column.size());
                return;
            }
            if (!column.candidates().get(column.correctIndex()).equals(column.correct())) {
                helper.fail("第 " + i + " 列 correctIndex 指向的文字不是目标文字");
                return;
            }
            if (new HashSet<>(column.candidates()).size() != puzzle.rows()) {
                helper.fail("第 " + i + " 列候选应互不相同：" + column.candidates());
                return;
            }
        }
        helper.succeed();
    }

    /** 短密码用字符集补齐、超长密码截断、小写归一为大写、空白被忽略。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_factory_pads_and_truncates(GameTestHelper helper) {
        LockPuzzle shortPw = LockPuzzleFactory.build("AB", LockPuzzleFactory.Settings.defaults(), 3L);
        if (!shortPw.requiredText(0).equals("A") || !shortPw.requiredText(1).equals("B")) {
            helper.fail("短密码前两列应原样保留，实际 " + shortPw.requiredText(0) + shortPw.requiredText(1));
            return;
        }
        for (int i = 2; i < shortPw.columnCount(); i++) {
            if (!LockPuzzleFactory.DEFAULT_ALPHABET.contains(shortPw.requiredText(i))) {
                helper.fail("不足的列应从字符集补齐，第 " + i + " 列实际 " + shortPw.requiredText(i));
                return;
            }
        }

        LockPuzzle longPw = LockPuzzleFactory.build("ABCDEFGH", LockPuzzleFactory.Settings.defaults(), 3L);
        if (longPw.columnCount() != 5 || !longPw.requiredText(4).equals("E")) {
            helper.fail("超长密码应截断到列数（第 5 列应为 E），实际 " + longPw.requiredText(4));
            return;
        }

        LockPuzzle lower = LockPuzzleFactory.build(" d e l t a ", LockPuzzleFactory.Settings.defaults(), 3L);
        for (int i = 0; i < lower.columnCount(); i++) {
            if (!lower.requiredText(i).equals(String.valueOf("DELTA".charAt(i)))) {
                helper.fail("小写与空白应被归一，第 " + i + " 列实际 " + lower.requiredText(i));
                return;
            }
        }
        helper.succeed();
    }

    /** 同 seed 盘面完全一致；不同 seed 目标文字不变、干扰顺序变化。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_factory_is_reproducible(GameTestHelper helper) {
        LockPuzzle a = LockPuzzleFactory.build("DELTA", LockPuzzleFactory.Settings.defaults(), 777L);
        LockPuzzle b = LockPuzzleFactory.build("DELTA", LockPuzzleFactory.Settings.defaults(), 777L);
        LockPuzzle c = LockPuzzleFactory.build("DELTA", LockPuzzleFactory.Settings.defaults(), 778L);

        boolean anyDifferent = false;
        for (int i = 0; i < a.columnCount(); i++) {
            LockPuzzle.Column ca = a.columns().get(i);
            LockPuzzle.Column cb = b.columns().get(i);
            if (!ca.candidates().equals(cb.candidates()) || ca.correctIndex() != cb.correctIndex()) {
                helper.fail("同 seed 第 " + i + " 列应完全一致");
                return;
            }
            LockPuzzle.Column cc = c.columns().get(i);
            if (!cc.candidates().equals(ca.candidates())) {
                anyDifferent = true;
            }
            if (!c.requiredText(i).equals(a.requiredText(i))) {
                helper.fail("目标文字不应随 seed 变化，第 " + i + " 列 "
                        + a.requiredText(i) + " vs " + c.requiredText(i));
                return;
            }
        }
        if (!anyDifferent) {
            helper.fail("不同 seed 应至少有一列的干扰顺序不同");
            return;
        }
        helper.succeed();
    }

    /** 手改坏的配置一律夹到安全区间，不抛异常。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_settings_are_clamped(GameTestHelper helper) {
        LockPuzzleFactory.Settings bad = new LockPuzzleFactory.Settings(
                0, 1, 99, null, Double.NaN, -50.0, 5.0, 5.0, -3, -1, -1, "A");
        LockPuzzleFactory.Settings safe = bad.sanitized();

        if (safe.columns() != 1 || safe.rows() != 2 || safe.targetRow() != 1) {
            helper.fail("列数/行数/锁定行应夹到 1/2/1，实际 " + safe.columns() + "/" + safe.rows() + "/" + safe.targetRow());
            return;
        }
        if (safe.hint() != LockPuzzle.HintMode.ACTIVE) {
            helper.fail("hint 为 null 应回退 ACTIVE，实际 " + safe.hint());
            return;
        }
        if (safe.rowsPerSecond() != 2.2) {
            helper.fail("NaN 速度应回退默认 2.2，实际 " + safe.rowsPerSecond());
            return;
        }
        if (safe.speedGainPerColumn() != -0.9) {
            helper.fail("速度增幅应夹到 -0.9，实际 " + safe.speedGainPerColumn());
            return;
        }
        if (safe.perfectToleranceRows() != 0.5) {
            helper.fail("容差应夹到 0.5，实际 " + safe.perfectToleranceRows());
            return;
        }
        if (safe.hitWindowRows() != 0.5) {
            helper.fail("判定窗口应夹到 0.5，实际 " + safe.hitWindowRows());
            return;
        }
        if (safe.maxMisses() != 0) {
            helper.fail("负数失误上限应夹到 0，实际 " + safe.maxMisses());
            return;
        }
        if (safe.missCooldownMs() != 0) {
            helper.fail("负数冷却应夹到 0（=不冷却），实际 " + safe.missCooldownMs());
            return;
        }
        if (safe.autoUnlockMs() != 0) {
            helper.fail("负数自动解锁计时应夹到 0（=关闭），实际 " + safe.autoUnlockMs());
            return;
        }
        if (!safe.alphabet().equals(LockPuzzleFactory.DEFAULT_ALPHABET)) {
            helper.fail("字符集不足以撑起行数时应回退默认集，实际 " + safe.alphabet());
            return;
        }

        LockPuzzle built = LockPuzzleFactory.build("Z", safe, 1L);
        if (built.columnCount() != 1 || !built.requiredText(0).equals("Z")) {
            helper.fail("夹取后的配置应能正常建盘，实际 " + built.columnCount() + " 列 / " + built.requiredText(0));
            return;
        }
        helper.succeed();
    }

    /** 记录级校验：空列、下标越界、候选数与行数不符都要立刻拒绝；锁定行越界则夹回。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_puzzle_validation(GameTestHelper helper) {
        if (!rejected(helper, () -> new LockPuzzle.Column(List.of(), 0), "空候选列")) {
            return;
        }
        if (!rejected(helper, () -> new LockPuzzle.Column(List.of("A", "B"), 5), "correctIndex 越界")) {
            return;
        }
        LockPuzzle.Column two = new LockPuzzle.Column(List.of("A", "B"), 1);
        if (!rejected(helper, () -> new LockPuzzle("t", 3, 0, LockPuzzle.HintMode.ACTIVE, 1.0, 0.0, 0.2, 0.5, 0, 0, 0, List.of(two)),
                "列候选数与 rows 不符")) {
            return;
        }
        LockPuzzle.Column one = new LockPuzzle.Column(List.of("A"), 0);
        if (!rejected(helper, () -> new LockPuzzle("t", 1, 0, LockPuzzle.HintMode.ACTIVE, 1.0, 0.0, 0.2, 0.5, 0, 0, 0, List.of(one)),
                "rows < 2")) {
            return;
        }
        if (!rejected(helper, () -> new LockPuzzle("t", 4, 0, LockPuzzle.HintMode.ACTIVE, 1.0, 0.0, 0.2, 0.5, 0, 0, 0, List.of()),
                "零列盘面")) {
            return;
        }

        LockPuzzle.Column four = new LockPuzzle.Column(List.of("A", "B", "C", "D"), 2);
        LockPuzzle clamped = new LockPuzzle("t", 4, 99, LockPuzzle.HintMode.ACTIVE, 1.0, 0.0, 0.2, 0.5, 0, 0, 0, List.of(four));
        if (clamped.targetRow() != 3) {
            helper.fail("锁定行越界应夹回 rows-1=3，实际 " + clamped.targetRow());
            return;
        }
        helper.succeed();
    }

    /** 断言某个构造动作被拒绝（抛 IllegalArgumentException）。 */
    private static boolean rejected(GameTestHelper helper, Runnable action, String what) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return true;
        }
        helper.fail(what + " 应当抛 IllegalArgumentException，实际构造成功");
        return false;
    }

    // ------------------------------------------------------------------
    // 速度 / 提示 / 时间
    // ------------------------------------------------------------------

    /** 速度随列递增；负增幅时递减但不会低于下限；提示模式只影响可见性。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_speed_and_hint(GameTestHelper helper) {
        LockPuzzle puzzle = LockPuzzleFactory.build("DELTA", LockPuzzleFactory.Settings.defaults(), 1L);
        if (puzzle.speedOf(0) != puzzle.rowsPerSecond()) {
            helper.fail("第 0 列速度应等于基准速度，实际 " + puzzle.speedOf(0));
            return;
        }
        for (int i = 1; i < puzzle.columnCount(); i++) {
            if (puzzle.speedOf(i) <= puzzle.speedOf(i - 1)) {
                helper.fail("正增幅下速度应逐列递增，第 " + i + " 列 " + puzzle.speedOf(i)
                        + " 未大于 " + puzzle.speedOf(i - 1));
                return;
            }
        }

        LockPuzzle slow = LockPuzzleFactory.build(
                "DELTA", cfg(5, 6, LockPuzzle.HintMode.ACTIVE, 2.2, -5.0, 0.28, 0), 1L);
        if (slow.speedOf(4) > slow.speedOf(0)) {
            helper.fail("负增幅应越靠右越慢，实际 " + slow.speedOf(4) + " > " + slow.speedOf(0));
            return;
        }
        for (int i = 0; i < slow.columnCount(); i++) {
            if (slow.speedOf(i) < 0.05) {
                helper.fail("速度不得低于 0.05，第 " + i + " 列实际 " + slow.speedOf(i));
                return;
            }
        }

        LockPuzzle none = LockPuzzleFactory.build(
                "DELTA", cfg(5, 6, LockPuzzle.HintMode.NONE, 2.2, 0.15, 0.28, 0), 1L);
        LockPuzzle all = LockPuzzleFactory.build(
                "DELTA", cfg(5, 6, LockPuzzle.HintMode.ALL, 2.2, 0.15, 0.28, 0), 1L);
        for (int c = 0; c < 5; c++) {
            if (none.showsHintFor(c, 2)) {
                helper.fail("NONE 不应显示任何列的提示，第 " + c + " 列显示");
                return;
            }
            if (!all.showsHintFor(c, 2)) {
                helper.fail("ALL 应显示所有列的提示，第 " + c + " 列未显示");
                return;
            }
            if (puzzle.showsHintFor(c, 2) != (c == 2)) {
                helper.fail("ACTIVE 只应显示当前列（2），第 " + c + " 列判定为 " + puzzle.showsHintFor(c, 2));
                return;
            }
        }

        if (LockPuzzle.HintMode.parse("none") != LockPuzzle.HintMode.NONE
                || LockPuzzle.HintMode.parse("HIDDEN") != LockPuzzle.HintMode.NONE
                || LockPuzzle.HintMode.parse("all") != LockPuzzle.HintMode.ALL
                || LockPuzzle.HintMode.parse("随便") != LockPuzzle.HintMode.ACTIVE
                || LockPuzzle.HintMode.parse(null) != LockPuzzle.HintMode.ACTIVE) {
            helper.fail("HintMode.parse 的宽容解析结果不符合预期");
            return;
        }
        helper.succeed();
    }

    /** 时间推进的守卫：非正 / 非有限 dt 被忽略；elapsedMs 与 msSinceLastHit 同步。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_advance_guards(GameTestHelper helper) {
        LockBoard board = new LockBoard(demo(), 2L);
        if (board.msSinceLastHit() != Long.MAX_VALUE) {
            helper.fail("从未按下时 msSinceLastHit 应为 MAX_VALUE，实际 " + board.msSinceLastHit());
            return;
        }
        board.advance(100.0);
        if (board.elapsedMs() != 100L) {
            helper.fail("推进 100ms 后 elapsedMs 应为 100，实际 " + board.elapsedMs());
            return;
        }

        double scroll = board.scroll(0);
        board.advance(-5.0);
        board.advance(Double.NaN);
        board.advance(0.0);
        if (board.elapsedMs() != 100L || board.scroll(0) != scroll) {
            helper.fail("非正或非有限的 dt 应被忽略，实际 elapsed=" + board.elapsedMs());
            return;
        }

        board.press();
        if (board.msSinceLastHit() != 0L) {
            helper.fail("刚按下时 msSinceLastHit 应为 0，实际 " + board.msSinceLastHit());
            return;
        }
        board.advance(250.0);
        if (board.msSinceLastHit() != 250L) {
            helper.fail("再推进 250ms 后 msSinceLastHit 应为 250，实际 " + board.msSinceLastHit());
            return;
        }
        // 这里只关心「按键被记录了一次、时间戳被重置」；推进 100ms 后正确文字可能刚好滑进锁定线，
        // 判定是 GOOD 还是 WRONG 取决于相位（WRONG 由 lock_press_off_band_misses 专门覆盖）。
        if (board.lastHit() == null || board.history().size() != 1) {
            helper.fail("按键历史应记录 1 次判定，实际 " + board.history());
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 几何
    // ------------------------------------------------------------------

    /** 环形取模与渲染插值：插值位置必须等于 tick 边界位置外推 50ms×partialTick。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_wrap_and_interpolation(GameTestHelper helper) {
        if (LockBoard.wrap(-1.0, 6) != 5.0 || LockBoard.wrap(6.0, 6) != 0.0 || LockBoard.wrap(2.5, 6) != 2.5) {
            helper.fail("wrap 基本用例失败：" + LockBoard.wrap(-1.0, 6) + " / "
                    + LockBoard.wrap(6.0, 6) + " / " + LockBoard.wrap(2.5, 6));
            return;
        }
        double far = LockBoard.wrap(-13.25, 6);
        if (far < 0.0 || far >= 6.0) {
            helper.fail("wrap 应恒落在 [0, rows)，实际 " + far);
            return;
        }

        LockBoard board = new LockBoard(demo(), 8L);
        double base = board.scroll(0);
        double speed = board.puzzle().speedOf(0);
        double expected = LockBoard.wrap(base + speed * 25.0 / 1000.0, board.puzzle().rows());
        if (Math.abs(board.renderScroll(0, 0.5) - expected) > 1e-9) {
            helper.fail("partialTick=0.5 的插值位置应为 " + expected + "，实际 " + board.renderScroll(0, 0.5));
            return;
        }
        if (board.renderScroll(0, 0.0) != base) {
            helper.fail("partialTick=0 的插值位置应等于 tick 边界位置");
            return;
        }

        if (advanceOntoBand(board, 0) < 0L) {
            helper.fail("第 0 列等不到正确文字");
            return;
        }
        if (board.press(0.0) == LockBoard.Hit.WRONG) {
            helper.fail("锁定线上按下不应判错");
            return;
        }
        double locked = board.scroll(0);
        if (board.renderScroll(0, 0.9) != locked) {
            helper.fail("已固定的列不应参与插值，实际 " + board.renderScroll(0, 0.9));
            return;
        }
        helper.succeed();
    }

    /** 同 seed 下，同一串操作必然得到同一结果（重放确定性）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_replay_is_deterministic(GameTestHelper helper) {
        LockPuzzle puzzle = demo();
        LockBoard first = new LockBoard(puzzle, 31337L);
        LockBoard second = new LockBoard(puzzle, 31337L);

        List<LockBoard.Hit> a = playAll(first);
        List<LockBoard.Hit> b = playAll(second);
        if (!a.equals(b)) {
            helper.fail("同 seed 重放应得到同一按键历史：" + a + " vs " + b);
            return;
        }
        if (first.elapsedMs() != second.elapsedMs()) {
            helper.fail("同 seed 重放应得到同一耗时：" + first.elapsedMs() + " vs " + second.elapsedMs());
            return;
        }
        for (int c = 0; c < puzzle.columnCount(); c++) {
            if (first.scroll(c) != second.scroll(c)) {
                helper.fail("同 seed 重放应得到同一相位，第 " + c + " 列 "
                        + first.scroll(c) + " vs " + second.scroll(c));
                return;
            }
        }
        if (first.phase() != LockBoard.Phase.OPENED || a.size() != puzzle.columnCount()) {
            helper.fail("重放序列应把全部列固定并开锁，实际 " + a);
            return;
        }

        // replay(seed) 必须等价于在同一 seed 上直接 new 一盘。
        LockBoard fresh = new LockBoard(puzzle, 31337L);
        LockBoard replayed = first.replay(31337L);
        if (replayed.scroll(0) != fresh.scroll(0)) {
            helper.fail("replay(seed) 应重置回该 seed 的初始相位，实际 "
                    + replayed.scroll(0) + " vs " + fresh.scroll(0));
            return;
        }
        if (replayed.elapsedMs() != 0L || replayed.lockedCount() != 0
                || replayed.phase() != LockBoard.Phase.RUNNING) {
            helper.fail("replay 后应回到全新一盘的状态");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 0.6.0Beta 改进项：按错冷却 / 自动解锁 / 判定窗口
    // ------------------------------------------------------------------

    /** 按错后的冷却：冷却期间按键被吞（返回 null），到点后恢复判定。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_miss_cooldown_swallows_presses(GameTestHelper helper) {
        LockBoard board = new LockBoard(LockPuzzleFactory.build(
                "Q", cfgEx(1, 6, LockPuzzle.HintMode.ACTIVE, 2.2, 0.0, 0.28, 0.5, 0, 1000, 0), 4L), 4L);

        if (board.press() != LockBoard.Hit.WRONG) {
            helper.fail("开局正确文字不在锁定线上，按下应判 WRONG");
            return;
        }
        if (!board.isCoolingDown() || board.cooldownRemainingMs() != 1000L) {
            helper.fail("按错后应立刻进入 1000ms 冷却，实际 冷却中=" + board.isCoolingDown()
                    + " 剩余=" + board.cooldownRemainingMs());
            return;
        }
        if (board.press() != null) {
            helper.fail("冷却期间按下应被吞掉（返回 null）");
            return;
        }
        if (board.missCount() != 1 || board.history().size() != 1) {
            helper.fail("被吞掉的按键不应记入失误与历史，实际 失误=" + board.missCount()
                    + " 历史=" + board.history());
            return;
        }

        board.advance(999.0);
        if (!board.isCoolingDown()) {
            helper.fail("冷却 999ms 时仍应处于冷却中，实际剩余 " + board.cooldownRemainingMs());
            return;
        }
        if (board.press() != null) {
            helper.fail("冷却未满时按下应被吞掉");
            return;
        }
        board.advance(1.0);
        if (board.isCoolingDown() || board.cooldownRemainingMs() != 0L) {
            helper.fail("满 1000ms 后应解除冷却，实际剩余 " + board.cooldownRemainingMs());
            return;
        }
        if (board.press() == null) {
            helper.fail("冷却解除后按下应回到正常判定");
            return;
        }
        helper.succeed();
    }

    /** 自动解锁：与手动开锁并行的计时器，到点自行开锁；{@code 0} = 关闭。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_auto_unlock_opens_on_deadline(GameTestHelper helper) {
        LockPuzzle puzzle = LockPuzzleFactory.build(
                "Q", cfgEx(1, 6, LockPuzzle.HintMode.ACTIVE, 2.2, 0.0, 0.28, 0.5, 0, 0, 5000), 4L);
        if (!puzzle.autoUnlockEnabled() || puzzle.autoUnlockMs() != 5000) {
            helper.fail("autoUnlockMs=5000 应视为启用，实际 " + puzzle.autoUnlockMs());
            return;
        }
        LockBoard board = new LockBoard(puzzle, 4L);
        if (board.autoUnlockProgress() != 0.0 || board.autoUnlockRemainingMs() != 5000L) {
            helper.fail("开局自动解锁进度应为 0 / 剩余 5000ms，实际 "
                    + board.autoUnlockProgress() + " / " + board.autoUnlockRemainingMs());
            return;
        }

        board.advance(2500.0);
        if (Math.abs(board.autoUnlockProgress() - 0.5) > 1e-9 || board.autoUnlockRemainingMs() != 2500L) {
            helper.fail("半程进度应为 0.5 / 剩余 2500ms，实际 "
                    + board.autoUnlockProgress() + " / " + board.autoUnlockRemainingMs());
            return;
        }
        board.advance(2499.0);
        if (board.phase() != LockBoard.Phase.RUNNING || board.isAutoUnlocked()) {
            helper.fail("差 1ms 到点不应自动开锁，实际 " + board.phase());
            return;
        }
        board.advance(1.0);
        if (board.phase() != LockBoard.Phase.OPENED || !board.isAutoUnlocked()) {
            helper.fail("到点应自动开锁并标记为自动解锁，实际 " + board.phase() + " / " + board.isAutoUnlocked());
            return;
        }
        if (board.autoUnlockProgress() != 1.0 || board.autoUnlockRemainingMs() != 0L) {
            helper.fail("开锁后进度应为 1 / 剩余 0，实际 "
                    + board.autoUnlockProgress() + " / " + board.autoUnlockRemainingMs());
            return;
        }
        if (board.press() != null) {
            helper.fail("自动开锁后按下应返回 null");
            return;
        }

        LockBoard off = new LockBoard(LockPuzzleFactory.build(
                "Q", cfgEx(1, 6, LockPuzzle.HintMode.ACTIVE, 2.2, 0.0, 0.28, 0.5, 0, 0, 0), 4L), 4L);
        if (off.puzzle().autoUnlockEnabled() || off.autoUnlockProgress() != 0.0) {
            helper.fail("autoUnlockMs=0 应关闭自动解锁，实际 " + off.puzzle().autoUnlockMs());
            return;
        }
        off.advance(60_000.0);
        if (off.phase() != LockBoard.Phase.RUNNING || off.autoUnlockProgress() != 0.0) {
            helper.fail("关闭自动解锁后推进 60 秒也不应开锁，实际 " + off.phase());
            return;
        }
        helper.succeed();
    }

    /** 判定范围可调：窗口 0.05 行时「只是靠近」锁定线也判 WRONG；同一相位窗口 0.5 行时判对。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lock_hit_window_is_adjustable(GameTestHelper helper) {
        LockBoard strict = new LockBoard(LockPuzzleFactory.build(
                "Q", cfgEx(1, 6, LockPuzzle.HintMode.ACTIVE, 2.2, 0.0, 0.02, 0.05, 0, 0, 0), 4L), 4L);
        LockBoard loose = new LockBoard(LockPuzzleFactory.build(
                "Q", cfgEx(1, 6, LockPuzzle.HintMode.ACTIVE, 2.2, 0.0, 0.02, 0.5, 0, 0, 0), 4L), 4L);

        String required = strict.puzzle().requiredText(0);
        int correctIndex = strict.puzzle().columns().get(0).correctIndex();
        double residual = -1.0;
        for (long t = 0; t < 60_000L; t++) {
            // 找一帧：正确文字是离锁定线最近的那条，但残差已经超出 0.05 行的窗口
            if (strict.textOnBand(0).equals(required)) {
                double d = strict.distanceToBand(0, correctIndex);
                if (d > 0.15) {
                    residual = d;
                    break;
                }
            }
            strict.advance(1.0);
            loose.advance(1.0);
        }
        if (residual < 0.0) {
            helper.fail("60 秒内没等到「正确文字最近但残差 > 0.15 行」的相位");
            return;
        }
        if (!loose.textOnBand(0).equals(required)) {
            helper.fail("同 seed 的两个盘面相位应完全一致");
            return;
        }

        if (strict.press(0.0) != LockBoard.Hit.WRONG) {
            helper.fail("窗口 0.05 行、残差 " + residual + " 行时应判 WRONG");
            return;
        }
        if (strict.lockedCount() != 0 || strict.missCount() != 1) {
            helper.fail("窗口外按下不应固定列，实际 固定=" + strict.lockedCount()
                    + " 失误=" + strict.missCount());
            return;
        }

        LockBoard.Hit looseHit = loose.press(0.0);
        if (looseHit == null || looseHit == LockBoard.Hit.WRONG) {
            helper.fail("窗口 0.5 行时同一残差 " + residual + " 行应判 GOOD/PERFECT，实际 " + looseHit);
            return;
        }
        if (loose.lockedCount() != 1) {
            helper.fail("宽松窗口下应固定该列，实际 " + loose.lockedCount());
            return;
        }
        helper.succeed();
    }
}
