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
 * <p><b>0.6.14 起只保留两个键</b>（反馈 2 期：入口全部收进功能大厅，不再保留分散入口键）：</p>
 * <ul>
 *   <li><b>H</b> —— 打开开始游戏页 {@link #OPEN_HUB}：顶栏 5 个页签（开始游戏 / 仓库 / 干员 /
 *       交易行 / 特勤处）+ 右侧齿轮「设置」（HUD 编辑器与 OP2 管理员配置）；</li>
 *   <li><b>R</b> —— 网格背包内旋转光标物品 {@link #ROTATE_ITEM}。</li>
 * </ul>
 *
 * <p>旧的分散入口键（仓库 / 工作台总览 / 特勤处 / 交易行 / 战局大厅 / 队伍 / HUD 编辑器 /
 * 地图配置）已在 0.6.14 全部移除，对应语言键同步删除；玩家仍可通过「选项 → 控制 →
 * 三角联结」改 H 与 R 的键位。</p>
 */
public final class KeyBindings {

    public static final String CATEGORY = "key.categories.deltanexus";

    /** 旋转光标物品（R 键，2.0.0Alpha 网格背包）。 */
    public static final KeyMapping ROTATE_ITEM = new KeyMapping(
            "key.dn.rotate_item", GLFW.GLFW_KEY_R, CATEGORY);

    /** 统一功能大厅（0.6.13 引入，默认 <b>H</b>；玩家页签 + OP2 管理员页签都在顶部导航栏）。 */
    public static final KeyMapping OPEN_HUB = new KeyMapping(
            "key.dn.open_hub", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, CATEGORY);

    private KeyBindings() {
    }

    public static void register(RegisterKeyMappingsEvent event) {
        event.register(ROTATE_ITEM);
        // 0.6.13：统一功能大厅（H）；0.6.14 起其他入口键全部移除
        event.register(OPEN_HUB);
    }

    /**
     * 按键冲突检测：扫描 Options 中已注册的全部键位。
     * 需在客户端启动后（FMLClientSetupEvent）调用。
     */
    public static void checkConflicts() {
        try {
            Minecraft mc = Minecraft.getInstance();
            for (KeyMapping ours : new KeyMapping[]{ROTATE_ITEM, OPEN_HUB}) {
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
