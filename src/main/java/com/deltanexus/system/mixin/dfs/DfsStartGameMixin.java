package com.deltanexus.system.mixin.dfs;

import com.deltanexus.system.client.gui.MatchLobbyScreen;
import com.deltanexus.system.compat.dfs.DfsLinkConfig;
import com.deltanexus.system.match.core.MatchType;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SLoadoutOpenPacket;
import java.lang.reflect.Field;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 把 DFS 开始游戏页右下角的「行前战备」按钮接到本模组的行前战备界面（B11 第 5 条）。
 *
 * <p><b>DFS 那边的现状</b>：{@code mccfk.DeltaForce.java.client.screen.StartGameScreen}
 * 无条件把按钮画出来（{@code pre_battle_rep.png}，496×57 缩到 0.4 → 显示 198×22），
 * 并在 {@code DFGUI_MAIN.m_6375_(double, double, int)}（= {@code mouseClicked}）里调
 * {@code StartGameScreen.isPreBattleRepClicked(localX, localY, refW, refH)}；
 * <b>但 DFS 拿到 {@code true} 之后只做一件事：{@code return true;} —— 吞掉点击，什么都不开。</b>
 * 那个静态方法在全 jar 里零外部调用者，是留给别的模组接的钩子。</p>
 *
 * <p><b>★ 为什么不用 {@code cir.getReturnValue()} 判命中（踩过的坑，不要改回去）</b>：
 * 最初本类在 {@code INVOKE isPreBattleRepClicked ... shift = AFTER} 处读
 * {@code cir.getReturnValue()}，看起来「DFS 已经算完了，直接读结果最省事」。
 * <b>但 {@code shift = AFTER} 只表示目标调用执行完毕，{@code m_6375_} 本身还没返回</b>，
 * 此时 {@code CallbackInfoReturnable} 里的返回值仍是初始值 {@code null} ——
 * 于是 {@code Boolean.TRUE.equals(null)} 恒为 false，注入的代码每次都提前放行，
 * 表现就是「日志里 Mixing 成功、按钮却点不开」（用户 m12193「行前战备点不了」）。
 * 现在改为<b>自己复算命中区</b>，不再依赖 DFS 的返回值。</p>
 *
 * <p><b>为什么仍然挂在 {@code INVOKE ... shift = AFTER} 而不是方法 HEAD</b>：
 * {@code m_6375_} 在走到这个 INVOKE 之前已经依次处理了
 * 覆盖层（{@code hasOpenOverlay} → {@code handleOverlayClick}）、页签点击、子界面点击、
 * 底部按钮行（{@code handleBottomButtonClick}）。挂在 HEAD 会抢在这些之前，
 * 可能把本该给覆盖层/页签的点击吃掉。挂在 AFTER 时那些分支都已判完，
 * 只剩「行前战备」与它后面的「无目标」「设置图标」三个互不重叠的角落按钮，
 * 语义边界最干净。</p>
 *
 * <p><b>为什么用反射读字段</b>：字符串 {@code targets} 下无法 {@code @Shadow} 声明
 * {@code offsetX} / {@code offsetY} / {@code uiScale} / {@code refW} / {@code refH}
 * （编译器看不到目标类，字段名会被当成自己类的成员而编译失败）。
 * 反射只发生在<b>点击</b>路径上（一次点击一次），不在每帧渲染路径上，
 * 而且 {@link Field} 对象解析一次就缓存，代价可以忽略。</p>
 *
 * <p><b>{@code require = 0} + {@code @Pseudo} 的理由</b>（与 {@code DfsWorkbenchDataMixin} 一致）：
 * DFS 是软依赖，版本不同方法体可能变。目标类或注入点缺失时静默跳过，
 * 而不是让整个客户端启动失败。</p>
 *
 * <p><b>{@code remap = false} 的理由</b>：{@code m_6375_} 虽然形如 SRG 名，但这里是
 * <b>DFS 自己的方法名</b>（DFS 编译时按 MC 映射把自己的 {@code mouseClicked} 也改成了 {@code m_6375_}），
 * 它不在本模组的 refmap 里，走 remap 会被改错。</p>
 *
 * <p><b>放 {@code "client"} 数组而不是 {@code "mixins"}</b>：本 Mixin 引用
 * {@code net.minecraft.client.Minecraft} 与客户端网络包，专用服务端不该加载它。</p>
 */
@Pseudo
@Mixin(targets = "mccfk.DeltaForce.java.client.screen.DFGUI_MAIN", remap = false)
public class DfsStartGameMixin {

    /** 命中区宽度（像素，画布坐标）：DFS 的贴图 496×57 按 0.4 缩放后的显示尺寸。 */
    private static final int BUTTON_W = 198;
    /** 命中区高度（像素，画布坐标）。 */
    private static final int BUTTON_H = 22;

