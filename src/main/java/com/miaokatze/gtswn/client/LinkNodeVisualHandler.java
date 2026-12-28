// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.culling.ClippingHelperImpl;
import net.minecraft.client.renderer.culling.Frustrum;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.entity.Entity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.WorldEvent;

import org.lwjgl.opengl.GL11;

import com.miaokatze.gtswn.client.render.LinkNodeInstallAnimation;
import com.miaokatze.gtswn.client.render.LinkNodeVisuals;
import com.miaokatze.gtswn.client.render.LinkNodeVisuals.Cell;
import com.miaokatze.gtswn.common.covers.GTswnCoverWirelessBase;
import com.miaokatze.gtswn.common.covers.GTswn_Cover_EnergyWireless;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.network.PacketLinkNodeInstalled;
import com.miaokatze.miaokatzecore.client.fx.VoxelGeometry;
import com.miaokatze.miaokatzecore.client.miaovisonlite.MiaoVisonLiteMaterialBatch;
import com.miaokatze.miaokatzecore.client.miaovisonlite.MiaoVisonLiteMesh;
import com.miaokatze.miaokatzecore.client.render.PackedVertexStream;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import gregtech.api.interfaces.tileentity.ICoverable;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/** Enhanced material mesh and particles; legacy faces are rendered natively by GT. */
public final class LinkNodeVisualHandler {

    public static final LinkNodeVisualHandler INSTANCE = new LinkNodeVisualHandler();
    // 18 * 37 cells * 24 vertices * 8 ints = 127872 ints, below Tessellator's 131072-int retention bound.
    private static final int SOURCE_BATCH_LIMIT = 18;
    private static final int STABLE_DISCOVERY_INTERVAL = 5;
    private static final double DISCOVERY_MOVE_SQ = 4.0D;
    private static final double SORT_MOVE_SQ = 0.25D * 0.25D;
    private final Set<TileEntity> hosts = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<TileEntity> dynamos = Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<Source> visible = new ArrayList<>();
    private final Map<Object, Source> previousSources = new IdentityHashMap<>();
    private final List<Source> eligible = new ArrayList<>();
    private final List<Source> eligibleCandidates = new ArrayList<>();
    private final List<Source> emitterScratch = new ArrayList<>();
    private final List<TileEntity> candidateScratch = new ArrayList<>();
    private final double[][] cellLight = new double[2][LinkNodeVisuals.CELLS.size()];
    private final double[] cellDepth = new double[LinkNodeVisuals.CELLS.size()];
    private PackedVertexStream packed;
    private final SurfaceCache surfaces = new SurfaceCache();
    private Frustrum frustum;
    private LinkNodeVisuals.Geometry geometry;
    private double geometryDepth, geometryRelief;
    private static final float[] PARTICLE_SHADE = { 1, 1, 1, 1, 1, 1 };
    private final List<Particle> particles = new ArrayList<>();
    private final TextureSet[][] textures = new TextureSet[4][2];
    private final Map<Integer, TextureSet> voltageTextures = new HashMap<>();
    private final LinkNodeInstallAnimation installations = new LinkNodeInstallAnimation();
    private final Map<String, PacketLinkNodeInstalled> installationTargets = new LinkedHashMap<>();
    private World world;
    private int discoveryCursor;
    private int discoveryCooldown;
    private int lastLoadedTileCount = -1;
    private double lastDiscoveryX = Double.NaN, lastDiscoveryY = Double.NaN, lastDiscoveryZ = Double.NaN;
    private long renderFrame;
    private int originX, originY, originZ;
    private double lastSortX = Double.NaN, lastSortY = Double.NaN, lastSortZ = Double.NaN;
    private double sortCameraX, sortCameraY, sortCameraZ;
    private final Comparator<TileEntity> hostDistanceComparator = (a, b) -> Double.compare(
        a.getDistanceFrom(sortCameraX, sortCameraY, sortCameraZ),
        b.getDistanceFrom(sortCameraX, sortCameraY, sortCameraZ));
    private final Comparator<Source> sourceDistanceComparator = (a, b) -> Double.compare(
        a.host.getDistanceFrom(sortCameraX, sortCameraY, sortCameraZ),
        b.host.getDistanceFrom(sortCameraX, sortCameraY, sortCameraZ));
    private final Comparator<Source> sourceDistanceReversedComparator = (a, b) -> Double.compare(
        b.host.getDistanceFrom(sortCameraX, sortCameraY, sortCameraZ),
        a.host.getDistanceFrom(sortCameraX, sortCameraY, sortCameraZ));
    private long emissionTick = Long.MIN_VALUE;
    private int emittedThisTick;
    private String observedMaterial;

