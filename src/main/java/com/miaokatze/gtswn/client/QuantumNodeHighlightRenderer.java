// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraftforge.client.event.DrawBlockHighlightEvent;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumBusTarget;
import com.miaokatze.gtswn.common.quantum.QuantumNetworkColor;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/** Draws the bound terminal's network color at the target from the shared placement resolver. */
public class QuantumNodeHighlightRenderer {

    /** 线框透明度 */
    private static final float LINE_ALPHA = 0.6F;

    /** 半透明填充透明度 */
    private static final float FILL_ALPHA = 0.4F;

    /**
     * 节点小核心包围盒边界（5/16 ~ 11/16），与 BlockNetworkQuantumNode 构造器 setBlockBounds
     * 及 RenderNetworkQuantumNode.C0/C1 保持一致（任务 C 已确认）
     */
    private static final double CORE_MIN = 0.3125D;

    private static final double CORE_MAX = 0.6875D;

    // 线宽基准（与 WirelessTapHighlightRenderer 相同，按显示高度自适应缩放）
    private static final float BASE_LINE_WIDTH = 2.0F;
    private static final float BASE_HEIGHT = 1080F;

    @SubscribeEvent
    public void onDrawBlockHighlight(DrawBlockHighlightEvent event) {
        if (GTSimpleWirelessNetwork.proxy.isQuantumIncorporationMode()) return;
        // 条件 1：手持物品必须是 ME 网络量子终端
        if (event.currentItem == null || !(event.currentItem.getItem() instanceof ItemNetworkQuantumTerminal)) {
            return;
        }
        // An unbound terminal has no network color or placement action.
        if (!ItemNetworkQuantumTerminal.isBound(event.currentItem)) {
            return;
        }
        // 条件 3：非潜行（潜行是收回/打开 GUI 等其他手势，服务端直接放行）
        if (event.player.isSneaking()) {
            return;
        }
        // 条件 4：准星必须命中方块（命中实体/空气无放置语义）
        final MovingObjectPosition target = event.target;
        if (target == null || target.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) {
            return;
        }
        QuantumBusTarget swap = QuantumTerminalBusSwapHandler.previewTarget(
            event.player,
            event.currentItem,
            target.blockX,
            target.blockY,
            target.blockZ,
            target.sideHit);
        if (swap != null) drawPreviewBox(event, swap.x, swap.y, swap.z);
    }

    /** 在 (px,py,pz) 处绘制节点小核心预览盒：先画半透明填充（不写深度），再画 12 边线框。 */
    private static void drawPreviewBox(DrawBlockHighlightEvent event, int px, int py, int pz) {
        drawBox(event, px, py, pz, false);
    }

    static void drawBox(DrawBlockHighlightEvent event, int px, int py, int pz, boolean incorporation) {
        final EntityPlayer player = event.player;
        int index = incorporation && QuantumIncorporationClientState.registered(player.worldObj, px, py, pz)
            ? QuantumIncorporationClientState.colorIndex(player.worldObj, px, py, pz)
            : QuantumNetworkColor.get(player.getHeldItem());
        int rgb = QuantumNetworkColor.rgb(index);
        float red = (rgb >> 16 & 255) / 255F;
        float green = (rgb >> 8 & 255) / 255F;
        float blue = (rgb & 255) / 255F;
        // 摄像机相对坐标（插值，避免视角移动时预览盒抖动）
        final double camX = player.lastTickPosX + (player.posX - player.lastTickPosX) * (double) event.partialTicks;
        final double camY = player.lastTickPosY + (player.posY - player.lastTickPosY) * (double) event.partialTicks;
        final double camZ = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * (double) event.partialTicks;

        // 核心盒（方块局部 5/16~11/16），微扩张防 Z-fighting，再平移到视角相对坐标
        AxisAlignedBB box = incorporation ? AxisAlignedBB.getBoundingBox(0, 0, 0, 1, 1, 1)
            : AxisAlignedBB.getBoundingBox(CORE_MIN, CORE_MIN, CORE_MIN, CORE_MAX, CORE_MAX, CORE_MAX);
        box = box.expand(0.002D, 0.002D, 0.002D);
        box = box.getOffsetBoundingBox(px - camX, py - camY, pz - camZ);

        GL11.glPushMatrix();
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_CURRENT_BIT
                | GL11.GL_LINE_BIT);

        // === OpenGL 状态准备（与 WirelessTapHighlightRenderer 相同惯例） ===
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        // 暂停 shader，避免预览盒被光影 shader 干扰
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL20.glUseProgram(0);
        // 线宽按显示高度自适应，保证不同分辨率下视觉效果一致
        GL11.glLineWidth(BASE_LINE_WIDTH * (Minecraft.getMinecraft().displayHeight / BASE_HEIGHT));

        final Tessellator tess = Tessellator.instance;

