// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.testworld;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MovementInput;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.google.common.collect.ImmutableMap;
import com.google.gson.GsonBuilder;
import com.miaokatze.gtswn.client.LinkNodeVisualHandler;
import com.miaokatze.gtswn.common.covers.GTswnCoverWirelessBase;
import com.miaokatze.gtswn.common.covers.GTswn_Cover_DynamoWireless;
import com.miaokatze.gtswn.common.gui.DynamoRatedPowerFace;
import com.miaokatze.gtswn.common.items.WirelessEnergyTap;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;
import com.miaokatze.gtswn.common.storage.WirelessStorageSettings;
import com.miaokatze.gtswn.common.testworld.TestLabIdentity;
import com.miaokatze.gtswn.common.util.DebugTestGate;

import cpw.mods.fml.client.FMLClientHandler;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.ReflectionHelper;
import gregtech.api.enums.GTValues;
import gregtech.api.interfaces.tileentity.IGregTechDeviceInformation;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.crossmod.waila.GregtechTEWailaDataProvider;
import mcp.mobius.waila.api.impl.ConfigHandler;
import mcp.mobius.waila.api.impl.DataAccessorCommon;
import mcp.mobius.waila.overlay.OverlayRenderer;
import mcp.mobius.waila.overlay.RayTracing;

/** Registered only by the dedicated-client Testlab adapter. All writes use real player or MUI2 inputs. */
public final class WirelessLinkDynamoClientScenario {

    private enum Step {
        WORLD,
        OPEN,
        INITIAL,
        MAX_FINE,
        ULV,
        DRAFT,
        CANCEL_OPEN,
        CANCELLED,
        SAVE_DRAFT,
        SAVED,
        REOPEN,
        READ_BACK,
        STATUS,
        STATUS_REPLY,
        RECONNECT,
        RELOGIN_OPEN,
        RELOGIN_READ,
        RESET,
        HATCH_TOOLTIPS,
        TOOLTIP,
        SWITCH,
        SWITCHED,
        DENY,
        DENIED,
        INSTALL,
        COVERED,
        DEVICE,
        SIGNAL,
        RESTORE
    }

    private static final WirelessLinkDynamoClientScenario INSTANCE = new WirelessLinkDynamoClientScenario();
    private static final String PANEL = "wireless_link_dynamo";
    private static final int Y = 65, Z = 12;
    private final Minecraft mc = Minecraft.getMinecraft();
    private final Map<String, Object> result = new LinkedHashMap<>();
    private final Map<String, Object> frames = new LinkedHashMap<>();
    private final List<Object> inputs = new ArrayList<>();
    private final List<Object> uses = new ArrayList<>();
    private final Map<String, List<String>> tooltips = new LinkedHashMap<>();
    private final ItemStack[] originalHotbar = new ItemStack[9];
    private boolean registered, prepared, active;
    private Object connection;
    private ServerData server;
    private boolean reconnectSent;
    private WirelessStorageItemCheck itemCheck;
    private UUID actor;
    private int dimension, originalSlot, elapsed, since;
    private double originalX, originalY, originalZ;
    private float originalYaw, originalPitch;
    private MovementInput originalMovement, sneakOverride;
    private File directory;
    private String run, pendingFrame;
    private Step step;

    public static void prepare() {
        DebugTestGate.requireEnabled();
        var driver = INSTANCE;
        require(
            driver.mc.thePlayer != null && driver.mc.getNetHandler() != null && !driver.active,
            "Expected an idle TCP player");
        if (!driver.registered) {
            FMLCommonHandler.instance()
                .bus()
                .register(driver);
            MinecraftForge.EVENT_BUS.register(driver);
            driver.registered = true;
        }
        var player = driver.mc.thePlayer;
        driver.connection = driver.mc.getNetHandler();
        driver.server = driver.mc.func_147104_D();
        require(
            driver.server != null
                && driver.server.serverIP.equals("127.0.0.1:" + Integer.getInteger("miaotest.host.port")),
            "Expected this test run's registered localhost SSH endpoint");
        driver.actor = player.getUniqueID();
        driver.dimension = player.dimension;
        driver.originalSlot = player.inventory.currentItem;
        driver.originalX = player.posX;
        driver.originalY = player.boundingBox.minY;
        driver.originalZ = player.posZ;
        driver.originalYaw = player.rotationYaw;
        driver.originalPitch = player.rotationPitch;
        for (int i = 0; i < driver.originalHotbar.length; i++)
            driver.originalHotbar[i] = ItemStack.copyItemStack(player.inventory.mainInventory[i]);
        driver.prepared = true;
    }

