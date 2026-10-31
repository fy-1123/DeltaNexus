package com.deltanexus.system.client.decrypt;

/**
 * 电脑解密的盘面（0.6.0Beta）。
 *
 * <p>玩法（按用户 0.6.0Beta 需求）：界面上显示一串<b>摩斯电码</b>，它就是真密码；
 * 左侧常驻 0-9 的摩斯对照表，玩家查表把摩斯解成数字，用右侧数字键盘逐位输入。</p>
 *
 * <p>纯数据、零 Minecraft 依赖：判定逻辑因此能在专用服务端上的 GameTest 里直接跑
 * （客户端 Screen 类不能进专用服务端的类加载）。</p>
 *
 * @param id           盘面标识（多套盘面/存档时区分用）
 * @param password     明文密码，只允许 0-9；长度即密码位数
 * @param autoCrackMs  自动破解毫秒数：与手动输入<b>并行</b>计时，到点即自动解开；0 = 关闭
 * @param maxMisses    失误上限；0 = 不限（按错的效果始终是「已输入的位清零重来」）
 */
public record DecryptPuzzle(String id, String password, int autoCrackMs, int maxMisses) {

    /** 位数上限：再多右侧输入格和摩斯串都放不下。 */
    public static final int MAX_DIGITS = 12;

    /** 数字 0-9 的标准摩斯码（{@code '.'} = 短、{@code '-'} = 长），下标即数字。 */
    private static final String[] MORSE = {
            "-----", ".----", "..---", "...--", "....-",
            ".....", "-....", "--...", "---..", "----."
    };

    public DecryptPuzzle {
        String clean = password == null ? "" : password.replaceAll("[^0-9]", "");
        if (clean.isEmpty()) {
            clean = "0";
        }
        if (clean.length() > MAX_DIGITS) {
            clean = clean.substring(0, MAX_DIGITS);
        }
        password = clean;
        id = id == null || id.isBlank() ? "decrypt" : id;
        autoCrackMs = Math.max(0, Math.min(3_600_000, autoCrackMs));
        maxMisses = Math.max(0, maxMisses);
    }

    /** 密码位数。 */
    public int length() {
        return password.length();
    }

    /** 第 {@code index} 位密码数字（{@code '0'}..{@code '9'}）。 */
    public char digitAt(int index) {
        return password.charAt(index);
    }

    /** 自动破解是否开启。 */
    public boolean autoCrackEnabled() {
        return autoCrackMs > 0;
    }

    /** 第 {@code index} 位密码的摩斯码（已把 {@code '.'} 换成更好认的 {@code '·'}）。 */
    public String morseOf(int index) {
        return morseOfDigit(password.charAt(index) - '0');
    }

    /** 整串密码的摩斯显示，每位之间用空格分开。 */
    public String morse() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < password.length(); i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(morseOf(i));
        }
        return sb.toString();
    }

    /** 数字 {@code digit}（0-9）的摩斯显示；越界返回空串。 */
    public static String morseOfDigit(int digit) {
        if (digit < 0 || digit >= MORSE.length) {
            return "";
        }
        return display(MORSE[digit]);
    }

    /** 把标准摩斯码里的 {@code '.'} 换成界面用的 {@code '·'}。 */
    public static String display(String raw) {
        return raw == null ? "" : raw.replace('.', '·');
    }
}
