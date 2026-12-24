package com.deltanexus.system.client.scene;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.gui.MapConfigScreen;
import com.deltanexus.system.client.map.ClientMapConfigState;
import com.deltanexus.system.network.packet.S2CMapConfigPacket;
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
 * 地图配置面板（J）对应的地图，在<b>世界里</b>画成全息框：A/B 边界、出生点、撤离点范围。
 *
 * <p><b>什么时候画</b>（用户 m13190 反馈 1 期第 5 条，原话
 * <i>「我想要地图编辑，撤离点，刷兵点这些都有这种全息显示」</i>）：
 * 原来只在 {@link MapConfigScreen} 开着的那一帧画，玩家一按 ESC 回世界就全消失，
 * 根本没法「走出去看看这个点实际落在哪」。现在改成<b>记住最近在面板里看的那张图</b>
 * （{@link ClientMapConfigState#previewId()}），面板关掉之后照样画——
 * 配置这件事本来就该回到它描述的那个空间里去核对。</p>
 *
 * <p><b>为什么不在没有面板记忆时把所有图都画出来</b>：一个维度里可能同时存在好几张
 * 互相重叠的战局图，全画出来是一团线；而且这份列表只在 OP 请求过面板之后才有内容，
 * 「最近看过哪张」比「全部」更接近玩家心里的「当前这张」。</p>
 *
 * <p><b>阶段选择</b>与 {@code ExtractRangeRenderer} / {@code ConfigSceneRenderer} 一致，
 * 用 {@code AFTER_PARTICLES}（1.20.1 每帧无条件派发，且 PoseStack 只有旋转没有平移）。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MapConfigWorldRenderer {

    private static final float ALPHA = 0.9F;
    private static final int CIRCLE_SEGMENTS = 32;

    private MapConfigWorldRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }
        String mapId = currentMapId(minecraft);
        if (mapId == null || mapId.isEmpty()) {
            return;
        }
        S2CMapConfigPacket.Entry entry = ClientMapConfigState.byId(mapId);
        if (entry == null) {
            return;
        }
        String dimension = minecraft.level.dimension().location().toString();
        if (entry.dimension() == null || !entry.dimension().equals(dimension)) {
            // 别的维度的地图不画：坐标再对也只会出现在错误的世界里
            return;
        }

        Camera camera = event.getCamera();
        Vec3 cameraPos = camera.getPosition();
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        VertexConsumer consumer = buffers.getBuffer(RenderType.lines());

        poseStack.pushPose();
        poseStack.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
        boolean drew = false;

        if (entry.hasBounds()) {
            LevelRenderer.renderLineBox(poseStack, consumer,
                    entry.minX(), entry.minY(), entry.minZ(),
                    entry.maxX(), entry.maxY(), entry.maxZ(),
                    1.0F, 0.82F, 0.28F, ALPHA);
            drew = true;
        }

        for (S2CMapConfigPacket.SpawnInfo spawn : entry.spawnList()) {
            // 出生点：脚下一个半格小框 + 一根 1.8 格竖线，远处也能看见
            LevelRenderer.renderLineBox(poseStack, consumer,
                    spawn.x() - 0.35D, spawn.y(), spawn.z() - 0.35D,
                    spawn.x() + 0.35D, spawn.y() + 0.25D, spawn.z() + 0.35D,
                    0.35F, 0.85F, 1.0F, ALPHA);
            line(poseStack, consumer,
                    spawn.x(), spawn.y(), spawn.z(),
                    spawn.x(), spawn.y() + 1.8D, spawn.z(),
                    0.35F, 0.85F, 1.0F);
            drew = true;
        }

        for (S2CMapConfigPacket.ExtractInfo extract : entry.extractList()) {
            if (extract.dimension() != null && !extract.dimension().isEmpty()
                    && !extract.dimension().equals(dimension)) {
                continue;
            }
            if ("cylinder".equals(extract.shape())) {
                drawCylinder(poseStack, consumer, extract);
            } else {
                LevelRenderer.renderLineBox(poseStack, consumer,
                        extract.minX(), extract.minY(), extract.minZ(),
                        extract.maxX(), extract.maxY(), extract.maxZ(),
                        0.35F, 0.95F, 0.48F, ALPHA);
            }
            drew = true;
        }

        poseStack.popPose();
        if (drew) {
            buffers.endBatch(RenderType.lines());
        }
    }

    /**
     * 当前该画哪张地图。
     *
     * <p>面板开着时以面板上的那一级页为准（玩家正在改哪张就看哪张）；
     * 面板关掉之后退回到 {@link ClientMapConfigState#previewId()} 记住的那张。</p>
     */
    private static String currentMapId(Minecraft minecraft) {
        if (minecraft.screen instanceof MapConfigScreen screen) {
            String id = screen.previewMapId();
            if (id != null && !id.isEmpty()) {
                return id;
            }
        }
        return ClientMapConfigState.previewId();
    }

    private static void drawCylinder(PoseStack poseStack, VertexConsumer consumer,
                                     S2CMapConfigPacket.ExtractInfo extract) {
        double cx = extract.centerX();
        double baseY = extract.centerY();
        double cz = extract.centerZ();
        double radius = Math.max(0.5D, extract.radius());
        double topY = baseY + Math.max(1.0D, extract.height());
        float red = 0.35F;
        float green = 0.95F;
        float blue = 0.48F;
        for (int i = 0; i < CIRCLE_SEGMENTS; i++) {
            double a0 = 2.0D * Math.PI * i / CIRCLE_SEGMENTS;
            double a1 = 2.0D * Math.PI * (i + 1) / CIRCLE_SEGMENTS;
            line(poseStack, consumer,
                    cx + Math.cos(a0) * radius, baseY, cz + Math.sin(a0) * radius,
                    cx + Math.cos(a1) * radius, baseY, cz + Math.sin(a1) * radius,
                    red, green, blue);
        }
        for (int i = 0; i < 4; i++) {
            double angle = 2.0D * Math.PI * i / 4.0D;
            double x = cx + Math.cos(angle) * radius;
            double z = cz + Math.sin(angle) * radius;
            line(poseStack, consumer, x, baseY, z, x, topY, z, red, green, blue);
        }
    }

    private static void line(PoseStack poseStack, VertexConsumer consumer,
                             double x0, double y0, double z0,
                             double x1, double y1, double z1,
                             float red, float green, float blue) {
        Matrix4f matrix = poseStack.last().pose();
        consumer.vertex(matrix, (float) x0, (float) y0, (float) z0)
                .color(red, green, blue, ALPHA)
                .normal(0.0F, 1.0F, 0.0F)
                .endVertex();
        consumer.vertex(matrix, (float) x1, (float) y1, (float) z1)
                .color(red, green, blue, ALPHA)
                .normal(0.0F, 1.0F, 0.0F)
                .endVertex();
    }
}