    /** 反射缓存的字段；解析失败置 {@link #FIELDS_FAILED} 后不再重试。 */
    private static volatile Field fieldOffsetX;
    private static volatile Field fieldOffsetY;
    private static volatile Field fieldUiScale;
    private static volatile Field fieldRefW;
    private static volatile Field fieldRefH;
    private static volatile boolean FIELDS_RESOLVED;
    private static volatile boolean FIELDS_FAILED;

    /**
     * 在 DFS 判完「行前战备按钮是否被点」之后接管。
     *
     * <p>命中判定自己复算（见类 javadoc 里那段踩坑说明），三件事同时成立才打开界面：
     * ① 点击落在按钮矩形内；② 联动开关 {@code raidEnabled} 为真；③ 玩家对象存在。
     * 任一不成立就原样放行——DFS 自己那句 {@code return true} 继续吞掉点击，
     * 行为与装本模组前完全一致。</p>
     */
    @Inject(method = "m_6375_",
            at = @At(value = "INVOKE",
                    target = "Lmccfk/DeltaForce/java/client/screen/StartGameScreen;"
                            + "isPreBattleRepClicked(IIII)Z",
                    shift = At.Shift.AFTER),
            cancellable = true, require = 0)
    private void dn$openLoadout(double mouseX, double mouseY, int button,
                                CallbackInfoReturnable<Boolean> cir) {
        try {
            if (button != 0) {
                return;
            }
            if (!hitPreBattleRep(this, mouseX, mouseY)) {
                return;
            }
            if (!DfsLinkConfig.raidEnabled()) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft == null || minecraft.player == null) {
                return;
            }
            // 战备界面是真容器菜单（LoadoutMenu），必须由服务端 openMenu 建起来，
            // 客户端只能发请求包。这与大厅「战备」按钮走的是同一条路。
            PacketHandler.sendToServer(new C2SLoadoutOpenPacket());
            cir.setReturnValue(true);
        } catch (Throwable ignored) {
            // 注入点绝不抛：抛了就是把 DFS 的开始游戏页打崩。静默放行，DFS 原行为不变。
        }
    }

    /**
     * 复算 {@code StartGameScreen.isPreBattleRepClicked} 的命中判定。
     *
     * <p>DFS 的原式（字节码 offset 4679 起，逐条对过）：</p>
     * <pre>
     * y4 = refH - 20;                    // 底部按钮行上沿
     * x5 = refW - refW * 2 / 100 - 198;  // 右边缘往左 2% 再左移一个按钮宽
     * y6 = y4 - 10;                      // 再上移 10
     * y7 = y6 - 22;                      // 按钮上沿（高 22）
     * 命中 = mouseX ∈ [x5, x5+198) &amp;&amp; mouseY ∈ [y7, y7+22)
     * </pre>
     *
     * <p>入参是<b>画布坐标</b>，所以先用 {@code (mouseX - offsetX) / uiScale} 换算。
     * 任何一步取不到字段就返回 false（= 不接管），绝不猜。</p>
     */
    private static boolean hitPreBattleRep(Object screen, double mouseX, double mouseY) {
        if (!resolveFields(screen.getClass())) {
            return false;
        }
        try {
            int offsetX = fieldOffsetX.getInt(screen);
            int offsetY = fieldOffsetY.getInt(screen);
            float uiScale = fieldUiScale.getFloat(screen);
            int refW = fieldRefW.getInt(screen);
            int refH = fieldRefH.getInt(screen);
            if (uiScale <= 0.0F || refW <= 0 || refH <= 0) {
                return false;
            }
            int localX = (int) ((mouseX - offsetX) / uiScale);
            int localY = (int) ((mouseY - offsetY) / uiScale);

            int y4 = refH - 20;
            int x5 = refW - refW * 2 / 100 - BUTTON_W;
            int y6 = y4 - 10;
            int y7 = y6 - BUTTON_H;
            return localX >= x5 && localX < x5 + BUTTON_W
                    && localY >= y7 && localY < y7 + BUTTON_H;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 把「无目标」入口换成<b>我们的战局大厅</b>（用户 m13853，B11-5e）。
     *
     * <p><b>★ 这一版推翻了 m12387 的拍板</b>：旧版是「禁用图一 = 用不了」，命中就
     * {@code setReturnValue(true)} 吞掉点击、连界面都不打开。用户 m13853 原话是
     * <i>「然后我不是让你把这个改成我们的对局吗」</i>——要的不是砸掉别人的入口，
     * 而是把它<b>接到我们的界面上</b>。所以现在命中后直接
     * {@code MatchLobbyScreen.open(MatchType.RAID)}，然后照样吞掉点击（不让 DFS
     * 再 {@code new HomeScreen}）。</p>
     *
     * <p><b>为什么先开大厅再 {@code setReturnValue(true)}</b>：{@code open} 内部走
     * {@code mc.execute(...)} 排到下一 tick 才 {@code setScreen}，所以这里吞掉点击
     * 之后 DFS 那一段 {@code new HomeScreen(this)} 不会执行，下一帧玩家看到的是战局大厅。
     * 顺序反过来的话，DFS 会先 setScreen 一个 HomeScreen，再由我们盖掉——会闪一帧。</p>
     *
     * <p>为什么挂在 {@code INVOKE isNoTargetClicked ... shift = AFTER}：那个调用返回后
     * 紧跟着就是 {@code new HomeScreen(this)} + {@code setScreen}，中间没有别的判定，
     * 在这里 {@code setReturnValue(true)} 就能把整段跳过去。与「行前战备」同一个理由——
     * 不能挂 HEAD，否则会抢在覆盖层/页签/底部按钮之前。</p>
     */
    @Inject(method = "m_6375_",
            at = @At(value = "INVOKE",
                    target = "Lmccfk/DeltaForce/java/client/screen/StartGameScreen;"
                            + "isNoTargetClicked(IIII)Z",
                    shift = At.Shift.AFTER),
            cancellable = true, require = 0)
    private void dn$openLobbyInstead(double mouseX, double mouseY, int button,
                                     CallbackInfoReturnable<Boolean> cir) {
        try {
            if (button != 0) {
                return;
            }
            // 战局总开关关掉时大厅里全是灰按钮，接管过去比不接管更糟 → 这个组合下不接管。
            if (!DfsLinkConfig.homeTakeoverActive()) {
                return;
            }
            // 命中判定与「行前战备」同源：先换算到画布坐标，再复算 DFS 的矩形。
            if (!hitNoTarget(this, mouseX, mouseY)) {
                return;
            }
            if (Minecraft.getInstance() == null || Minecraft.getInstance().player == null) {
                return;
            }
            MatchLobbyScreen.open(MatchType.RAID);
            cir.setReturnValue(true);
        } catch (Throwable ignored) {
            // 注入点绝不抛。
        }
    }

    /**
     * 复算 {@code StartGameScreen.isNoTargetClicked} 的命中判定。
     *
     * <p>前四步与 {@link #hitPreBattleRep} 完全相同，只有最后一步不同：
     * 「无目标」卡片在「行前战备」按钮<b>上方 76+1 像素</b>处，高 76。</p>
     * <pre>
     * y4 = refH - 20;
     * x5 = refW - refW * 2 / 100 - 198;
     * y6 = y4 - 10;
     * y7 = y6 - 22;          // 行前战备按钮上沿
     * y8 = y7 - 1 - 76;      // 无目标卡片上沿
     * 命中 = mouseX ∈ [x5, x5+198) &amp;&amp; mouseY ∈ [y8, y8+76)
     * </pre>
     */
    private static boolean hitNoTarget(Object screen, double mouseX, double mouseY) {
        if (!resolveFields(screen.getClass())) {
            return false;
        }
        try {
            int offsetX = fieldOffsetX.getInt(screen);
            int offsetY = fieldOffsetY.getInt(screen);
            float uiScale = fieldUiScale.getFloat(screen);
            int refW = fieldRefW.getInt(screen);
            int refH = fieldRefH.getInt(screen);
            if (uiScale <= 0.0F || refW <= 0 || refH <= 0) {
                return false;
            }
            int localX = (int) ((mouseX - offsetX) / uiScale);
            int localY = (int) ((mouseY - offsetY) / uiScale);

            int y4 = refH - 20;
            int x5 = refW - refW * 2 / 100 - BUTTON_W;
            int y6 = y4 - 10;
            int y7 = y6 - BUTTON_H;
            int y8 = y7 - 1 - 76;
            return localX >= x5 && localX < x5 + BUTTON_W
                    && localY >= y8 && localY < y8 + 76;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 解析一次字段并缓存；失败置 {@code FIELDS_FAILED}，后续调用直接返回 false。 */
    private static boolean resolveFields(Class<?> screenClass) {
        if (FIELDS_RESOLVED) {
            return true;
        }
        if (FIELDS_FAILED) {
            return false;
        }
        synchronized (DfsStartGameMixin.class) {
            if (FIELDS_RESOLVED) {
                return true;
            }
            if (FIELDS_FAILED) {
                return false;
            }
            try {
                Field offsetX = screenClass.getDeclaredField("offsetX");
                Field offsetY = screenClass.getDeclaredField("offsetY");
                Field uiScale = screenClass.getDeclaredField("uiScale");
                Field refW = screenClass.getDeclaredField("refW");
                Field refH = screenClass.getDeclaredField("refH");
                offsetX.setAccessible(true);
                offsetY.setAccessible(true);
                uiScale.setAccessible(true);
                refW.setAccessible(true);
                refH.setAccessible(true);
                fieldOffsetX = offsetX;
                fieldOffsetY = offsetY;
                fieldUiScale = uiScale;
                fieldRefW = refW;
                fieldRefH = refH;
                FIELDS_RESOLVED = true;
                return true;
            } catch (Throwable ignored) {
                FIELDS_FAILED = true;
                return false;
            }
        }
    }
}
