// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.render;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.opengl.GL11;

import com.miaokatze.gtswn.common.block.BlockNetworkQuantumNode;
import com.miaokatze.gtswn.common.quantum.QuantumNodeGeometry;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.mixins.ae2.QuantumBusRenderHelperAccessor;
import com.miaokatze.gtswn.register.BlockRegistrar;

import appeng.api.parts.IPartHost;
import appeng.api.parts.IPartRenderHelper;
import appeng.client.render.BusRenderHelper;
import appeng.client.render.BusRenderer;
import appeng.client.render.RenderBlocksWorkaround;
import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import cpw.mods.fml.client.registry.RenderingRegistry;

/** Shared quantum geometry for the legacy block and the center in an AE cable bus. */
public class RenderNetworkQuantumNode implements ISimpleBlockRenderingHandler {

    /** 单例（无状态渲染器） */
    public static final RenderNetworkQuantumNode INSTANCE = new RenderNetworkQuantumNode();

    /** 由 {@link #register()} 赋值；默认 -1 代表未注册（服务端不会走到渲染路径） */
    private static int renderId = -1;

    /** 核心包围盒边界（5/16 ~ 11/16，与 BlockNetworkQuantumNode 构造器中的 setBlockBounds 一致） */
    private static final double C0 = QuantumNodeGeometry.CORE_MIN;

    private static final double C1 = QuantumNodeGeometry.CORE_MAX;

    /** 与选定05预览一致的微倒角，仅改变静态视觉网格，碰撞与射线仍为原核心盒。 */
    private static final double[][] CORE_RING = QuantumNodeGeometry.coreRing();

    /** Immutable joint meshes shared by both render layers, generated once. */
    private static final double[][][][] CONNECTION_RINGS = { QuantumNodeGeometry.connectionRing(0),
        QuantumNodeGeometry.connectionRing(1), QuantumNodeGeometry.connectionRing(2),
        QuantumNodeGeometry.connectionRing(3), QuantumNodeGeometry.connectionRing(4),
        QuantumNodeGeometry.connectionRing(5) };

    /** 申请 renderId 并注册本 ISBRH（仅客户端，由 ClientProxy.init 调用） */
    public static void register() {
        renderId = RenderingRegistry.getNextAvailableRenderId();
        RenderingRegistry.registerBlockHandler(renderId, INSTANCE);
    }

    // 注：不再提供 static getRenderId() 访问器——与接口实例方法 getRenderId() 签名冲突（Java 禁止同类
    // 同名 static/实例方法共存）。外部读取 renderId 请走 INSTANCE.getRenderId()。

