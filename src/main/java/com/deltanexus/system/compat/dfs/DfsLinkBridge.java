package com.deltanexus.system.compat.dfs;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.compat.DfsCompat;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;

/**
 * 把「搜打撤战局」开关挂到 DFS 自己的设置界面里（B11 第 5 条）。
 *
 * <p><b>接入方式</b>：DFS 的 {@code mccfk.DeltaForce.java.DeltaForce} 提供了一套公开的配置扩展 SPI ——
 * {@code registerConfigurableMod(String)} 把一个 modId 加进白名单，
 * {@code registerConfigProvider(String, IConfigProvider)} 给它配一个数据源；
 * DFS 的 {@code SettingsScreen.init()} 会遍历白名单、为每个「已安装的 modId」建一个页签
 * （页签名走语言键 {@code mod.<modId>}），页签内容全部由我们的 provider 提供。
 * 所以<b>我们一行 DFS 代码都不用改</b>，也不 Mixin 它的开关。</p>
 *
 * <p><b>为什么全反射 + 动态代理</b>：DFS 是软依赖，编译期不能 import
 * {@code mccfk.DeltaForce.java.client.screen.IConfigProvider}（否则 DFS 没装时本模组直接
 * {@code NoClassDefFoundError}）。{@link Proxy} 正好能在运行时凭空造一个实现了该接口的对象。
 * 这与 {@link com.deltanexus.system.compat.DfsCompat} 的「全反射、零编译期依赖」约定一致。</p>
 *
 * <p><b>接口里的 default 方法必须自己实现</b>：{@code Proxy} 的 {@link InvocationHandler}
 * 对 default 方法同样只是「把调用交给你」，不会自动跑接口里的 default 体。
 * DFS 的 {@code SettingsScreen} 会调 {@code getCategories} / {@code getSubCategories} /
 * {@code getEntries} / {@code canEdit} / {@code isClientLocal} / {@code isBusy} /
 * {@code status} / {@code validate}，所以这些都要在 {@link Handler} 里显式给出。</p>
 *
 * <p><b>契约（必守）</b>：所有入口都不许抛异常。DFS 的 {@code SettingsScreen} 在渲染循环里
 * 直接调这些方法，抛一次就是整页打不开。任何异常一律降级成「给默认值」。</p>
 */
public final class DfsLinkBridge {

    /** DFS 的配置门面类（字符串形式，避免编译期依赖）。 */
    private static final String CLASS_DELTAFORCE = "mccfk.DeltaForce.java.DeltaForce";

    /** DFS 的配置数据源接口。 */
    private static final String CLASS_PROVIDER = "mccfk.DeltaForce.java.client.screen.IConfigProvider";

    /** DFS 的配置条目 record。 */
    private static final String CLASS_ENTRY = "mccfk.DeltaForce.java.client.screen.IConfigProvider$ConfigEntry";

    /** DFS 的配置值类型枚举。 */
    private static final String CLASS_KIND = "mccfk.DeltaForce.java.client.screen.IConfigProvider$ConfigValueKind";

    /** 我们注册给 DFS 的 modId（必须与 {@code mods.toml} 的 modId 一致，页签名走 {@code mod.deltanexus}）。 */
    public static final String MOD_ID = "deltanexus";

    /** 开关在 DFS 页签里的路径（同时是语言键 {@code config.deltanexus.leaf.<path>} 的后缀）。 */
    public static final String PATH_RAID_ENABLED = "raid_enabled";

    /** 第二个开关：把「可进入地区」（图1）接管成我们的战局大厅（用户 m13853）。 */
    public static final String PATH_HOME_TAKEOVER = "home_takeover";

    /** 开关所属分类（DFS 页签左侧的分类栏）。 */
    public static final String CATEGORY = "raid";

    /** 开关所属子分类。 */
    public static final String SUBCATEGORY = "raid";

    /** 已经注册过就不再重复注册（{@code ClientSetup} 理论上只跑一次，但重载资源时可能再来）。 */
    private static volatile boolean registered;

