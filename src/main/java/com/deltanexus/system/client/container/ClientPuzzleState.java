package com.deltanexus.system.client.container;

/**
 * 客户端解谜容器状态（0.6.0Beta / W5）。
 *
 * <p>服务端通过 {@code S2CPuzzleChallengePacket} 下发一次解谜挑战（类型 / 种子 / 挑战参数 JSON / 会话 token），
 * 客户端据此打开对应的解谜界面；解出后把 token 与答案回传给服务端校验。</p>
 *
 * <p><b>本类是 Lead 预建的并行开发契约骨架</b>：W5-C（服务端会话与协议包）只调用
 * {@link #setChallenge(int, long, String, String)} / {@link #setFailure(String, int)}；
 * W5-D（客户端界面接线）通过 {@link #setListener(ChallengeListener)} 注册监听并读取状态。
 * 既有公开签名不可修改，只能新增。</p>
 */
public final class ClientPuzzleState {

    /** 解谜类型：电脑解密（与 {@code PuzzleContainerConfig.PuzzleKind.COMPUTER_DECRYPT.ordinal()} 对齐）。 */
    public static final int KIND_COMPUTER_DECRYPT = 0;
    /** 解谜类型：保险箱密码锁（与 {@code PuzzleContainerConfig.PuzzleKind.SAFE_LOCK.ordinal()} 对齐）。 */
    public static final int KIND_SAFE_LOCK = 1;

    /**
     * 挑战监听器：由客户端界面层注册，收到挑战时打开屏幕、收到失败时提示原因。
     */
    public interface ChallengeListener {
        /**
         * 收到新的解谜挑战。
         *
         * @param kind          解谜类型（{@link #KIND_COMPUTER_DECRYPT} / {@link #KIND_SAFE_LOCK}）
         * @param seed          谜题种子（同种子必须生成同一谜题）
         * @param challengeJson 挑战参数 JSON（可为空串）
         * @param token         会话 token，解出后随答案回传
         */
        void onChallenge(int kind, long seed, String challengeJson, String token);

        /**
         * 本次尝试失败。
         *
         * @param reasonKey    失败原因语言键
         * @param attemptsLeft 剩余尝试次数（&lt;=0 表示进入锁定）
         */
        void onFailure(String reasonKey, int attemptsLeft);
    }

    private static ChallengeListener listener;

    private static boolean hasChallenge;
    private static int kind = KIND_SAFE_LOCK;
    private static long seed;
    private static String challengeJson = "";
    private static String token = "";

    private static String lastFailureKey = "";
    private static int lastAttemptsLeft = -1;

    private ClientPuzzleState() {
    }

    /** 注册挑战监听器（客户端初始化时调用一次；重复注册以最后一次为准）。 */
    public static void setListener(ChallengeListener newListener) {
        listener = newListener;
    }

    /** 协议包入口：记录一次挑战，并通知监听器。 */
    public static void setChallenge(int challengeKind, long challengeSeed, String json, String sessionToken) {
        kind = challengeKind;
        seed = challengeSeed;
        challengeJson = json == null ? "" : json;
        token = sessionToken == null ? "" : sessionToken;
        hasChallenge = true;
        ChallengeListener current = listener;
        if (current != null) {
            current.onChallenge(kind, seed, challengeJson, token);
        }
    }

    /** 协议包入口：记录失败原因，并通知监听器。 */
    public static void setFailure(String reasonKey, int attemptsLeft) {
        lastFailureKey = reasonKey == null ? "" : reasonKey;
        lastAttemptsLeft = attemptsLeft;
        ChallengeListener current = listener;
        if (current != null) {
            current.onFailure(lastFailureKey, lastAttemptsLeft);
        }
    }

    /** 是否存在待处理的挑战。 */
    public static boolean hasChallenge() {
        return hasChallenge;
    }

    /** 当前挑战的类型。 */
    public static int kind() {
        return kind;
    }

    /** 当前挑战的种子。 */
    public static long seed() {
        return seed;
    }

    /** 当前挑战的参数 JSON（可能为空串，不会是 null）。 */
    public static String challengeJson() {
        return challengeJson;
    }

    /** 当前挑战的会话 token（可能为空串，不会是 null）。 */
    public static String token() {
        return token;
    }

    /** 最近一次失败原因语言键（无失败时为空串）。 */
    public static String lastFailureKey() {
        return lastFailureKey;
    }

    /** 最近一次失败后的剩余尝试次数（-1 表示未知）。 */
    public static int lastAttemptsLeft() {
        return lastAttemptsLeft;
    }

    /** 清空挑战与失败状态（关闭界面、断线、容器关闭时调用）。 */
    public static void clear() {
        hasChallenge = false;
        seed = 0L;
        challengeJson = "";
        token = "";
        lastFailureKey = "";
        lastAttemptsLeft = -1;
    }
}
