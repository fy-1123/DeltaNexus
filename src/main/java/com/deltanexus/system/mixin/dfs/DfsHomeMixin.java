package com.deltanexus.system.mixin.dfs;

import com.deltanexus.system.client.gui.MatchLobbyScreen;
import com.deltanexus.system.compat.dfs.DfsLinkConfig;
import com.deltanexus.system.match.core.MatchType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 把 DFS 的图1（{@code HomeScreen}，标题「可进入地区」）<b>接管成我们的战局大厅</b>
 * （用户 m13853，B11-5e）。
 *
 * <h2>★ 这一版推翻了上一版的语义，别再改回去</h2>
 *
 * <p><b>上一版（B11-5b / B11-5d，用户 m12193 + m12387）</b>：「禁用图一」= 那个界面
 * <b>用不了</b>——入口被拦住，已经停在那里会被替换成一块纯色底（不画标题、不画地区卡片、
 * 不画按钮），点击一律吞掉。当时用户要的是「关掉这个界面」。</p>
 *
 * <p><b>用户 m13853 原话</b>：<i>「然后我不是让你把这个改成我们的对局吗」</i>。
 * 也就是说要的不是「砸掉别人的界面」，而是「把它换成我们的界面」——玩家点「无目标」应该
 * 直接看到<b>三角联结的战局大厅</b>，而不是一块黑屏或者一个空壳。</p>
 *
 * <p>于是三个注入点全部改义：</p>
 * <ul>
 *   <li>{@code m_88315_ = render(GuiGraphics,int,int,float)} HEAD：接管生效时只铺一块纯色底
 *       （与 DFS 这个界面自己的背景色一致），<b>原界面一个像素都不画</b>——重定向发生在
 *       {@code init} 返回后、下一帧才生效，中间这一帧必须挡住，否则玩家会闪一眼别人的界面。</li>
 *   <li>{@code m_7856_ = init()} RETURN：<b>重定向</b>到 {@code MatchLobbyScreen}。
 *       放 RETURN 而不是 HEAD，因为原方法体第一句就是 {@code widgets()}，
 *       而且重定向要排在控件装好之后，这样 DFS 自己的收尾逻辑不会在切屏后又把东西加回来。</li>
 *   <li>{@code m_86600_ = tick()} HEAD 取消：这个界面每 40 tick 会给服务端发一次快照请求
 *       （{@code send(0, NONE, 0)}）。界面都要被换掉了，没必要继续打服务端。</li>
 * </ul>
 *
 * <h2>★ 三个注入点的描述符全部按 {@code javap} 实测（2026-11-20 崩服修复的教训）</h2>
 *
 * <p>B11-5d 崩过一次服：上一版把「吞点击」挂在 {@code m_6050_} 上、签名称写成 {@code (DDI)Z}，
 * 而 <b>{@code m_6050_} 实际是 {@code mouseScrolled(DDD)Z}（滚轮），第三个参数是 {@code double}</b>。
 * 描述符对不上，Mixin 在 APPLY 阶段直接抛
 * {@code InvalidInjectionException: Expected (DDD...)V but found (DDI...)V}，把客户端整个崩掉
 * （崩溃报告 {@code crash-2026-11-20_17.05.25-client.txt}）。</p>
 *
 * <p><b>★ 顺带纠正一个曾经搞错的认知</b>：{@code require = 0} <b>不能</b>防止描述符错误。
 * 它只负责「注入点找不到时静默跳过」；一旦注入点找到了、但回调参数与方法签名不匹配，
 * 照样在 APPLY 阶段抛 {@code InvalidInjectionException}，而且是<b>致命</b>的。
 * 所以软依赖 Mixin 的正确做法是：<b>每次改注入点都拿 {@code javap} 核对一遍真实签名</b>。</p>
 *
 * <p><b>为什么不在这个类里拦点击</b>：{@code HomeScreen} 自己<b>没有覆写
 * {@code m_6375_}（mouseClicked）</b>——点击是父类 {@code Screen} 分发给 {@code children}
 * 里的控件处理的。也就是说「在 HomeScreen 上拦点击」这个注入点根本不存在。
 * 现在干脆连控件都不用清了：{@code init} 返回后直接把整个界面换掉。</p>
 *
 * <p><b>为什么入口还要在 {@code DfsStartGameMixin} 里再拦一道</b>：那边在
 * {@code isNoTargetClicked} 命中时直接吞掉点击并打开大厅，<b>连 {@code new HomeScreen} 都不执行</b>。
 * 这条是主路径（不闪屏、不发多余包）；本类的三个注入点是第二道保险，覆盖
 * 「玩家已经停在该界面上，管理员此时才把开关打开」以及「DFS 内部有别的地方 new 了这个界面」。</p>
 *
 * <p><b>{@code @Pseudo} / {@code require = 0} / {@code remap = false}</b>：与
 * {@code DfsWorkbenchDataMixin} 同一套理由——DFS 是软依赖，目标类缺失或版本不同时
 * 静默跳过；{@code m_88315_} 这类名字虽然是 SRG 形式，但这里是 DFS 编译产物里的真实
 * 方法名，不在本模组 refmap 内，走 remap 会被改错。</p>
 *
 * <p><b>放 {@code "client"} 数组</b>：本类引用 {@code GuiGraphics} / {@code Screen}，
 * 专用服务端不该加载。</p>
 */