    /** 解析失败后不再重试。 */
    private static volatile boolean resolveFailed;

    private DfsLinkBridge() {
    }

    /**
     * 把本模组注册成 DFS 的可配置 mod，并挂上「搜打撤战局」开关。
     *
     * <p>只应在客户端调用（DFS 的 {@code SettingsScreen} 是客户端界面，白名单与 provider 表
     * 都在客户端内存里）。DFS 未安装 / 版本不含该 SPI / 反射失败时静默返回 {@code false}。</p>
     *
     * @return 是否真的注册成功
     */
    public static boolean register() {
        if (registered) {
            return true;
        }
        if (resolveFailed) {
            return false;
        }
        if (!DfsCompat.isLoaded()) {
            return false;
        }
        synchronized (DfsLinkBridge.class) {
            if (registered) {
                return true;
            }
            if (resolveFailed) {
                return false;
            }
            try {
                ClassLoader loader = DfsLinkBridge.class.getClassLoader();
                Class<?> facade = Class.forName(CLASS_DELTAFORCE, false, loader);
                Class<?> providerType = Class.forName(CLASS_PROVIDER, false, loader);
                Object proxy = Proxy.newProxyInstance(loader, new Class<?>[] {providerType}, new Handler());
                facade.getMethod("registerConfigurableMod", String.class).invoke(null, MOD_ID);
                facade.getMethod("registerConfigProvider", String.class, providerType)
                        .invoke(null, MOD_ID, proxy);
                registered = true;
                DeltaNexus.LOGGER.info("[DN][DFS兼容] 已在 DFS 设置界面注册「三角联结」页签");
                return true;
            } catch (Throwable t) {
                resolveFailed = true;
                DeltaNexus.LOGGER.debug("[DN][DFS兼容] 无法注册 DFS 配置页签（DFS 版本不含该 SPI？）", t);
                return false;
            }
        }
    }

    /** 是否已经注册成功（诊断用）。 */
    public static boolean registered() {
        return registered;
    }

    /** 仅供测试：清空注册状态。 */
    public static void clearCacheForTests() {
        synchronized (DfsLinkBridge.class) {
            registered = false;
            resolveFailed = false;
        }
    }

    /**
     * {@code IConfigProvider} 的反射实现。
     *
     * <p>两条开关：{@link #PATH_RAID_ENABLED}（搜打撤战局）与 {@link #PATH_HOME_TAKEOVER}
     * （把「可进入地区」接管成我们的战局大厅）。{@code getValue} / {@code setValue}
     * 只认这两个路径，其他路径一律「读不到 / 改不了」，绝不抛异常。</p>
     */
    private static final class Handler implements InvocationHandler {

        /** 懒解析出来的 {@code ConfigEntry} 8 参构造器。 */
        private volatile Constructor<?> entryCtor;

        /** 懒解析出来的 {@code ConfigValueKind.BOOLEAN} 常量。 */
        private volatile Object kindBoolean;

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName();
            try {
                switch (name) {
                    case "getConfigEntries":
                        return entries();
                    case "getCategories":
                        return List.of(CATEGORY);
                    case "getSubCategories":
                        return List.of(SUBCATEGORY);
                    case "getEntries":
                        return entries();
                    case "getValue":
                        return getValue(args);
                    case "setValue":
                        return setValue(args);
                    case "save":
                        DfsLinkConfig.save();
                        return null;
                    case "cancel":
                        DfsLinkConfig.reload();
                        return null;
                    case "isDirty":
                        return false;
                    case "isBusy":
                        return false;
                    case "status":
                        return "";
                    case "validate":
                        return true;
                    case "isClientLocal":
                        return false;
                    case "canEdit":
                        return true;
                    case "toString":
                        return "DeltanexusDfsConfigProvider";
                    case "hashCode":
                        return System.identityHashCode(proxy);
                    case "equals":
                        return proxy == (args == null || args.length == 0 ? null : args[0]);
                    default:
                        return defaultValue(method.getReturnType());
                }
            } catch (Throwable t) {
                DeltaNexus.LOGGER.debug("[DN][DFS兼容] DFS 配置页签回调 {} 失败", name, t);
                return defaultValue(method.getReturnType());
            }
        }

