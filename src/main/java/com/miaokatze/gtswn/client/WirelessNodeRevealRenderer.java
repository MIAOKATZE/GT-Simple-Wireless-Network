// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.event.world.WorldEvent;

import org.lwjgl.opengl.GL11;

import com.miaokatze.gtswn.common.covers.WirelessNodeIndexCodec;
import com.miaokatze.gtswn.network.PacketSyncNodeReveal;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/** 手持链路终端节点显形渲染器（RenderWorldLastEvent 穿墙线框）。 */
public final class WirelessNodeRevealRenderer {

    /** 显形所在维度（客户端渲染时据此与当前维度比对，跨维度自动跳过） */
    private static int dimension;

    /** 入选节点缓存（acceptReveal 整体替换，防撕裂：先清后拷贝） */
    private static final List<PacketSyncNodeReveal.RevealedNode> NODES = new ArrayList<>();

    /**
     * 过期锚点（客户端墙钟 ms，System.currentTimeMillis 基准）：acceptReveal 写入时取
     * 收包时刻 + {@code durationTicks×50ms}；服务端下发锚点仅契约保留，不参与比较。
     */
    private static long expireAt;

    // 能源节点线框颜色：黄色（醒目，代表"供电"）
    private static final int ENERGY_RED = 255;
    private static final int ENERGY_GREEN = 213;
    private static final int ENERGY_BLUE = 0;

    // 动力节点线框颜色：紫色（醒目，代表"取电"）
    private static final int DYNAMO_RED = 170;
    private static final int DYNAMO_GREEN = 51;
    private static final int DYNAMO_BLUE = 255;

    /** 线宽基准（与 GT 默认接近，按显示高度自适应缩放） */
    private static final float BASE_LINE_WIDTH = 2.0f;
    private static final float BASE_HEIGHT = 1080F;

    /** 线框外扩量：防 Z-fighting（与 WirelessTapHighlightRenderer 同值） */
    private static final double BOX_EXPAND = 0.002D;

    /**
     * 事件监听实例构造器（仅 ClientProxy init 注册一次；节点缓存本身全 static 共享）。
     */
    public WirelessNodeRevealRenderer() {}

    /** 主线程写入（由 ClientProxy 调度，勿在 Netty 线程调用）： */
    public static void acceptReveal(int dimension, long serverTotalWorldTime, int durationTicks,
        List<PacketSyncNodeReveal.RevealedNode> revealedNodes) {
        final WorldClient world = Minecraft.getMinecraft().theWorld;
        if (world == null) {
            // 无客户端世界无从渲染，丢弃本次
            return;
        }
        WirelessNodeRevealRenderer.dimension = dimension;
        NODES.clear();
        if (revealedNodes != null) {
            NODES.addAll(revealedNodes);
        }
        // 过期锚点 = 收包墙钟时刻 + 时长（tick→ms 换算 1t=50ms）
        expireAt = System.currentTimeMillis() + durationTicks * 50L;
    }

    /** 每帧世界末渲染：绘制所有显形节点的 12 条边线框（穿墙）。 */
    @SubscribeEvent
    public void onRenderWorldLast(RenderWorldLastEvent event) {
        final Minecraft mc = Minecraft.getMinecraft();
        final WorldClient world = mc.theWorld;
        final EntityPlayer player = mc.thePlayer;
        // 缓存空 / 无世界 / 无玩家：跳过
        if (NODES.isEmpty() || world == null || player == null) {
            return;
        }
        // 维度守卫：跨维度不渲染
        if (world.provider.dimensionId != dimension) {
            return;
        }
        // 过期守卫（客户端墙钟）：到点清缓存
        final long now = System.currentTimeMillis();
        if (now >= expireAt) {
            clearCache();
            return;
        }

        // 500ms 闪烁相位：false=节点类型色 / true=白色（FindIt 同款墙钟相位）
        final boolean altColor = (now / 500L) % 2L == 1L;

        GL11.glPushMatrix();
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_LINE_BIT);

        // 线宽按显示高度自适应，保证不同分辨率下视觉效果一致
        GL11.glLineWidth(BASE_LINE_WIDTH * (mc.displayHeight / BASE_HEIGHT));

        // 摄像机相对坐标（插值，避免视角移动时线框抖动）——对齐 FindIt glTranslated 语义
        final double camX = player.lastTickPosX + (player.posX - player.lastTickPosX) * (double) event.partialTicks;
        final double camY = player.lastTickPosY + (player.posY - player.lastTickPosY) * (double) event.partialTicks;
        final double camZ = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * (double) event.partialTicks;
        GL11.glTranslated(-camX, -camY, -camZ);

