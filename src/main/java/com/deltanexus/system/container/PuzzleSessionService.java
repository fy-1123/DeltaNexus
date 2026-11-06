package com.deltanexus.system.container;

import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.match.worldrule.WorldRuleService;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.S2CPuzzleChallengePacket;
import com.deltanexus.system.network.packet.S2CPuzzleFailPacket;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;

import java.security.SecureRandom;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 解谜容器会话服务（0.6.0Beta W5-C，服务端权威）。
 *
 * <p>把「右键方块 → 下发挑战 → 客户端解谜 → 回传答案 → 校验 → 才开容器」这条链路收在一处：</p>
 * <ol>
 *     <li>{@link #open}：为玩家创建一次性会话（覆盖旧会话），把 {@code kind / seed / challengeJson / token}
 *         下发给客户端，并把同一份 seed + 参数写回方块实体（掉线重连后可用它复现同一道题）。</li>
 *     <li>{@link #solve}：按 {@code token → 过期 → 冷却 → 方块仍在 → 答案} 的顺序逐项校验；
 *         任何一步失败都只回 {@link S2CPuzzleFailPacket}，<b>绝不</b>打开菜单。</li>
 *     <li>{@link #fail}：统一的失败回执出口（次数用尽时进入配置的冷却）。</li>
 * </ol>
 *
 * <p><b>为什么 token 是必要的</b>：没有 token 的话，客户端可以对着任意方块无限重放「我解出来了」；
 * token 把「这一次挑战」与「这一次种子/参数」绑定，且一次性消费。</p>
 *
 * <p><b>会话状态全部在内存</b>：服务器重启即失效，这是有意的——解谜容器不是持久化玩法，
 * 重启后重新右键即换新题。方块里的 {@code seed/challengeJson} 只用于存档展示与掉线重连，
 * 校验仍以内存会话为准。</p>
 */
public final class PuzzleSessionService {

    /** 单次挑战的有效时长：超过这个时间回传答案一律判过期（防止挂机后回来慢慢试）。 */
    public static final long SESSION_TIMEOUT_MS = 60_000L;

    /** 失败原因：会话已过期。 */
    public static final String REASON_EXPIRED = "msg.dn.puzzle.fail.expired";
    /** 失败原因：token 不属于当前玩家 / 不是最近一次挑战。 */
    public static final String REASON_BAD_TOKEN = "msg.dn.puzzle.fail.bad_token";
    /** 失败原因：次数用尽，冷却中。 */
    public static final String REASON_LOCKED = "msg.dn.puzzle.fail.locked";
    /** 失败原因：答案不对（还剩次数）。 */
    public static final String REASON_WRONG = "msg.dn.puzzle.fail.wrong";
    /** 失败原因：方块已被破坏 / 不再是解谜容器。 */
    public static final String REASON_NOT_FOUND = "msg.dn.puzzle.fail.not_found";
    /** 失败原因：配置不可用（无解谜规格）。 */
    public static final String REASON_DISABLED = "msg.dn.puzzle.fail.disabled";

    /** 内部哨兵：配置 {@code attempts = 0} 表示不限失败次数，用负数标记，避免与「用尽」混淆。 */
    private static final int UNLIMITED_ATTEMPTS = -1;

    /** 当前在线玩家的会话表（uuid → 会话）。 */
    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();

    /**
     * 绑定容器（战利品容器，{@code open_mode = lock / decrypt}）的会话目标表（uuid → 目标）。
     *
     * <p>解谜容器方块有自己的方块实体存 {@code seed / challengeJson}；绑定容器没有，
     * 因此这里额外记住「这次挑战解的是哪个坐标、开哪个表、冷却多久」，
     * 让 {@link #solve} 能分辨该走哪条开门路径。</p>
     */
    private static final Map<UUID, LootTarget> LOOT_TARGETS = new ConcurrentHashMap<>();

    /** 种子/token 用密码学随机源，避免被客户端猜出下一次种子。 */
    private static final SecureRandom RANDOM = new SecureRandom();

    private PuzzleSessionService() {
    }

    /**
     * 解谜会话快照。
     *
     * @param playerId       发起挑战的玩家
     * @param pos            方块位置
     * @param kind           解谜类型
     * @param seed           谜题种子（已下发给客户端）
     * @param challengeJson  谜题参数 JSON（已下发给客户端）
     * @param token          一次性 token
     * @param createdAtMs    创建时刻（毫秒；过期判定用）
     * @param attemptsLeft   剩余尝试次数（负数为「不限次数」哨兵）
     * @param lockoutUntilMs 冷却结束时刻（毫秒；0 表示不在冷却）
     */
    public record Session(UUID playerId,
                          BlockPos pos,
                          PuzzleContainerConfig.PuzzleKind kind,
                          long seed,
                          String challengeJson,
                          String token,
                          long createdAtMs,
                          int attemptsLeft,
                          long lockoutUntilMs) {
    }

    /**
     * 绑定容器（{@code open_mode = lock / decrypt}）的会话目标。
     *
     * @param pos            被右键的绑定方块坐标
     * @param tableId        绑定的战利品表 id
     * @param lockoutSeconds 解错后的冷却秒数（0 = 不冷却）
     */
    public record LootTarget(BlockPos pos, String tableId, int lockoutSeconds) {
    }

    // ------------------------------------------------------------------
    // 会话生命周期
    // ------------------------------------------------------------------

    /**
     * 为绑定容器（战利品容器的 lock / decrypt 模式）开一次解谜挑战。
     *
     * <p>绑定容器没有解谜方块实体，seed / 参数不写回方块，只活在内存会话里；解对后由
     * {@link #solve} 走 {@code LootContainerEvents} 打开战利品容器。</p>
     *
     * @param player 触发方（null 直接忽略）
     * @param pos    被右键的绑定方块坐标（null 直接忽略）
     * @param kind   解谜类型（{@code SAFE_LOCK} 或 {@code COMPUTER_DECRYPT}）
     * @param tableId 绑定的战利品表 id（仅用于日志与解对后开门）
     * @param entry  解谜规格（通常由 {@link PuzzleContainerConfig#defaultEntry} 造）
     * @return 新会话；参数非法 / 世界规则关闭时返回 null
     */
    public static Session openForLoot(ServerPlayer player, BlockPos pos,
                                      PuzzleContainerConfig.PuzzleKind kind,
                                      String tableId, PuzzleContainerConfig.Entry entry) {
        if (player == null || pos == null || kind == null || entry == null) {
            return null;
        }
        if (!WorldRuleService.enabled(player.serverLevel(), WorldFeature.CONTAINER)) {
            fail(player, REASON_DISABLED, 0);
            return null;
        }
        long now = System.currentTimeMillis();
        UUID playerId = player.getUUID();
        Session previous = SESSIONS.get(playerId);
        if (previous != null && isLocked(previous.lockoutUntilMs(), now)) {
            fail(player, REASON_LOCKED, 0);
            return previous;
        }
        long seed = RANDOM.nextLong();
        String challengeJson = buildChallengeJson(seed, entry, kind);
        String token = UUID.randomUUID().toString();
        Session session = new Session(playerId, pos, kind, seed, challengeJson, token, now,
                attemptsOf(entry), 0L);
        SESSIONS.put(playerId, session);
        LOOT_TARGETS.put(playerId, new LootTarget(pos, tableId, entry.lockoutSeconds()));
        PacketHandler.sendToPlayer(player,
                new S2CPuzzleChallengePacket(kind.ordinal(), seed, challengeJson, token));
        return session;
    }

    /**
     * 查某玩家当前的绑定容器会话目标（调试/测试用）。
     *
     * @param playerId 玩家 uuid（null → null）
     * @return 目标；当前会话不是绑定容器时返回 {@code null}
     */
    @Nullable
    public static LootTarget lootTarget(UUID playerId) {
        return playerId == null ? null : LOOT_TARGETS.get(playerId);
    }

    /**
     * 校验并处理客户端上报的解出答案。
     *
     * <p>校验顺序：token 属于当前玩家 → 会话未过期 → 不在冷却 → 会话目标仍是同一个绑定容器 →
     * 答案与「同 seed + 同参数」重算结果一致。全部通过才打开战利品容器，并立即消费掉会话
     * （同一个 token 不能复用）。</p>
     *
     * <p><b>W19</b>：解谜方块（computer / safe）及其方块实体已彻底删除，本方法只剩绑定容器
     * 一条路径，不再查方块实体。</p>
     *
     * @param player 提交方
     * @param token  会话 token
     * @param answer 客户端解出的答案
     * @return 校验通过并已打开菜单返回 true；否则 false
     */
    public static boolean solve(ServerPlayer player, String token, String answer) {
        if (player == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        UUID playerId = player.getUUID();
        Session session = SESSIONS.get(playerId);
        if (session == null) {
            fail(player, REASON_BAD_TOKEN, 0);
            return false;
        }
        if (token == null || !token.equals(session.token())) {
            fail(player, REASON_BAD_TOKEN, displayAttempts(session.attemptsLeft()));
            return false;
        }
        if (isExpired(session.createdAtMs(), now)) {
            SESSIONS.remove(playerId);
            fail(player, REASON_EXPIRED, 0);
            return false;
        }
        if (isLocked(session.lockoutUntilMs(), now)) {
            fail(player, REASON_LOCKED, 0);
            return false;
        }
        // 绑定容器（战利品容器 lock / decrypt）没有解谜方块实体，走另一条校验与开门路径。
        LootTarget lootTarget = LOOT_TARGETS.get(playerId);
        if (lootTarget == null || !lootTarget.pos().equals(session.pos())) {
            // W19：解谜方块（computer / safe）已彻底删除，只剩绑定容器一条路径。
            SESSIONS.remove(playerId);
            fail(player, REASON_NOT_FOUND, 0);
            return false;
        }
        return solveForLoot(player, session, lootTarget, answer, now);
    }

    /**
     * 绑定容器（{@code open_mode = lock / decrypt}）的答案校验与开门。
     *
     * <p>与解谜方块的差别只有三处：不查方块实体、冷却秒数来自会话目标、解对后调用
     * {@link com.deltanexus.system.loot.LootContainerEvents#openLootMenu} 直接开战利品容器
     * （<b>不能</b>再走 {@code openBoundContainer}，否则会按 open_mode 再发一次挑战，死循环）。</p>
     *
     * @param player     提交方
     * @param session    当前会话
     * @param target     绑定容器目标
     * @param answer     客户端解出的答案
     * @param now        当前时刻（毫秒）
     * @return 校验通过并已打开容器返回 true
     */
    private static boolean solveForLoot(ServerPlayer player, Session session, LootTarget target,
                                        String answer, long now) {
        UUID playerId = player.getUUID();
        // 方块可能已被拆掉 / 解绑：此时不能再开容器。
        if (com.deltanexus.system.loot.LootBinding.tableAt(player.serverLevel(), target.pos()) == null) {
            SESSIONS.remove(playerId);
            LOOT_TARGETS.remove(playerId);
            fail(player, REASON_NOT_FOUND, 0);
            return false;
        }
        JsonObject challenge = parseChallenge(session.challengeJson());
        if (!PuzzleVerifier.verify(session.kind(), session.seed(), challenge, answer)) {
            int left = attemptsAfterFailure(session.attemptsLeft());
            long lockoutUntil = left == 0 ? lockoutUntil(now, target.lockoutSeconds()) : 0L;
            SESSIONS.put(playerId, new Session(playerId, session.pos(), session.kind(), session.seed(),
                    session.challengeJson(), session.token(), session.createdAtMs(), left, lockoutUntil));
            boolean locked = left == 0 && lockoutUntil > now;
            fail(player, locked ? REASON_LOCKED : REASON_WRONG, displayAttempts(left));
            return false;
        }
        SESSIONS.remove(playerId);
        LOOT_TARGETS.remove(playerId);
        // 解对后直接开容器；绝不能再走 openBoundContainer（那会按 open_mode 重新下发挑战）。
        return com.deltanexus.system.loot.LootContainerEvents.openLootMenu(player, target.pos(),
                target.tableId());
    }

    /**
     * 主动结束某个玩家的会话（掉线/方块被破坏时调用；不存在时静默）。
     *
     * @param playerId 玩家 uuid（null 直接忽略）
     * @return 被移除的会话；没有则返回 null
     */
    public static Session remove(UUID playerId) {
        if (playerId == null) {
            return null;
        }
        LOOT_TARGETS.remove(playerId);
        return SESSIONS.remove(playerId);
    }

    /**
     * 查某玩家的当前会话（调试/测试用）。
     *
     * @param playerId 玩家 uuid（null 返回 null）
     * @return 会话；没有则 null
     */
    public static Session session(UUID playerId) {
        return playerId == null ? null : SESSIONS.get(playerId);
    }

    /** @return 当前活动会话数（测试/排障用）。 */
    public static int activeCount() {
        return SESSIONS.size();
    }

    /** 清空全部会话（仅测试用；正式流程不应清空在线玩家会话）。 */
    public static void clearForTests() {
        SESSIONS.clear();
        LOOT_TARGETS.clear();
    }

    /**
     * 向玩家发送失败回执。
     *
     * @param player       目标玩家（null 直接忽略）
     * @param reasonKey    失败原因语言键
     * @param attemptsLeft 剩余次数（&lt;=0 表示用尽/不可用）
     */
    public static void fail(ServerPlayer player, String reasonKey, int attemptsLeft) {
        if (player == null) {
            return;
        }
        PacketHandler.sendToPlayer(player, new S2CPuzzleFailPacket(reasonKey, attemptsLeft));
    }

    // ------------------------------------------------------------------
    // 纯逻辑工具（GameTest 直接可测，不依赖真实玩家/世界）
    // ------------------------------------------------------------------

    /**
     * 会话是否过期：{@code now - createdAt > SESSION_TIMEOUT_MS}。
     *
     * @param createdAtMs 创建时刻（毫秒）
     * @param nowMs       当前时刻（毫秒）
     * @return 过期返回 true
     */
    public static boolean isExpired(long createdAtMs, long nowMs) {
        return nowMs - createdAtMs > SESSION_TIMEOUT_MS;
    }

    /**
     * 是否处于冷却中。
     *
     * @param lockoutUntilMs 冷却结束时刻（0 表示无冷却）
     * @param nowMs          当前时刻
     * @return 冷却未结束返回 true
     */
    public static boolean isLocked(long lockoutUntilMs, long nowMs) {
        return lockoutUntilMs > nowMs;
    }

    /**
     * 一次失败后的剩余次数。
     *
     * @param attemptsLeft 失败前的值（负数表示不限次数）
     * @return 不限次数仍返回负数哨兵；否则 {@code max(0, attemptsLeft - 1)}
     */
    public static int attemptsAfterFailure(int attemptsLeft) {
        return attemptsLeft < 0 ? attemptsLeft : Math.max(0, attemptsLeft - 1);
    }

    /**
     * 次数用尽后的冷却结束时刻。
     *
     * @param nowMs         当前时刻
     * @param lockoutSeconds 冷却秒数（&lt;=0 表示不冷却）
     * @return 冷却结束时刻；不冷却返回 0
     */
    public static long lockoutUntil(long nowMs, int lockoutSeconds) {
        return lockoutSeconds <= 0 ? 0L : nowMs + lockoutSeconds * 1000L;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 配置的 attempts 转成会话剩余次数：0（不限制）用负数哨兵表示。 */
    private static int attemptsOf(PuzzleContainerConfig.Entry entry) {
        return entry.attempts() <= 0 ? UNLIMITED_ATTEMPTS : entry.attempts();
    }

    /** 协议里剩余的次数字段：负数哨兵对外统一成 0，表示「本次不限制/已不可用」。 */
    private static int displayAttempts(int attemptsLeft) {
        return Math.max(0, attemptsLeft);
    }

    /**
     * 组装下发/存档用的挑战 JSON。
     *
     * <p>难度旋钮直接沿用配置条目（平铺写法，W5-D 两处读取都兼容）；密码按解谜类型补齐：</p>
     * <ul>
     *     <li>保险箱：从配置的字母表随机生成长度 = 列数的密码——这样每局的盘面都不同，
     *         而不是所有人都解同一个默认密码；</li>
     *     <li>电脑解密：显式写出按种子派生的数字密码（两端算法本来就一致，写出来是为了让客户端
     *         走「显式密码」分支、避免任何版本漂移）。</li>
     * </ul>
     */
    private static String buildChallengeJson(long seed, PuzzleContainerConfig.Entry entry,
                                             PuzzleContainerConfig.PuzzleKind kind) {
        JsonObject challenge = entry.challenge().deepCopy();
        if (hasPassword(challenge)) {
            return challenge.toString();
        }
        if (kind == PuzzleContainerConfig.PuzzleKind.SAFE_LOCK) {
            com.deltanexus.system.client.lock.LockPuzzleFactory.Settings settings =
                    PuzzleVerifier.lockSettings(challenge);
            challenge.addProperty("password", randomPassword(settings.columns(), settings.alphabet()));
        } else {
            String password = PuzzleVerifier.expectedDecryptAnswer(seed, challenge);
            if (!password.isEmpty()) {
                challenge.addProperty("password", password);
            }
        }
        return challenge.toString();
    }

    /** 挑战 JSON 是否已显式指定密码（三种兼容键名）。 */
    private static boolean hasPassword(JsonObject challenge) {
        if (challenge == null) {
            return false;
        }
        if (challenge.has("password") || challenge.has("lock_password") || challenge.has("code")) {
            return true;
        }
        JsonObject settings = settingsOrRoot(challenge);
        return settings != challenge
                && (settings.has("password") || settings.has("lock_password") || settings.has("code"));
    }

    private static JsonObject settingsOrRoot(JsonObject challenge) {
        if (challenge != null && challenge.has("settings") && challenge.get("settings").isJsonObject()) {
            return challenge.getAsJsonObject("settings");
        }
        return challenge == null ? new JsonObject() : challenge;
    }

    /** 从字母表随机生成指定长度的密码（字母表为空时回落默认字符集）。 */
    private static String randomPassword(int columns, String alphabet) {
        String pool = alphabet == null || alphabet.isBlank()
                ? com.deltanexus.system.client.lock.LockPuzzleFactory.DEFAULT_ALPHABET
                : alphabet;
        StringBuilder out = new StringBuilder(Math.max(1, columns));
        for (int i = 0; i < Math.max(1, columns); i++) {
            out.append(pool.charAt(RANDOM.nextInt(pool.length())));
        }
        return out.toString();
    }

    /** 安全解析挑战 JSON：非法文本回落空对象（校验随即按默认参数走）。 */
    private static JsonObject parseChallenge(String challengeJson) {
        if (challengeJson == null || challengeJson.isBlank()) {
            return new JsonObject();
        }
        try {
            return JsonParser.parseString(challengeJson).getAsJsonObject();
        } catch (RuntimeException e) {
            return new JsonObject();
        }
    }
}