        // === 1. 半透明填充（6 面） ===
        // 不写深度：防止盒面之间互相遮挡产生条纹；关闭面剔除：玩家贴脸看入盒内时仍可见
        GL11.glDepthMask(false);
        GL11.glDisable(GL11.GL_CULL_FACE);
        tess.startDrawingQuads();
        tess.setColorRGBA_F(red, green, blue, incorporation ? 0.16F : FILL_ALPHA);
        addQuad(
            tess,
            box.minX,
            box.minY,
            box.minZ,
            box.minX,
            box.minY,
            box.maxZ,
            box.minX,
            box.maxY,
            box.maxZ,
            box.minX,
            box.maxY,
            box.minZ); // -X 面
        addQuad(
            tess,
            box.maxX,
            box.minY,
            box.minZ,
            box.maxX,
            box.maxY,
            box.minZ,
            box.maxX,
            box.maxY,
            box.maxZ,
            box.maxX,
            box.minY,
            box.maxZ); // +X 面
        addQuad(
            tess,
            box.minX,
            box.minY,
            box.minZ,
            box.maxX,
            box.minY,
            box.minZ,
            box.maxX,
            box.minY,
            box.maxZ,
            box.minX,
            box.minY,
            box.maxZ); // -Y 面
        addQuad(
            tess,
            box.minX,
            box.maxY,
            box.minZ,
            box.minX,
            box.maxY,
            box.maxZ,
            box.maxX,
            box.maxY,
            box.maxZ,
            box.maxX,
            box.maxY,
            box.minZ); // +Y 面
        addQuad(
            tess,
            box.minX,
            box.minY,
            box.minZ,
            box.minX,
            box.maxY,
            box.minZ,
            box.maxX,
            box.maxY,
            box.minZ,
            box.maxX,
            box.minY,
            box.minZ); // -Z 面
        addQuad(
            tess,
            box.minX,
            box.minY,
            box.maxZ,
            box.maxX,
            box.minY,
            box.maxZ,
            box.maxX,
            box.maxY,
            box.maxZ,
            box.minX,
            box.maxY,
            box.maxZ); // +Z 面
        tess.draw();
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glDepthMask(true);

        // === 2. 线框（12 条边：底面 4 + 顶面 4 + 立柱 4，同 WirelessTapHighlightRenderer 画法） ===
        drawWireframeBox(
            tess,
            box,
            (int) (red * 255F),
            (int) (green * 255F),
            (int) (blue * 255F),
            (int) (LINE_ALPHA * 255F));

        // === 3. 恢复 OpenGL 状态 ===
        GL20.glUseProgram(program); // 恢复 shader
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glPopAttrib();
        GL11.glPopMatrix(); // 恢复模型视图矩阵
    }

    static void drawWireframeBox(Tessellator tess, AxisAlignedBB box, int red, int green, int blue, int alpha) {
        tess.startDrawing(GL11.GL_LINE_STRIP);
        tess.setColorRGBA(red, green, blue, alpha);
        tess.addVertex(box.minX, box.minY, box.minZ);
        tess.addVertex(box.maxX, box.minY, box.minZ);
        tess.addVertex(box.maxX, box.minY, box.maxZ);
        tess.addVertex(box.minX, box.minY, box.maxZ);
        tess.addVertex(box.minX, box.minY, box.minZ);
        tess.draw();

        tess.startDrawing(GL11.GL_LINE_STRIP);
        tess.setColorRGBA(red, green, blue, alpha);
        tess.addVertex(box.minX, box.maxY, box.minZ);
        tess.addVertex(box.maxX, box.maxY, box.minZ);
        tess.addVertex(box.maxX, box.maxY, box.maxZ);
        tess.addVertex(box.minX, box.maxY, box.maxZ);
        tess.addVertex(box.minX, box.maxY, box.minZ);
        tess.draw();

        tess.startDrawing(GL11.GL_LINES);
        tess.setColorRGBA(red, green, blue, alpha);
        tess.addVertex(box.minX, box.minY, box.minZ);
        tess.addVertex(box.minX, box.maxY, box.minZ);
        tess.addVertex(box.maxX, box.minY, box.minZ);
        tess.addVertex(box.maxX, box.maxY, box.minZ);
        tess.addVertex(box.maxX, box.minY, box.maxZ);
        tess.addVertex(box.maxX, box.maxY, box.maxZ);
        tess.addVertex(box.minX, box.minY, box.maxZ);
        tess.addVertex(box.minX, box.maxY, box.maxZ);
        tess.draw();
    }

    /** 向 Tessellator 追加一个四边形面（4 顶点，调用方需已 startDrawingQuads 并设置颜色） */
    private static void addQuad(Tessellator tess, double x1, double y1, double z1, double x2, double y2, double z2,
        double x3, double y3, double z3, double x4, double y4, double z4) {
        tess.addVertex(x1, y1, z1);
        tess.addVertex(x2, y2, z2);
        tess.addVertex(x3, y3, z3);
        tess.addVertex(x4, y4, z4);
    }
}