    public static void start(String businessRun, String outputDirectory) {
        var driver = INSTANCE;
        require(driver.prepared && !driver.active, "Player baseline was not prepared");
        driver.run = UUID.fromString(businessRun)
            .toString();
        driver.directory = new File(outputDirectory);
        require(driver.directory.isDirectory(), "Missing owned capture directory");
        driver.result.clear();
        driver.frames.clear();
        driver.inputs.clear();
        driver.uses.clear();
        driver.tooltips.clear();
        driver.elapsed = 0;
        driver.reconnectSent = false;
        driver.itemCheck = null;
        driver.pendingFrame = null;
        driver.enter(Step.WORLD);
        driver.result.put("status", "RUNNING");
        driver.result.put("runId", driver.run);
        driver.result.put("actorUuid", driver.actor.toString());
        driver.result.put("artifact", TestLabIdentity.ARTIFACT);
        driver.result.put("taskId", "eu.link_dynamo_client");
        driver.result.put("screenshots", driver.frames);
        driver.result.put("uiInputs", driver.inputs);
        driver.result.put("useEvents", driver.uses);
        driver.result.put("playerTooltips", driver.tooltips);
        driver.active = true;
    }

    public static Map<String, Object> automationSnapshot() {
        return new LinkedHashMap<>(INSTANCE.result);
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (!active || event.phase != TickEvent.Phase.END) return;
        try {
            if (++elapsed >= 3600 || elapsed - since >= (step == Step.WORLD || step == Step.RECONNECT ? 1000 : 360))
                throw new IllegalStateException("Timed out at " + step + " after " + (elapsed - since) + " ticks");
            if (step == Step.RECONNECT) {
                if (!reconnectSent && elapsed - since >= 15) {
                    FMLClientHandler.instance()
                        .setupServerList();
                    FMLClientHandler.instance()
                        .connectToServer(new GuiMainMenu(), server);
                    reconnectSent = true;
                }
                if (reconnectSent && mc.theWorld != null
                    && mc.thePlayer != null
                    && mc.getNetHandler() != null
                    && mc.getNetHandler() != connection
                    && actor.equals(mc.thePlayer.getUniqueID())
                    && marker() != null
                    && "rejoined".equals(marker().getString("GTSWN_LinkDynamoPhase"))) {
                    connection = mc.getNetHandler();
                    result.put("freshTcpSessionSameActor", true);
                    enter(Step.RELOGIN_OPEN);
                }
                return;
            }
            require(
                mc.theWorld != null && mc.thePlayer != null
                    && mc.getNetHandler() == connection
                    && actor.equals(mc.thePlayer.getUniqueID()),
                "Actor or connection changed");
            NBTTagCompound marker = marker();
            if (marker == null) {
                if (step == Step.RESTORE && restored())
                    finish(true, "Server restored actor and inventory after native inputs");
                return;
            }
            String phase = marker.getString("GTSWN_LinkDynamoPhase");
            switch (step) {
                case WORLD -> {
                    aim(0);
                    if (marker.getBoolean("GTSWN_LinkDynamoCredited") && frames.containsKey("world-waiting")
                        && frames.containsKey("world-pulse")
                        && frames.containsKey("world-particles")) {
                        result.put("serverCreditObserved", true);
                        enter(Step.OPEN);
                    }
                }
                case OPEN, CANCEL_OPEN, REOPEN, RELOGIN_OPEN -> {
                    if (select(0) && use(0)) enter(switch (step) {
                        case OPEN -> Step.INITIAL;
                        case CANCEL_OPEN -> Step.CANCELLED;
                        case REOPEN -> Step.READ_BACK;
                        default -> Step.RELOGIN_READ;
                    });
                }
                case INITIAL -> {
                    if (!uiShows(14, Integer.MAX_VALUE, 14, Integer.MAX_VALUE, "4.6 × 10¹⁸") || !shot("initial"))
                        return;
                    move("trim_cursor", 0, -1);
                    enter(Step.MAX_FINE);
                }
                case MAX_FINE -> {
                    if (!uiShows(14, Integer.MAX_VALUE, 14, Integer.MAX_VALUE - 1, "4.6 × 10¹⁸")
                        || !shot("max-minus-one")) return;
                    move("slider", 1, -1);
                    move("tier_cursor", 14, 0);
                    enter(Step.ULV);
                }
                case ULV -> {
                    if (!uiShows(14, Integer.MAX_VALUE, 0, 1, "8.0 × 10⁰") || !shot("ulv-1a")) return;
                    move("tier_cursor", 1, 1);
                    move("trim_cursor", 0, 1);
                    enter(Step.DRAFT);
                }
                case DRAFT -> {
                    if (!uiShows(14, Integer.MAX_VALUE, 1, 2, "6.4 × 10¹") || !shot("unsaved-lv-2a")) return;
                    mc.thePlayer.closeScreen();
                    enter(Step.CANCEL_OPEN);
                }
                case CANCELLED -> {
                    if (!uiShows(14, Integer.MAX_VALUE, 14, Integer.MAX_VALUE, "4.6 × 10¹⁸")
                        || !shot("closed-without-save")) return;
                    move("tier_cursor", 14, 1);
                    move("slider", 1, -1);
                    move("trim_cursor", 0, 1);
                    enter(Step.SAVE_DRAFT);
                }
                case SAVE_DRAFT -> {
                    if (!uiShows(14, Integer.MAX_VALUE, 1, 2, "6.4 × 10¹")) return;
                    click("save");
                    enter(Step.SAVED);
                }
                case SAVED -> {
                    if (!"savedLV2".equals(phase) || !uiShows(1, 2, 1, 2, "6.4 × 10¹") || !shot("saved-lv-2a")) return;
                    mc.thePlayer.closeScreen();
                    enter(Step.REOPEN);
                }
                case READ_BACK -> {
                    if (!uiShows(1, 2, 1, 2, "6.4 × 10¹") || !shot("reopened-lv-2a")) return;
                    mc.thePlayer.closeScreen();
                    enter(Step.STATUS);
                }
                case STATUS -> {
                    aim(0);
                    if (elapsed - since < 8 || !lookingAt(0)) return;
                    if (!readWaila() || !shot("waila-lv-2a")) return;
                    enter(Step.STATUS_REPLY);
                    WirelessStorageClientInput.click(mc, true, false, false);
                }
                case STATUS_REPLY -> {
                    if (!result.containsKey("liveRatedStatus") || !shot("status-lv-2a")) return;
                    enter(Step.RECONNECT);
                    mc.theWorld.sendQuittingDisconnectingPacket();
                    mc.loadWorld(null);
                    mc.displayGuiScreen(new GuiMainMenu());
                }
                case RELOGIN_READ -> {
                    if (!uiShows(1, 2, 1, 2, "6.4 × 10¹") || !shot("relogin-lv-2a")) return;
                    click("default");
                    enter(Step.RESET);
                }
                case RESET -> {
                    if (!"default".equals(phase) || !uiShows(14, Integer.MAX_VALUE, 14, Integer.MAX_VALUE, "4.6 × 10¹⁸")
                        || !shot("restored-default")) return;
                    mc.thePlayer.closeScreen();
                    itemCheck = new WirelessStorageItemCheck(
                        new WirelessTooltipReview[] { WirelessTooltipReview.HATCH },
                        WirelessStorageSettings.client().dynamoIntervalTicks);
                    result.put("inventoryTooltipBounds", itemCheck.renderedBounds());
                    result.put("inventoryTooltipRows", itemCheck.observations());
                    result.put("inventoryHoverTrace", itemCheck.hoverTrace());
                    enter(Step.HATCH_TOOLTIPS);
                }
                case HATCH_TOOLTIPS -> {
                    if (!itemCheck.tick(mc, this::shot)) return;
                    require(
                        itemCheck.allRendered(),
                        "Four real hatch hover frames required: " + itemCheck.hoverTrace());
                    enter(Step.TOOLTIP);
                }
                case TOOLTIP -> {
                    if (!select(1)) return;
                    require(!WirelessEnergyTap.getOutputModeStatic(stack(1)), "Expected an untouched input-mode tap");
                    readLoss("hatch-uplink", 4, "12[.,]5");
                    readLoss("tap-downlink", 1, "37[.,]5");
                    originalMovement = mc.thePlayer.movementInput;
                    sneakOverride = new QuantumNativePartsClientCheck.WrenchMovementInput(
                        originalMovement,
                        () -> step == Step.SWITCH || step == Step.SWITCHED);
                    mc.thePlayer.movementInput = sneakOverride;
                    enter(Step.SWITCH);
                }
                case SWITCH -> {
                    if (mc.thePlayer.isSneaking() && use(0)) enter(Step.SWITCHED);
                }
                case SWITCHED -> {
                    if (!WirelessEnergyTap.getOutputModeStatic(stack(1))) return;
                    readLoss("tap-uplink", 1, "25");
                    restoreMovement();
                    enter(Step.DENY);
                }
                case DENY -> {
                    if (!mc.thePlayer.isSneaking() && use(0)) enter(Step.DENIED);
                }
                case DENIED -> {
                    if (elapsed - since < 12) return;
                    require(
                        !(tile(0).getCoverAtSide(ForgeDirection.NORTH) instanceof GTswnCoverWirelessBase),
                        "Hatch accepted a link cover");
                    if (mc.currentScreen != null) mc.thePlayer.closeScreen();
                    enter(Step.INSTALL);
                }
                case INSTALL -> {
                    if (use(2)) enter(Step.COVERED);
                }
                case COVERED -> {
                    if (!"covered".equals(phase)
                        || !(tile(2).getCoverAtSide(ForgeDirection.NORTH) instanceof GTswn_Cover_DynamoWireless))
                        return;
                    if (select(2)) enter(Step.DEVICE);
                }
                case DEVICE -> {
                    if (use(0)) enter(Step.SIGNAL);
                }
                case SIGNAL -> {
                    if (elapsed - since < 12) return;
                    if (mc.currentScreen != null) mc.thePlayer.closeScreen();
                    if (select(7)) enter(Step.RESTORE);
                }
                case RESTORE -> {}
            }
        } catch (Exception | LinkageError failure) {
            finish(false, failure.toString());
        }
    }