    private LinkNodeVisualHandler() {}

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (world != mc.theWorld) {
            clear();
            world = mc.theWorld;
        }
        if (world != null) {
            if (LinkNodeVisuals.changesBakedFace(observedMaterial, Config.tapMaterial)) {
                // The enhanced settings all share the same transparent GT cover in chunk geometry.
                mc.renderGlobal.loadRenderers();
            }
            observedMaterial = Config.tapMaterial;
        }
        if (world == null || mc.renderViewEntity == null || mc.isGamePaused()) return;
        updateInstallations();
        Entity camera = mc.renderViewEntity;
        List<?> loaded = world.loadedTileEntityList;
        int loadedSize = loaded.size();
        boolean cameraMovedForDiscovery = Double.isNaN(lastDiscoveryX)
            || distanceSquared(camera.posX, camera.posY, camera.posZ, lastDiscoveryX, lastDiscoveryY, lastDiscoveryZ)
                >= DISCOVERY_MOVE_SQ;
        if (loadedSize > 0
            && (loadedSize != lastLoadedTileCount || cameraMovedForDiscovery || --discoveryCooldown <= 0)) {
            for (int i = 0, count = Math.min(192, loadedSize); i < count; i++) {
                Object object = loaded.get(Math.floorMod(discoveryCursor++, loadedSize));
                if (object instanceof TileEntity && object instanceof ICoverable && hasNode((TileEntity) object)) {
                    hosts.add((TileEntity) object);
                }
            }
            lastLoadedTileCount = loadedSize;
            lastDiscoveryX = camera.posX;
            lastDiscoveryY = camera.posY;
            lastDiscoveryZ = camera.posZ;
            discoveryCooldown = STABLE_DISCOVERY_INTERVAL;
        } else if (loadedSize == 0) {
            lastLoadedTileCount = 0;
        }
        hosts.removeIf(host -> !present(host) || !hasNode(host));
        for (Source source : visible) previousSources.put(source.emitter, source);
        visible.clear();
        candidateScratch.clear();
        candidateScratch.addAll(hosts);
        sortCameraX = camera.posX;
        sortCameraY = camera.posY;
        sortCameraZ = camera.posZ;
        candidateScratch.sort(hostDistanceComparator);
        for (int i = 0, count = Math.min(128, candidateScratch.size()); i < count; i++) {
            TileEntity host = candidateScratch.get(i);
            if (!withinDistance(host, camera.posX, camera.posY, camera.posZ)) continue;
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                Object cover = ((ICoverable) host).getCoverAtSide(side);
                if (cover instanceof GTswnCoverWirelessBase && ((GTswnCoverWirelessBase) cover).isValid()
                    && air(host, side.ordinal())) {
                    Source source = previousSources.get(cover);
                    if (source == null || !source.matches(host, side.ordinal())) {
                        source = new Source(host, side.ordinal(), cover);
                    }
                    visible.add(source);
                    if (visible.size() >= 128) break;
                }
            }
            if (visible.size() >= 128) break;
        }
        candidateScratch.clear();
        previousSources.clear();
        if (visible.isEmpty() || !"high".equals(Config.tapMaterial)) surfaces.clear();
        dynamos.removeIf(
            host -> !present(host)
                || !(((IGregTechTileEntity) host).getMetaTileEntity() instanceof WirelessLinkDynamoHatch));
        if (Config.tapParticleDensity() == 0 || mc.gameSettings.particleSetting >= 2) {
            particles.clear();
            return;
        }
        particles.removeIf(
            particle -> !particle.source.valid() || !particle.source.particlesReady(0)
                || !withinDistance(particle.source.host, camera.posX, camera.posY, camera.posZ)
                || ++particle.age >= particle.life);
        List<Source> emitters = visible;
        if (!dynamos.isEmpty()) {
            emitterScratch.clear();
            emitterScratch.addAll(visible);
            for (TileEntity host : dynamos) {
                IGregTechTileEntity tile = (IGregTechTileEntity) host;
                ForgeDirection facing = tile.getFrontFacing();
                if (facing != ForgeDirection.UNKNOWN && withinDistance(host, camera.posX, camera.posY, camera.posZ)
                    && air(host, facing.ordinal())) {
                    emitterScratch.add(new Source(host, facing.ordinal(), tile.getMetaTileEntity()));
                }
            }
            emitterScratch.sort(sourceDistanceComparator);
            emitters = emitterScratch;
        }
        for (Source source : emitters) {
            if (!hasParticleBudget()) break;
            if (!source.particlesReady(0)) continue;
            emitParticle(source, mc.gameSettings.particleSetting);
        }
        if (emitters == emitterScratch) emitterScratch.clear();
    }

    /** GT calls the client first-tick hook even for hatches which disable regular client tile ticks. */
    public void registerDynamo(IGregTechTileEntity tile) {
        World current = Minecraft.getMinecraft().theWorld;
        if (!(tile instanceof TileEntity host) || current == null || current != tile.getWorld()) return;
        if (world != current) {
            clear();
            world = current;
        }
        dynamos.add(host);
    }

    private boolean hasParticleBudget() {
        long now = world.getTotalWorldTime();
        if (emissionTick != now) {
            emissionTick = now;
            emittedThisTick = 0;
        }
        return emittedThisTick < 12 && particles.size() < 192;
    }

    private void emitParticle(Source source, int particleSetting) {
        double chance = .21 * Config.tapParticleDensity() * (particleSetting == 1 ? .5 : 1);
        if (world.rand.nextDouble() >= chance) return;
        particles.add(new Particle(source));
        emittedThisTick++;
    }

    /** Called only on the client thread by the installation event packet. */
    public void acceptInstallation(PacketLinkNodeInstalled message) {
        World current = Minecraft.getMinecraft().theWorld;
        if (!message.valid || current == null
            || current.provider.dimensionId != message.dimension
            || message.y >= current.getHeight()) return;
        if (world != current) {
            clear();
            world = current;
        }
        String key = LinkNodeInstallAnimation.key(message.x, message.y, message.z, message.side);
        if (!installations.accept(key, message.nonce, world.getTotalWorldTime(), message.energy)) return;
        installationTargets.put(key, message);
        updateInstallations();
    }

    private void updateInstallations() {
        long tick = world.getTotalWorldTime();
        installations.prune(tick);
        installationTargets.entrySet()
            .removeIf(entry -> !installations.contains(entry.getKey()));
        for (Map.Entry<String, PacketLinkNodeInstalled> entry : installationTargets.entrySet()) {
            PacketLinkNodeInstalled target = entry.getValue();
            if (!world.getChunkProvider()
                .chunkExists(target.x >> 4, target.z >> 4)) continue;
            TileEntity host = world.getTileEntity(target.x, target.y, target.z);
            if (!(host instanceof ICoverable) || !present(host)) continue;
            Object cover = ((ICoverable) host).getCoverAtSide(ForgeDirection.getOrientation(target.side));
            if (!(cover instanceof GTswnCoverWirelessBase) || !((GTswnCoverWirelessBase) cover).isValid()) continue;
            boolean energy = cover instanceof GTswn_Cover_EnergyWireless;
            if (energy != target.energy) continue;
            installations.resolve(entry.getKey(), cover, energy, tick);
            // Avoid waiting for the normal rotating discovery budget after a real installation.
            hosts.add(host);
        }
    }

    private static boolean hasNode(TileEntity host) {
        for (ForgeDirection direction : ForgeDirection.VALID_DIRECTIONS) {
            Object cover = ((ICoverable) host).getCoverAtSide(direction);
            if (cover instanceof GTswnCoverWirelessBase && ((GTswnCoverWirelessBase) cover).isValid()) return true;
        }
        return false;
    }

    private boolean present(TileEntity host) {
        return !host.isInvalid() && host.getWorldObj() == world
            && world.getChunkProvider()
                .chunkExists(host.xCoord >> 4, host.zCoord >> 4)
            && world.getTileEntity(host.xCoord, host.yCoord, host.zCoord) == host;
    }

    private boolean air(TileEntity host, int side) {
        ForgeDirection direction = ForgeDirection.getOrientation(side);
        int x = host.xCoord + direction.offsetX, y = host.yCoord + direction.offsetY;
        int z = host.zCoord + direction.offsetZ;
        return y >= 0 && y < world.getHeight()
            && world.getChunkProvider()
                .chunkExists(x >> 4, z >> 4)
            && world.isAirBlock(x, y, z);
    }

    @SubscribeEvent
    public void unload(WorldEvent.Unload event) {
        if (event.world == world) clear();
    }

    private void clear() {
        surfaces.clear();
        if (packed != null) {
            packed.close();
            packed = null;
        }
        hosts.clear();
        dynamos.clear();
        visible.clear();
        previousSources.clear();
        eligible.clear();
        eligibleCandidates.clear();
        emitterScratch.clear();
        candidateScratch.clear();
        particles.clear();
        installations.clear();
        installationTargets.clear();
        discoveryCursor = 0;
        discoveryCooldown = 0;
        lastLoadedTileCount = -1;
        lastDiscoveryX = lastDiscoveryY = lastDiscoveryZ = Double.NaN;
        lastSortX = lastSortY = lastSortZ = Double.NaN;
        emissionTick = Long.MIN_VALUE;
        emittedThisTick = 0;
        observedMaterial = null;
        world = null;
        for (TextureSet[] material : textures) {
            for (int type = 0; type < material.length; type++) {
                if (material[type] != null) material[type].delete();
                material[type] = null;
            }
        }
        for (TextureSet texture : voltageTextures.values()) texture.delete();
        voltageTextures.clear();
    }

    @SubscribeEvent
    public void render(RenderWorldLastEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        Entity camera = mc.renderViewEntity;
        if (world == null || world != mc.theWorld || camera == null || visible.isEmpty() && particles.isEmpty()) return;
        double x = camera.lastTickPosX + (camera.posX - camera.lastTickPosX) * event.partialTicks;
        double y = camera.lastTickPosY + (camera.posY - camera.lastTickPosY) * event.partialTicks;
        double z = camera.lastTickPosZ + (camera.posZ - camera.lastTickPosZ) * event.partialTicks;
        String material = Config.tapMaterial;
        boolean legacy = LinkNodeVisuals.legacyMaterial(material);
        if (legacy && particles.isEmpty()) return;
        renderFrame++;
        originX = LinkNodeVisuals.renderOrigin(x);
        originY = LinkNodeVisuals.renderOrigin(y);
        originZ = LinkNodeVisuals.renderOrigin(z);
        double seconds = (world.getTotalWorldTime() + event.partialTicks) / 20D;
        if (frustum == null) frustum = new Frustrum();
        else ClippingHelperImpl.getInstance();
        frustum.setPosition(x, y, z);
        eligibleCandidates.clear();
        for (Source source : visible) {
            if (legacy || !withinDistance(source.host, x, y, z)
                || !front(source, camera)
                || !source.visibleThisFrame(frustum)) continue;
            source.prepareFrame(event.partialTicks);
            eligibleCandidates.add(source);
        }
        if (eligibleCandidates.isEmpty() && particles.isEmpty()) {
            eligible.clear();
            surfaces.clear();
            return;
        }
        boolean reuseSorted = !Double.isNaN(lastSortX)
            && distanceSquared(x, y, z, lastSortX, lastSortY, lastSortZ) < SORT_MOVE_SQ
            && eligibleCandidates.size() == eligible.size();
        if (reuseSorted) {
            for (int i = 0, size = eligible.size(); i < size; i++) {
                if (eligible.get(i).preparedFrame != renderFrame) {
                    reuseSorted = false;
                    break;
                }
            }
        }
        if (!reuseSorted) {
            eligible.clear();
            eligible.addAll(eligibleCandidates);
            sortCameraX = x;
            sortCameraY = y;
            sortCameraZ = z;
            eligible.sort(sourceDistanceReversedComparator);
            lastSortX = x;
            lastSortY = y;
            lastSortZ = z;
        }
        eligibleCandidates.clear();
        boolean high = !eligible.isEmpty() && "high".equals(material);
        if (high) {
            if (geometry == null || geometryDepth != Config.linkNodeDepth || geometryRelief != Config.linkNodeRelief) {
                geometry = new LinkNodeVisuals.Geometry(Config.linkNodeDepth, Config.linkNodeRelief);
                geometryDepth = Config.linkNodeDepth;
                geometryRelief = Config.linkNodeRelief;
            }
            for (int i = 0; i < LinkNodeVisuals.CELLS.size(); i++) {
                Cell cell = LinkNodeVisuals.CELLS.get(i);
                cellDepth[i] = geometry.depth(i);
                cellLight[0][i] = LinkNodeVisuals.brightness(cell, seconds, false, true);
                cellLight[1][i] = LinkNodeVisuals.brightness(cell, seconds, false, false);
            }
        }
        float oldX = OpenGlHelper.lastBrightnessX, oldY = OpenGlHelper.lastBrightnessY;
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_POLYGON_BIT
                | GL11.GL_CURRENT_BIT
                | GL11.GL_TEXTURE_BIT);
        GL11.glPushMatrix();
        try {
            // Subtract the integer origin before either vertex path converts positions to floats.
            GL11.glTranslated(originX - x, originY - y, originZ - z);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glDepthMask(false);
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
            boolean flat = !eligible.isEmpty() && !high;
            if (flat) {
                // One depth unit also separates the face at long range. No slope bias through adjacent blocks.
                GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
                GL11.glPolygonOffset(0, -1);
            }
            boolean anyGlow = false;
            for (Source source : eligible) {
                TextureSet selected = texture(source, material);
                if (source.texture != selected) {
                    surfaces.clear();
                    source.texture = selected;
                }
                source.texture.update(seconds);
                anyGlow |= source.texture.lit;
            }
            if (high) GL11.glEnable(GL11.GL_TEXTURE_2D);
            else surfaces.clear();
            boolean resident = high && surfaces.prepare();
            // Legacy faces belong solely to GT's block renderer; only enhanced materials draw these passes.
            // Keep back-to-front order across all types and tiers. Adjacent matching textures share a batch.
            for (int pass = 0; !eligible.isEmpty() && pass < (anyGlow ? 2 : 1); pass++) {
                GL11.glEnable(GL11.GL_TEXTURE_2D);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, pass == 0 ? GL11.GL_ONE_MINUS_SRC_ALPHA : GL11.GL_ONE);
                if (resident) {
                    surfaces.draw(mc, pass);
                    continue;
                }
                if (high && packedSurface(mc, pass)) continue;
                Tessellator tess = Tessellator.instance;
                TextureSet previousTexture = null;
                int sourcesInBatch = 0;
                for (Source source : eligible) {
                    TextureSet texture = source.texture;
                    if (pass == 1 && !texture.lit) continue;
                    if (texture != previousTexture || high && sourcesInBatch == SOURCE_BATCH_LIMIT) {
                        if (previousTexture != null) tess.draw();
                        if (texture != previousTexture) {
                            mc.getTextureManager()
                                .bindTexture(pass == 0 ? texture.baseLocation : texture.glowLocation);
                        }
                        tess.startDrawingQuads();
                        tess.setColorRGBA_F(1, 1, 1, pass == 0 ? Config.linkNodeOpacity : 1);
                        previousTexture = texture;
                        sourcesInBatch = 0;
                    }
                    surface(source, high, pass == 0 ? Config.linkNodeOpacity : 1);
                    sourcesInBatch++;
                }
                if (previousTexture != null) tess.draw();
            }
            if (flat) GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            if (high && !packedRelief()) relief(eligible);
            if (!particles.isEmpty() && Config.tapParticleDensity() > 0
                && mc.gameSettings.particleSetting < 2
                && prepareParticles(event.partialTicks, frustum, x, y, z)) {
                drawParticles(false);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                drawParticles(true);
            }
        } finally {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, oldX, oldY);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    private TextureSet texture(Source source, String material) {
        int rgb = source.voltageRgb();
        TextureSet cached = source.texture;
        if (cached != null && cached.size == LinkNodeVisuals.resolution(material)
            && cached.voltageRgb == rgb
            && (rgb < 0 || cached.voltagePercent == Config.tapVoltageColorPercent)) return cached;
        int type = source.energy ? 0 : 1;
        if (rgb >= 0) {
            // RGB comes solely from the finite GT tier palette. Never allocate textures per host or face.
            int rings = LinkNodeVisuals.voltageRings(Config.tapVoltageColorPercent);
            int key = rgb << 3 | (rings - 1) << 1 | type;
            return voltageTextures
                .computeIfAbsent(key, ignored -> new TextureSet(material, source.energy, rgb, rings * 25));
        }
        int materialIndex = LinkNodeVisuals.textureIndex(material);
        TextureSet texture = textures[materialIndex][type];
        if (texture == null) textures[materialIndex][type] = texture = new TextureSet(material, source.energy, -1, 75);
        return texture;
    }

    private void surface(Source source, boolean high, float opacity) {
        double elapsed = source.frameElapsed;
        if (!high && elapsed >= LinkNodeInstallAnimation.DURATION_TICKS) {
            Tessellator.instance.setColorRGBA_F(1, 1, 1, opacity);
            quad(source, LinkNodeVisuals.FLAT_DEPTH, -.5, -.5, .5, .5);
            return;
        }
        for (int i = 0; i < LinkNodeVisuals.CELLS.size(); i++) {
            Cell cell = LinkNodeVisuals.CELLS.get(i);
            float alpha = (float) source.frameAlpha[cell.ring];
            if (alpha <= 0) continue;
            Tessellator.instance.setColorRGBA_F(1, 1, 1, opacity * alpha);
            double depth = high ? cellDepth[i] : LinkNodeVisuals.FLAT_DEPTH;
            for (int edge = 0; edge < 6; edge++) {
                double u = cell.surfaceU(edge), v = cell.surfaceV(edge);
                double nu = cell.surfaceU(edge + 1), nv = cell.surfaceV(edge + 1);
                vertex(source, cell.u, cell.v, depth, cell.u + .5, cell.v + .5);
                vertex(source, u, v, depth, u + .5, v + .5);
                vertex(source, nu, nv, depth, nu + .5, nv + .5);
                vertex(source, cell.u, cell.v, depth, cell.u + .5, cell.v + .5);
            }
        }
    }

    /** A declined begin leaves the entire pass to the original Tessellator path. */
    private boolean packedSurface(Minecraft mc, int pass) {
        if (packed == null) packed = new PackedVertexStream();
        if (!packed.begin(Tessellator.instance, PackedVertexStream.Layout.TEXTURED_QUADS)) return false;
        try {
            LinkNodeVisuals.Geometry.Vertex sink = packed::vertex;
            TextureSet previousTexture = null;
            int sourcesInBatch = 0;
            float opacity = pass == 0 ? Config.linkNodeOpacity : 1;
            for (Source source : eligible) {
                TextureSet texture = source.texture;
                if (pass == 1 && !texture.lit) continue;
                if (texture != previousTexture || sourcesInBatch == SOURCE_BATCH_LIMIT) {
                    packed.flush();
                    if (texture != previousTexture) {
                        mc.getTextureManager()
                            .bindTexture(pass == 0 ? texture.baseLocation : texture.glowLocation);
                    }
                    previousTexture = texture;
                    sourcesInBatch = 0;
                }
                for (int i = 0; i < LinkNodeVisuals.CELLS.size(); i++) {
                    Cell cell = LinkNodeVisuals.CELLS.get(i);
                    float alpha = (float) source.frameAlpha[cell.ring];
                    if (alpha <= 0) continue;
                    packed.color(1, 1, 1, opacity * alpha);
                    geometry.emitSurface(sink, source.side, i, source.localX, source.localY, source.localZ);
                }
                sourcesInBatch++;
            }
            return true;
        } finally {
            packed.end();
        }
    }

    /** Cache only ordered, settled High caps. The animated walls and particles remain streamed. */
    private final class SurfaceCache {

        private static final int MAX_BATCHES = 16;
        private static final int SETTLE_FRAMES = 12;
        private final List<Source> order = new ArrayList<>();
        private final TextureSet[] materials = new TextureSet[MAX_BATCHES];
        private final int[] ends = new int[MAX_BATCHES];
        private final MiaoVisonLiteMesh[][] meshes = new MiaoVisonLiteMesh[2][MAX_BATCHES];
        private LinkNodeVisuals.Geometry model;
        private int x, y, z, batches, stable;
        private float opacity;

        private boolean prepare() {
            for (Source source : eligible) {
                if (source.frameElapsed < LinkNodeInstallAnimation.DURATION_TICKS) {
                    clear();
                    return false;
                }
            }
            if (model != geometry || x != originX
                || y != originY
                || z != originZ
                || opacity != Config.linkNodeOpacity
                || !order.equals(eligible)) {
                clear();
                model = geometry;
                x = originX;
                y = originY;
                z = originZ;
                opacity = Config.linkNodeOpacity;
                for (Source source : eligible) order.add(source);
                return false;
            }
            // Avoid rebuilding GPU objects while panning through overlapping machines or mixed tiers.
            if (stable < SETTLE_FRAMES) {
                stable++;
                return false;
            }
            if (batches < 0) return false;
            MiaoVisonLiteMaterialBatch.Frame frame = MiaoVisonLiteMesh.currentFrame(Tessellator.instance);
            if (frame == null) return false;
            if (batches != 0) {
                if (meshes[0][0].matches(frame)) return true;
                clear();
                return false;
            }
            int limit = MiaoVisonLiteMesh.MAX_VERTICES / LinkNodeVisuals.Geometry.SURFACE_VERTICES;
            for (int start = 0; start < order.size();) {
                if (batches == MAX_BATCHES) {
                    batches = -1;
                    return false;
                }
                TextureSet texture = order.get(start).texture;
                int end = start + 1;
                while (end < order.size() && end - start < limit && order.get(end).texture == texture) end++;
                materials[batches] = texture;
                ends[batches++] = end;
                start = end;
            }
            try {
                for (int pass = 0; pass < 2; pass++) {
                    int start = 0;
                    for (int batch = 0; batch < batches; batch++) {
                        int end = ends[batch];
                        MiaoVisonLiteMesh.Builder data = new MiaoVisonLiteMesh.Builder(
                            (end - start) * LinkNodeVisuals.Geometry.SURFACE_VERTICES);
                        data.color(1, 1, 1, pass == 0 ? opacity : 1);
                        LinkNodeVisuals.Geometry.Vertex sink = data::vertex;
                        for (int j = start; j < end; j++) {
                            Source source = order.get(j);
                            for (int i = 0; i < LinkNodeVisuals.CELLS.size(); i++) {
                                model.emitSurface(sink, source.side, i, source.localX, source.localY, source.localZ);
                            }
                        }
                        meshes[pass][batch] = MiaoVisonLiteMesh.upload(frame, data, MiaoVisonLiteMesh.Quads.LIVE);
                        start = end;
                    }
                }
                return true;
            } catch (RuntimeException | Error failure) {
                clear();
                throw failure;
            }
        }

        private void draw(Minecraft mc, int pass) {
            for (int i = 0; i < batches; i++) {
                TextureSet texture = materials[i];
                if (pass == 1 && !texture.lit) continue;
                mc.getTextureManager()
                    .bindTexture(pass == 0 ? texture.baseLocation : texture.glowLocation);
                meshes[pass][i].draw();
            }
        }

        private void clear() {
            if (model == null) return;
            for (int i = 0; i < MAX_BATCHES; i++) {
                for (MiaoVisonLiteMesh[] pass : meshes) {
                    if (pass[i] != null) pass[i].close();
                    pass[i] = null;
                }
                materials[i] = null;
            }
            model = null;
            batches = stable = 0;
            order.clear();
        }
    }

    private boolean packedRelief() {
        if (packed == null) packed = new PackedVertexStream();
        if (!packed.begin(Tessellator.instance, PackedVertexStream.Layout.COLOR_TRIANGLE_STRIP)) return false;
        try {
            int sourcesInBatch = 0;
            boolean first = true;
            double previousX = 0, previousY = 0, previousZ = 0;
            for (Source source : eligible) {
                if (sourcesInBatch == SOURCE_BATCH_LIMIT) {
                    packed.flush();
                    sourcesInBatch = 0;
                    first = true;
                }
                sourcesInBatch++;
                int voltageRgb = source.voltageRgb();
                for (int i = 0; i < LinkNodeVisuals.CELLS.size(); i++) {
                    Cell cell = LinkNodeVisuals.CELLS.get(i);
                    double light = cellLight[source.energy ? 0 : 1][i];
                    int rgb = LinkNodeVisuals
                        .cellRgb(cell.ring, source.energy, voltageRgb, Config.tapVoltageColorPercent);
                    boolean tinted = LinkNodeVisuals.voltageCell(cell.ring, voltageRgb, Config.tapVoltageColorPercent);
                    packed.color(
                        tinted ? (rgb >> 16 & 255) / 255F : source.energy ? 1 : .87F,
                        tinted ? (rgb >> 8 & 255) / 255F : source.energy ? .7F : .3F,
                        tinted ? (rgb & 255) / 255F : source.energy ? .14F : 1,
                        (float) (Config.linkNodeOpacity * (.25 + light * .6) * source.frameAlpha[cell.ring]));
                    double[] points = geometry.wall(source.side, i);
                    if (!first) packed.vertex(previousX, previousY, previousZ);
                    // The first duplicate sets strip parity. Later pairs join cells only with degenerates.
                    packedWallVertex(source, points, 0);
                    for (int vertex = 0; vertex < 14; vertex++) packedWallVertex(source, points, vertex * 3);
                    previousX = source.localX + points[39];
                    previousY = source.localY + points[40];
                    previousZ = source.localZ + points[41];
                    first = false;
                }
            }
            return true;
        } finally {
            packed.end();
        }
    }

    private void packedWallVertex(Source source, double[] points, int offset) {
        packed.vertex(
            source.localX + points[offset],
            source.localY + points[offset + 1],
            source.localZ + points[offset + 2]);
    }

    private static double distanceSquared(double x0, double y0, double z0, double x1, double y1, double z1) {
        double dx = x0 - x1, dy = y0 - y1, dz = z0 - z1;
        return dx * dx + dy * dy + dz * dz;
    }

    private boolean front(Source source, Entity camera) {
        ForgeDirection normal = ForgeDirection.getOrientation(source.side);
        return (camera.posX - source.host.xCoord - .5) * normal.offsetX
            + (camera.posY + camera.getEyeHeight() - source.host.yCoord - .5) * normal.offsetY
            + (camera.posZ - source.host.zCoord - .5) * normal.offsetZ > .48;
    }

    private static boolean inView(Source source, Frustrum frustum) {
        return frustum.isBoundingBoxInFrustum(source.viewBounds);
    }

    private static boolean withinDistance(TileEntity host, double x, double y, double z) {
        return host.getDistanceFrom(x, y, z) <= (double) Config.tapRenderDistance * Config.tapRenderDistance;
    }

    private void relief(List<Source> eligible) {
        Tessellator tess = Tessellator.instance;
        tess.startDrawingQuads();
        int sourcesInBatch = 0;
        for (Source source : eligible) {
            if (sourcesInBatch == SOURCE_BATCH_LIMIT) {
                tess.draw();
                tess.startDrawingQuads();
                sourcesInBatch = 0;
            }
            sourcesInBatch++;
            int voltageRgb = source.voltageRgb();
            for (int i = 0; i < LinkNodeVisuals.CELLS.size(); i++) {
                Cell cell = LinkNodeVisuals.CELLS.get(i);
                double depth = cellDepth[i];
                double light = cellLight[source.energy ? 0 : 1][i];
                int rgb = LinkNodeVisuals.cellRgb(cell.ring, source.energy, voltageRgb, Config.tapVoltageColorPercent);
                boolean tinted = LinkNodeVisuals.voltageCell(cell.ring, voltageRgb, Config.tapVoltageColorPercent);
                tess.setColorRGBA_F(
                    tinted ? (rgb >> 16 & 255) / 255F : source.energy ? 1 : .87F,
                    tinted ? (rgb >> 8 & 255) / 255F : source.energy ? .7F : .3F,
                    tinted ? (rgb & 255) / 255F : source.energy ? .14F : 1,
                    (float) (Config.linkNodeOpacity * (.25 + light * .6) * source.frameAlpha[cell.ring]));
                for (int edge = 0; edge < 6; edge++) {
                    double u = cell.wallU(edge), v = cell.wallV(edge);
                    double nu = cell.wallU(edge + 1), nv = cell.wallV(edge + 1);
                    vertex(source, u, v, .001, 0, 0);
                    vertex(source, nu, nv, .001, 0, 0);
                    vertex(source, nu, nv, depth, 0, 0);
                    vertex(source, u, v, depth, 0, 0);
                }
            }
        }
        tess.draw();
    }

    private static void quad(Source source, double depth, double u0, double v0, double u1, double v1) {
        vertex(source, u0, v0, depth, 0, 0);
        vertex(source, u1, v0, depth, 1, 0);
        vertex(source, u1, v1, depth, 1, 1);
        vertex(source, u0, v1, depth, 0, 1);
    }

    private static void vertex(Source source, double u, double v, double depth, double tu, double tv) {
        Tessellator.instance.addVertexWithUV(
            source.localX + LinkNodeVisuals.pointCoordinate(source.side, 0, u, v, depth),
            source.localY + LinkNodeVisuals.pointCoordinate(source.side, 1, u, v, depth),
            source.localZ + LinkNodeVisuals.pointCoordinate(source.side, 2, u, v, depth),
            tu,
            tv);
    }

    private boolean prepareParticles(float partial, Frustrum frustum, double cameraX, double cameraY, double cameraZ) {
        boolean any = false;
        boolean high = "high".equals(Config.tapMaterial);
        for (Particle particle : particles) {
            particle.render = false;
            if (!particle.source.visibleThisFrame(frustum) || !particle.source.particlesReady(partial)) continue;
            double age = particle.age + partial;
            double progress = age / particle.life;
            if (high && particle.cell == null) particle.cell = LinkNodeVisuals.nearestCell(particle.u, particle.v);
            double depth = LinkNodeVisuals.particleDepth(
                high ? particle.cell : null,
                Config.linkNodeDepth,
                Config.linkNodeRelief,
                particle.source.energy,
                progress);
            particle.x = particle.source.host.xCoord
                + LinkNodeVisuals.pointCoordinate(particle.source.side, 0, particle.u, particle.v, depth);
            particle.y = particle.source.host.yCoord
                + LinkNodeVisuals.pointCoordinate(particle.source.side, 1, particle.u, particle.v, depth);
            particle.z = particle.source.host.zCoord
                + LinkNodeVisuals.pointCoordinate(particle.source.side, 2, particle.u, particle.v, depth);
            double dx = particle.x - cameraX, dy = particle.y - cameraY, dz = particle.z - cameraZ;
            if (dx * dx + dy * dy + dz * dz > (double) Config.tapRenderDistance * Config.tapRenderDistance) continue;
            any = true;
            particle.render = true;
            int rgb = LinkNodeVisuals.particleVoltageRgb(
                particle.u,
                particle.v,
                particle.source.voltageRgb(),
                Config.tapVoltageColorPercent);
            boolean energy = particle.source.energy;
            particle.red = rgb >= 0 ? (rgb >> 16 & 255) / 255F : energy ? 1 : .95F;
            particle.green = rgb >= 0 ? (rgb >> 8 & 255) / 255F : energy ? .78F : .35F;
            particle.blue = rgb >= 0 ? (rgb & 255) / 255F : energy ? .25F : 1;
            particle.bodyAlpha = (float) LinkNodeVisuals.particleOpacity(age, particle.life, false);
            particle.glowAlpha = (float) LinkNodeVisuals.particleOpacity(age, particle.life, true);
            particle.renderRadius = particle.radius * 1.5 * Config.tapParticleSizePercent / 100D;
        }
        return any;
    }

    private void drawParticles(boolean glow) {
        Tessellator tess = Tessellator.instance;
        tess.startDrawingQuads();
        for (Particle particle : particles) {
            if (!particle.render) continue;
            VoxelGeometry.tessellatedCube(
                tess,
                particle.x - originX,
                particle.y - originY,
                particle.z - originZ,
                particle.renderRadius * (glow ? 1.85 : 1),
                particle.red,
                particle.green,
                particle.blue,
                glow ? particle.glowAlpha : particle.bodyAlpha,
                PARTICLE_SHADE);
        }
        tess.draw();
    }

    private final class Source {

        private final TileEntity host;
        private final int side;
        private final boolean energy;
        private final int machineRgb;
        private final Object emitter;
        private final String installationKey;
        private final AxisAlignedBB viewBounds;
        private final double[] frameAlpha = new double[4];
        private int localX, localY, localZ;
        private double frameElapsed;
        private long preparedFrame, visibilityFrame;
        private boolean frameVisible;
        private TextureSet texture;

        private boolean matches(TileEntity tile, int face) {
            return host == tile && side == face
                && viewBounds.minX == tile.xCoord - 1
                && viewBounds.minY == tile.yCoord - 1
                && viewBounds.minZ == tile.zCoord - 1
                && machineRgb == LinkNodeVoltageTier.rgb(tile);
        }

        private boolean visibleThisFrame(Frustrum view) {
            if (visibilityFrame != renderFrame) {
                visibilityFrame = renderFrame;
                frameVisible = inView(this, view) && valid();
            }
            return frameVisible;
        }

        private void prepareFrame(float partial) {
            preparedFrame = renderFrame;
            localX = host.xCoord - originX;
            localY = host.yCoord - originY;
            localZ = host.zCoord - originZ;
            frameElapsed = installElapsed(partial);
            for (int ring = 0; ring < frameAlpha.length; ring++) {
                frameAlpha[ring] = LinkNodeInstallAnimation.alpha(ring, frameElapsed);
            }
        }

        private Source(TileEntity host, int side, Object emitter) {
            this.host = host;
            this.side = side;
            this.emitter = emitter;
            this.energy = emitter instanceof GTswn_Cover_EnergyWireless;
            boolean hatch = emitter instanceof WirelessLinkDynamoHatch;
            machineRgb = hatch ? -1 : LinkNodeVoltageTier.rgb(host);
            installationKey = hatch ? null : LinkNodeInstallAnimation.key(host.xCoord, host.yCoord, host.zCoord, side);
            viewBounds = AxisAlignedBB.getBoundingBox(
                host.xCoord - 1,
                host.yCoord - 1,
                host.zCoord - 1,
                host.xCoord + 2,
                host.yCoord + 2,
                host.zCoord + 2);
        }

        private int voltageRgb() {
            return LinkNodeVisuals.voltageRgb(Config.tapMaterial, Config.tapVoltageColorsEnabled, machineRgb);
        }

        private double installElapsed(float partial) {
            return installations.elapsed(installationKey, emitter, world.getTotalWorldTime(), partial);
        }

        private boolean particlesReady(float partial) {
            return installationKey == null || installElapsed(partial) >= LinkNodeInstallAnimation.DURATION_TICKS;
        }

        private boolean valid() {
            if (!present(host) || !air(host, side)) return false;
            if (emitter instanceof WirelessLinkDynamoHatch) {
                IGregTechTileEntity tile = (IGregTechTileEntity) host;
                return tile.getMetaTileEntity() == emitter && tile.getFrontFacing()
                    .ordinal() == side;
            }
            Object cover = ((ICoverable) host).getCoverAtSide(ForgeDirection.getOrientation(side));
            return cover == emitter && cover instanceof GTswnCoverWirelessBase
                && ((GTswnCoverWirelessBase) cover).isValid()
                && (cover instanceof GTswn_Cover_EnergyWireless) == energy;
        }
    }

    private final class Particle {

        private final Source source;
        private final double u, v, radius;
        private final int life;
        private Cell cell;
        private int age;
        private boolean render;
        private double x, y, z, renderRadius;
        private float red, green, blue, bodyAlpha, glowAlpha;

        private Particle(Source source) {
            this.source = source;
            double[] xy = LinkNodeVisuals.sampleColumn(world.rand);
            u = xy[0];
            v = xy[1];
            radius = .0238;
            life = 24 + world.rand.nextInt(17);
        }
    }

    private static final class TextureSet {

        private final int size;
        private final boolean energy;
        private final int voltageRgb;
        private final int voltagePercent;
        private final DynamicTexture base, glow;
        private final ResourceLocation baseLocation, glowLocation;
        private long frame = Long.MIN_VALUE;
        private boolean lit;

        private TextureSet(String material, boolean energy, int voltageRgb, int voltagePercent) {
            this.size = LinkNodeVisuals.resolution(material);
            this.energy = energy;
            this.voltageRgb = voltageRgb;
            this.voltagePercent = voltagePercent;
            int size = this.size;
            base = new DynamicTexture(size, size);
            glow = new DynamicTexture(size, size);
            String path = LinkNodeVisuals.texturePath(material, energy, voltageRgb, voltagePercent);
            baseLocation = new ResourceLocation("gtswn", path + "/base");
            glowLocation = new ResourceLocation("gtswn", path + "/glow");
            // TextureManager.deleteTexture only deletes GL storage in 1.7.10. Reuse finite keys
            // so its object map replaces the previous world's pixels instead of retaining every generation.
            Minecraft.getMinecraft()
                .getTextureManager()
                .loadTexture(baseLocation, base);
            Minecraft.getMinecraft()
                .getTextureManager()
                .loadTexture(glowLocation, glow);
        }

        private void update(double seconds) {
            long next = (long) Math.floor(seconds * (size == 32 ? 3 : 10));
            if (next == frame) return;
            boolean initial = frame == Long.MIN_VALUE;
            lit = LinkNodeVisuals.writeFrame(
                size,
                seconds,
                energy,
                voltageRgb,
                voltagePercent,
                initial ? base.getTextureData() : null,
                glow.getTextureData());
            if (initial) base.updateDynamicTexture();
            if (lit) glow.updateDynamicTexture();
            frame = next;
        }

        private void delete() {
            base.deleteGlTexture();
            glow.deleteGlTexture();
        }
    }
}
