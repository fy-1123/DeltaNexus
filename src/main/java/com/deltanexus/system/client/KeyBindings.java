package com.deltanexus.system.client;

import com.deltanexus.system.DeltaNexus;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import org.lwjgl.glfw.GLFW;

/**
 * 按键绑定（键名全部汉化，见语言文件 key.dn.*）。
 *
 * <p><b>0.6.0Beta W14 体验统一（用户反馈）</b>：为避免与原版/其它模组抢按键、并消除界面里
 * 「按 M / 按左 Alt / 按 B·V·G」这类过期提示，<b>除 R 外全部默认不绑定</b>
 * （{@link InputConstants#UNKNOWN}）。玩家可在「选项 → 控制 → 按键绑定 → 三角联结」里自行设置：</p>
 *
 * <ul>
 *   <li>R —— 网格背包内旋转光标物品（{@code key.dn.rotate_item}）；无界面时换弹（{@code key.dn.bullet_reload}）</li>
 *   <li>打开仓库 / 工作台总览 / 特勤处 / 交易行 / 战局大厅 / 统一 HUD 编辑器 —— 默认不绑定</li>
 *   <li>子弹等级切换（{@code key.dn.cycle_bullet}）—— 默认不绑定</li>
 * </ul>
 *
 * <p><b>0.6.0Beta B8 主入口（用户 m03783「都改成游戏内UI了，怎么入口还是要指令」）</b>：
 * 新增 {@link #OPEN_TERMINAL}，<b>默认 P</b>，一屏打开所有功能与配置入口（{@code TerminalScreen}）。
 * 上面那些「默认不绑定」的细分入口键保留——它们是给熟练玩家的快捷方式，而 P 是给所有人
 * 的那扇正门；仓库 / 工作台等细分键仍可在按键设置里自行绑定。</p>
 *
 * <p><b>0.6.0Beta W7 收尾</b>：保险箱密码锁（{@code key.dn.open_safe_lock}）与电脑解密
 * （{@code key.dn.open_decrypt}）两个调试快捷键已按需求移除——电脑/安全箱现在是战利品方块，
 * 右键直接打开搜刮界面，不再需要解谜入口。</p>
 *
 * <p>2.0.8Alpha：移除安全箱快捷键（N）——安全箱不再提供单独界面，
 * 仅保留背包界面与仓库界面的内嵌面板（UI 重构）。</p>
 */
public final class KeyBindings {

    public static final String CATEGORY = "key.categories.deltanexus";

