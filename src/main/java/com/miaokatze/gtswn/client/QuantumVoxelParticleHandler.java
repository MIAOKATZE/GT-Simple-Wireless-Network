// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.culling.ClippingHelperImpl;
import net.minecraft.client.renderer.culling.Frustrum;
import net.minecraft.entity.Entity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.WorldEvent;

import org.lwjgl.opengl.GL11;

import com.miaokatze.gtswn.client.QuantumParticleDirections.Direction;
import com.miaokatze.gtswn.common.quantum.QuantumNetworkColor;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.config.Config;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** Client-only, bounded voxel effects. Register the same instance on the Forge and FML buses. */
public final class QuantumVoxelParticleHandler {

    public static final QuantumVoxelParticleHandler INSTANCE = new QuantumVoxelParticleHandler();

    private static final int MAX_PARTICLES = 512;
    private static final int EMISSION_BUDGET = 32;
    private static final int SOURCE_BUDGET = 128;
    private static final int DISCOVERY_BUDGET = 256;
    private static final int IDLE_DISCOVERY_INTERVAL = 20;
    private static final float[] FACE_SHADE = { .65F, 1F, .8F, .8F, .7F, .7F };

    private final List<Particle> particles = new ArrayList<>();
    private final Set<TileEntityNetworkQuantumNode> nodes = Collections.newSetFromMap(new IdentityHashMap<>());
    private final ArrayList<TileEntity> sources = new ArrayList<>();
    private Frustrum frustum;
    private World currentWorld;
    private int discoveryCursor;
    private int sourceCursor;
    private int lastLoadedTileCount = -1;
    private int discoveryIdleCooldown;

    private QuantumVoxelParticleHandler() {}

    // Native AE cable buses do not participate in the ticking tile list used for legacy nodes.
    public void updateNativeNode(World world, TileEntityNetworkQuantumNode node) {
        if (!present(world, node)) return;
        bindWorld(world);
        if (node.isLinkedClient()) nodes.add(node);
        else nodes.remove(node);
    }

    public void removeNativeNode(World world, TileEntityNetworkQuantumNode node) {
        if (currentWorld == world) nodes.remove(node);
    }

    private void bindWorld(World world) {
        if (currentWorld == world) return;
        clear();
        currentWorld = world;
    }

    private void clear() {
        particles.clear();
        nodes.clear();
        sources.clear();
        sources.trimToSize();
        discoveryCursor = 0;
        sourceCursor = 0;
        lastLoadedTileCount = -1;
        discoveryIdleCooldown = 0;
        currentWorld = null;
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft minecraft = Minecraft.getMinecraft();
        World world = minecraft.theWorld;
        bindWorld(world);
        if (world == null || minecraft.thePlayer == null) return;
        if (minecraft.gameSettings.particleSetting >= 2 || Config.quantumParticleDensity() == 0) {
            particles.clear();
            return;
        }
        if (minecraft.isGamePaused()) return;
        Entity viewer = minecraft.renderViewEntity;
        if (viewer == null) return;
        Iterator<Particle> iterator = particles.iterator();
        while (iterator.hasNext()) {
            Particle particle = iterator.next();
            if (!particle.valid(world) || ++particle.age >= particle.lifetime) {
                iterator.remove();
            } else {
                particle.tickValid = true;
                particle.refreshColor(world);
                particle.previousX = particle.x;
                particle.previousY = particle.y;
                particle.previousZ = particle.z;
                particle.x += particle.vx;
                particle.y += particle.vy;
                particle.z += particle.vz;
            }
        }
        discover(world);
        try {
            collectSources(world);
            emit(world, minecraft, viewer);
        } finally {
            sources.clear();
        }
    }

    private void collectSources(World world) {
        boolean removed = false;
        Iterator<TileEntityNetworkQuantumNode> known = nodes.iterator();
        while (known.hasNext()) {
            TileEntityNetworkQuantumNode node = known.next();
            if (present(world, node)) sources.add(node);
            else {
                known.remove();
                removed = true;
            }
        }
        if (removed) {
            // Deletions can move entries in IdentityHashMap. Keep the previous post-prune iteration order.
            sources.clear();
            for (TileEntityNetworkQuantumNode node : nodes) sources.add(node);
        }
        for (TileEntity tile : QuantumIncorporationClientState.tiles(world)) sources.add(tile);
    }