        /** 两条开关，顺序即页签里的显示顺序。 */
        private List<Object> entries() throws Exception {
            return List.of(
                    entry(PATH_RAID_ENABLED, DfsLinkConfig.raidEnabled(),
                            DfsLinkConfig.DEFAULT_RAID_ENABLED),
                    entry(PATH_HOME_TAKEOVER, DfsLinkConfig.homeTakeover(),
                            DfsLinkConfig.DEFAULT_HOME_TAKEOVER));
        }

        /** {@code getValue(path)}：只认两条已知路径，其他返回 {@code null}（DFS 会当作「没有值」）。 */
        private Object getValue(Object[] args) {
            if (args == null || args.length < 1) {
                return null;
            }
            String path = args[0] instanceof String s ? s : "";
            if (PATH_RAID_ENABLED.equals(path)) {
                return Boolean.toString(DfsLinkConfig.raidEnabled());
            }
            if (PATH_HOME_TAKEOVER.equals(path)) {
                return Boolean.toString(DfsLinkConfig.homeTakeover());
            }
            return null;
        }

        /**
         * {@code setValue(path, value)}：只认两条已知路径。
         *
         * <p>DFS 的布尔开关点一下会传 {@code "true"} / {@code "false"}（字节码里就是
         * {@code String.equalsIgnoreCase("true")} 判当前值再取反），所以这里只做
         * {@link Boolean#parseBoolean} 语义的宽松解析。</p>
         */
        private Object setValue(Object[] args) {
            if (args == null || args.length < 2) {
                return false;
            }
            String path = args[0] instanceof String s ? s : "";
            String value = args[1] instanceof String s ? s : "";
            boolean parsed = Boolean.parseBoolean(value.trim());
            if (PATH_RAID_ENABLED.equals(path)) {
                DfsLinkConfig.setRaidEnabled(parsed);
                return true;
            }
            if (PATH_HOME_TAKEOVER.equals(path)) {
                DfsLinkConfig.setHomeTakeover(parsed);
                return true;
            }
            return false;
        }

        /** 造一条 {@code ConfigEntry}（BOOLEAN，category / subCategory 都指向 {@link #CATEGORY}）。 */
        private Object entry(String path, boolean current, boolean fallback) throws Exception {
            Constructor<?> ctor = entryCtor;
            Object kind = kindBoolean;
            if (ctor == null || kind == null) {
                ClassLoader loader = DfsLinkBridge.class.getClassLoader();
                Class<?> entryType = Class.forName(CLASS_ENTRY, false, loader);
                Class<?> kindType = Class.forName(CLASS_KIND, false, loader);
                ctor = entryType.getConstructor(String.class, String.class, String.class,
                        String.class, String.class, kindType, String.class, String.class);
                kind = kindType.getField("BOOLEAN").get(null);
                entryCtor = ctor;
                kindBoolean = kind;
            }
            return ctor.newInstance(path, path,
                    Boolean.toString(current),
                    Boolean.toString(fallback),
                    "", kind, CATEGORY, SUBCATEGORY);
        }

        /** 返回类型的默认值（基本类型给 0 / false，引用类型给 {@code null}）。 */
        private static Object defaultValue(Class<?> type) {
            if (type == void.class) {
                return null;
            }
            if (type == boolean.class) {
                return false;
            }
            if (type == int.class) {
                return 0;
            }
            if (type == long.class) {
                return 0L;
            }
            if (type == float.class) {
                return 0.0F;
            }
            if (type == double.class) {
                return 0.0D;
            }
            if (type == short.class) {
                return (short) 0;
            }
            if (type == byte.class) {
                return (byte) 0;
            }
            if (type == char.class) {
                return (char) 0;
            }
            return null;
        }
    }
}
