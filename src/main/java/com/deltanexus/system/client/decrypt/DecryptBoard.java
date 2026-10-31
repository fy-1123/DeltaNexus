package com.deltanexus.system.client.decrypt;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 电脑解密的玩法状态机（0.6.0Beta）。
 *
 * <p>规则（按用户 0.6.0Beta 需求）：</p>
 * <ul>
 *   <li>按对当前位置的数字 → 输入前进一位；</li>
 *   <li>按错 → <b>已输入的位清零重来</b>（这是唯一的惩罚，不做冷却）；</li>
 *   <li>自动破解计时与手动输入<b>并行</b>推进，到点直接判「已自动破解」；</li>
 *   <li>{@code maxMisses > 0} 时，误按次数达到上限判定终端锁死（失败）。</li>
 * </ul>
 *
 * <p>整个类零 Minecraft 依赖，只操作毫秒数，因此时间推进可以完全由测试驱动。</p>
 */
public final class DecryptBoard {

    /** 一盘的结果。 */
    public enum Phase {
        /** 进行中。 */
        RUNNING,
        /** 手动输对全部位。 */
        CRACKED,
        /** 自动破解计时到点。 */
        AUTO_CRACKED,
        /** 失误达到上限，终端锁死。 */
        FAILED
    }

    /** 一次按键的结果。 */
    public enum Event {
        /** 输入前进一位。 */
        CORRECT,
        /** 最后一位输对，破解完成。 */
        COMPLETE,
        /** 按错，已输入的位被清零。 */
        WRONG
    }

    private final DecryptPuzzle puzzle;

    private final StringBuilder input = new StringBuilder();
    private final List<Event> history = new ArrayList<>();

    private int misses;
    private long elapsedMs;
    private Phase phase = Phase.RUNNING;
    private Event lastEvent;
    private long lastEventAtMs = -1L;

    public DecryptBoard(DecryptPuzzle puzzle) {
        this.puzzle = Objects.requireNonNull(puzzle, "puzzle");
    }

    public DecryptPuzzle puzzle() {
        return puzzle;
    }

    public Phase phase() {
        return phase;
    }

    /** 当前已输入的数字串（按错后为空串）。 */
    public String input() {
        return input.toString();
    }

    /** 已输入位数。 */
    public int typedCount() {
        return input.length();
    }

    public int misses() {
        return misses;
    }

    public long elapsedMs() {
        return elapsedMs;
    }

    /** 最近一次按键结果；从未按过为 {@code null}。 */
    public Event lastEvent() {
        return lastEvent;
    }

    /** 最近一次按键时的已用时（毫秒）；从未按过为 -1。 */
    public long lastEventAtMs() {
        return lastEventAtMs;
    }

    public List<Event> history() {
        return List.copyOf(history);
    }

    /**
     * 推进时间：累加已用时，并检查自动破解是否到点。
     *
     * @param deltaMs 距上次推进的毫秒数；非正数/非有限值直接忽略
     */
    public void advance(double deltaMs) {
        if (phase != Phase.RUNNING || !Double.isFinite(deltaMs) || deltaMs <= 0.0) {
            return;
        }
        elapsedMs += Math.round(deltaMs);
        if (puzzle.autoCrackEnabled() && elapsedMs >= puzzle.autoCrackMs()) {
            phase = Phase.AUTO_CRACKED;
        }
    }

    /**
     * 按下一个数字。
     *
     * @param digit {@code '0'}..{@code '9'}
     * @return 按键结果；盘面已结束或不是数字字符时返回 {@code null}（按键被吞，不计失误）
     */
    public Event press(char digit) {
        if (phase != Phase.RUNNING || digit < '0' || digit > '9') {
            return null;
        }
        int index = input.length();
        if (digit == puzzle.digitAt(index)) {
            input.append(digit);
            if (input.length() >= puzzle.length()) {
                phase = Phase.CRACKED;
                record(Event.COMPLETE);
                return Event.COMPLETE;
            }
            record(Event.CORRECT);
            return Event.CORRECT;
        }
        input.setLength(0);
        misses++;
        if (puzzle.maxMisses() > 0 && misses >= puzzle.maxMisses()) {
            phase = Phase.FAILED;
        }
        record(Event.WRONG);
        return Event.WRONG;
    }

    /** 自动破解进度，恒在 [0, 1]；未开启自动破解时恒为 0。 */
    public double autoCrackProgress() {
        if (!puzzle.autoCrackEnabled()) {
            return 0.0;
        }
        double p = (double) elapsedMs / (double) puzzle.autoCrackMs();
        return Math.max(0.0, Math.min(1.0, p));
    }

    /** 距自动破解还剩多少毫秒；未开启时为 0。 */
    public long autoCrackRemainingMs() {
        if (!puzzle.autoCrackEnabled()) {
            return 0L;
        }
        return Math.max(0L, puzzle.autoCrackMs() - elapsedMs);
    }

    /** 是否由自动破解结束的（与手动破解区分文案）。 */
    public boolean isAutoCracked() {
        return phase == Phase.AUTO_CRACKED;
    }

    /** 下一位待解的目标数字；已结束时返回 -1。 */
    public int focusedDigit() {
        if (phase != Phase.RUNNING || input.length() >= puzzle.length()) {
            return -1;
        }
        return puzzle.digitAt(input.length()) - '0';
    }

    private void record(Event event) {
        lastEvent = event;
        lastEventAtMs = elapsedMs;
        history.add(event);
    }
}