    /**
     * 世界内渲染：核心（方块自身包围盒）+ 六向连接臂（服务端同步的连接方向位掩码置位时）。
     * <p>
     * 注意 1.7.10 接口签名为 boolean 返回值（true = 已渲染）。
     */
    @Override
    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z, Block block, int modelId,
        RenderBlocks renderer) {
        // v1.6.13 任务1：防御 world 为空
        if (world == null) {
            return false;
        }
        // 区块网格使用 world pass；实体 pass 在这里可能尚未设置，Angelica 也分别维护二者。
        int pass = ForgeHooksClient.getWorldRenderPass();
        if (pass != 0 && pass != 1) {
            return false;
        }
        TileEntity self = world.getTileEntity(x, y, z);
        TileEntityNetworkQuantumNode node = self instanceof TileEntityNetworkQuantumNode legacy ? legacy : null;
        renderNode(world, x, y, z, block, node, node, renderer, pass);
        if (node != null && node.hasParts()) {
            renderParts(world, x, y, z, node, renderer, pass);
        }
        return true;
    }

    public static void renderPart(int x, int y, int z, QuantumNodePart part, IPartRenderHelper helper,
        RenderBlocks renderer) {
        IBlockAccess world = renderer.blockAccess;
        if (world == null) return;
        int pass = ForgeHooksClient.getWorldRenderPass() == 1 ? 1 : 0;
        if (renderer.overrideBlockTexture != null && pass != 0) return;
        helper.renderForPass(pass);
        try {
            // AE's block renderer uses this count to tell whether the chunk pass produced any geometry.
            if (helper instanceof BusRenderHelper && !((QuantumBusRenderHelperAccessor) helper).gtswn$renderThis())
                return;
            renderNode(world, x, y, z, world.getBlock(x, y, z), part.quantumNode(), part.getHost(), renderer, pass);
        } finally {
            helper.renderForPass(0);
        }
    }

    private static void renderNode(IBlockAccess world, int x, int y, int z, Block block,
        TileEntityNetworkQuantumNode node, IPartHost host, RenderBlocks renderer, int pass) {
        IIcon override = renderer.overrideBlockTexture;
        if (override != null && pass != 0) return;
        double[] originalBounds = { renderer.renderMinX, renderer.renderMinY, renderer.renderMinZ, renderer.renderMaxX,
            renderer.renderMaxY, renderer.renderMaxZ };
        try {
            BlockNetworkQuantumNode materials = (BlockNetworkQuantumNode) BlockRegistrar.networkQuantumNode;
            boolean linked = node != null && node.isLinkedClient();
            int color = node == null ? 0 : node.getColorIndex();
            int mask = node == null ? 0 : node.getConnectedSidesMask();
            double[][] arms = new double[6][];
            int visibleArms = 0;
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                if ((mask & 1 << side.ordinal()) == 0) continue;
                double[] bounds = QuantumNodeGeometry.armBounds(side, host == null ? null : host.getPart(side));
                if (bounds == null) continue;
                arms[side.ordinal()] = bounds;
                visibleArms |= 1 << side.ordinal();
            }
            int brightness = block.getMixedBrightnessForBlock(world, x, y, z);
            renderCore(
                override != null ? override : materials.getLayerIcon(linked, pass, color),
                x,
                y,
                z,
                brightness,
                false,
                visibleArms);

            IIcon armIcon = override != null ? override : materials.getConnectionLayerIcon(linked, pass, color);
            renderer.overrideBlockTexture = armIcon;
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                double[] bounds = arms[side.ordinal()];
                if (bounds == null) continue;
                renderer.setRenderBounds(bounds[0], bounds[1], bounds[2], bounds[3], bounds[4], bounds[5]);
                renderArm(block, renderer, armIcon, x, y, z, brightness, side.getOpposite());
            }
        } finally {
            renderer.overrideBlockTexture = override;
            renderer.setRenderBounds(
                originalBounds[0],
                originalBounds[1],
                originalBounds[2],
                originalBounds[3],
                originalBounds[4],
                originalBounds[5]);
        }
    }

    /**
     * 物品栏渲染：仅渲染小核心（1.7.10 惯用写法：Tessellator 逐面 startDrawingQuads + renderFace*，
     * 参考 GT5U RenderSpaceElevatorCable#renderInventoryBlock）。
     * renderFace* 读取 renderer 当前 renderBounds，故先 setRenderBounds 为核心盒。
     */
    @Override
    public void renderInventoryBlock(Block block, int metadata, int modelId, RenderBlocks renderer) {
        Tessellator tess = Tessellator.instance;
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(-0.5F, -0.5F, -0.5F);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.01F);
            GL11.glDisable(GL11.GL_BLEND);
            int layers = renderer.overrideBlockTexture == null ? 2 : 1;
            for (int pass = 0; pass < layers; pass++) {
                if (pass == 1) {
                    GL11.glEnable(GL11.GL_BLEND);
                    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                    GL11.glDepthMask(false);
                }
                IIcon icon = renderer.overrideBlockTexture != null ? renderer.overrideBlockTexture
                    : ((BlockNetworkQuantumNode) block).getLayerIcon(true, pass);
                tess.startDrawingQuads();
                renderCore(icon, 0, 0, 0, 0, true, 0);
                tess.draw();
            }
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    /** 八边截面与预览的 xz 微倒角柱完全一致；UV 仍取原中央 3/8，未拉伸成整张纹理。 */
    private static void renderCore(IIcon icon, double x, double y, double z, int brightness, boolean inventory,
        int connectedArms) {
        // Keep the exposed core face around each thinner arm, without drawing the internal joint twice.
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if ((connectedArms & (1 << side.ordinal())) != 0) {
                for (double[][] face : CONNECTION_RINGS[side.ordinal()]) {
                    coreFace(icon, x, y, z, brightness, inventory, side.offsetX, side.offsetY, side.offsetZ, face);
                }
            }
        }
        for (int i = 0; i < CORE_RING.length; i++) {
            double[] a = CORE_RING[i];
            double[] b = CORE_RING[(i + 1) % CORE_RING.length];
            double dx = b[0] - a[0], dz = b[1] - a[1];
            double length = Math.sqrt(dx * dx + dz * dz);
            // 相接核心面和臂内端都不绘制，避免透明材料在同一平面重复混合。
            int side = i == 0 ? 2 : i == 2 ? 5 : i == 4 ? 3 : i == 6 ? 4 : -1;
            if (side < 0 || (connectedArms & (1 << side)) == 0) {
                coreFace(
                    icon,
                    x,
                    y,
                    z,
                    brightness,
                    inventory,
                    dz / length,
                    0,
                    -dx / length,
                    new double[][] { { a[0], C0, a[1] }, { a[0], C1, a[1] }, { b[0], C1, b[1] }, { b[0], C0, b[1] } });
            }
            // Tessellator 的四边形批次：三角形重复末顶点，八片共同覆盖上下八边形。
            if ((connectedArms & 1) == 0) {
                coreFace(
                    icon,
                    x,
                    y,
                    z,
                    brightness,
                    inventory,
                    0,
                    -1,
                    0,
                    new double[][] { { .5D, C0, .5D }, { a[0], C0, a[1] }, { b[0], C0, b[1] }, { b[0], C0, b[1] } });
            }
            if ((connectedArms & 2) == 0) {
                coreFace(
                    icon,
                    x,
                    y,
                    z,
                    brightness,
                    inventory,
                    0,
                    1,
                    0,
                    new double[][] { { .5D, C1, .5D }, { b[0], C1, b[1] }, { a[0], C1, a[1] }, { a[0], C1, a[1] } });
            }
        }
    }

    private static void renderArm(Block block, RenderBlocks renderer, IIcon icon, int x, int y, int z, int brightness,
        ForgeDirection inward) {
        Tessellator tess = Tessellator.instance;
        tess.setBrightness(brightness);
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (side == inward) {
                continue;
            }
            float shade = side == ForgeDirection.UP ? 1F
                : side == ForgeDirection.DOWN ? .5F : side.offsetX != 0 ? .6F : .8F;
            tess.setColorOpaque_F(shade, shade, shade);
            switch (side) {
                case DOWN:
                    renderer.renderFaceYNeg(block, x, y, z, icon);
                    break;
                case UP:
                    renderer.renderFaceYPos(block, x, y, z, icon);
                    break;
                case NORTH:
                    renderer.renderFaceZNeg(block, x, y, z, icon);
                    break;
                case SOUTH:
                    renderer.renderFaceZPos(block, x, y, z, icon);
                    break;
                case WEST:
                    renderer.renderFaceXNeg(block, x, y, z, icon);
                    break;
                case EAST:
                    renderer.renderFaceXPos(block, x, y, z, icon);
                    break;
                default:
                    break;
            }
        }
    }

    private static void coreFace(IIcon icon, double x, double y, double z, int brightness, boolean inventory, double nx,
        double ny, double nz, double[][] vertices) {
        Tessellator tess = Tessellator.instance;
        if (inventory) {
            tess.setNormal((float) nx, (float) ny, (float) nz);
            tess.setColorOpaque_F(1F, 1F, 1F);
        } else {
            tess.setBrightness(brightness);
            float shade = (float) (ny > 0 ? 1 : ny < 0 ? .5D : .6D * Math.abs(nx) + .8D * Math.abs(nz));
            tess.setColorOpaque_F(shade, shade, shade);
        }
        for (double[] vertex : vertices) {
            double u = ny != 0 || Math.abs(nz) >= Math.abs(nx) ? vertex[0] : vertex[2];
            if (ny == 0 && (Math.abs(nx) > Math.abs(nz) ? nx > 0 : nz < 0)) {
                u = 1 - u;
            }
            double v = ny != 0 ? vertex[2] : 1 - vertex[1];
            tess.addVertexWithUV(
                x + vertex[0],
                y + vertex[1],
                z + vertex[2],
                icon.getInterpolatedU(u * 16),
                icon.getInterpolatedV(v * 16));
        }
    }

    /** 物品栏中以 3D 渲染（核心小方块） */
    @Override
    public boolean shouldRender3DInInventory(int modelId) {
        return true;
    }

    /** RC2 native part rendering; restore AE's shared renderer even when a part fails. */
    private static void renderParts(IBlockAccess world, int x, int y, int z, TileEntityNetworkQuantumNode node,
        RenderBlocks renderer, int pass) {
        RenderBlocksWorkaround rbw = BusRenderer.INSTANCE.getRenderer();
        boolean originalAllFaces = rbw.renderAllFaces;
        IIcon originalTexture = rbw.overrideBlockTexture;
        rbw.renderAllFaces = true;
        rbw.overrideBlockTexture = renderer.overrideBlockTexture;
        BusRenderHelper.instances.get()
            .setPass(pass);
        try {
            node.getPartContainer()
                .renderStatic(world, x, y, z);
        } finally {
            rbw.renderAllFaces = originalAllFaces;
            rbw.overrideBlockTexture = originalTexture;
        }
    }

    @Override
    public int getRenderId() {
        return renderId;
    }
}