    private void emit(World world, Minecraft minecraft, Entity viewer) {
        if (sources.isEmpty()) return;
        int remaining = EMISSION_BUDGET;
        int count = Math.min(SOURCE_BUDGET, sources.size());
        for (int i = 0; i < count && remaining > 0 && particles.size() < MAX_PARTICLES; i++) {
            TileEntity tile = sources.get(Math.floorMod(sourceCursor++, sources.size()));
            if (!withinRenderDistance(
                tile.xCoord + .5D,
                tile.yCoord + .5D,
                tile.zCoord + .5D,
                viewer.posX,
                viewer.posY,
                viewer.posZ,
                Config.quantumRenderDistance)) continue;
            boolean node = tile instanceof TileEntityNetworkQuantumNode;
            List<Direction> directions;
            if (node) {
                TileEntityNetworkQuantumNode quantum = (TileEntityNetworkQuantumNode) tile;
                if (!quantum.isLinkedClient()) continue;
                directions = QuantumParticleDirections.nodeDirections(quantum.getConnectedSidesMask());
            } else {
                // The authoritative incorporation cache already enforces complete block bounds.
                directions = QuantumParticleDirections.openFaces(airMask(world, tile));
            }
            double chance = (minecraft.gameSettings.particleSetting == 1 ? .055D : .12D)
                * Config.quantumParticleDensity();
            // Each available direction gets its own roll, so another air face increases emission.
            int first = directions.size() == 0 ? 0 : world.rand.nextInt(directions.size());
            for (int j = 0; j < directions.size() && remaining > 0 && particles.size() < MAX_PARTICLES; j++) {
                Direction direction = directions.get((first + j) % directions.size());
                int emissions = emissionCount(chance, world.rand.nextDouble());
                for (int emission = 0; emission < emissions && remaining > 0
                    && particles.size() < MAX_PARTICLES; emission++) {
                    particles.add(new Particle(world, tile, direction, node));
                    remaining--;
                }
            }
        }
    }

    private void discover(World world) {
        // Vanilla's already-loaded list is read incrementally; no chunk lookup or force-loading to discover nodes.
        List<?> loaded = world.loadedTileEntityList;
        int loadedSize = loaded.size();
        if (loadedSize == 0) {
            lastLoadedTileCount = 0;
            return;
        }
        boolean listChanged = loadedSize != lastLoadedTileCount;
        if (nodes.isEmpty() && !listChanged) {
            if (discoveryIdleCooldown > 0) {
                discoveryIdleCooldown--;
                return;
            }
            discoveryIdleCooldown = IDLE_DISCOVERY_INTERVAL - 1;
        } else {
            discoveryIdleCooldown = 0;
        }
        lastLoadedTileCount = loadedSize;
        int count = Math.min(DISCOVERY_BUDGET, loadedSize);
        for (int i = 0; i < count; i++) {
            Object tile = loaded.get(Math.floorMod(discoveryCursor++, loadedSize));
            if (tile instanceof TileEntity host) {
                TileEntityNetworkQuantumNode node = QuantumNodePart.find(host);
                if (node != null) nodes.add(node);
            }
        }
    }

