package com.deltanexus.system.client.modularui;

import net.minecraftforge.fml.ModList;

/**
 * ModularUI 探测与兜底（0.6.0Beta / W16 接入，W18 转必需前置）。
 *
 * <p>本类<b>不引用任何 ModularUI 类型</b>；真正的界面代码全部放在 {@link ModularUIBridge} 与
 * {@code WorldRuleConfigScreen}，只有 {@link #modularUILoaded()} 为 {@code true} 时才会被类加载
 * （JVM 惰性解析，缺库不会触发 {@link NoClassDefFoundError}）。</p>
 *
 * <p><b>自 W18（用户 m02470）起 ModularUI 是必需前置</b>：{@code mods.toml} 声明
 * {@code mandatory=true} / {@code side="CLIENT"} / {@code [3.3,)}，客户端缺库会在启动期被 Forge
 * 拦下并给出「缺少必需依赖」提示。本类保留探测 + 兜底仍有两个用途：</p>
 * <ul>
 *   <li>专用服务端与 {@code runGameTestServer} 不装库（服务端从不加载 ModularUI 的类），
 *       这些环境里 {@code /dn config world} 与主题登记必须是安全空操作；</li>
 *   <li>库被强制跳过/加载失败（{@code ModList.isLoaded} 为 false）时界面入口给一条提示而不是崩。</li>
 * </ul>
 *
 * <p>接线：{@code /dn config world}（{@code ClientConfigCommand}）先问 {@link #modularUILoaded()}，
 * 不可用时只回一条提示，不触碰任何 ModularUI 类型。</p>
 */
public final class ModularUIRuntime {

    /** ModularUI 的模组 ID。 */
    public static final String MOD_ID = "modularui";

    /** 探测结果缓存（首次读取后固定；模组加载完成后不会变化）。 */
    private static volatile Boolean loaded;

    private ModularUIRuntime() {
    }

    /**
     * ModularUI 是否可用（已安装且加载成功）。
     *
     * <p>注意：W18 起客户端缺库会被 {@code mods.toml} 的 mandatory 依赖拦在启动期，
     * 所以这个判断为 {@code false} 主要出现在专用服务端 / GameTestServer / 库被强制跳过的环境。</p>
     *
     * @return 可用 {@code true}
     */
    public static boolean modularUILoaded() {
        Boolean cached = loaded;
        if (cached == null) {
            try {
                cached = ModList.get() != null && ModList.get().isLoaded(MOD_ID);
            } catch (Throwable ignored) {
                cached = false;
            }
            loaded = cached;
        }
        return cached;
    }

    /**
     * 登记本模组的 ModularUI 主题（{@code dn}，配色见 {@link DnModularTheme}）。
     *
     * <p>必须在<b>第一次资源重载之前</b>调用：{@code ThemeManager} 每次重载都会清空已解析主题，
     * 但保留 Java 侧登记的 {@code defaultThemes}，重载时再把它们补回来。客户端初始化阶段
     * （{@code FMLClientSetupEvent}）满足这个条件，见 {@code ClientSetup#onClientSetup}。</p>
     *
     * <p>库不可用时直接返回，不会类加载 {@link DnModularTheme}（服务端/GameTest 环境走这条）。</p>
     */
    public static void registerTheme() {
        if (!modularUILoaded()) {
            return;
        }
        try {
            DnModularTheme.register();
        } catch (Throwable t) {
            com.deltanexus.system.DeltaNexus.LOGGER.error("ModularUI 主题登记失败（界面会退回库默认主题）", t);
        }
    }

