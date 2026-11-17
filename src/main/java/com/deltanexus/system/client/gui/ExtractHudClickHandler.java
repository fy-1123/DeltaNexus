package com.deltanexus.system.client.gui;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.extract.ClientExtractState;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 撤离点 HUD 的点击处理（B11，用户 m08885 第 6 条）。
 *
 * <p><b>为什么需要单独一个类</b>：GUI 覆盖层（{@code RegisterGuiOverlaysEvent}）不是
 * {@code Screen}，收不到 {@code mouseClicked}；而游戏进行中鼠标又被锁在屏幕中心，本来也没有
 * 可用的点击事件。所以这里挂 {@link ScreenEvent.MouseButtonPressed.Pre}——<b>只有当某个界面
 * 打开着</b>（例如按 V 打开的 {@link ExtractListScreen}，或玩家自己开了背包）时才可能收到鼠标事件。
 * 在这种情况下，如果鼠标点落在右侧撤离点面板的某一行上，就切换那个点的标记并<b>取消</b>事件，
 * 免得同一次点击又被下层界面吃一遍。</p>
 *
 * <p><b>为什么不直接改 {@link ExtractListScreen}</b>：那个界面是专门给标记用的，玩家在战局里
 * 未必会按 V。把点击能力挂到常驻的右侧 HUD 上，玩家开着背包/地图时也能顺手点一下。</p>
 *
 * <p><b>行矩形从哪来</b>：{@link ExtractHudOverlay} 每帧渲染时把画出来的行记进
 * {@code LAST_ROWS}，本类只读。面板隐藏时那份快照是空表，所以永远不会命中看不见的行。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ExtractHudClickHandler {

    private ExtractHudClickHandler() {
    }

    @SubscribeEvent
    public static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() != 0) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        // HUD 是屏幕坐标；Screen 的鼠标坐标也是 GUI 缩放后的屏幕坐标，两者同一套坐标系。
        double mouseX = event.getMouseX();
        double mouseY = event.getMouseY();
        for (ExtractHudOverlay.HitRow row : ExtractHudOverlay.lastRows()) {
            if (mouseX < row.x() || mouseX > row.x() + row.w()
                    || mouseY < row.y() || mouseY > row.y() + row.h()) {
                continue;
            }
            // 再点同一个 = 取消标记，否则玩家没法表达「我不去这个了」
            ClientExtractState.mark(ClientExtractState.isMarked(row.pointId()) ? "" : row.pointId());
            event.setCanceled(true);
            return;
        }
        // 没命中就不碰事件：玩家的其它界面操作（背包拖拽等）必须照常
    }
}