    private static boolean present(World world, TileEntity tile) {
        if (tile.isInvalid() || tile.getWorldObj() != world
            || !world.getChunkProvider()
                .chunkExists(tile.xCoord >> 4, tile.zCoord >> 4))
            return false;
        TileEntity host = world.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord);
        return host == tile || tile instanceof TileEntityNetworkQuantumNode && QuantumNodePart.find(host) == tile;
    }

    private static int airMask(World world, TileEntity tile) {
        int mask = 0;
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (airFace(world, tile, side.ordinal())) mask |= 1 << side.ordinal();
        }
        return mask;
    }

    private static boolean airFace(World world, TileEntity tile, int side) {
        ForgeDirection direction = ForgeDirection.getOrientation(side);
        int x = tile.xCoord + direction.offsetX;
        int y = tile.yCoord + direction.offsetY;
        int z = tile.zCoord + direction.offsetZ;
        return y >= 0 && y < world.getHeight()
            && world.getChunkProvider()
                .chunkExists(x >> 4, z >> 4)
            && world.isAirBlock(x, y, z);
    }

    @SubscribeEvent
    public void unload(WorldEvent.Unload event) {
        if (event.world == currentWorld) clear();
    }

    @SubscribeEvent
    public void unloadChunk(ChunkEvent.Unload event) {
        if (event.world != currentWorld) return;
        int chunkX = event.getChunk().xPosition;
        int chunkZ = event.getChunk().zPosition;
        nodes.removeIf(node -> (node.xCoord >> 4) == chunkX && (node.zCoord >> 4) == chunkZ);
        particles
            .removeIf(particle -> (particle.source.xCoord >> 4) == chunkX && (particle.source.zCoord >> 4) == chunkZ);
    }

    @SubscribeEvent
    public void render(RenderWorldLastEvent event) {
        Minecraft minecraft = Minecraft.getMinecraft();
        Entity camera = minecraft.renderViewEntity;
        if (particles.isEmpty() || currentWorld != minecraft.theWorld
            || camera == null
            || minecraft.gameSettings.particleSetting >= 2
            || Config.quantumParticleDensity() == 0) return;
        double cameraX = camera.lastTickPosX + (camera.posX - camera.lastTickPosX) * event.partialTicks;
        double cameraY = camera.lastTickPosY + (camera.posY - camera.lastTickPosY) * event.partialTicks;
        double cameraZ = camera.lastTickPosZ + (camera.posZ - camera.lastTickPosZ) * event.partialTicks;
        if (frustum == null) frustum = new Frustrum();
        else ClippingHelperImpl.getInstance();
        frustum.setPosition(cameraX, cameraY, cameraZ);
        prepareParticles(event.partialTicks, frustum, cameraX, cameraY, cameraZ);
        float lightX = OpenGlHelper.lastBrightnessX;
        float lightY = OpenGlHelper.lastBrightnessY;
        // Outpost's mesh strategy: one state scope for the entire frame, alpha body + additive glow.
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        GL11.glPushMatrix();
        try {
            GL11.glTranslated(-cameraX, -cameraY, -cameraZ);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glDepthMask(false);
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240F, 240F);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            batch(false);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            batch(true);
        } finally {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, lightX, lightY);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    /** Stochastic rounding retains density above 100% rather than capping a probability. */
    public static int emissionCount(double expected, double random) {
        int whole = (int) Math.floor(expected);
        return whole + (random < expected - whole ? 1 : 0);
    }

    public static double particleSizeMultiplier(int percent) {
        return 1.5D * percent / 100D;
    }

    public static boolean withinRenderDistance(double x, double y, double z, double cameraX, double cameraY,
        double cameraZ, int distance) {
        double dx = x - cameraX;
        double dy = y - cameraY;
        double dz = z - cameraZ;
        return dx * dx + dy * dy + dz * dz <= (double) distance * distance;
    }

    private void prepareParticles(float partialTicks, Frustrum frustum, double cameraX, double cameraY,
        double cameraZ) {
        for (Particle particle : particles) {
            particle.bodyVisible = false;
            particle.glowVisible = false;
            if (!particle.tickValid) continue;
            double x = particle.previousX + (particle.x - particle.previousX) * partialTicks;
            double y = particle.previousY + (particle.y - particle.previousY) * partialTicks;
            double z = particle.previousZ + (particle.z - particle.previousZ) * partialTicks;
            if (!withinRenderDistance(x, y, z, cameraX, cameraY, cameraZ, Config.quantumRenderDistance)) continue;
            particle.renderX = x;
            particle.renderY = y;
            particle.renderZ = z;
            double progress = (particle.age + partialTicks) / particle.lifetime;
            particle.alpha = (float) (Math.min(1, (particle.age + partialTicks + 1) / 3) * (1 - progress));
            particle.renderRadius = particle.radius * particleSizeMultiplier(Config.quantumParticleSizePercent);
            double radius = particle.renderRadius;
            particle.bodyVisible = frustum.isBoundingBoxInFrustum(
                particle.renderBounds
                    .setBounds(x - radius, y - radius, z - radius, x + radius, y + radius, z + radius));
            radius *= 1.65D;
            particle.glowVisible = frustum.isBoundingBoxInFrustum(
                particle.renderBounds
                    .setBounds(x - radius, y - radius, z - radius, x + radius, y + radius, z + radius));
        }
    }

    private void batch(boolean glow) {
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        for (Particle particle : particles) {
            if (glow ? !particle.glowVisible : !particle.bodyVisible) continue;
            com.miaokatze.miaokatzecore.client.fx.VoxelGeometry.tessellatedCube(
                tessellator,
                particle.renderX,
                particle.renderY,
                particle.renderZ,
                particle.renderRadius * (glow ? 1.65D : 1D),
                particle.red,
                particle.green,
                particle.blue,
                particle.alpha * (glow ? .14F : .65F),
                FACE_SHADE);
        }
        tessellator.draw();
    }

    private static final class Particle {

        private final TileEntity source;
        private final boolean node;
        private final int side;
        private final int mask;
        private final int lifetime;
        private final double vx, vy, vz, radius;
        private double previousX, previousY, previousZ, x, y, z;
        private int age;
        private final AxisAlignedBB renderBounds = AxisAlignedBB.getBoundingBox(0, 0, 0, 0, 0, 0);
        private boolean tickValid = true;
        private int colorIndex = Integer.MIN_VALUE;
        private boolean bodyVisible, glowVisible;
        private double renderX, renderY, renderZ, renderRadius;
        private float red, green, blue, alpha;

        private Particle(World world, TileEntity source, Direction direction, boolean node) {
            this.source = source;
            this.node = node;
            side = direction.side;
            mask = node ? ((TileEntityNetworkQuantumNode) source).getConnectedSidesMask() & 63 : 0;
            lifetime = 16 + world.rand.nextInt(13);
            radius = .018D + world.rand.nextDouble() * .022D;
            double[] vector = QuantumParticleDirections.sample(direction, world.rand);
            double speed = .018D + world.rand.nextDouble() * .025D;
            vx = vector[0] * speed;
            vy = vector[1] * speed;
            vz = vector[2] * speed;
            // Randomize node origin and face positions independently so neighboring emitters do not form rows.
            x = source.xCoord + .5D;
            y = source.yCoord + .5D;
            z = source.zCoord + .5D;
            if (node) {
                x += (world.rand.nextDouble() - .5D) * .18D;
                y += (world.rand.nextDouble() - .5D) * .18D;
                z += (world.rand.nextDouble() - .5D) * .18D;
            } else {
                x += direction.x == 0 ? (world.rand.nextDouble() - .5D) * .86D : direction.x * .515D;
                y += direction.y == 0 ? (world.rand.nextDouble() - .5D) * .86D : direction.y * .515D;
                z += direction.z == 0 ? (world.rand.nextDouble() - .5D) * .86D : direction.z * .515D;
            }
            previousX = x;
            previousY = y;
            previousZ = z;
            refreshColor(world);
        }

        private void refreshColor(World world) {
            int nextIndex = node ? ((TileEntityNetworkQuantumNode) source).getColorIndex()
                : QuantumIncorporationClientState.colorIndex(world, source.xCoord, source.yCoord, source.zCoord);
            if (nextIndex == colorIndex) return;
            colorIndex = nextIndex;
            int rgb = QuantumNetworkColor.rgb(nextIndex);
            red = ((rgb >> 16) & 255) / 255F;
            green = ((rgb >> 8) & 255) / 255F;
            blue = (rgb & 255) / 255F;
        }

        private boolean valid(World world) {
            if (!present(world, source)) return false;
            if (node) {
                TileEntityNetworkQuantumNode quantum = (TileEntityNetworkQuantumNode) source;
                int currentMask = quantum.getConnectedSidesMask() & 63;
                return quantum.isLinkedClient()
                    && (side < 0 ? currentMask == 63 : mask != 63 && (currentMask & (1 << side)) == 0);
            }
            return QuantumIncorporationClientState.registered(world, source.xCoord, source.yCoord, source.zCoord)
                && airFace(world, source, side);
        }
    }
}
