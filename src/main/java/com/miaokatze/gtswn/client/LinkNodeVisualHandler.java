// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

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
import java.util.WeakHashMap;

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

/** Honeycomb mesh and particles for Honeycomb and legacy covers. GT renders all other materials. */
public final class LinkNodeVisualHandler {

    public static final LinkNodeVisualHandler INSTANCE = new LinkNodeVisualHandler();
    // 18 * 37 cells * 24 vertices * 8 ints = 127872 ints, below Tessellator's 131072-int retention bound.
    private static final int SOURCE_BATCH_LIMIT = 18;
    private static final int SOURCE_LIMIT = 128;
    static final int PARTICLE_LIMIT = 192;
    private static final int STABLE_DISCOVERY_INTERVAL = 5;
    private static final double DISCOVERY_MOVE_SQ = 4.0D;
    private static final double SORT_MOVE_SQ = 0.25D * 0.25D;
    private final Set<TileEntity> hosts = Collections.newSetFromMap(new IdentityHashMap<>());
    // The first-tick registration must survive a material change, without retaining unloaded tiles while idle.
    private final Set<TileEntity> dynamos = Collections.newSetFromMap(new WeakHashMap<>());
    private final List<Source> visible = new ArrayList<>();
    private final Map<Object, Source> previousSources = new IdentityHashMap<>();
    private final List<Source> eligible = new ArrayList<>();
    private final List<Source> eligibleCandidates = new ArrayList<>();
    private final List<Source> emitterScratch = new ArrayList<>();
    private final List<TileEntity> candidateScratch = new ArrayList<>();
    private final double[][] cellLight = new double[2][LinkNodeVisuals.CELLS.size()];
    private PackedVertexStream packed;
    private final SurfaceCache surfaces = new SurfaceCache();
    private final LinkNodeShaders shaders = new LinkNodeShaders();
    private Frustrum frustum;
    private LinkNodeVisuals.Geometry geometry;
    private double geometryDepth, geometryRelief;
    private static final float[] PARTICLE_SHADE = { 1, 1, 1, 1, 1, 1 };
    private final List<Particle> particles = new ArrayList<>();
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