@Pseudo
@Mixin(targets = "com.rzy.dealt_force_skills.client.screen.HomeScreen", remap = false)
public class DfsHomeMixin {

    /** 纯色底的填充色：沿用 DFS 这个界面自己的背景色 {@code -15853543}（{@code 0xFF0E0F19}）。 */
    private static final int SOLID_BG = 0xFF0E0F19;

    /**
     * 接管生效时只铺纯色底，不画任何原界面内容。
     *
     * <p>用窗口的 GUI 尺寸铺满（这个界面本来就是一整屏），而不是从 {@code GuiGraphics} 猜。</p>
     *
     * <p>这里<b>不</b>再区分「战局开关关着」的情况：{@link DfsLinkConfig#homeTakeoverActive()}
     * 已经把「战局关掉就不接管」判掉了，所以能走到这里的都是真的要接管。</p>
     */
    @Inject(method = "m_88315_", at = @At("HEAD"), cancellable = true, require = 0)
    private void dn$blankOut(GuiGraphics graphics, int mouseX, int mouseY, float partialTick,
                             CallbackInfo ci) {
        try {
            if (!DfsLinkConfig.homeTakeoverActive()) {
                return;
            }
            if (graphics == null) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft == null) {
                return;
            }
            int width = minecraft.getWindow().getGuiScaledWidth();
            int height = minecraft.getWindow().getGuiScaledHeight();
            graphics.fill(0, 0, width, height, SOLID_BG);
            ci.cancel();
        } catch (Throwable ignored) {
            // 注入点绝不抛：抛了就是把 DFS 的界面打崩。放行原渲染，行为与未装本模组一致。
        }
    }

    /**
     * 接管生效时把界面换成我们的战局大厅。
     *
     * <p><b>为什么挂 {@code m_7856_}（{@code init}）的 RETURN 而不是 HEAD</b>：
     * 原方法体第一句就是 {@code widgets()}，HEAD 时界面还没装完；而且 RETURN 之后
     * 本帧的初始化已经收尾，切屏不会被后续的装填逻辑打断。</p>
     *
     * <p><b>为什么 {@code mc.execute}</b>：{@code init} 是在 {@code setScreen} 的调用栈里跑的，
     * 直接在栈内再 {@code setScreen} 会在原界面还没挂完时替换掉它。排到下一个客户端 tick
     * 执行，与本模组 {@code MatchLobbyScreen.open} 的做法一致。</p>
     *
     * <p>用 {@code (Screen)(Object) this} 而不是 {@code @Shadow}：字符串 {@code targets}
     * 形式下没法声明 {@code @Shadow}（同 {@code DfsStartGameMixin} 读私有字段的理由）。</p>
     */
    @Inject(method = "m_7856_", at = @At("RETURN"), require = 0)
    private void dn$redirectToLobby(CallbackInfo ci) {
        try {
            if (!DfsLinkConfig.homeTakeoverActive()) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft == null || minecraft.player == null) {
                return;
            }
            // 只在「当前界面确实是这个 HomeScreen」时才换，避免玩家已经切走之后又被拽回来。
            Screen self = (Screen) (Object) this;
            minecraft.execute(() -> {
                if (Minecraft.getInstance().screen != self) {
                    return;
                }
                MatchLobbyScreen.open(MatchType.RAID);
            });
        } catch (Throwable ignored) {
            // 同上：静默放行。
        }
    }

    /** 接管生效时不再每 40 tick 向服务端要一次快照。 */
    @Inject(method = "m_86600_", at = @At("HEAD"), cancellable = true, require = 0)
    private void dn$skipTick(CallbackInfo ci) {
        try {
            if (DfsLinkConfig.homeTakeoverActive()) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // 同上：静默放行。
        }
    }
}
