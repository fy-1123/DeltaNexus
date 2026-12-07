package com.deltanexus.system.client.scene;

import java.util.List;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.network.packet.S2CConfigScenePacket;
import com.deltanexus.system.network.packet.S2CConfigScenePacket.WorldObject;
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

/**
 * 配置场景的世界空间渲染（B12-E）。
 *
 * <p><b>它做什么</b>：把 {@link ClientConfigScene} 里的对象画成世界里的框 / 圆柱 / 点，
 * 让玩家在<b>配的时候</b>就看见自己配的东西在哪儿、多大、和别的点重不重叠。
 * 这是「填表单只比写指令好一点点」这个抱怨的正解——不是把表单做好看，
 * 而是让配置本身回到它描述的那个空间里去。</p>
 *
 * <p><b>三种状态用颜色区分</b>：</p>
 * <ul>
 *   <li>正常 —— 对象自己的颜色（撤离点绿 / 出生点金 / 炸弹红）；</li>
 *   <li>未设置（{@link WorldObject#FLAG_UNSET}）—— 灰，且画成虚线感的稀疏点；</li>
 *   <li>有问题（{@link WorldObject#FLAG_BROKEN}）—— 红，玩家一眼就知道这块得改；</li>
 *   <li>选中（{@link WorldObject#FLAG_SELECTED} 或客户端 {@link ClientConfigScene#selected()}）——
 *       加粗描一遍，让「我点的是哪一个」在密集场景里也能分辨。</li>
 * </ul>
 *
 * <p><b>阶段选择的坑（照抄 {@code ExtractRangeRenderer} 的结论）</b>：
 * 必须用 {@link RenderLevelStageEvent.Stage#AFTER_PARTICLES}。{@code AFTER_TRANSLUCENT_BLOCKS}
 * 在 1.20.1 <b>根本不会被每帧派发</b>——{@code LevelRenderer.renderLevel} 只 dispatch 六个
 * stage。这条踩过一次，不要重蹈。</p>
 *
 * <p><b>为什么不用 {@code @OnlyIn(Dist.CLIENT)} 类注解</b>：这个类挂了
 * {@code @Mod.EventBusSubscriber(value = Dist.CLIENT)}，Forge 只在客户端加载它；
 * 但里面仍不能出现任何「编译期就要解析的客户端专有类型」以外的服务端类型引用。
 * 现在只用了渲染相关的原版类，安全。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT)
public final class ConfigSceneRenderer {

    /** 线宽（画两遍：正常一遍、选中时偏移一点点再画一遍，视觉上加粗）。 */
    private static final float ALPHA = 0.80F;

    /** 选中态额外描边的透明度（叠在原色上，更亮）。 */
    private static final float SELECTED_ALPHA = 1.0F;

    /** 圆柱地面圆的分段数。 */
    private static final int CIRCLE_SEGMENTS = 48;

    /** 点标记的十字臂长（世界单位）。 */
    private static final double MARK_ARM = 0.35D;

    /** 球体线框的经纬分段。 */
    private static final int SPHERE_LAT = 8;
    private static final int SPHERE_LON = 16;

    private ConfigSceneRenderer() {
    }

    /**
     * 世界空间渲染入口。
     *
     * @param event Forge 的渲染阶段事件
     */
    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        if (!ClientConfigScene.active()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }
        List<ClientConfigScene.Indexed> visible =
                ClientConfigScene.visible(minecraft.level.dimension().location().toString());
        if (visible.isEmpty()) {
            return;
        }
        Camera camera = event.getCamera();
        Vec3 cameraPos = camera.getPosition();
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        VertexConsumer consumer = buffers.getBuffer(RenderType.lines());

        poseStack.pushPose();
        // 世界坐标 → 相机坐标：这个阶段的 PoseStack 只有旋转，没有平移
        poseStack.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);

        boolean drew = false;
        int selected = ClientConfigScene.selected();
        for (ClientConfigScene.Indexed indexed : visible) {
            WorldObject object = indexed.object();
            boolean isSelected = object.selected() || indexed.index() == selected;
            float[] rgb = colorOf(object);
            float alpha = isSelected ? SELECTED_ALPHA : ALPHA;
            switch (object.shape()) {
                case S2CConfigScenePacket.SHAPE_BOX -> {
                    LevelRenderer.renderLineBox(poseStack, consumer,
                            object.g0(), object.g1(), object.g2(),
                            object.g3(), object.g4(), object.g5(),
                            rgb[0], rgb[1], rgb[2], alpha);
                    drew = true;
                }
                case S2CConfigScenePacket.SHAPE_CYLINDER -> {
                    drawCylinder(poseStack, consumer, object, rgb, alpha);
                    drew = true;
                }
                case S2CConfigScenePacket.SHAPE_SPHERE -> {
                    drawSphere(poseStack, consumer, object, rgb, alpha);
                    drew = true;
                }
                default -> {
                    drawCross(poseStack, consumer, object, rgb, alpha);
                    drew = true;
                }
            }
            if (isSelected) {
                // 选中态：把点标记的十字画大一圈，框类则画一条竖直指示线到地面
                drawSelectionHint(poseStack, consumer, object, rgb);
            }
        }
        poseStack.popPose();

        if (drew) {
            // 立刻 flush：不 flush 的话线要等本阶段结束才画，会和后面批次抢深度缓冲
            buffers.endBatch(RenderType.lines());
        }
    }

    // ------------------------------------------------------------------
    // 形状
    // ------------------------------------------------------------------

    /** 圆柱：地面整圆 + 四条竖直母线（只有圆分不清是「地面区域」还是「柱子」）。 */
    private static void drawCylinder(PoseStack poseStack, VertexConsumer consumer,
                                     WorldObject object, float[] rgb, float alpha) {
        double cx = object.g0();
        double baseY = object.g1();
        double cz = object.g2();
        double radius = object.g3();
        double topY = baseY + object.g4();
        for (int i = 0; i < CIRCLE_SEGMENTS; i++) {
            double a0 = 2.0D * Math.PI * i / CIRCLE_SEGMENTS;
            double a1 = 2.0D * Math.PI * (i + 1) / CIRCLE_SEGMENTS;
            line(poseStack, consumer,
                    cx + Math.cos(a0) * radius, baseY, cz + Math.sin(a0) * radius,
                    cx + Math.cos(a1) * radius, baseY, cz + Math.sin(a1) * radius,
                    rgb, alpha, 0.0F, 1.0F, 0.0F);
        }
        for (int i = 0; i < 4; i++) {
            double angle = 2.0D * Math.PI * i / 4.0D;
            double x = cx + Math.cos(angle) * radius;
            double z = cz + Math.sin(angle) * radius;
            line(poseStack, consumer, x, baseY, z, x, topY, z,
                    rgb, alpha, 0.0F, 0.0F, 0.0F);
        }
        // 顶面圆：没有它，玩家分不清「高度是往上长还是往下长」
        for (int i = 0; i < CIRCLE_SEGMENTS; i++) {
            double a0 = 2.0D * Math.PI * i / CIRCLE_SEGMENTS;
            double a1 = 2.0D * Math.PI * (i + 1) / CIRCLE_SEGMENTS;
            line(poseStack, consumer,
                    cx + Math.cos(a0) * radius, topY, cz + Math.sin(a0) * radius,
                    cx + Math.cos(a1) * radius, topY, cz + Math.sin(a1) * radius,
                    rgb, alpha * 0.6F, 0.0F, 1.0F, 0.0F);
        }
    }

    /** 球：经纬线框（只画一半经线，够看出半径又不糊成一团）。 */
    private static void drawSphere(PoseStack poseStack, VertexConsumer consumer,
                                   WorldObject object, float[] rgb, float alpha) {
        double cx = object.g0();
        double cy = object.g1();
        double cz = object.g2();
        double radius = object.g3();
        for (int lat = 1; lat < SPHERE_LAT; lat++) {
            double phi = Math.PI * lat / SPHERE_LAT;
            double y = cy + radius * Math.cos(phi);
            double ringRadius = radius * Math.sin(phi);
            for (int lon = 0; lon < CIRCLE_SEGMENTS; lon++) {
                double a0 = 2.0D * Math.PI * lon / CIRCLE_SEGMENTS;
                double a1 = 2.0D * Math.PI * (lon + 1) / CIRCLE_SEGMENTS;
                line(poseStack, consumer,
                        cx + Math.cos(a0) * ringRadius, y, cz + Math.sin(a0) * ringRadius,
                        cx + Math.cos(a1) * ringRadius, y, cz + Math.sin(a1) * ringRadius,
                        rgb, alpha * 0.5F, 0.0F, 1.0F, 0.0F);
            }
        }
        for (int lon = 0; lon < SPHERE_LON; lon++) {
            double theta = Math.PI * lon / SPHERE_LON;
            double dx = Math.cos(theta) * radius;
            double dz = Math.sin(theta) * radius;
            line(poseStack, consumer, cx + dx, cy - radius, cz + dz, cx + dx, cy + radius, cz + dz,
                    rgb, alpha * 0.5F, 0.0F, 0.0F, 0.0F);
            line(poseStack, consumer, cx - dx, cy - radius, cz - dz, cx - dx, cy + radius, cz - dz,
                    rgb, alpha * 0.5F, 0.0F, 0.0F, 0.0F);
        }
    }

    /** 点：三轴十字（单点什么都看不见，十字有大小感）。 */
    private static void drawCross(PoseStack poseStack, VertexConsumer consumer,
                                  WorldObject object, float[] rgb, float alpha) {
        double x = object.g0();
        double y = object.g1();
        double z = object.g2();
        line(poseStack, consumer, x - MARK_ARM, y, z, x + MARK_ARM, y, z, rgb, alpha, 1.0F, 0.0F, 0.0F);
        line(poseStack, consumer, x, y - MARK_ARM, z, x, y + MARK_ARM, z, rgb, alpha, 0.0F, 1.0F, 0.0F);
        line(poseStack, consumer, x, y, z - MARK_ARM, x, y, z + MARK_ARM, rgb, alpha, 0.0F, 0.0F, 1.0F);
    }

    /** 选中态：从对象中心往上一条竖线 + 顶部一个小十字，密集场景里也能定位。 */
    private static void drawSelectionHint(PoseStack poseStack, VertexConsumer consumer,
                                          WorldObject object, float[] rgb) {
        double cx = object.g0();
        double cy = object.g1();
        double cz = object.g2();
        double top = cy + 2.0D;
        line(poseStack, consumer, cx, cy, cz, cx, top, cz, rgb, 1.0F, 0.0F, 0.0F, 0.0F);
        line(poseStack, consumer, cx - 0.2D, top, cz, cx + 0.2D, top, cz,
                rgb, 1.0F, 0.0F, 0.0F, 0.0F);
        line(poseStack, consumer, cx, top, cz - 0.2D, cx, top, cz + 0.2D,
                rgb, 1.0F, 0.0F, 0.0F, 0.0F);
    }

    /** 画一条线（{@code RenderType.lines()} 的顶点格式是 POSITION_COLOR_NORMAL）。 */
    private static void line(PoseStack poseStack, VertexConsumer consumer,
                             double x0, double y0, double z0,
                             double x1, double y1, double z1,
                             float[] rgb, float alpha,
                             float nx, float ny, float nz) {
        Matrix4f matrix = poseStack.last().pose();
        consumer.vertex(matrix, (float) x0, (float) y0, (float) z0)
                .color(rgb[0], rgb[1], rgb[2], alpha)
                .normal(nx, ny, nz)
                .endVertex();
        consumer.vertex(matrix, (float) x1, (float) y1, (float) z1)
                .color(rgb[0], rgb[1], rgb[2], alpha)
                .normal(nx, ny, nz)
                .endVertex();
    }

    /**
     * 取对象颜色。
     *
     * <p>优先级：有问题（红）&gt; 未设置（灰）&gt; 自带色 &gt; 白。</p>
     *
     * @param object 对象
     * @return {@code {r, g, b}}，各分量 0..1
     */
    static float[] colorOf(WorldObject object) {
        int argb;
        if (object.broken()) {
            argb = 0xFFE53935;
        } else if (object.unset()) {
            argb = 0xFF9E9E9E;
        } else if ((object.color() >>> 24) != 0) {
            argb = object.color();
        } else {
            argb = 0xFFFFFFFF;
        }
        return new float[]{
                ((argb >> 16) & 0xFF) / 255.0F,
                ((argb >> 8) & 0xFF) / 255.0F,
                (argb & 0xFF) / 255.0F};
    }
}