    public void reloadShaders() {
        shaders.reload();
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (world != mc.theWorld) {
            clear();
            world = mc.theWorld;
        }
        if (world == null) return;
        String material = Config.tapMaterial;
        boolean effects = LinkNodeVisuals.usesEffects(material);
        if (LinkNodeVisuals.changesBakedFace(observedMaterial, material)) {
            if (!effects && LinkNodeVisuals.usesEffects(observedMaterial)) clearEffects();
            // GT bakes the selected sprite (or transparent Honeycomb face) into the chunk mesh.
            mc.renderGlobal.loadRenderers();
        }
        observedMaterial = material;
        if (!effects || mc.renderViewEntity == null || mc.isGamePaused()) return;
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
        for (int i = 0, count = Math.min(SOURCE_LIMIT, candidateScratch.size()); i < count; i++) {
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
                    if (visible.size() >= SOURCE_LIMIT) break;
                }
            }
            if (visible.size() >= SOURCE_LIMIT) break;
        }
        candidateScratch.clear();
        previousSources.clear();
        if (visible.isEmpty() || !Config.HONEYCOMB.equals(material)) surfaces.clear();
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
        return emittedThisTick < 12 && particles.size() < PARTICLE_LIMIT;
    }

    private void emitParticle(Source source, int particleSetting) {
        double chance = .21 * Config.tapParticleDensity() * (particleSetting == 1 ? .5 : 1);
        if (world.rand.nextDouble() >= chance) return;
        particles.add(new Particle(source));
        emittedThisTick++;
    }

    /** Called only on the client thread by the installation event packet. */
    public void acceptInstallation(PacketLinkNodeInstalled message) {
        if (!LinkNodeVisuals.usesEffects(Config.tapMaterial)) return;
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
        clearEffects();
        dynamos.clear();
        observedMaterial = null;
        world = null;
    }

    private void clearEffects() {
        surfaces.clear();
        if (packed != null) {
            packed.close();
            packed = null;
        }
        hosts.clear();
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
        for (TextureSet texture : voltageTextures.values()) texture.delete();
        voltageTextures.clear();
        surfaces.deleteLightMap();
        shaders.close();
    }

    @SubscribeEvent
    public void render(RenderWorldLastEvent event) {
        String material = Config.tapMaterial;
        if (!LinkNodeVisuals.usesEffects(material)) return;
        boolean legacy = !Config.HONEYCOMB.equals(material);
        if (legacy && particles.isEmpty()) return;
        Minecraft mc = Minecraft.getMinecraft();
        Entity camera = mc.renderViewEntity;
        if (world == null || world != mc.theWorld || camera == null || visible.isEmpty() && particles.isEmpty()) return;
        double x = camera.lastTickPosX + (camera.posX - camera.lastTickPosX) * event.partialTicks;
        double y = camera.lastTickPosY + (camera.posY - camera.lastTickPosY) * event.partialTicks;
        double z = camera.lastTickPosZ + (camera.posZ - camera.lastTickPosZ) * event.partialTicks;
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
        boolean high = !eligible.isEmpty();
        if (high) {
            if (geometry == null || geometryDepth != Config.linkNodeDepth || geometryRelief != Config.linkNodeRelief) {
                geometry = new LinkNodeVisuals.Geometry(Config.linkNodeDepth, Config.linkNodeRelief);
                geometryDepth = Config.linkNodeDepth;
                geometryRelief = Config.linkNodeRelief;
            }
            LinkNodeVisuals.fillBrightness(seconds, cellLight);
        }
        float oldX = OpenGlHelper.lastBrightnessX, oldY = OpenGlHelper.lastBrightnessY;
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_DEPTH_BUFFER_BIT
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
            boolean anyGlow = false;
            for (Source source : eligible) {
                TextureSet selected = texture(source);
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
            boolean glsl = resident && surfaces.glsl;
            // Keep back-to-front order across all types and tiers. Adjacent matching textures share a batch.
            for (int pass = 0; !eligible.isEmpty() && pass < (anyGlow ? 2 : 1); pass++) {
                GL11.glEnable(GL11.GL_TEXTURE_2D);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, pass == 0 ? GL11.GL_ONE_MINUS_SRC_ALPHA : GL11.GL_ONE);
                if (resident) {
                    surfaces.draw(mc, pass);
                    continue;
                }
                if (packedSurface(mc, pass)) continue;
                Tessellator tess = Tessellator.instance;
                TextureSet previousTexture = null;
                int sourcesInBatch = 0;
                for (Source source : eligible) {
                    TextureSet texture = source.texture;
                    if (pass == 1 && !texture.lit) continue;
                    if (texture != previousTexture || sourcesInBatch == SOURCE_BATCH_LIMIT) {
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
                    surface(source, pass == 0 ? Config.linkNodeOpacity : 1);
                    sourcesInBatch++;
                }
                if (previousTexture != null) tess.draw();
            }
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            boolean residentWalls = resident && surfaces.wallCount * SOURCE_BATCH_LIMIT >= eligible.size();
            if (residentWalls) surfaces.drawWalls(mc);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            if (high && !residentWalls && !packedRelief()) relief(eligible);
            if (!particles.isEmpty() && Config.tapParticleDensity() > 0
                && mc.gameSettings.particleSetting < 2
                && prepareParticles(event.partialTicks, frustum, x, y, z, glsl)) {
                if (glsl) shaders.drawParticles(particleRadius());
                else {
                    drawParticles(false);
                    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                    drawParticles(true);
                }
            }
        } finally {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, oldX, oldY);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    private TextureSet texture(Source source) {
        int rgb = source.voltageRgb();
        int rings = rgb < 0 ? 3 : LinkNodeVisuals.voltageRings(Config.tapVoltageColorPercent);
        TextureSet cached = source.texture;
        if (cached != null && cached.voltageRgb == rgb && cached.voltagePercent == rings * 25) return cached;
        // GT tier RGB or -1 for the untinted pair, followed by two ring bits and one direction bit.
        int key = rgb << 3 | (rings - 1) << 1 | (source.energy ? 0 : 1);
        return voltageTextures.computeIfAbsent(key, ignored -> new TextureSet(source.energy, rgb, rings * 25));
    }

    private void surface(Source source, float opacity) {
        LinkNodeVisuals.Geometry.Vertex sink = Tessellator.instance::addVertexWithUV;
        for (int i = 0; i < LinkNodeVisuals.CELLS.size(); i++) {
            Cell cell = LinkNodeVisuals.CELLS.get(i);
            float alpha = (float) source.frameAlpha[cell.ring];
            if (alpha <= 0) continue;
            Tessellator.instance.setColorRGBA_F(1, 1, 1, opacity * alpha);
            geometry.emitSurface(sink, source.side, i, source.localX, source.localY, source.localZ);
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

    /** Only cache settled geometry. Wall color is fixed per source and alpha varies by cell and direction. */
    private final class SurfaceCache {

        private static final int MAX_BATCHES = 16;
        private static final int SETTLE_FRAMES = 12;
        private final List<Source> order = new ArrayList<>();
        private final TextureSet[] materials = new TextureSet[MAX_BATCHES];
        private final int[] ends = new int[MAX_BATCHES];
        private final MiaoVisonLiteMesh[][] meshes = new MiaoVisonLiteMesh[2][MAX_BATCHES];
        private static final int WALL_BATCHES = (SOURCE_LIMIT + SOURCE_BATCH_LIMIT - 1) / SOURCE_BATCH_LIMIT;
        private final MiaoVisonLiteMesh[] walls = new MiaoVisonLiteMesh[WALL_BATCHES];
        private final MiaoVisonLiteMesh[] filtered = new MiaoVisonLiteMesh[WALL_BATCHES];
        private final LinkNodeWallView view = new LinkNodeWallView();
        private final ResourceLocation wallLocation = new ResourceLocation("gtswn", "dynamic/link_node/wall");
        private DynamicTexture lightMap;
        private int wallCount, filteredCount;
        private boolean glsl;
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
            if (batches != 0 && !walls[0].matches(frame)) {
                clear();
                return false;
            }
            if (batches == 0 && !planBatches()) return false;
            try {
                boolean fill = view.singleSampleFill();
                glsl = fill && shaders.ready();
                // Allocate the original two cap layers only on clients or frames that need them.
                if (!glsl && meshes[0][0] == null) uploadOriginal(frame);
                prepareWalls(frame, view.settled(fill));
                return true;
            } catch (RuntimeException | Error failure) {
                clear();
                throw failure;
            }
        }

        private boolean planBatches() {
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
            return true;
        }

        private void uploadOriginal(MiaoVisonLiteMaterialBatch.Frame frame) {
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
        }

        private void draw(Minecraft mc, int pass) {
            if (glsl && shaders.needsUpload(order.size())) {
                for (Source source : order) {
                    shaders.append(model, source.side, source.localX, source.localY, source.localZ);
                }
            }
            try {
                if (glsl) shaders.beginCaps(pass, opacity);
                for (int i = 0; i < batches; i++) {
                    TextureSet texture = materials[i];
                    if (pass == 1 && !texture.lit) continue;
                    mc.getTextureManager()
                        .bindTexture(pass == 0 ? texture.baseLocation : texture.glowLocation);
                    if (glsl) shaders.drawCaps(i == 0 ? 0 : ends[i - 1], ends[i]);
                    else meshes[pass][i].draw();
                }
            } finally {
                if (glsl) shaders.endCaps();
            }
        }

        private void prepareWalls(MiaoVisonLiteMaterialBatch.Frame frame, boolean settled) {
            if (!settled && filteredCount > 0) clearFiltered();
            // Amortize uploads. Full geometry remains available the instant the view changes.
            if (wallCount * SOURCE_BATCH_LIMIT < order.size()) {
                walls[wallCount] = wallBatch(frame, wallCount, false);
                wallCount++;
            } else if (settled && filteredCount < wallCount) {
                filtered[filteredCount] = wallBatch(frame, filteredCount, true);
                filteredCount++;
            }
        }

        private MiaoVisonLiteMesh wallBatch(MiaoVisonLiteMaterialBatch.Frame frame, int batch, boolean filter) {
            int start = batch * SOURCE_BATCH_LIMIT;
            int end = Math.min(order.size(), start + SOURCE_BATCH_LIMIT);
            MiaoVisonLiteMesh.Builder data = new MiaoVisonLiteMesh.Builder(
                (end - start) * LinkNodeVisuals.CELLS.size() * 24);
            for (int j = start; j < end; j++) {
                Source source = order.get(j);
                TextureSet texture = source.texture;
                for (int i = 0; i < LinkNodeVisuals.CELLS.size(); i++) {
                    int ring = LinkNodeVisuals.CELLS.get(i).ring;
                    int rgb = texture.voltageRgb;
                    if (LinkNodeVisuals.voltageCell(ring, rgb, texture.voltagePercent)) {
                        data.color((rgb >> 16 & 255) / 255F, (rgb >> 8 & 255) / 255F, (rgb & 255) / 255F, 1);
                    } else if (source.energy) data.color(1, .7F, .14F, 1);
                    else data.color(.87F, .3F, 1, 1);
                    double[] points = model.wall(source.side, i);
                    boolean projected = filter && view.project(points, source.localX, source.localY, source.localZ);
                    double u = (i + .5) / LinkNodeVisuals.WALL_COLUMNS, v = source.energy ? .25 : .75;
                    for (int edge = 0; edge < 6; edge++) {
                        if (projected && !view.mayCover(edge)) continue;
                        int a = edge * 6;
                        wallVertex(data, source, points, a, u, v);
                        wallVertex(data, source, points, a + 6, u, v);
                        wallVertex(data, source, points, a + 9, u, v);
                        wallVertex(data, source, points, a + 3, u, v);
                    }
                }
            }
            return data.vertices() == 0 ? null : MiaoVisonLiteMesh.upload(frame, data, MiaoVisonLiteMesh.Quads.LIVE);
        }

        private void wallVertex(MiaoVisonLiteMesh.Builder data, Source source, double[] points, int offset, double u,
            double v) {
            data.vertex(
                source.localX + points[offset],
                source.localY + points[offset + 1],
                source.localZ + points[offset + 2],
                u,
                v);
        }

        private void drawWalls(Minecraft mc) {
            if (lightMap == null) {
                lightMap = new DynamicTexture(LinkNodeVisuals.WALL_COLUMNS, 2);
                mc.getTextureManager()
                    .loadTexture(wallLocation, lightMap);
            }
            if (LinkNodeVisuals.writeWallAlpha(cellLight, opacity, lightMap.getTextureData()))
                lightMap.updateDynamicTexture();
            mc.getTextureManager()
                .bindTexture(wallLocation);
            for (int i = 0; i < wallCount; i++) {
                MiaoVisonLiteMesh mesh = i < filteredCount ? filtered[i] : walls[i];
                if (mesh != null) mesh.draw();
            }
        }

        private void deleteLightMap() {
            if (lightMap != null) lightMap.deleteGlTexture();
            lightMap = null;
        }

        private void clearFiltered() {
            for (int i = 0; i < filteredCount; i++) {
                if (filtered[i] != null) filtered[i].close();
                filtered[i] = null;
            }
            filteredCount = 0;
        }

        private void clear() {
            if (model == null) return;
            shaders.invalidate();
            clearFiltered();
            for (int i = 0; i < wallCount; i++) {
                walls[i].close();
                walls[i] = null;
            }
            wallCount = 0;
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
                double depth = geometry.depth(i);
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

    private static void vertex(Source source, double u, double v, double depth, double tu, double tv) {
        Tessellator.instance.addVertexWithUV(
            source.localX + LinkNodeVisuals.pointCoordinate(source.side, 0, u, v, depth),
            source.localY + LinkNodeVisuals.pointCoordinate(source.side, 1, u, v, depth),
            source.localZ + LinkNodeVisuals.pointCoordinate(source.side, 2, u, v, depth),
            tu,
            tv);
    }

    private boolean prepareParticles(float partial, Frustrum frustum, double cameraX, double cameraY, double cameraZ,
        boolean glsl) {
        if (glsl) shaders.startParticles();
        boolean any = false;
        boolean high = Config.HONEYCOMB.equals(Config.tapMaterial);
        int tintPercent = high && Config.tapVoltageColorsEnabled ? Config.tapVoltageColorPercent : 0;
        double distanceLimit = (double) Config.tapRenderDistance * Config.tapRenderDistance;
        for (Particle particle : particles) {
            particle.render = false;
            Source source = particle.source;
            if (!source.visibleThisFrame(frustum)) continue;
            boolean ready = source.preparedFrame == renderFrame
                ? source.frameElapsed >= LinkNodeInstallAnimation.DURATION_TICKS
                : source.particlesReady(partial);
            if (!ready) continue;
            double age = particle.age + partial;
            double progress = age / particle.life;
            double u = particle.u, v = particle.v;
            if (high && particle.cell == null) particle.cell = LinkNodeVisuals.nearestCell(u, v);
            double depth = LinkNodeVisuals.particleDepth(
                high ? particle.cell : null,
                Config.linkNodeDepth,
                Config.linkNodeRelief,
                source.energy,
                progress);
            double x = source.host.xCoord + LinkNodeVisuals.pointCoordinate(source.side, 0, u, v, depth);
            double y = source.host.yCoord + LinkNodeVisuals.pointCoordinate(source.side, 1, u, v, depth);
            double z = source.host.zCoord + LinkNodeVisuals.pointCoordinate(source.side, 2, u, v, depth);
            if (distanceSquared(x, y, z, cameraX, cameraY, cameraZ) > distanceLimit) continue;
            any = true;
            particle.render = true;
            particle.x = x - originX;
            particle.y = y - originY;
            particle.z = z - originZ;
            if (particle.tintPercent != tintPercent) particle.updateColor(tintPercent);
            if (glsl) {
                shaders.particle(
                    particle.x,
                    particle.y,
                    particle.z,
                    age,
                    particle.red,
                    particle.green,
                    particle.blue,
                    particle.life);
                continue;
            }
            particle.bodyAlpha = (float) LinkNodeVisuals.particleOpacity(age, particle.life, false);
            particle.glowAlpha = (float) LinkNodeVisuals.particleOpacity(age, particle.life, true);
        }
        return any;
    }

    private static double particleRadius() {
        return .0238 * 1.5 * Config.tapParticleSizePercent / 100D;
    }

    private void drawParticles(boolean glow) {
        Tessellator tess = Tessellator.instance;
        double radius = particleRadius() * (glow ? 1.85 : 1);
        tess.startDrawingQuads();
        for (Particle particle : particles) {
            if (!particle.render) continue;
            VoxelGeometry.tessellatedCube(
                tess,
                particle.x,
                particle.y,
                particle.z,
                radius,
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
        private final double u, v;
        private final int life;
        private Cell cell;
        private int age;
        private boolean render;
        private double x, y, z;
        private int tintPercent = -1;
        private float red, green, blue, bodyAlpha, glowAlpha;

        private Particle(Source source) {
            this.source = source;
            double[] xy = LinkNodeVisuals.sampleColumn(world.rand);
            u = xy[0];
            v = xy[1];
            life = 24 + world.rand.nextInt(17);
        }

        // Column coordinates and machine tier are fixed for this particle. Zero means tint is disabled.
        private void updateColor(int percent) {
            tintPercent = percent;
            int rgb = percent == 0 ? -1 : LinkNodeVisuals.particleVoltageRgb(u, v, source.machineRgb, percent);
            red = rgb >= 0 ? (rgb >> 16 & 255) / 255F : source.energy ? 1 : .95F;
            green = rgb >= 0 ? (rgb >> 8 & 255) / 255F : source.energy ? .78F : .35F;
            blue = rgb >= 0 ? (rgb & 255) / 255F : source.energy ? .25F : 1;
        }
    }

    private static final class TextureSet {

        private final boolean energy;
        private final int voltageRgb;
        private final int voltagePercent;
        private final DynamicTexture base, glow;
        private final ResourceLocation baseLocation, glowLocation;
        private long frame = Long.MIN_VALUE;
        private boolean lit;

        private TextureSet(boolean energy, int voltageRgb, int voltagePercent) {
            this.energy = energy;
            this.voltageRgb = voltageRgb;
            this.voltagePercent = voltagePercent;
            int size = LinkNodeVisuals.SIZE;
            base = new DynamicTexture(size, size);
            glow = new DynamicTexture(size, size);
            String path = LinkNodeVisuals.texturePath(energy, voltageRgb, voltagePercent);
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
            long next = (long) Math.floor(seconds * 10);
            if (next == frame) return;
            boolean initial = frame == Long.MIN_VALUE;
            lit = LinkNodeVisuals.writeFrame(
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