    /**
     * 打开「世界规则 16 个开关」游戏内配置页。
     *
     * <p>只在 {@link #modularUILoaded()} 为真时才会解析 {@link ModularUIBridge}，
     * 因此本方法在未安装 ModularUI 的环境里也是安全的空操作。</p>
     *
     * @return 是否真的打开了界面（{@code false} = 未安装 ModularUI，调用方给降级提示）
     */
    public static boolean openWorldRuleConfig() {
        if (!modularUILoaded()) {
            return false;
        }
        try {
            ModularUIBridge.openWorldRuleConfig();
            return true;
        } catch (Throwable t) {
            com.deltanexus.system.DeltaNexus.LOGGER.error("ModularUI 界面打开失败（不影响其他功能）", t);
            return false;
        }
    }

    /**
     * 打开「战利品表级配置」游戏内页（{@code /dn config loot}）。
     *
     * <p>与 {@link #openWorldRuleConfig()} 同样的探测 + 兜底结构：本类不引用任何 ModularUI 类型，
     * 只有库可用时才解析 {@link ModularUIBridge}。</p>
     *
     * @param preferredTableId 打开后默认选中的表 id（空串 = 取清单第一张）
     * @return 是否真的打开了界面（{@code false} = 未安装 ModularUI，调用方给降级提示）
     */
    public static boolean openLootConfig(String preferredTableId) {
        if (!modularUILoaded()) {
            return false;
        }
        try {
            ModularUIBridge.openLootConfig(preferredTableId);
            return true;
        } catch (Throwable t) {
            com.deltanexus.system.DeltaNexus.LOGGER.error("ModularUI 战利品配置页打开失败", t);
            return false;
        }
    }

    /**
     * @return 同上，默认选中清单第一张表
     */
    public static boolean openLootConfig() {
        return openLootConfig("");
    }

    /**
     * 打开「门禁配置」游戏内页（{@code /dn config door}，0.6.0Beta B2）。
     *
     * <p>与前两页同样的探测 + 兜底结构：本类不引用任何 ModularUI 类型，
     * 只有库可用时才解析 {@link ModularUIBridge}。</p>
     *
     * @return 是否真的打开了界面（{@code false} = 未安装 ModularUI，调用方给降级提示）
     */
    public static boolean openDoorConfig() {
        if (!modularUILoaded()) {
            return false;
        }
        try {
            ModularUIBridge.openDoorConfig();
            return true;
        } catch (Throwable t) {
            com.deltanexus.system.DeltaNexus.LOGGER.error("ModularUI 门禁配置页打开失败", t);
            return false;
        }
    }

    /**
     * 打开「DFS 改枪台兑换规则」游戏内页（{@code /dn config dfs}，0.6.0Beta）。
     *
     * <p>与前三页同样的探测 + 兜底结构：本类不引用任何 ModularUI 类型，
     * 只有库可用时才解析 {@link ModularUIBridge}。</p>
     *
     * @return 是否真的打开了界面（{@code false} = 未安装 ModularUI，调用方给降级提示）
     */
    public static boolean openDfsWorkbenchConfig() {
        if (!modularUILoaded()) {
            return false;
        }
        try {
            ModularUIBridge.openDfsWorkbenchConfig();
            return true;
        } catch (Throwable t) {
            com.deltanexus.system.DeltaNexus.LOGGER.error("ModularUI DFS 改枪台配置页打开失败", t);
            return false;
        }
    }

    /**
     * 打开通用配置编辑器（0.6.0Beta B7）。
     *
     * <p>与其它 {@code openXxx()} 同一套骨架：先探测库、再 try 转发、失败只记日志不抛——
     * 本类不含任何 {@code brachy.*} 引用，未装库时也不会 {@link NoClassDefFoundError}。</p>
     *
     * @param pageId 配置页 id
     * @param fileId 文件 id（单文件页面传空串）
     * @return 是否成功打开
     */
    public static boolean openGenericConfig(String pageId, String fileId) {
        if (!modularUILoaded()) {
            return false;
        }
        try {
            ModularUIBridge.openGenericConfig(pageId, fileId);
            return true;
        } catch (Throwable t) {
            com.deltanexus.system.DeltaNexus.LOGGER.error("ModularUI 通用配置页打开失败（{}）", pageId, t);
            return false;
        }
    }
}