        // 穿墙可见 + 无纹理（FindIt 最小兼容组合：不混合、不透明 glColor）
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_TEXTURE_2D);

        for (PacketSyncNodeReveal.RevealedNode node : NODES) {
            drawNodeBox(world, node, altColor);
        }

        GL11.glPopAttrib();
        GL11.glPopMatrix();
    }

    /**
     * World 卸载（客户端侧）：清缓存，防跨世界（下线/切维度世界重建）残留渲染。
     */
    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world.isRemote) {
            clearCache();
        }
    }

    /** 绘制单节点 12 条边线框（照 FindIt {@code FxHelper.renderOutline} 的 24 顶点 */
    private static boolean drawNodeBox(World world, PacketSyncNodeReveal.RevealedNode node, boolean altColor) {
        final Block block = world.getBlock(node.x, node.y, node.z);
        block.setBlockBoundsBasedOnState(world, node.x, node.y, node.z);
        AxisAlignedBB box = block.getSelectedBoundingBoxFromPool(world, node.x, node.y, node.z);
        if (box == null) {
            return false;
        }
        // 同机两类节点稍微错开线框，避免后一种颜色完全覆盖前一种。
        double expand = node.type == 1 ? 0.03D : BOX_EXPAND;
        box = box.expand(expand, expand, expand);

        // 量子成员统一使用网络调色的暗色；链路节点保留类型色与白色的 500ms 交替。
        if (node.type >= 2) {
            int rgb = com.miaokatze.gtswn.common.quantum.QuantumNetworkColor.rgb(node.colorIndex);
            float brightness = altColor ? 0.75f : 0.35f;
            GL11.glColor4f(
                ((rgb >> 16) & 255) / 255.0f * brightness,
                ((rgb >> 8) & 255) / 255.0f * brightness,
                (rgb & 255) / 255.0f * brightness,
                1.0f);
        } else if (altColor) {
            GL11.glColor4f(1.0f, 1.0f, 1.0f, 1.0f);
        } else {
            final boolean isDynamo = node.type == WirelessNodeIndexCodec.TYPE_DYNAMO;
            GL11.glColor4f(
                (isDynamo ? DYNAMO_RED : ENERGY_RED) / 255.0f,
                (isDynamo ? DYNAMO_GREEN : ENERGY_GREEN) / 255.0f,
                (isDynamo ? DYNAMO_BLUE : ENERGY_BLUE) / 255.0f,
                1.0f);
        }

        GL11.glBegin(GL11.GL_LINE_STRIP);
        GL11.glVertex3d(box.minX, box.minY, box.minZ);
        GL11.glVertex3d(box.minX, box.maxY, box.minZ);
        GL11.glVertex3d(box.minX, box.maxY, box.maxZ);
        GL11.glVertex3d(box.minX, box.minY, box.maxZ);
        GL11.glVertex3d(box.minX, box.minY, box.minZ);

        GL11.glVertex3d(box.maxX, box.minY, box.minZ);
        GL11.glVertex3d(box.maxX, box.maxY, box.minZ);
        GL11.glVertex3d(box.maxX, box.maxY, box.maxZ);
        GL11.glVertex3d(box.maxX, box.minY, box.maxZ);
        GL11.glVertex3d(box.maxX, box.minY, box.minZ);

        GL11.glVertex3d(box.minX, box.minY, box.minZ);
        GL11.glVertex3d(box.maxX, box.minY, box.minZ);
        GL11.glVertex3d(box.maxX, box.minY, box.maxZ);
        GL11.glVertex3d(box.minX, box.minY, box.maxZ);
        GL11.glVertex3d(box.minX, box.maxY, box.maxZ);
        GL11.glVertex3d(box.maxX, box.maxY, box.maxZ);
        GL11.glVertex3d(box.maxX, box.maxY, box.minZ);
        GL11.glVertex3d(box.maxX, box.minY, box.minZ);

        GL11.glVertex3d(box.minX, box.minY, box.minZ);
        GL11.glVertex3d(box.maxX, box.minY, box.minZ);
        GL11.glVertex3d(box.maxX, box.maxY, box.minZ);
        GL11.glVertex3d(box.minX, box.maxY, box.minZ);
        GL11.glVertex3d(box.minX, box.maxY, box.maxZ);
        GL11.glVertex3d(box.maxX, box.maxY, box.maxZ);
        GL11.glVertex3d(box.maxX, box.minY, box.maxZ);
        GL11.glVertex3d(box.minX, box.minY, box.maxZ);
        GL11.glEnd();
        return true;
    }

    /** 清空显形缓存（过期 / 世界卸载 / 会话切换共用） */
    public static void clear() {
        clearCache();
    }

    private static void clearCache() {
        NODES.clear();
        dimension = 0;
        expireAt = 0L;
    }

    /** @return 显形所在维度 */
    public static int getDimension() {
        return dimension;
    }

    /** @return 当前显形节点集（只读视图；可能为空） */
    public static List<PacketSyncNodeReveal.RevealedNode> getNodes() {
        return Collections.unmodifiableList(NODES);
    }

}