    private void enter(Step next) {
        since = elapsed;
        step = next;
        result.put("step", next.name());
    }

    private IGregTechTileEntity tile(int x) {
        return (IGregTechTileEntity) mc.theWorld.getTileEntity(x, Y, Z);
    }

    private ItemStack stack(int slot) {
        return mc.thePlayer.inventory.mainInventory[slot];
    }

    private NBTTagCompound marker() {
        ItemStack marker = stack(8);
        if (marker == null || !marker.hasTagCompound()
            || !run.equals(
                marker.getTagCompound()
                    .getString("GTSWN_LinkDynamoRun")))
            return null;
        return marker.getTagCompound();
    }

    private boolean select(int slot) {
        if (mc.thePlayer.inventory.currentItem == slot) return true;
        if (elapsed % 3 == 0) KeyBinding.onTick(mc.gameSettings.keyBindsHotbar[slot].getKeyCode());
        return false;
    }

    private void aim(int x) {
        Vec3 eye = mc.thePlayer.getPosition(1);
        double dx = x + .5 - eye.xCoord, dz = Z - eye.zCoord;
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90);
        float pitch = (float) -Math.toDegrees(Math.atan2(Y + .5 - eye.yCoord, Math.hypot(dx, dz)));
        mc.thePlayer.rotationYaw = mc.thePlayer.prevRotationYaw = yaw;
        mc.thePlayer.rotationPitch = mc.thePlayer.prevRotationPitch = pitch;
    }

    private boolean lookingAt(int x) {
        MovingObjectPosition hit = mc.objectMouseOver;
        return hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
            && hit.blockX == x
            && hit.blockY == Y
            && hit.blockZ == Z
            && hit.sideHit == ForgeDirection.NORTH.ordinal();
    }

    private boolean use(int x) {
        if (mc.currentScreen != null || elapsed - since < 6) return false;
        aim(x);
        if (!lookingAt(x)) return false;
        KeyBinding.onTick(mc.gameSettings.keyBindUseItem.getKeyCode());
        return true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void blockUse(PlayerInteractEvent event) {
        if (!active || event.entityPlayer != mc.thePlayer
            || event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK
            || event.y != Y
            || event.z != Z
            || (event.x != 0 && event.x != 2)) return;
        uses.add(
            ImmutableMap.of(
                "tick",
                elapsed,
                "x",
                event.x,
                "face",
                event.face,
                "slot",
                mc.thePlayer.inventory.currentItem,
                "sneaking",
                mc.thePlayer.isSneaking()));
    }

    private String control(String name) {
        return UiModularSnapshot.namedPath(mc, mc.currentScreen, PANEL + "." + name);
    }

    @SubscribeEvent
    public void chat(ClientChatReceivedEvent event) {
        if (!active || step != Step.STATUS_REPLY
            || !(event.message instanceof ChatComponentTranslation message)
            || !"gtswn.link.status.hatch.rated".equals(message.getKey())) return;
        Object[] args = message.getFormatArgs();
        if (args.length == 7 && "2".equals(String.valueOf(args[2]))
            && "12.5%".equals(args[3])
            && "LV".equals(args[5])
            && "32".equals(String.valueOf(args[6]))) {
            result.put("liveRatedStatus", message.getUnformattedText());
        }
    }

    private void move(String name, int from, int to) throws ReflectiveOperationException {
        inputs.add(DynamoCrtClientControls.move(mc, control(name), from, to));
    }

    private boolean readWaila() {
        if (!OverlayRenderer.isOverlayVisible() || mc.thePlayer.getHeldItem() != null) return false;
        DataAccessorCommon accessor = DataAccessorCommon.instance;
        if (accessor.getTileEntity() != tile(0)) return false;
        NBTTagCompound synced = accessor.getNBTData();
        if (synced == null || !synced.hasKey("amperage", 4)
            || synced.getLong("amperage") != 2
            || !synced.hasKey("gtswnWorkingVoltageTier", 3)
            || synced.getInteger("gtswnWorkingVoltageTier") != 1) return false;
        ItemStack lookedAt = RayTracing.instance()
            .getTargetStack();
        if (lookedAt == null) return false;
        List<String> lines = new GregtechTEWailaDataProvider()
            .getWailaBody(lookedAt, new ArrayList<>(), accessor, ConfigHandler.instance());
        String rating = IGregTechDeviceInformation
            .decode(IGregTechDeviceInformation.encode("gtswn.link_dynamo.working_rating", "LV", "32", "2"));
        String power = IGregTechDeviceInformation
            .decode(IGregTechDeviceInformation.encode("gt.tileentity.throughput", "64"));
        require(
            java.util.Collections.frequency(lines, rating) == 1 && java.util.Collections.frequency(lines, power) == 1,
            "Live Waila must display the actual operating LV, 32 V, 2 A and 64 EU/t: " + lines);
        result.put("liveWaila", lines);
        return true;
    }

    private boolean uiShows(int savedTier, int savedAmps, int draftTier, int draftAmps, String power) {
        if (mc.currentScreen == null || !UiModularSnapshot.supports(mc.currentScreen)) return false;
        ModularScreen screen = UiModularSnapshot.wrappedScreen(mc.currentScreen);
        if (!PANEL.equals(
            screen.getMainPanel()
                .getName())
            || screen.getMainPanel()
                .isOpening()
            || elapsed - since < 4) return false;
        LongSyncValue value = screen.getSyncManager()
            .getMainPSM()
            .findSyncHandlerNullable("working_settings", LongSyncValue.class);
        if (value == null || !(UiModularInput.resolve(screen, control("crt")) instanceof DynamoRatedPowerFace face))
            return false;
        long observed = value.getLongValue();
        result.put(
            "lastReading",
            ImmutableMap.of(
                "serverTier",
                (int) (observed >>> 32),
                "serverA",
                (int) observed,
                "power",
                face.primaryReading(),
                "voltage",
                face.voltageReading(),
                "current",
                face.currentReading()));
        return (int) (observed >>> 32) == savedTier && (int) observed == savedAmps
            && power.equals(face.primaryReading())
            && String.format(Locale.ROOT, "%,d V", GTValues.V[draftTier])
                .equals(face.voltageReading())
            && String.format(Locale.ROOT, "%,d A", draftAmps)
                .equals(face.currentReading());
    }

    private void click(String name) {
        Map<String, Object> action = UiModularInput.click(mc, mc.currentScreen, control(name));
        require("SENT".equals(action.get("status")), "Native button press failed: " + action);
        inputs.add(action);
    }

    private void readLoss(String name, int slot, String percentage) {
        ItemStack item = stack(slot);
        require(item != null, "Missing tooltip item " + name);
        List<String> lines = new ArrayList<>();
        for (Object line : item.getTooltip(mc.thePlayer, false))
            lines.add(EnumChatFormatting.getTextWithoutFormattingCodes(String.valueOf(line)));
        Pattern expected = Pattern.compile("(?<![\\d.,])" + percentage + "(?:[.,]0+)?\\s*[%％]");
        require(
            lines.stream()
                .anyMatch(
                    line -> expected.matcher(line)
                        .find()),
            "Missing server loss in " + name + ": " + lines);
        tooltips.put(name, lines);
    }

    private boolean shot(String name) {
        if (frames.containsKey(name)) return true;
        pendingFrame = name;
        return false;
    }

    @SubscribeEvent
    public void render(TickEvent.RenderTickEvent event) {
        if (!active || event.phase != TickEvent.Phase.END || mc.theWorld == null || mc.thePlayer == null) return;
        try {
            if (pendingFrame != null) {
                if (step == Step.HATCH_TOOLTIPS && !itemCheck.rendered(pendingFrame)) return;
                capture(pendingFrame, ImmutableMap.of());
                pendingFrame = null;
            } else if (step == Step.WORLD && mc.currentScreen == null
                && marker() != null
                && lookingAt(0)
                && tile(0) != null
                && tile(0).getMetaTileEntity() instanceof WirelessLinkDynamoHatch) {
                    TextureAtlasSprite sprite = mc.getTextureMapBlocks()
                        .getAtlasSprite("gtswn:wireless_link_dynamo_front");
                    int tick = ReflectionHelper.findField(TextureAtlasSprite.class, "frameCounter", "field_110973_g")
                        .getInt(sprite);
                    require(
                        sprite.hasAnimationMetadata() && sprite.getFrameCount() == 48,
                        "Client has no 48-frame hatch sprite");
                    int particles = visibleHatchParticles();
                    int covers = ((List<?>) field(LinkNodeVisualHandler.INSTANCE, "eligible")).size();
                    Map<String, Object> facts = ImmutableMap.of(
                        "atlasFrame",
                        tick,
                        "frameCount",
                        sprite.getFrameCount(),
                        "purpleHatchParticles",
                        particles,
                        "visibleCoverFaces",
                        covers,
                        "facing",
                        "NORTH");
                    if (tick >= 40 && !frames.containsKey("world-waiting")) capture("world-waiting", facts);
                    if (tick >= 18 && tick <= 25 && !frames.containsKey("world-pulse")) capture("world-pulse", facts);
                    if (particles > 0 && covers == 0 && !frames.containsKey("world-particles"))
                        capture("world-particles", facts);
                }
        } catch (Exception | LinkageError failure) {
            finish(false, failure.toString());
        }
    }

    private int visibleHatchParticles() throws ReflectiveOperationException {
        List<?> list = (List<?>) field(LinkNodeVisualHandler.INSTANCE, "particles");
        int count = 0;
        for (Object p : list) {
            if (!Boolean.TRUE.equals(field(p, "render")) || ((Number) field(p, "bodyAlpha")).floatValue() < .1F)
                continue;
            Object source = field(p, "source");
            if (field(source, "host") == tile(0) && field(source, "emitter") instanceof WirelessLinkDynamoHatch
                && ((Number) field(source, "side")).intValue() == ForgeDirection.NORTH.ordinal()) {
                float red = ((Number) field(p, "red")).floatValue();
                float green = ((Number) field(p, "green")).floatValue();
                float blue = ((Number) field(p, "blue")).floatValue();
                require(blue >= red && red > green + .2F, "Observed outward hatch particle has the wrong colour");
                count++;
            }
        }
        return count;
    }

    private static Object field(Object object, String name) throws ReflectiveOperationException {
        Field field = object.getClass()
            .getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    private void capture(String name, Map<String, Object> values) throws Exception {
        ScreenShotHelper.saveScreenshot(
            directory,
            "link-dynamo-" + name + ".png",
            mc.displayWidth,
            mc.displayHeight,
            mc.getFramebuffer());
        var png = directory.toPath()
            .resolve("screenshots")
            .resolve("link-dynamo-" + name + ".png");
        require(Files.isRegularFile(png) && Files.size(png) > 0, "Missing client framebuffer " + name);
        Map<String, Object> data = new LinkedHashMap<>(values);
        if (mc.currentScreen != null && result.containsKey("lastReading")) data.put("crt", result.get("lastReading"));
        data.put(
            "frame",
            png.toAbsolutePath()
                .toString());
        data.put("clientTick", elapsed);
        frames.put(name, data);
    }

    private void restoreMovement() {
        if (mc.thePlayer != null && sneakOverride != null && mc.thePlayer.movementInput == sneakOverride)
            mc.thePlayer.movementInput = originalMovement;
        sneakOverride = originalMovement = null;
    }

    private boolean restored() {
        var player = mc.thePlayer;
        if (player.dimension != dimension || player.inventory.currentItem != originalSlot
            || Math.abs(player.posX - originalX) > .3
            || Math.abs(player.boundingBox.minY - originalY) > .3
            || Math.abs(player.posZ - originalZ) > .3) return false;
        for (int i = 0; i < originalHotbar.length; i++)
            if (!ItemStack.areItemStacksEqual(originalHotbar[i], stack(i))) return false;
        return true;
    }

    private void finish(boolean passed, String detail) {
        active = prepared = false;
        restoreMovement();
        if (itemCheck != null) itemCheck.restore(mc);
        if (mc.thePlayer != null) {
            mc.thePlayer.rotationYaw = mc.thePlayer.prevRotationYaw = originalYaw;
            mc.thePlayer.rotationPitch = mc.thePlayer.prevRotationPitch = originalPitch;
        }
        result.put("status", passed ? "PASS" : "FAIL");
        result.put("detail", detail);
        result.put("frames", frames.size());
        result.put("restoredFromServer", passed);
        result.put("reportWritten", true);
        try {
            Files.write(
                directory.toPath()
                    .resolve("link-dynamo-client.json"),
                new GsonBuilder().setPrettyPrinting()
                    .create()
                    .toJson(result)
                    .getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            result.put("status", "FAIL");
            result.put("reportWritten", false);
            result.put("detail", "Cannot write client report: " + e);
        }
    }

    private static void require(boolean value, String detail) {
        if (!value) throw new IllegalStateException(detail);
    }
}
