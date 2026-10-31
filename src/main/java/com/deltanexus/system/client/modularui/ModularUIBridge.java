package com.deltanexus.system.client.modularui;

import brachy.modularui.factory.ClientGUI;

/**
 * ModularUI 桥接层（0.6.0Beta / W16）。
 *
 * <p>唯一职责：把「打开某个游戏内配置界面」收敛到一个<b>引用了 ModularUI 类型</b>的类里。
 * 与 {@link ModularUIRuntime} 的分工：</p>
 * <ul>
 *   <li>{@link ModularUIRuntime}：不含任何 {@code brachy.*} 引用，任何环境都能加载，负责探测 + 兜底；</li>
 *   <li>{@code ModularUIBridge}：含 {@code brachy.*} 引用，只会在探测通过后被调用，
 *       因此未安装 ModularUI 时这个类永远不会被类加载，不会抛 {@link NoClassDefFoundError}。</li>
 * </ul>
 *
 * <p>以后每加一个配置页，都在这里加一个 {@code openXxx()} 方法，{@link ModularUIRuntime} 里加对应
 * 的入口方法，保持「探测类不碰库、桥接类只做转发」的分层。</p>
 */
public final class ModularUIBridge {

    private ModularUIBridge() {
    }

    /** 打开「世界规则 16 个开关」页（{@code /dn config world}）。 */
    public static void openWorldRuleConfig() {
        // ClientGUI.open 是「下一 client tick 打开」，内部 new ScreenWrapper(screen) + MCHelper.setScreen
        ClientGUI.open(new WorldRuleConfigScreen());
    }
}
