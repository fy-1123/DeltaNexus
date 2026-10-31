package com.deltanexus.system.compat;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * dealt_force_skills（DFS）单向软依赖反射桥（0.6.0Beta / 模块八 W6-B）。
 *
 * <p><b>为什么全反射</b>：DFS 是软依赖（{@code mods.toml} 中 {@code mandatory=false}），
 * 未安装时 DLL 也不能崩。本类<b>禁止</b>编译期 import 任何 {@code com.rzy.dealt_force_skills.*}
 * 类型，只通过 {@link Class#forName(String)} + {@link Method#invoke(Object, Object...)} 访问。</p>
 *
 * <p><b>联动点（DFS 1.9.54，包 {@code com.rzy.dealt_force_skills}）</b>：</p>
 * <ul>
 *   <li>{@code skill.SkillRoundResetHelper.resetForRoundEnd(ServerPlayer)}（public static）
 *       —— 回合结束清技能/状态，供摸金/爆破开局重置技能钩子使用；</li>
 *   <li>{@code stamina.StaminaManager.currentValue(Player)} / {@code maximum(Player)}（double）
 *       —— 体力权威值（服务端写，持久化于 {@code player.getPersistentData()} 的
 *       {@code dealt_force_skills.stamina}），用于左面板体力行；</li>
 *   <li>{@code character.CharacterSelectionManager.getSelectedCharacterId(Player)}（{@code Optional<String>}）
 *       与 {@code getSelectedCharacter(Player)}（{@code Optional<CharacterDefinition>}）
 *       —— 当前干员 id / 翻译键。</li>
 * </ul>
 *
 * <p><b>降级语义</b>：未安装 DFS 时 {@link #isLoaded()} 返回 {@code false}，
 * {@link #staminaPercent(Player)} 返回 {@code -1}，其余读取返回 {@code null}/{@code false}，
 * <b>任何情况下都不抛异常</b>；反射真正失败（已安装但签名不匹配）时只 warn 一次，避免日志刷屏。</p>
 */
public final class DfsCompat {

    /** DFS 模组 id。 */
    public static final String MOD_ID = "dealt_force_skills";

    /** 回合重置入口（1.9.54 新增；DFS 自己在 {@code team/DealtTeamManager} 回合结束时调用）。 */
    private static final String CLASS_SKILL_ROUND_RESET =
            "com.rzy.dealt_force_skills.skill.SkillRoundResetHelper";
    /** 体力权威数据类。 */
    private static final String CLASS_STAMINA =
            "com.rzy.dealt_force_skills.stamina.StaminaManager";
    /** 干员选择管理类。 */
    private static final String CLASS_CHARACTER_SELECTION =
            "com.rzy.dealt_force_skills.character.CharacterSelectionManager";

    /** 体力行语言键（由 DeltaNexus 的 lang 提供：gui.dn.status.stamina）。 */

    /** 只 warn 一次（软依赖缺失属于正常状态，反射失败才值得记一条）。 */
    private static final AtomicBoolean WARNED = new AtomicBoolean(false);

    /** 安装探测结果缓存；{@code null}=未探测。 */
    private static volatile Boolean loaded;
    /** 反射入口是否已解析失败（失败后本进程不再重试，避免反复抛异常）。 */
    private static volatile boolean resolveFailed;

    private static volatile Method staminaCurrentValue;
    private static volatile Method staminaMaximum;
    private static volatile Method selectedCharacterIdMethod;
    private static volatile Method selectedCharacterMethod;
    private static volatile Method resetForRoundEndMethod;
    /** {@code CharacterDefinition#nameTranslationKey()} 缓存。 */
    private static volatile Method characterNameKeyMethod;
    /** {@code CharacterDefinition#id()} 缓存。 */
    private static volatile Method characterIdMethod;
    /** 记录 {@code CharacterDefinition#nameTranslationKey()} 是否已确认不存在。 */
    private static volatile boolean characterNameKeyMissing;
    /** 记录 {@code CharacterDefinition#id()} 是否已确认不存在。 */
    private static volatile boolean characterIdMissing;

    private DfsCompat() {
    }

    // ------------------------------------------------------------------
    // 安装探测
    // ------------------------------------------------------------------

    /**
     * DFS 是否已安装。
     *
     * <p>判定方式：{@code Class.forName("com.rzy.dealt_force_skills.skill.SkillRoundResetHelper")}
     * 成功即为已安装（该入口是 1.9.54 新增类，与联动版本绑定）。结果缓存，未安装时
     * 只付一次 {@link Class#forName(String)} 的成本。探测使用 {@code initialize=false}，
     * 避免仅探测就触发 DFS 的静态初始化。</p>
     *
     * @return 已安装返回 {@code true}，否则 {@code false}
     */
    public static boolean isLoaded() {
        Boolean cached = loaded;
        if (cached != null) {
            return cached;
        }
        synchronized (DfsCompat.class) {
            cached = loaded;
            if (cached == null) {
                boolean present;
                try {
                    Class.forName(CLASS_SKILL_ROUND_RESET, false, DfsCompat.class.getClassLoader());
                    present = true;
                } catch (Throwable ignored) {
                    // 未安装 / 类加载失败：软依赖降级为「未安装」，保持安静。
                    present = false;
                }
                cached = present;
                loaded = cached;
            }
        }
        return cached;
    }

    // ------------------------------------------------------------------
    // 体力
    // ------------------------------------------------------------------

    /**
     * 体力百分比（0..100）。
     *
     * <p>反射读取 DFS {@code StaminaManager.currentValue(Player)} / {@code maximum(Player)}：
     * 最大值缺失或 {@code <= 0} 返回 {@code -1}；任何 Throwable 均吞掉并返回 {@code -1}
     * （只 warn 一次），保证客户端 HUD 绝不因 DFS 异常崩溃。</p>
     *
     * @param player 目标玩家，可为 {@code null}
     * @return 0..100 的百分比；DFS 未安装或数据不可用时返回 {@code -1}
     */
    public static int staminaPercent(@Nullable Player player) {
        if (player == null || !isLoaded() || !resolve()) {
            return -1;
        }
        try {
            Object currentRaw = staminaCurrentValue.invoke(null, player);
            Object maximumRaw = staminaMaximum.invoke(null, player);
            if (!(currentRaw instanceof Number currentNumber) || !(maximumRaw instanceof Number maximumNumber)) {
                return -1;
            }
            double max = maximumNumber.doubleValue();
            double current = currentNumber.doubleValue();
            if (!Double.isFinite(max) || max <= 0.0D) {
                return -1;
            }
            double percent = current / max * 100.0D;
            if (!Double.isFinite(percent)) {
                return -1;
            }
            return Math.max(0, Math.min(100, (int) Math.round(percent)));
        } catch (Throwable t) {
            warnOnce("读取 DFS 体力失败，体力行降级隐藏", t);
            return -1;
        }
    }

    // ------------------------------------------------------------------
    // 干员
    // ------------------------------------------------------------------

    /**
     * 当前干员 id（如 DFS 的 {@code ModCharacters.*_ID}）。
     *
     * @param player 目标玩家，可为 {@code null}
     * @return 干员 id；DFS 未安装或无选择时返回 {@code null}
     */
    @Nullable
    public static String selectedCharacterId(@Nullable Player player) {
        if (player == null || !isLoaded() || !resolve()) {
            return null;
        }
        try {
            Object raw = selectedCharacterIdMethod.invoke(null, player);
            return raw instanceof Optional<?> optional ? stringOrNull(optional.orElse(null)) : null;
        } catch (Throwable t) {
            warnOnce("读取 DFS 当前干员 id 失败", t);
            return null;
        }
    }

    /**
     * 当前干员名（优先取 {@code CharacterDefinition#nameTranslationKey()}，退化到 id）。
     *
     * <p>任务契约允许「translationKey 或 id」：两者都取不到时返回 {@code null}，
     * 由调用方决定是否显示占位。</p>
     *
     * @param player 目标玩家，可为 {@code null}
     * @return 干员翻译键或 id；DFS 未安装/无选择/反射失败时返回 {@code null}
     */
    @Nullable
    public static String selectedCharacterName(@Nullable Player player) {
        if (player == null || !isLoaded() || !resolve()) {
            return null;
        }
        try {
            Object raw = selectedCharacterMethod.invoke(null, player);
            Object definition = raw instanceof Optional<?> optional ? optional.orElse(null) : null;
            if (definition != null) {
                String nameKey = characterNameKey(definition);
                if (nameKey != null) {
                    return nameKey;
                }
                String id = characterId(definition);
                if (id != null) {
                    return id;
                }
            }
            // 防御退化：至少给出 id。
            return selectedCharacterId(player);
        } catch (Throwable t) {
            warnOnce("读取 DFS 当前干员名失败", t);
            return null;
        }
    }

    // ------------------------------------------------------------------
    // 回合重置
    // ------------------------------------------------------------------

    /**
     * 调用 DFS {@code SkillRoundResetHelper.resetForRoundEnd(player)} 重置回合技能状态。
     *
     * <p>供摸金/爆破「开局重置技能」钩子使用（{@code MatchGlobalConfig.Raid#resetSkillsOnStart()}）；
     * DFS 未安装时为空操作并返回 {@code false}。</p>
     *
     * @param player 目标服务端玩家，可为 {@code null}
     * @return 调用成功返回 {@code true}；未安装/失败返回 {@code false}
     */
    public static boolean resetSkills(@Nullable ServerPlayer player) {
        if (player == null || !isLoaded() || !resolve()) {
            return false;
        }
        try {
            resetForRoundEndMethod.invoke(null, player);
            return true;
        } catch (Throwable t) {
            warnOnce("调用 DFS resetForRoundEnd 失败，技能重置降级跳过", t);
            return false;
        }
    }

    // ------------------------------------------------------------------
    // 测试
    // ------------------------------------------------------------------

    /**
     * 清空所有缓存（供 GameTest 在不重启进程的情况下重新探测/复测缓存语义）。
     *
     * <p>只应被测试调用；线上运行期不需要清缓存。</p>
     */
    public static void clearCacheForTests() {
        synchronized (DfsCompat.class) {
            loaded = null;
            resolveFailed = false;
            staminaCurrentValue = null;
            staminaMaximum = null;
            selectedCharacterIdMethod = null;
            selectedCharacterMethod = null;
            resetForRoundEndMethod = null;
            characterNameKeyMethod = null;
            characterIdMethod = null;
            characterNameKeyMissing = false;
            characterIdMissing = false;
            WARNED.set(false);
        }
    }

    // ------------------------------------------------------------------
    // 反射解析与工具
    // ------------------------------------------------------------------

    /**
     * 解析并缓存全部反射入口。
     *
     * @return 可用返回 {@code true}；未安装或解析失败返回 {@code false}
     */
    private static boolean resolve() {
        if (resolveFailed) {
            return false;
        }
        if (staminaCurrentValue != null && staminaMaximum != null
                && selectedCharacterIdMethod != null && selectedCharacterMethod != null
                && resetForRoundEndMethod != null) {
            return true;
        }
        synchronized (DfsCompat.class) {
            if (resolveFailed) {
                return false;
            }
            try {
                Class<?> stamina = Class.forName(CLASS_STAMINA);
                staminaCurrentValue = stamina.getMethod("currentValue", Player.class);
                staminaMaximum = stamina.getMethod("maximum", Player.class);

                Class<?> selection = Class.forName(CLASS_CHARACTER_SELECTION);
                selectedCharacterIdMethod = selection.getMethod("getSelectedCharacterId", Player.class);
                selectedCharacterMethod = selection.getMethod("getSelectedCharacter", Player.class);

                Class<?> reset = Class.forName(CLASS_SKILL_ROUND_RESET);
                resetForRoundEndMethod = reset.getMethod("resetForRoundEnd", ServerPlayer.class);
                return true;
            } catch (Throwable t) {
                resolveFailed = true;
                warnOnce("解析 DFS 反射入口失败，体力/技能联动整体降级", t);
                return false;
            }
        }
    }

    /** 取 {@code CharacterDefinition#nameTranslationKey()}（可能返回带翻译的 {@link Component}）。 */
    @Nullable
    private static String characterNameKey(Object definition) {
        if (characterNameKeyMissing) {
            return null;
        }
        Method method = characterNameKeyMethod;
        if (method == null) {
            method = findMethod(definition.getClass(), "nameTranslationKey", "displayName");
            if (method == null) {
                characterNameKeyMissing = true;
                return null;
            }
            characterNameKeyMethod = method;
        }
        try {
            Object value = method.invoke(definition);
            if (value instanceof Component component) {
                return blankToNull(component.getString());
            }
            return stringOrNull(value);
        } catch (Throwable t) {
            warnOnce("读取 DFS 干员名失败", t);
            return null;
        }
    }

    /** 取 {@code CharacterDefinition#id()}。 */
    @Nullable
    private static String characterId(Object definition) {
        if (characterIdMissing) {
            return null;
        }
        Method method = characterIdMethod;
        if (method == null) {
            method = findMethod(definition.getClass(), "id");
            if (method == null) {
                characterIdMissing = true;
                return null;
            }
            characterIdMethod = method;
        }
        try {
            return stringOrNull(method.invoke(definition));
        } catch (Throwable t) {
            warnOnce("读取 DFS 干员 id 失败", t);
            return null;
        }
    }

    @Nullable
    private static Method findMethod(Class<?> type, String... names) {
        for (String name : names) {
            try {
                return type.getMethod(name);
            } catch (NoSuchMethodException ignored) {
                // 试下一个候选名。
            }
        }
        return null;
    }

    @Nullable
    private static String stringOrNull(@Nullable Object value) {
        return value instanceof String text ? blankToNull(text) : null;
    }

    @Nullable
    private static String blankToNull(@Nullable String text) {
        return text == null || text.isBlank() ? null : text;
    }

    /** 只记录一次反射失败日志（附首个 Throwable 摘要）。 */
    private static void warnOnce(String message, Throwable cause) {
        if (!WARNED.compareAndSet(false, true)) {
            return;
        }
        DeltaNexus.LOGGER.warn("[DN][DFS兼容] " + message + " (" + cause + ")");
    }
}
