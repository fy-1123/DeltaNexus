package com.deltanexus.system.client.gui;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.extract.ClientExtractState;
import com.deltanexus.system.client.hud.DnHudConfig;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.List;

/**
 * 撤离点范围的世界空间渲染（B11，用户 m08885 第 6 条）。
 *
 * <p><b>需求原话</b>：「使用绿（可以撤离）、白（不可以，或需要条件）来显示标注撤离点撤离范围，
 * 如果是 box 就渲染边框，如果是圆柱体就在地面上渲染一个圆。」</p>
 *
 * <p><b>绿/白的判据</b>（用户 m09194 拍板）：看<b>该撤离点的条件</b>当前是否满足
 * （拉闸开没开 / 物品齐没齐 / 货币够不够），<b>与玩家站在哪里无关</b>。这个判定由服务端算好
 * 放进 {@code S2CExtractionStatesPacket.Entry.usable}，客户端只负责上色——
 * 客户端算不了拉闸状态，也不该重算一遍。</p>
 *
 * <p><b>为什么挂在 {@link RenderLevelStageEvent}</b>：这是 Forge 1.20.1 唯一能拿到
 * 「世界坐标系 PoseStack + 投影矩阵 + Camera」的客户端事件（javap 核实
 * {@code ForgeHooksClient.dispatchRenderStage} 的构造参数）。</p>
 *
 * <p><b>★ 阶段选择的坑（B11 实测踩到）</b>：最初选了
 * {@code Stage.AFTER_TRANSLUCENT_BLOCKS}，看起来语义最贴（「画在方块之后」），但
 * <b>那个 Stage 在 1.20.1 根本不会被每帧派发</b>：{@code LevelRenderer.renderLevel} 里只
 * {@code dispatchRenderStage(Stage, ...)} 六个 stage —— {@code AFTER_SKY} /
 * {@code AFTER_ENTITIES} / {@code AFTER_BLOCK_ENTITIES} / {@code AFTER_PARTICLES}（两次）/
 * {@code AFTER_WEATHER}（两次）；{@code AFTER_SOLID_BLOCKS} / {@code AFTER_CUTOUT_*} /
 * {@code AFTER_TRANSLUCENT_BLOCKS} / {@code AFTER_TRIPWIRE_BLOCKS} 只能通过
 * {@code dispatchRenderStage(RenderType, ...)} 这条路径触发，而它只在
 * {@code LevelRenderer.renderChunkLayer} 末尾调用——**该层没有可渲染区块时整条路径不执行**。
 * 结果就是「范围框时有时无，空旷处完全不显示」，而且没有任何报错。</p>
 *
 * <p>所以这里改用 {@link RenderLevelStageEvent.Stage#AFTER_PARTICLES}：它在
 * {@code renderLevel} 里无条件派发（实体 / 方块实体 / 粒子都画完了），位置正合适——
 * 范围线会被前面的实体挡住（有空间感），又不会被方块盖掉，也不会盖住第一人称手臂。</p>
 *
 * <p><b>坐标系</b>：这个阶段的 {@code PoseStack} 已经含相机旋转（view 矩阵），但没有平移，
 * 所以画世界坐标前必须 {@code translate(-cam.x, -cam.y, -cam.z)}——这也是 Forge 官方文档
 * {@code concepts/events.md} 里 {@code RenderLevelStageEvent} 示例的标准写法。</p>
 *
 * <p><b>和 {@link ExtractMarkerOverlay} 的分工</b>：本类画<b>世界里</b的范围框（会被方块遮挡，
 * 是「这块地能撤」的空间提示）；标记图标是<b>屏幕上</b>的穿透图标，画在 HUD 层，
 * 由 {@link ExtractMarkerOverlay} 负责。两者都读同一份 {@link ClientExtractState}。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ExtractRangeRenderer {

    /** 条件满足时的线色（绿）：现在站进去就能开始撤离倒计时。 */
    private static final float GREEN_R = 0.30F;
    private static final float GREEN_G = 0.95F;
    private static final float GREEN_B = 0.42F;

    /** 条件不满足时的线色（白）：范围能看见，但站进去也不会开始倒计时。 */
    private static final float WHITE_R = 0.88F;
    private static final float WHITE_G = 0.88F;
    private static final float WHITE_B = 0.88F;

    /** 线的不透明度。太低在亮地形上看不清，太高会盖住地形细节。 */
    private static final float ALPHA = 0.85F;

    /** 地面圆的分段数：48 段在半径 8 格时每段约 1 格，视觉上已经是圆。 */
    private static final int CIRCLE_SEGMENTS = 48;

    /**
     * 本帧的 view 矩阵（世界 → 相机，只含旋转）。
     *
     * <p>给 {@link ExtractMarkerOverlay} 做世界→屏幕投影用。HUD 层拿不到 PoseStack 和投影矩阵，
     * 只能在这里抓一帧存下来。同一帧内渲染阶段先于 GUI 阶段，所以顺序是安全的。</p>
     */
    private static Matrix4f lastViewMatrix;
    /** 本帧的投影矩阵。 */
    private static Matrix4f lastProjectionMatrix;
    /** 本帧的相机位置。 */
    private static Vec3 lastCameraPos;

    private ExtractRangeRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        // 见类 javadoc「阶段选择的坑」：只有这个 stage 是 renderLevel 每帧无条件派发的。
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }
        // 每帧都刷新投影缓存：即使范围框关掉，标记图标也要用它做投影
        captureMatrices(event);

        if (!DnHudConfig.get().extractShowRange()) {
            return;
        }
        List<ClientExtractState.Entry> states = ClientExtractState.states();
        if (states.isEmpty()) {
            return;
        }
        String dimension = minecraft.level.dimension().location().toString();
        Camera camera = event.getCamera();
        Vec3 cameraPos = camera.getPosition();
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        VertexConsumer consumer = buffers.getBuffer(RenderType.lines());

        poseStack.pushPose();
        // 世界坐标 → 相机坐标：这个阶段的 PoseStack 只有旋转，没有平移
        poseStack.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);

        boolean drew = false;
        for (ClientExtractState.Entry entry : states) {
            if (entry == null || !entry.hasGeometry()) {
                continue;
            }
            if (entry.dimension() == null || !entry.dimension().equals(dimension)) {
                // 别的维度里的范围不画：给一个永远走不到的框只会让人以为走错了
                continue;
            }
            float red = entry.usable() ? GREEN_R : WHITE_R;
            float green = entry.usable() ? GREEN_G : WHITE_G;
            float blue = entry.usable() ? GREEN_B : WHITE_B;
            if (entry.boxShape()) {
                LevelRenderer.renderLineBox(poseStack, consumer,
                        entry.g0(), entry.g1(), entry.g2(),
                        entry.g3(), entry.g4(), entry.g5(),
                        red, green, blue, ALPHA);
            } else if (entry.cylinderShape()) {
                drawCylinder(poseStack, consumer, entry, red, green, blue);
            }
            drew = true;
        }
        poseStack.popPose();

        if (drew) {
            // 立刻 flush：不 flush 的话线要等本阶段结束才画，会和后面批次抢深度缓冲
            buffers.endBatch(RenderType.lines());
        }
    }

    /**
     * 圆柱范围：地面一个整圆 + 四条竖直母线。
     *
     * <p>只画一个圆的话，玩家分不清这是「地面上的一块圆形区域」还是「一根柱子」；
     * 加四条母线就有了高度感，也顺带标出了半径的四等分方向。</p>
     *
     * <p>{@code g0..g4} = x / y / z / radius / height（服务端 {@code geometryOf} 的约定）。</p>
     */
    private static void drawCylinder(PoseStack poseStack, VertexConsumer consumer,
                                     ClientExtractState.Entry entry,
                                     float red, float green, float blue) {
        double cx = entry.g0();
        double baseY = entry.g1();
        double cz = entry.g2();
        double radius = entry.g3();
        double topY = baseY + entry.g4();

        // 地面圆
        for (int i = 0; i < CIRCLE_SEGMENTS; i++) {
            double a0 = 2.0D * Math.PI * i / CIRCLE_SEGMENTS;
            double a1 = 2.0D * Math.PI * (i + 1) / CIRCLE_SEGMENTS;
            line(poseStack, consumer,
                    cx + Math.cos(a0) * radius, baseY, cz + Math.sin(a0) * radius,
                    cx + Math.cos(a1) * radius, baseY, cz + Math.sin(a1) * radius,
                    red, green, blue, 0.0F, 1.0F, 0.0F);
        }
        // 四条母线（0°/90°/180°/270°）
        for (int i = 0; i < 4; i++) {
            double angle = 2.0D * Math.PI * i / 4.0D;
            double x = cx + Math.cos(angle) * radius;
            double z = cz + Math.sin(angle) * radius;
            line(poseStack, consumer, x, baseY, z, x, topY, z,
                    red, green, blue, 0.0F, 0.0F, 0.0F);
        }
    }

    /** 画一条线（{@code RenderType.lines()} 的顶点格式是 POSITION_COLOR_NORMAL，法线随便给）。 */
    private static void line(PoseStack poseStack, VertexConsumer consumer,
                             double x0, double y0, double z0,
                             double x1, double y1, double z1,
                             float red, float green, float blue,
                             float nx, float ny, float nz) {
        Matrix4f matrix = poseStack.last().pose();
        consumer.vertex(matrix, (float) x0, (float) y0, (float) z0)
                .color(red, green, blue, ALPHA)
                .normal(nx, ny, nz)
                .endVertex();
        consumer.vertex(matrix, (float) x1, (float) y1, (float) z1)
                .color(red, green, blue, ALPHA)
                .normal(nx, ny, nz)
                .endVertex();
    }

    private static void captureMatrices(RenderLevelStageEvent event) {
        PoseStack poseStack = event.getPoseStack();
        // 注意：绝不能用 PoseStack.clear() 判断「有没有矩阵」——那个方法会把整摞 pose 弹掉重建，
        // 调用它等于把原版的渲染状态毁了。只取 last() 就够了。
        lastViewMatrix = poseStack == null ? null : new Matrix4f(poseStack.last().pose());
        lastProjectionMatrix = event.getProjectionMatrix() == null
                ? null
                : new Matrix4f(event.getProjectionMatrix());
        Camera camera = event.getCamera();
        lastCameraPos = camera == null ? null : camera.getPosition();
    }

    /** @return 本帧的 view 矩阵（世界 → 相机）；尚未渲染过世界时返回 null。 */
    static Matrix4f lastViewMatrix() {
        return lastViewMatrix;
    }

    /** @return 本帧的投影矩阵；尚未渲染过世界时返回 null。 */
    static Matrix4f lastProjectionMatrix() {
        return lastProjectionMatrix;
    }

    /** @return 本帧的相机位置；尚未渲染过世界时返回 null。 */
    static Vec3 lastCameraPos() {
        return lastCameraPos;
    }
}
