package com.deltanexus.system.client.container;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.decrypt.DecryptBoard;
import com.deltanexus.system.client.decrypt.DecryptPuzzle;
import com.deltanexus.system.client.gui.ComputerDecryptScreen;
import com.deltanexus.system.client.gui.SafeLockScreen;
import com.deltanexus.system.client.lock.LockBoard;
import com.deltanexus.system.client.lock.LockPuzzle;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SPuzzleSolvedPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 客户端解谜屏幕的接线层（0.6.0Beta / W5-D）。
 *
 * <p>做三件事：</p>
 * <ol>
 *   <li>{@link #register()}：向 {@link ClientPuzzleState} 注册挑战监听器，收到挑战就打开对应的
 *       网络谜题屏（保险箱密码锁 / 电脑解密），并把失败原因显示给玩家；</li>
 *   <li>收到挑战时自动打开屏幕：屏幕类型由 {@link ClientPuzzleState#kind()} 决定；</li>
 *   <li>解出检测：挑战屏幕本身没有「解出回调」（{@code SafeLockScreen}/{@code ComputerDecryptScreen}
 *       都只在内部 {@code board} 里推进状态），所以这里用 tick 轮询屏幕的 phase，
 *       一旦判定通过就回传 {@code C2SPuzzleSolvedPacket} 让服务端校验。</li>
 * </ol>
 *
 * <p><b>答案口径</b>：锁 = 各列 {@code puzzle.requiredText(i)} 按列序拼接；解密 = {@code puzzle.password()}。
 * 期望盘面按「挑战种子 + 参数 JSON」用同一套工厂重建并缓存，token 变化时失效重算——
 * 玩家解出的盘面与回传的答案因此总是同一次挑战的。</p>
 *
 * <p>接线方式（由 Lead 在 {@code ClientEvents} 里加一行）：
 * {@code ClientPuzzleScreens.register();}，位置放在静态初始化或 {@code onClientTick} 之前的任意一次
 * 客户端初始化处即可（本类自带 {@code @Mod.EventBusSubscriber} 的 tick 接收器，不需要额外注册事件总线）。</p>
 */
public final class ClientPuzzleScreens {

    /** 已上报过答案的挑战 token（防重复发包；服务端换 token 即重试，会自动重置）。 */
    private static String reportedToken = "";
    /** 期望盘面缓存的 token。 */
    private static String cachedToken = "";
    private static LockPuzzle cachedLockPuzzle;
    private static DecryptPuzzle cachedDecryptPuzzle;
    private static boolean registered;

    private ClientPuzzleScreens() {
    }

    /**
     * 注册挑战监听器（幂等：重复调用只覆盖同一个监听器引用，不会叠加）。
     *
     * <p>由 {@code ClientEvents} 在客户端初始化时调用一次即可。</p>
     */
    public static void register() {
        ClientPuzzleState.setListener(new Listener());
        registered = true;
    }

    /** 是否已注册（供调试/测试查询，不参与游戏逻辑）。 */
    public static boolean isRegistered() {
        return registered;
    }

    /** 收到挑战：按类型打开对应网络谜题屏。 */
    private static void onChallenge(int kind, long seed, String challengeJson, String token) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        String json = challengeJson == null ? "" : challengeJson;
        mc.execute(() -> {
            reportedToken = "";
            cachedToken = "";
            cachedLockPuzzle = null;
            cachedDecryptPuzzle = null;
            if (kind == ClientPuzzleState.KIND_SAFE_LOCK) {
                SafeLockScreen.open(new NetworkLockPuzzleSource(seed, json));
            } else if (kind == ClientPuzzleState.KIND_COMPUTER_DECRYPT) {
                ComputerDecryptScreen.open(new NetworkDecryptPuzzleSource(seed, json));
            } else {
                DeltaNexus.LOGGER.warn("[DN-Puzzle] 未知挑战类型 kind={}，忽略", kind);
            }
        });
    }

    /** 校验失败：把原因显示给玩家；次数用尽时关闭谜题屏。 */
    private static void onFailure(String reasonKey, int attemptsLeft) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        mc.execute(() -> {
            if (mc.player != null && reasonKey != null && !reasonKey.isEmpty()) {
                Component reason = Component.translatable(reasonKey);
                Component message = attemptsLeft > 0
                        ? Component.translatable("msg.dn.puzzle.failed_left", reason, attemptsLeft)
                        : Component.translatable("msg.dn.puzzle.failed_lock", reason);
                mc.player.displayClientMessage(message, false);
            }
            if (attemptsLeft <= 0 && (mc.screen instanceof SafeLockScreen
                    || mc.screen instanceof ComputerDecryptScreen)) {
                mc.setScreen(null);
            }
        });
    }

    /**
     * 期望锁盘面：按当前挑战 token 缓存，token 变化时重建。
     *
     * <p>重建用与服务端相同的 {@link com.deltanexus.system.client.lock.LockPuzzleFactory} 与种子，
     * 因此拼出来的答案与服务端 {@code PuzzleVerifier} 校验的答案同源。</p>
     */
    private static LockPuzzle expectedLockPuzzle() {
        String token = ClientPuzzleState.token();
        if (cachedLockPuzzle == null || !token.equals(cachedToken)) {
            cachedToken = token;
            cachedDecryptPuzzle = null;
            cachedLockPuzzle = new NetworkLockPuzzleSource(ClientPuzzleState.seed(),
                    ClientPuzzleState.challengeJson()).create(ClientPuzzleState.seed());
        }
        return cachedLockPuzzle;
    }

    /** 期望解密谜题：与 {@link #expectedLockPuzzle()} 同理，但按解密类型重建。 */
    private static DecryptPuzzle expectedDecryptPuzzle() {
        String token = ClientPuzzleState.token();
        if (cachedDecryptPuzzle == null || !token.equals(cachedToken)) {
            cachedToken = token;
            cachedLockPuzzle = null;
            cachedDecryptPuzzle = new NetworkDecryptPuzzleSource(ClientPuzzleState.seed(),
                    ClientPuzzleState.challengeJson()).create(ClientPuzzleState.seed());
        }
        return cachedDecryptPuzzle;
    }

    /**
     * 把解出的答案回传给服务端（token 去重，同一挑战只发一次）。
     *
     * @param token  本次挑战 token
     * @param answer 答案（锁=各列拼接，解密=密码）
     */
    private static void reportSolved(String token, String answer) {
        if (token == null || token.isEmpty() || token.equals(reportedToken)) {
            return;
        }
        reportedToken = token;
        PacketHandler.sendToServer(new C2SPuzzleSolvedPacket(token, answer == null ? "" : answer));
    }

    /** 挑战监听器实现：转交给上面的静态逻辑。 */
    private static final class Listener implements ClientPuzzleState.ChallengeListener {
        @Override
        public void onChallenge(int kind, long seed, String challengeJson, String token) {
            ClientPuzzleScreens.onChallenge(kind, seed, challengeJson, token);
        }

        @Override
        public void onFailure(String reasonKey, int attemptsLeft) {
            ClientPuzzleScreens.onFailure(reasonKey, attemptsLeft);
        }
    }

    /**
     * tick 轮询器：挑战屏没有解出回调，这里读屏幕上的 {@code board().phase()} 判定通过后回传答案。
     *
     * <p>用嵌套 {@code @Mod.EventBusSubscriber} 是本仓库既有写法（{@code DnContainerScreen.Opener}），
     * 不额外注册事件总线，避免与 Lead 的 {@code ClientEvents} 抢初始化顺序。</p>
     */
    @Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT)
    public static final class Ticker {

        private Ticker() {
        }

        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) {
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.screen == null || !ClientPuzzleState.hasChallenge()) {
                return;
            }
            String token = ClientPuzzleState.token();
            if (token.isEmpty() || token.equals(reportedToken)) {
                return;
            }
            if (mc.screen instanceof SafeLockScreen lockScreen
                    && ClientPuzzleState.kind() == ClientPuzzleState.KIND_SAFE_LOCK) {
                detectLockSolved(lockScreen, token);
            } else if (mc.screen instanceof ComputerDecryptScreen decryptScreen
                    && ClientPuzzleState.kind() == ClientPuzzleState.KIND_COMPUTER_DECRYPT) {
                detectDecryptSolved(decryptScreen, token);
            }
        }

        /** 锁：{@code Phase.OPENED} 即全部列锁定成功，答案 = 各列正确文字拼接。 */
        private static void detectLockSolved(SafeLockScreen screen, String token) {
            LockBoard board = screen.board();
            if (board == null || board.phase() != LockBoard.Phase.OPENED) {
                return;
            }
            LockPuzzle puzzle = board.puzzle();
            if (puzzle == null) {
                puzzle = expectedLockPuzzle();
            }
            if (puzzle == null) {
                return;
            }
            StringBuilder answer = new StringBuilder(puzzle.columnCount());
            for (int column = 0; column < puzzle.columnCount(); column++) {
                answer.append(puzzle.requiredText(column));
            }
            reportSolved(token, answer.toString());
        }

        /** 解密：{@code CRACKED} 或 {@code AUTO_CRACKED} 都算通过，答案 = 密码本身。 */
        private static void detectDecryptSolved(ComputerDecryptScreen screen, String token) {
            DecryptBoard board = screen.board();
            if (board == null) {
                return;
            }
            DecryptBoard.Phase phase = board.phase();
            if (phase != DecryptBoard.Phase.CRACKED && phase != DecryptBoard.Phase.AUTO_CRACKED) {
                return;
            }
            DecryptPuzzle puzzle = board.puzzle();
            if (puzzle == null) {
                puzzle = expectedDecryptPuzzle();
            }
            if (puzzle == null) {
                return;
            }
            reportSolved(token, puzzle.password());
        }
    }
}
