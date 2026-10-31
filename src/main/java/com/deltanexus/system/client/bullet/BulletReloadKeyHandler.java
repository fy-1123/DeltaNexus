package com.deltanexus.system.client.bullet;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.bullet.BulletConfig;
import com.deltanexus.system.client.ClientBulletState;
import com.deltanexus.system.client.KeyBindings;
import com.deltanexus.system.client.gui.BulletLevelWheelScreen;
import com.deltanexus.system.compat.TaczRuntime;
import com.deltanexus.system.network.packet.C2SBulletReloadRequestPacket;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.settings.KeyModifier;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * 换弹键（R）接管：短按换弹 / 长按开等级轮盘（W10 需求③）。
 *
 * <p>行为：</p>
 * <ul>
 *   <li><b>短按</b>（松开时未超过 {@code bullets.json} 的 {@code reload_key_hold_ms}，默认 300ms）：
 *       直接换弹，并让服务端优先装填「当前背包里最高等级」的弹药
 *       （{@link C2SBulletReloadRequestPacket} 带 {@code level>0} 时按该等级，
 *       这里带的是客户端已知的最高可用等级，未知则带 0 由服务端自己挑）；</li>
 *   <li><b>长按</b>（按住超过阈值）：打开 {@link BulletLevelWheelScreen} 等级轮盘，
 *       鼠标指向 1..max_level 中某一级后松开换弹键（或左键点击徽章）即按该等级换弹。</li>
 * </ul>
 *
 * <p><b>为什么要解绑 TACZ 的 R</b>：TACZ 在 {@code InputEvent.Key} 的 PRESS 阶段直接调用
 * {@code IClientPlayerGunOperator#reload()}，该事件不可取消，长按期间会反复触发原版换弹。
 * 这里在客户端启动后用「按名字找 KeyMapping 并改成 UNKNOWN」的方式解绑 TACZ 的
 * {@code key.tacz.reload.desc}（<b>不引用任何 TACZ 类型</b>，TACZ 未安装时整段跳过），
 * 换弹统一走本模组：短按/轮盘确认 → 先发 {@link C2SBulletReloadRequestPacket} 选级 →
 * 再由 {@link TaczClientReload} 调 TACZ <b>客户端</b>换弹入口（这样才有第一人称动画/音效；
 * 服务端 {@code IGunOperator#reload()} 不播动画，W11 需求①的根因）。</p>
 *
 * <p><b>W11 需求②</b>：主手不是 TACZ 枪械时按键完全无效（press/release/tick 都是 no-op），
 * 不长按开轮盘、不发包，避免「空手长按 R 弹出子弹等级轮盘」。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT)
public final class BulletReloadKeyHandler {

    /** TACZ 换弹键的翻译键（只在按名字查 KeyMapping 时使用，不引用 TACZ 类）。 */
    private static final String TACZ_RELOAD_KEY_NAME = "key.tacz.reload.desc";

    /** 是否已经处理过 TACZ 换弹键（成功或失败都算，避免每 tick 重扫）。 */
    private static boolean taczKeyHandled = false;

    /** 当前是否按住换弹键。 */
    private static boolean holding = false;
    /** 本次按下的时刻（{@link System#currentTimeMillis()}）。 */
    private static long pressedAtMs = 0L;
    /** 本次按下是否已经升级成「长按开轮盘」。 */
    private static boolean wheelOpened = false;
    /** 本次按下的键码（轮盘松开检测用）。 */
    private static int holdKeyCode = GLFW.GLFW_KEY_R;

    private BulletReloadKeyHandler() {
    }

    @SubscribeEvent
    public static void onKeyInput(InputEvent.Key event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        if (!KeyBindings.BULLET_RELOAD.matches(event.getKey(), event.getScanCode())) {
            return;
        }
        int action = event.getAction();
        if (action == GLFW.GLFW_PRESS) {
            // W11 需求②：主手不是 TACZ 枪械时整段无效（不长按、不开轮盘、不发包）
            if (!TaczClientReload.hasGunInMainHand(mc)) {
                return;
            }
            // 有界面（背包/轮盘/聊天）时把 R 让给界面本身
            if (mc.screen != null) {
                return;
            }
            holding = true;
            wheelOpened = false;
            pressedAtMs = System.currentTimeMillis();
            holdKeyCode = event.getKey();
        } else if (action == GLFW.GLFW_RELEASE) {
            if (!holding) {
                return;
            }
            boolean wasLongPress = wheelOpened;
            holding = false;
            wheelOpened = false;
            if (wasLongPress || mc.screen != null) {
                // 轮盘自己处理松开确认；这里不再补发，避免一次按键换弹两次
                return;
            }
            if (!TaczClientReload.hasGunInMainHand(mc)) {
                return;
            }
            shortPress(mc);
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            // 掉线/切世界时清掉按键状态，避免「按住」状态泄漏到下次进入
            holding = false;
            wheelOpened = false;
            return;
        }
        ensureTaczReloadKeyReleased(mc);
        if (!holding || wheelOpened || mc.screen != null) {
            return;
        }
        // W11 需求②：换手/切到非枪械后不再升级成轮盘
        if (!TaczClientReload.hasGunInMainHand(mc)) {
            holding = false;
            wheelOpened = false;
            return;
        }
        int holdMs = BulletConfig.get().reloadKeyHoldMs();
        if (System.currentTimeMillis() - pressedAtMs >= holdMs) {
            wheelOpened = true;
            mc.setScreen(new BulletLevelWheelScreen(holdKeyCode));
        }
    }

    /** 短按：先同步选中「弹种 × 等级」，再由客户端触发 TACZ 换弹（动画/音效只在客户端有）。 */
    private static void shortPress(Minecraft mc) {
        if (!TaczRuntime.taczLoaded()) {
            return;
        }
        if (mc.player == null || mc.player.isSpectator()) {
            return;
        }
        // W13 #7：短按=按「最高可用条目」换弹（可能是某个具体弹种，而不是笼统的最高等级）
        ClientBulletState.AmmoEntry highest = ClientBulletState.highestAmmoEntry();
        if (highest == null) {
            // 服务端还没下发任何可用条目 → 回退旧语义，让服务端自己挑最高可用
            TaczClientReload.selectThenReload(0);
            return;
        }
        // 选级包在 TaczClientReload 内部先发出，随后才触发 TACZ 换弹（TCP 保序）
        TaczClientReload.selectThenReload(highest.ammoId(), highest.level());
    }

    /**
     * 解绑 TACZ 原版换弹键（R），避免同一次按键触发两次换弹。
     *
     * <p>只在 TACZ 已加载时执行一次；找不到该键位（玩家改过名字 / TACZ 版本不同）或抛异常
     * 都只记一条 debug 日志，不重试、不影响其它功能。</p>
     */
    private static void ensureTaczReloadKeyReleased(Minecraft mc) {
        if (taczKeyHandled || !TaczRuntime.taczLoaded()) {
            return;
        }
        taczKeyHandled = true;
        try {
            for (KeyMapping mapping : mc.options.keyMappings) {
                if (mapping == null || !TACZ_RELOAD_KEY_NAME.equals(mapping.getName())) {
                    continue;
                }
                if (mapping.isUnbound()) {
                    return;
                }
                mapping.setKeyModifierAndCode(KeyModifier.NONE, InputConstants.UNKNOWN);
                DeltaNexus.LOGGER.info("[DN] 换弹键已由三角联结接管：短按换弹 / 长按打开子弹等级轮盘");
                return;
            }
            DeltaNexus.LOGGER.debug("[DN] 未找到 TACZ 换弹键位 '{}'，跳过接管", TACZ_RELOAD_KEY_NAME);
        } catch (Throwable t) {
            DeltaNexus.LOGGER.debug("[DN] 接管 TACZ 换弹键失败: {}", t.getMessage());
        }
    }
}