    /** 打开仓库。 */
    public static final KeyMapping OPEN_WAREHOUSE = new KeyMapping(
            "key.dn.open_warehouse", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), CATEGORY);

    /** 打开工作台总览。 */
    public static final KeyMapping OPEN_WORKBENCH = new KeyMapping(
            "key.dn.open_workbench", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), CATEGORY);

    /** 打开特勤处。 */
    public static final KeyMapping OPEN_SPECIAL = new KeyMapping(
            "key.dn.open_special", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), CATEGORY);

    /** 旋转光标物品（R 键，2.0.0Alpha 网格背包）。 */
    public static final KeyMapping ROTATE_ITEM = new KeyMapping(
            "key.dn.rotate_item", GLFW.GLFW_KEY_R, CATEGORY);

    /** 打开交易行（0.2.0Beta：默认不绑定）。 */
    public static final KeyMapping OPEN_TRADE = new KeyMapping(
            "key.dn.open_trade", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), CATEGORY);

    /** 打开搜打撤大厅（W15 起只开 {@code MatchType.RAID}，默认 M；爆破大厅改用 {@link #OPEN_BOMB_LOBBY}）。 */
    public static final KeyMapping OPEN_MATCH_LOBBY = new KeyMapping(
            "key.dn.open_match_lobby", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_M, CATEGORY);

    /** 打开爆破大厅（W15 D5：与搜打撤入口拆分，默认不绑定，键位分类同 {@link #OPEN_MATCH_LOBBY}）。 */
    public static final KeyMapping OPEN_BOMB_LOBBY = new KeyMapping(
            "key.dn.open_bomb_lobby", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), CATEGORY);

    /** 切换子弹等级（W7 模块四：背包内存在多种等级弹药时循环切换；W14 起默认不绑定）。 */
    public static final KeyMapping CYCLE_BULLET = new KeyMapping(
            "key.dn.cycle_bullet", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), CATEGORY);

    /** 打开统一 HUD 布局编辑器（W7 模块二：默认不绑定，走 {@code /dn hud}）。 */
    public static final KeyMapping OPEN_HUD_EDITOR = new KeyMapping(
            "key.dn.open_hud_editor", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /**
     * 换弹（W10 需求③，默认 R）。
     *
     * <p>短按 = 直接换弹并优先装填当前最高等级子弹；长按（{@code bullets.json} 的
     * {@code reload_key_hold_ms}，默认 300ms）= 打开等级轮盘，选完按该等级换弹。</p>
     *
     * <p>TACZ 自己的换弹键（{@code key.tacz.reload.desc}）会在客户端初始化后被本模组解绑，
     * 避免同一次按键触发两次换弹（见 {@code client/bullet/BulletReloadKeyHandler}）。</p>
     */
    public static final KeyMapping BULLET_RELOAD = new KeyMapping(
            "key.dn.bullet_reload", GLFW.GLFW_KEY_R, CATEGORY);

    /**
     * 三角联结终端（B8，默认 <b>P</b>）——玩家的主入口。
     *
     * <p>一屏列出仓库 / 工作台 / 特勤处 / 交易行 / 两个大厅 / 五个配置页 / HUD 编辑器 / 教程 /
     * 按键设置。用户 m03783 原话「都改成游戏内UI了，怎么入口还是要指令」——本键就是为了
     * 让玩家<b>永远不必知道任何指令</b>就能走到所有功能。</p>
     *
     * <p>选 P 的理由：原版与常见模组里 P 只被「社交屏幕」占用一部分场景，且不在左手 WASD
     * 周围；与模组自己的 R / M 也不冲突。</p>
     */
    public static final KeyMapping OPEN_TERMINAL = new KeyMapping(
            "key.dn.open_terminal", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_P, CATEGORY);

    /**
     * 撤离点列表与标记（B11，用户 m08885 第 6 条，默认 <b>V</b>）。
     *
     * <p>打开一个独立列表界面，列出当前战局里该玩家队伍可用的撤离点，点击即标记；
     * 标记之后屏幕上会出现那一个点的图标（可穿透方块）与距离。交互形态由用户 m09194 拍板
     * （在「按住释放鼠标点世界里的框」与「独立列表界面」之间选了后者）。</p>
     *
     * <p>选 V 的理由：紧挨 WASD 左手区（TAB 视野内可直接够到），原版只被「聊天历史」这类
     * 非战斗场景占用，与模组自己的 P（终端）/ M（大厅）/ R（换弹）都不冲突。</p>
     */
    public static final KeyMapping OPEN_EXTRACT_LIST = new KeyMapping(
            "key.dn.open_extract_list", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, CATEGORY);

    /**
     * 队伍界面（0.6.0Beta B11a，用户 m08885 第 2 条）。
     *
     * <p>选 G 的理由：与 V（撤离点列表）相邻、同属「对局外的社交/情报」这一类；
     * G 在原版只被「丢弃物品」占用（{@code key.drop}），而那个键是长按语义、
     * 只在手持物品时有意义，冲突风险低于 F/H/J 这些空键位（空键位反而容易被其它模组先占）。</p>
     */
    public static final KeyMapping OPEN_PARTY = new KeyMapping(
            "key.dn.open_party", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY);

    private KeyBindings() {
    }

    public static void register(RegisterKeyMappingsEvent event) {
        event.register(OPEN_WAREHOUSE);
        event.register(OPEN_WORKBENCH);
        event.register(OPEN_SPECIAL);
        event.register(ROTATE_ITEM);
        event.register(OPEN_TRADE);
        event.register(OPEN_MATCH_LOBBY);
        event.register(OPEN_BOMB_LOBBY);
        event.register(CYCLE_BULLET);
        event.register(OPEN_HUD_EDITOR);
        // W10 需求③：换弹键（R）——短按换弹 / 长按等级轮盘
        event.register(BULLET_RELOAD);
        // B8：主入口终端（P）
        event.register(OPEN_TERMINAL);
        // B11：撤离点列表与标记（V）
        event.register(OPEN_EXTRACT_LIST);
        // B11a：队伍界面（G）
        event.register(OPEN_PARTY);
    }

    /**
     * 按键冲突检测：扫描 Options 中已注册的全部键位。
     * 需在客户端启动后（FMLClientSetupEvent）调用。
     */
    public static void checkConflicts() {
        try {
            Minecraft mc = Minecraft.getInstance();
            for (KeyMapping ours : new KeyMapping[]{OPEN_WAREHOUSE, OPEN_WORKBENCH,
                    OPEN_SPECIAL, ROTATE_ITEM, OPEN_TRADE, OPEN_MATCH_LOBBY, OPEN_BOMB_LOBBY,
                    OPEN_TERMINAL, OPEN_EXTRACT_LIST, OPEN_PARTY}) {
                InputConstants.Key ourKey = ours.getKey();
                // 未绑定的键位不参与冲突判定：两边都未绑定时 getKey() 都是 UNKNOWN(-1)，
                // 旧的等值比较会把「都没绑定」误报成冲突刷满日志。
                if (ours.isUnbound() || ourKey == InputConstants.UNKNOWN) {
                    continue;
                }
                for (KeyMapping mapping : mc.options.keyMappings) {
                    if (mapping == ours || mapping.isUnbound()
                            || mapping.getKey() == InputConstants.UNKNOWN) {
                        continue;
                    }
                    // W10：ROTATE_ITEM 与 BULLET_RELOAD 都默认 R，但使用场景互斥
                    // （前者只在网格背包界面内响应，后者只在没有界面时响应），不算冲突。
                    if ((ours == ROTATE_ITEM && mapping == BULLET_RELOAD)
                            || (ours == BULLET_RELOAD && mapping == ROTATE_ITEM)) {
                        continue;
                    }
                    if (mapping.getKey().equals(ourKey)) {
                        DeltaNexus.LOGGER.warn(
                                "[DN] 按键 {} 与 '{}' 冲突，请在 选项 -> 控制 -> 三角联结 中修改",
                                ours.getName(), mapping.getName());
                    }
                }
            }
        } catch (Exception e) {
            DeltaNexus.LOGGER.debug("[DN] 按键冲突检测跳过: {}", e.getMessage());
        }
    }
}
