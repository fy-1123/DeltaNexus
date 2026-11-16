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

    /**
     * 打开「战利品表级配置」页（{@code /dn config loot} 与绑定器潜行右键）。
     *
     * <p>先 {@link LootConfigScreen#resetDraft()} 再开界面：草稿是静态的，每次打开都要从
     * {@code ClientLootConfigState} 的当前清单重置，否则会残留上一次编辑值。
     * {@code preferredTableId} 非空时优先选中那张表（物品入口带过来的表 id）。</p>
     *
     * @param preferredTableId 默认选中的表 id（空串 = 取清单第一张）
     */
    public static void openLootConfig(String preferredTableId) {
        LootConfigScreen.resetDraft(preferredTableId);
        ClientGUI.open(new LootConfigScreen());
    }

    /** @return 同上，默认选中清单第一张表 */
    public static void openLootConfig() {
        openLootConfig("");
    }

    /**
     * 打开「门禁配置」页（{@code /dn config door}，0.6.0Beta B2）。
     *
     * <p>同样先 {@link DoorConfigScreen#resetDraft()} 再开界面：草稿与列表引用都是静态的，
     * 每次打开都要从 {@code ClientDoorConfigState} 的当前快照重置，否则会残留上一次的输入与旧行。</p>
     */
    public static void openDoorConfig() {
        DoorConfigScreen.resetDraft();
        ClientGUI.open(new DoorConfigScreen());
    }

    /**
     * 打开「DFS 改枪台兑换规则」页（{@code /dn config dfs}，0.6.0Beta）。
     *
     * <p>同样先 {@link DfsWorkbenchConfigScreen#resetDraft()} 再开界面：草稿是静态的，
     * 每次打开都要从 {@code ClientDfsWorkbenchState} 的当前快照重置，否则会残留上一次的输入。</p>
     */
    public static void openDfsWorkbenchConfig() {
        DfsWorkbenchConfigScreen.resetDraft();
        ClientGUI.open(new DfsWorkbenchConfigScreen());
    }

    /**
     * 打开通用配置编辑器（0.6.0Beta B7，{@code /dn config edit <page>}）。
     *
     * <p>18 个配置页共用这一个界面：服务端按 {@code pageId} 下发 schema + 当前值，界面按字段树渲染。
     * 先 {@link GenericConfigScreen#resetDraft()} 再开界面——草稿是静态的，不重置会先闪一下上一页的内容。</p>
     *
     * @param pageId 配置页 id（见 {@code CfgSchemas.pageIds()}）
     * @param fileId 文件 id（多文件页面用；单文件页面传空串）
     */
    public static void openGenericConfig(String pageId, String fileId) {
        GenericConfigScreen.resetDraft();
        ClientGUI.open(new GenericConfigScreen(pageId, fileId));
    }
}
