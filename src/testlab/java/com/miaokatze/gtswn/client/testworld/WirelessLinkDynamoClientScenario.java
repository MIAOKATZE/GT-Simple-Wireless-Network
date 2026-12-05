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
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MovementInput;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.util.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.google.common.collect.ImmutableMap;
import com.google.gson.GsonBuilder;
import com.miaokatze.gtswn.client.LinkNodeVisualHandler;
import com.miaokatze.gtswn.common.covers.GTswnCoverWirelessBase;
import com.miaokatze.gtswn.common.covers.GTswn_Cover_DynamoWireless;
import com.miaokatze.gtswn.common.items.WirelessEnergyTap;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;
import com.miaokatze.gtswn.common.testworld.TestLabIdentity;
import com.miaokatze.gtswn.common.util.DebugTestGate;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.ReflectionHelper;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/** Registered only by the dedicated-client Testlab adapter. All writes use real player or MUI2 inputs. */
public final class WirelessLinkDynamoClientScenario {

    private enum Step {
        WORLD,
        OPEN,
        INITIAL,
        DRAFT,
        SAVED,
        REOPEN,
        READ_BACK,
        RESET,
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
            require(
                mc.theWorld != null && mc.thePlayer != null
                    && mc.getNetHandler() == connection
                    && actor.equals(mc.thePlayer.getUniqueID()),
                "Actor or connection changed");
            require(++elapsed < 2400 && elapsed - since < (step == Step.WORLD ? 1000 : 300), "Timed out at " + step);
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
                case OPEN, REOPEN -> {
                    if (select(0) && use(0)) enter(step == Step.OPEN ? Step.INITIAL : Step.READ_BACK);
                }
                case INITIAL -> {
                    if (!uiShows(Integer.MAX_VALUE, "2147483647") || !shot("initial")) return;
                    Map<String, Object> action = UiModularInput.type(mc, mc.currentScreen, control("input"), "64");
                    require(
                        Boolean.TRUE.equals(action.get("observedTextMatchesRequest")),
                        "Native text input failed: " + action);
                    inputs.add(action);
                    enter(Step.DRAFT);
                }
                case DRAFT -> {
                    if (elapsed - since < 4) return;
                    require(uiShows(Integer.MAX_VALUE, "64"), "Editing changed the applied current");
                    if (!shot("draft-64")) return;
                    click("save");
                    enter(Step.SAVED);
                }
                case SAVED -> {
                    if (!"set64".equals(phase) || !uiShows(64, "64") || !shot("saved-64")) return;
                    mc.thePlayer.closeScreen();
                    enter(Step.REOPEN);
                }
                case READ_BACK -> {
                    if (!uiShows(64, "64") || !shot("reopened-64")) return;
                    click("default");
                    enter(Step.RESET);
                }
                case RESET -> {
                    if (!"default".equals(phase) || !uiShows(Integer.MAX_VALUE, "2147483647")
                        || !shot("restored-default")) return;
                    mc.thePlayer.closeScreen();
                    enter(Step.TOOLTIP);
                }
                case TOOLTIP -> {
                    if (!select(1)) return;
                    require(!WirelessEnergyTap.getOutputModeStatic(stack(1)), "Expected an untouched input-mode tap");
                    readLoss("hatch-uplink", 3, "12[.,]5");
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

    private boolean uiShows(int amperes, String text) {
        if (mc.currentScreen == null || !UiModularSnapshot.supports(mc.currentScreen)) return false;
        ModularScreen screen = UiModularSnapshot.wrappedScreen(mc.currentScreen);
        if (!PANEL.equals(
            screen.getMainPanel()
                .getName())
            || screen.getMainPanel()
                .isOpening()
            || elapsed - since < 4) return false;
        String path = control("input");
        IntSyncValue value = screen.getSyncManager()
            .getMainPSM()
            .findSyncHandlerNullable("working_amperage", IntSyncValue.class);
        return path != null && value != null
            && value.getIntValue() == amperes
            && UiModularInput.resolve(screen, path) instanceof TextFieldWidget field
            && text.equals(field.getText());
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
