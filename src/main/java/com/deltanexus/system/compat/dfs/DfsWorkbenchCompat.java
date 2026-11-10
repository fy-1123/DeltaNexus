package com.deltanexus.system.compat.dfs;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.compat.DfsCompat;

import java.lang.reflect.Field;

/**
 * Mixin 与 {@link DfsWorkbenchConfig} 之间的桥。
 *
 * <p>为什么需要这一层：Mixin 用 {@code @Mixin(targets = "com.rzy...")} 的字符串形式注入
 * （DFS 是软依赖，编译期不能 import 它的类型），因此注入点里既拿不到
 * {@code WorkbenchStat.values().length} 这类编译期常量，也无法用 {@code @Shadow}
 * 声明 {@code relative} / {@code inverse} / {@code step} 这类字段。
 * 本类用一次反射把需要的东西解析出来并缓存。</p>
 *
 * <p>所有方法都必须<b>不抛异常</b>：注入点一旦抛异常会直接把 DFS 的改枪台打崩，
 * 而本模组的定位是「DFS 没装也能跑、装了也别拖累它」。任何异常一律降级为「不接管」。</p>
 */
public final class DfsWorkbenchCompat {

    /** DFS 的属性枚举类名（与 {@link DfsCompat} 的字符串常量风格一致）。 */
    private static final String CLASS_WORKBENCH_STAT = "com.rzy.dealt_force_skills.workbench.WorkbenchStat";

    /** {@code WorkbenchStat.values().length}；{@code -1} = 尚未解析或解析失败。 */
    private static volatile int statCount = -1;

    /** 是否已经尝试过解析（失败后不再重试，避免每次开界面都 Class.forName）。 */
    private static volatile boolean resolved;

    /** {@code WorkbenchStat.relative}（boolean）。 */
    private static volatile Field fieldRelative;

    /** {@code WorkbenchStat.inverse}（boolean）。 */
    private static volatile Field fieldInverse;

    /** {@code WorkbenchStat.step}（double）。 */
    private static volatile Field fieldStep;

    private DfsWorkbenchCompat() {
    }

    /** DFS 是否在场（转发到 {@link DfsCompat#isLoaded()}，语义完全一致）。 */
    public static boolean dfsLoaded() {
        try {
            return DfsCompat.isLoaded();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 注入点是否应该接管。
     *
     * <p>条件：配置开启、至少一项与默认值不同、且属性枚举已解析成功。</p>
     */
    public static boolean active() {
        try {
            DfsWorkbenchConfig.Rules r = DfsWorkbenchConfig.get();
            if (!r.enabled()) {
                return false;
            }
            if (!r.customGain() && !r.customSacrifice() && !r.customImprove()) {
                return false;
            }
            return resolve() && statCount > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 兑换比是否需要接管。 */
    public static boolean overrideBalance() {
        try {
            DfsWorkbenchConfig.Rules r = DfsWorkbenchConfig.get();
            return r.customGain() && resolve() && statCount > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 降低上限是否需要接管。 */
    public static boolean overrideSacrifice() {
        try {
            return DfsWorkbenchConfig.get().customSacrifice() && resolve();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 提升上限是否需要接管。 */
    public static boolean overrideImprove() {
        try {
            return DfsWorkbenchConfig.get().customImprove() && resolve();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 按当前配置复算 {@code WorkbenchData.balance(int[])}。
     *
     * <p>只在 {@link #overrideBalance()} 为 {@code true} 时调用；
     * 返回值语义与 DFS 原版一致（{@link Integer#MIN_VALUE} = 不合法，负数 = 超支）。</p>
     */
    public static int balance(int[] allocation) {
        return DfsWorkbenchConfig.balance(allocation, statCount, DfsWorkbenchConfig.get());
    }

    /**
     * 按当前配置复算 {@code WorkbenchStat.sacrificeLimit(double)}。
     *
     * @param stat     DFS 的 {@code WorkbenchStat} 枚举常量本身（Mixin 里的 {@code this}）
     * @param baseline 该属性的原始值
     */
    public static int sacrificeLimit(Object stat, double baseline) {
        if (stat == null) {
            return 0;
        }
        return DfsWorkbenchConfig.sacrificeLimit(baseline, relative(stat), step(stat),
                DfsWorkbenchConfig.get());
    }

    /**
     * 按当前配置复算 {@code WorkbenchStat.improvementLimit(double)}。
     *
     * @param stat     DFS 的 {@code WorkbenchStat} 枚举常量本身（Mixin 里的 {@code this}）
     * @param baseline 该属性的原始值
     */
    public static int improvementLimit(Object stat, double baseline) {
        if (stat == null) {
            return 0;
        }
        return DfsWorkbenchConfig.improvementLimit(nameOf(stat), baseline, relative(stat),
                inverse(stat), step(stat), DfsWorkbenchConfig.get());
    }

    /** {@code WorkbenchStat.values().length}；解析失败返回 {@code -1}（只尝试一次）。 */
    public static int statCount() {
        return resolve() ? statCount : -1;
    }

    /** 读取枚举常量的 {@code relative} 字段（失败回落 {@code false}）。 */
    private static boolean relative(Object stat) {
        try {
            return fieldRelative != null && fieldRelative.getBoolean(stat);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 读取枚举常量的 {@code inverse} 字段（失败回落 {@code false}）。 */
    private static boolean inverse(Object stat) {
        try {
            return fieldInverse != null && fieldInverse.getBoolean(stat);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 读取枚举常量的 {@code step} 字段（失败回落 {@code 0}，即任何限值都算 0 步）。 */
    private static double step(Object stat) {
        try {
            return fieldStep != null ? fieldStep.getDouble(stat) : 0.0D;
        } catch (Throwable t) {
            return 0.0D;
        }
    }

    /** 枚举名（失败回落空串）。 */
    private static String nameOf(Object stat) {
        try {
            return stat instanceof Enum<?> e ? e.name() : "";
        } catch (Throwable t) {
            return "";
        }
    }

    /** 一次性解析枚举类、常量数量与三个字段；失败后不再重试。 */
    private static boolean resolve() {
        if (resolved) {
            return statCount > 0;
        }
        synchronized (DfsWorkbenchCompat.class) {
            if (resolved) {
                return statCount > 0;
            }
            try {
                Class<?> type = Class.forName(CLASS_WORKBENCH_STAT, false,
                        DfsWorkbenchCompat.class.getClassLoader());
                Object[] constants = type.getEnumConstants();
                statCount = constants == null ? -1 : constants.length;
                fieldRelative = field(type, "relative");
                fieldInverse = field(type, "inverse");
                fieldStep = field(type, "step");
            } catch (Throwable t) {
                statCount = -1;
                DeltaNexus.LOGGER.debug("[DN][DFS兼容] 无法解析 {}，改枪台规则配置不生效",
                        CLASS_WORKBENCH_STAT, t);
            }
            resolved = true;
            return statCount > 0;
        }
    }

    /** 取 public 字段并 setAccessible（DFS 的字段都是 public final，这里只为读）。 */
    private static Field field(Class<?> type, String name) {
        try {
            Field f = type.getField(name);
            f.setAccessible(true);
            return f;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 仅供测试：清空解析缓存。 */
    public static void clearCacheForTests() {
        synchronized (DfsWorkbenchCompat.class) {
            statCount = -1;
            resolved = false;
            fieldRelative = null;
            fieldInverse = null;
            fieldStep = null;
        }
    }
}
