package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.extract.ClientExtractState;
import com.deltanexus.system.client.hud.DnHudConfig;
import com.deltanexus.system.client.match.ClientMatchState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.Locale;

/**
 * 已标记撤离点的屏幕图标（B11，用户 m08885 第 6 条）。
 *
 * <p><b>需求原话</b>：「玩家可以点击右侧的撤离点来标记，标记之后呢，渲染该撤离点在屏幕上为一个图标
 * {@code fsq.png}，该图标可以穿透方块，并在下面显示距离」。</p>
 *
 * <p><b>只画标记的那一个</b>（用户 m09194 拍板）：标 8 个图标会糊满屏幕，而且玩家真正的诉求是
 * 「我决定去这个点了，别让我走丢」，一个就够。标记在 {@link ClientExtractState#mark(String)}。</p>
 *
 * <p><b>「穿透方块」怎么实现</b>：本类是 HUD 覆盖层（{@code RegisterGuiOverlaysEvent}），
 * 画在 GUI 阶段——那时深度缓冲早已清完，屏幕上没有任何世界几何，所以天然穿透、天然在所有方块之上，
 * 不需要 {@code disableDepthTest()}。反过来，如果把图标画在 {@code RenderLevelStageEvent} 里，
 * 就必须关深度测试，而且会和手上物品、粒子抢层级。</p>
 *
 * <p><b>世界坐标 → 屏幕坐标</b>：HUD 层拿不到 PoseStack 与投影矩阵，所以向
 * {@link ExtractRangeRenderer} 要本帧缓存的那一份（它先于 HUD 执行）。
 * 变换顺序是 {@code proj * view * (world - camera)}，再用 w 做透视除法；
 * {@code w <= 0} 表示点在相机背后，必须跳过——否则会在屏幕上出现一个「镜像」的假图标。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ExtractMarkerOverlay {

    /** 覆盖层 id（全局唯一，重复注册会抛 IllegalArgumentException）。 */
    private static final String OVERLAY_ID = "extract_marker";

    /**
     * 图标绘制尺寸（源图 48×48，这里画 24×24——比准星略大，不挡视线）。
     *
     * <p>{@code blit} 的 {@code textureWidth} / {@code textureHeight} 传的就是 {@code ICON_SIZE}，
     * 即 UV 0..1 映射整张图，所以源图换成 48×48 不需要改这里（换图时只改资源文件）。
     * 用户 m12193 指定的图是「常规撤离点」——绿色奔跑小人，取代原来那张红圈辐射警示。</p>
     */
    private static final int ICON_SIZE = 24;

    /** 距离文字与图标底边的间距。 */
    private static final int TEXT_GAP = 2;

    private static final String KEY_HERE = "gui.dn.extract.here";
    private static final String KEY_OTHER_DIM = "gui.dn.extract.other_dimension";

    private static final ResourceLocation ICON =
            ResourceLocation.fromNamespaceAndPath(DeltaNexus.MODID, "textures/gui/extract_marker.png");

    /** 拉闸点图标（用户指定的「出生点.png」，48×48，已复制进资源）。 */
    private static final ResourceLocation ICON_LEVER =
            ResourceLocation.fromNamespaceAndPath(DeltaNexus.MODID, "textures/gui/lever_marker.png");

    private ExtractMarkerOverlay() {
    }

    @SubscribeEvent
    public static void onRegisterGuiOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll(OVERLAY_ID, (gui, graphics, partialTick, screenWidth, screenHeight) ->
                render(graphics, screenWidth, screenHeight));
    }

    private static void render(GuiGraphics graphics, int screenWidth, int screenHeight) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.options.hideGui) {
            return;
        }
        if (!DnHudConfig.get().extractShowMarker()) {
            return;
        }
        if (!ClientMatchState.hasSelf()) {
            return;
        }
        ClientExtractState.Entry marked = ClientExtractState.marked();
        ClientExtractState.LeverMark lever = ClientExtractState.markedLever();
        if (marked == null && lever == null) {
            return;
        }
        Matrix4f view = ExtractRangeRenderer.lastViewMatrix();
        Matrix4f projection = ExtractRangeRenderer.lastProjectionMatrix();
        Vec3 camera = ExtractRangeRenderer.lastCameraPos();
        if (view == null || projection == null || camera == null) {
            return;
        }

        String dimension = minecraft.level == null
                ? ""
                : minecraft.level.dimension().location().toString();
        if (marked != null) {
            double distance = marked.horizontalDistanceTo(dimension,
                    minecraft.player.getX(), minecraft.player.getZ());
            drawMark(graphics, minecraft, view, projection, camera, screenWidth, screenHeight,
                    marked.centerX(), marked.centerY(), marked.centerZ(),
                    marked.dimension(), distance, ICON, -60);
        }
        if (lever != null) {
            double distance = sameDimension(lever.point().dimension(), dimension)
                    ? Math.hypot(lever.lever().x() - minecraft.player.getX(),
                    lever.lever().z() - minecraft.player.getZ())
                    : -1.0D;
            drawMark(graphics, minecraft, view, projection, camera, screenWidth, screenHeight,
                    lever.lever().x(), lever.lever().y(), lever.lever().z(),
                    lever.point().dimension(), distance, ICON_LEVER, -90);
        }
    }

    private static boolean sameDimension(String a, String b) {
        return a != null && a.equals(b);
    }

    /**
     * 画一个标记（撤离点 / 拉闸点共用）：同维度按世界坐标投影，跨维度退化成屏幕中央上方。
     */
    private static void drawMark(GuiGraphics graphics, Minecraft minecraft,
                                 Matrix4f view, Matrix4f projection, Vec3 camera,
                                 int screenWidth, int screenHeight,
                                 double worldX, double worldY, double worldZ,
                                 String markDimension, double distance,
                                 ResourceLocation icon, int otherDimensionOffsetY) {
        int x;
        int y;
        if (sameDimension(markDimension, minecraft.level == null ? ""
                : minecraft.level.dimension().location().toString())) {
            Vector4f clip = project(view, projection, camera, worldX, worldY, worldZ);
            if (clip == null) {
                // 在相机背后：不画图标（画了会是镜像假点）
                return;
            }
            x = Math.round((clip.x * 0.5F + 0.5F) * screenWidth);
            y = Math.round((-clip.y * 0.5F + 0.5F) * screenHeight);
        } else {
            x = screenWidth / 2;
            y = screenHeight / 2 + otherDimensionOffsetY;
            distance = -1.0D;
        }

        int iconX = x - ICON_SIZE / 2;
        int iconY = y - ICON_SIZE / 2;
        graphics.blit(icon, iconX, iconY, 0, 0, ICON_SIZE, ICON_SIZE, ICON_SIZE, ICON_SIZE);

        String distanceText = distanceText(distance);
        int textWidth = minecraft.font.width(distanceText);
        int textY = iconY + ICON_SIZE + TEXT_GAP;
        // 黑底描边：图标可能落在雪地/沙漠/天空上，纯白字会看不见。
        // ★ B12-D：底色与文字色改为从 DnTokens 派生，不再各写一遍字面量。
        graphics.fill(x - textWidth / 2 - 2, textY - 1, x + textWidth / 2 + 2, textY + 9,
                DnTokens.withAlpha(DnTokens.BG_BASE, 0x80));
        graphics.drawString(minecraft.font, distanceText,
                x - textWidth / 2, textY, DnTokens.TEXT_PRIMARY, false);
    }

    /**
     * 世界坐标 → NDC（已做透视除法）。
     *
     * @return {@code {x, y}} 归一化设备坐标（[-1,1]）；点在相机背后时返回 {@code null}
     */
    private static Vector4f project(Matrix4f view, Matrix4f projection, Vec3 camera,
                                    double worldX, double worldY, double worldZ) {
        Vector4f position = new Vector4f(
                (float) (worldX - camera.x),
                (float) (worldY - camera.y),
                (float) (worldZ - camera.z),
                1.0F);
        view.transform(position);
        projection.transform(position);
        if (position.w <= 1.0E-4F) {
            // 在相机平面之后（或正好在相机上）：透视除法会把坐标炸到无穷，必须丢弃
            return null;
        }
        position.div(position.w);
        return position;
    }

    /** 距离文案：与撤离点 HUD 保持同一套读法（&lt;1 就在这、≥1000 折成 k）。 */
    private static String distanceText(double distance) {
        if (distance < 0.0D) {
            return net.minecraft.network.chat.Component.translatable(KEY_OTHER_DIM).getString();
        }
        if (distance < 1.0D) {
            return net.minecraft.network.chat.Component.translatable(KEY_HERE).getString();
        }
        if (distance >= 1000.0D) {
            return String.format(Locale.ROOT, "%.1fk", distance / 1000.0D);
        }
        return Long.toString(Math.round(distance));
    }
}
