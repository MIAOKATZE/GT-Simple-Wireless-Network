// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.testworld;

import static com.miaokatze.gtswn.common.testworld.QuantumNativePartsClientScenario.CONTROLLER_X;
import static com.miaokatze.gtswn.common.testworld.QuantumNativePartsClientScenario.READY_MARKER;
import static com.miaokatze.gtswn.common.testworld.QuantumNativePartsClientScenario.RUN_MARKER;
import static com.miaokatze.gtswn.common.testworld.QuantumNativePartsClientScenario.STEP_MARKER;
import static com.miaokatze.gtswn.common.testworld.QuantumNativePartsClientScenario.X;
import static com.miaokatze.gtswn.common.testworld.QuantumNativePartsClientScenario.Y;
import static com.miaokatze.gtswn.common.testworld.QuantumNativePartsClientScenario.Z;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MovementInput;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.event.DrawBlockHighlightEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import com.google.gson.GsonBuilder;
import com.miaokatze.gtswn.client.QuantumTerminalBusSwapHandler;
import com.miaokatze.gtswn.common.quantum.QuantumBusTarget;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.testworld.QuantumNativePartsClientScenario;
import com.miaokatze.gtswn.common.testworld.QuantumNativePartsClientScenario.Step;
import com.miaokatze.gtswn.common.testworld.TestLabIdentity;
import com.miaokatze.gtswn.common.util.DebugTestGate;

import appeng.api.parts.SelectedPart;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;
import appeng.util.Platform;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.ReflectionHelper;

/** Drives only the vanilla hotbar, sneak and use bindings. Each press follows a native ray and rendered frame. */
public final class QuantumNativePartsClientCheck {

    private static final QuantumNativePartsClientCheck INSTANCE = new QuantumNativePartsClientCheck();
    private static final String OUTPUT = "parts-client.json";
    private static final Field KEY_PRESSED = ReflectionHelper.findField(KeyBinding.class, "pressed", "field_74513_e");

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Map<String, Object> result = new LinkedHashMap<>();
    private final List<Map<String, Object>> observations = new ArrayList<>();
    private final List<Map<String, Object>> uses = new ArrayList<>();
    private final ItemStack[] original = new ItemStack[3];
    private Object connection;
    private UUID actor;
    private EntityClientPlayerMP inputActor;
    private WrenchMovementInput wrenchInput;
    private File directory;
    private String run;
    private Step step;
    private int originalDimension, originalSlot, elapsed, phaseTicks, steady, presses, missingMarkerTicks;
    private double originalX, originalY, originalZ;
    private boolean originalSneakKey, active, prepared, pressed, capture, captured, previewEvent;

    public static void register() {
        FMLCommonHandler.instance()
            .bus()
            .register(INSTANCE);
        MinecraftForge.EVENT_BUS.register(INSTANCE);
    }

    public static void prepare() {
        QuantumNativePartsClientCheck check = INSTANCE;
        DebugTestGate.requireEnabled();
        require(
            check.mc.thePlayer != null && check.mc.theWorld != null && check.mc.getNetHandler() != null,
            "Original TCP client context is required");
        check.connection = check.mc.getNetHandler();
        check.actor = check.mc.thePlayer.getUniqueID();
        check.originalDimension = check.mc.thePlayer.dimension;
        check.originalSlot = check.mc.thePlayer.inventory.currentItem;
        check.originalX = check.mc.thePlayer.posX;
        check.originalY = check.mc.thePlayer.boundingBox.minY;
        check.originalZ = check.mc.thePlayer.posZ;
        check.originalSneakKey = check.mc.gameSettings.keyBindSneak.getIsKeyPressed();
        for (int slot = 0; slot < check.original.length; slot++) {
            ItemStack stack = check.mc.thePlayer.inventory.mainInventory[slot];
            check.original[slot] = stack == null ? null : stack.copy();
        }
        check.prepared = true;
    }

    public static void start(String businessRun, String path) {
        QuantumNativePartsClientCheck check = INSTANCE;
        require(check.prepared && !check.active, "Run requires a prepared actor");
        check.run = UUID.fromString(businessRun)
            .toString();
        check.directory = new File(path);
        require(check.directory.isDirectory(), "Owned host report directory");
        check.step = null;
        check.elapsed = check.presses = check.steady = check.phaseTicks = check.missingMarkerTicks = 0;
        check.pressed = check.capture = check.captured = check.previewEvent = false;
        check.observations.clear();
        check.uses.clear();
        check.result.clear();
        check.result.put("status", "RUNNING");
        check.result.put("taskId", QuantumNativePartsClientScenario.ID);
        check.result.put("runId", check.run);
        check.result.put("actorUuid", check.actor.toString());
        check.result.put("artifact", TestLabIdentity.ARTIFACT);
        check.result.put("inputSource", "program-driven vanilla hotbar, sneak and use bindings in a real TCP client");
        check.result.put("observations", check.observations);
        check.result.put("useEvents", check.uses);
        check.active = true;
    }

    public static Map<String, Object> automationSnapshot() {
        return new LinkedHashMap<>(INSTANCE.result);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (!active) return;
        try {
            if (event.phase == TickEvent.Phase.START) {
                if (step != null && step.sneak
                    && (!pressed || uses.size() < presses)
                    && mc.thePlayer != null
                    && mc.getNetHandler() == connection
                    && fixture() != null) {
                    bindWrenchInput();
                    setSneak(true);
                    aim();
                }
                return;
            }
            tick();
        } catch (Exception | LinkageError failure) {
            finish("FAIL", failure.toString());
        }
    }

    private void bindWrenchInput() {
        if (inputActor == mc.thePlayer && inputActor.movementInput == wrenchInput) return;
        restoreWrenchInput();
        inputActor = mc.thePlayer;
        wrenchInput = new WrenchMovementInput(inputActor.movementInput, () -> active && step != null && step.sneak);
        inputActor.movementInput = wrenchInput;
    }

    private void restoreWrenchInput() {
        if (inputActor != null && inputActor.movementInput == wrenchInput) {
            inputActor.movementInput = wrenchInput.original;
        }
        inputActor = null;
        wrenchInput = null;
    }

    static final class WrenchMovementInput extends MovementInput {

        private final MovementInput original;
        private final BooleanSupplier wrenchStage;

        WrenchMovementInput(MovementInput original, BooleanSupplier wrenchStage) {
            this.original = original;
            this.wrenchStage = wrenchStage;
        }

        @Override
        public void updatePlayerMoveState() {
            original.updatePlayerMoveState();
            moveStrafe = original.moveStrafe;
            moveForward = original.moveForward;
            jump = original.jump;
            // The frame's hardware key poll may clear the binding on a private desktop.
            sneak = original.sneak || wrenchStage.getAsBoolean();
        }
    }

    private void tick() {
        require(++elapsed <= 1800, "Timed out waiting for " + step);
        require(
            mc.thePlayer != null && mc.theWorld != null
                && mc.getNetHandler() == connection
                && actor.equals(mc.thePlayer.getUniqueID()),
            "Actor or connection changed");
        ItemStack fixture = fixture();
        if (fixture == null) {
            if (step == Step.DONE && captured && restored()) {
                require(uses.size() == 7, "Each vanilla use press must reach the real Forge block interaction event");
                finish("PASS", "Seven actual block inputs and eight rendered frame observations");
            } else if (step != null && step != Step.DONE && mc.currentScreen == null && ++missingMarkerTicks >= 20) {
                finish("FAIL", "Server withdrew this run's fixture before completion at " + step);
            }
            return;
        }
        missingMarkerTicks = 0;
        Step incoming = Step.valueOf(
            fixture.getTagCompound()
                .getString(STEP_MARKER));
        if (incoming != step) {
            require(
                incoming.ordinal() == (step == null ? 0 : step.ordinal() + 1) && (step == null || pressed),
                "Missing or out-of-order stage " + incoming);
            step = incoming;
            if (!step.sneak) restoreWrenchInput();
            steady = phaseTicks = 0;
            pressed = capture = captured = previewEvent = false;
        }
        if (++phaseTicks > 180 && step != Step.DONE) throw new IllegalStateException("Phase timeout at " + step);
        if (mc.currentScreen != null || Math.abs(mc.thePlayer.posX - step.cameraX) > .2
            || Math.abs(mc.thePlayer.posZ - step.cameraZ) > .2) return;
        setSneak(step.sneak);
        if (!pressed && step != Step.DONE && mc.thePlayer.inventory.currentItem != step.slot) {
            if (phaseTicks % 4 == 0) KeyBinding.onTick(mc.gameSettings.keyBindsHotbar[step.slot].getKeyCode());
            return;
        }
        aim();
        if (pressed || !matches(mc.objectMouseOver)) return;
        if (step.sneak && !step.name()
            .equals(
                fixture.getTagCompound()
                    .getString(READY_MARKER)))
            return;
        if (++steady < 6) return;
        if (!captured) {
            capture = true;
        } else if (step != Step.DONE) {
            KeyBinding.onTick(mc.gameSettings.keyBindUseItem.getKeyCode());
            presses++;
            pressed = true;
        }
    }

    private ItemStack fixture() {
        ItemStack stack = mc.thePlayer.inventory.mainInventory[0];
        return stack != null && stack.hasTagCompound()
            && run.equals(
                stack.getTagCompound()
                    .getString(RUN_MARKER)) ? stack : null;
    }

    private void setSneak(boolean intended) {
        // Minecraft maps a physical key code to only one KeyBinding. Drive the actual sneak binding on a modded client.
        try {
            KEY_PRESSED.setBoolean(mc.gameSettings.keyBindSneak, intended);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Native sneak binding is inaccessible", e);
        }
        if (mc.thePlayer != null) mc.thePlayer.movementInput.sneak = intended;
    }

    private void aim() {
        Vec3 eye = mc.thePlayer.getPosition(1);
        double dx = step.aimX - eye.xCoord, dy = step.aimY - eye.yCoord, dz = step.aimZ - eye.zCoord;
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90);
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        mc.thePlayer.rotationYaw = mc.thePlayer.prevRotationYaw = yaw;
        mc.thePlayer.rotationPitch = mc.thePlayer.prevRotationPitch = pitch;
    }

    private boolean matches(MovingObjectPosition hit) {
        if (step == Step.DONE) return mc.theWorld.isAirBlock(X, Y, Z);
        int targetX = step == Step.BIND ? CONTROLLER_X : X;
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK
            || hit.blockX != targetX
            || hit.blockY != Y
            || hit.blockZ != Z
            || mc.thePlayer.isSneaking() != step.sneak) return false;
        TileEntity tile = mc.theWorld.getTileEntity(targetX, Y, Z);
        if (step == Step.BIND) return tile instanceof TileController;
        if (!(tile instanceof TileCableBus bus)) return false;
        SelectedPart selected = bus.selectPart(hit.hitVec.addVector(-X, -Y, -Z));
        if (selected == null || selected.part == null || selected.side != step.side) return false;
        QuantumNodePart center = QuantumNodePart.centerOf(bus);
        boolean facade = bus.getFacadeContainer()
            .getFacade(ForgeDirection.NORTH) != null;
        return switch (step) {
            case PLACE -> center == null;
            case FACADE -> selected.part == center && ForgeDirection.getOrientation(hit.sideHit) == ForgeDirection.NORTH
                && !facade;
            case BUS -> center != null && facade;
            case CORE -> selected.part == center && facade && bus.getPart(ForgeDirection.EAST) == null;
            case FIBER -> center == null && !facade;
            case INTERFACE -> center == null && !facade && bus.getPart(ForgeDirection.UP) == null;
            default -> false;
        };
    }

    private Map<String, Object> targetFacts() {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("aim", String.valueOf(mc.objectMouseOver));
        facts.put("step", step == null ? null : step.name());
        facts.put("pressed", pressed);
        facts.put("captureRequested", capture);
        facts.put("captured", captured);
        facts.put(
            "gui",
            mc.currentScreen == null ? null
                : mc.currentScreen.getClass()
                    .getName());
        if (mc.thePlayer == null || mc.theWorld == null || step == null) return facts;
        ItemStack marker = mc.thePlayer.inventory.mainInventory[0];
        facts.put(
            "serverReadyStep",
            marker == null || !marker.hasTagCompound() ? ""
                : marker.getTagCompound()
                    .getString(READY_MARKER));
        facts.put("camera", mc.thePlayer.posX + "," + mc.thePlayer.posY + "," + mc.thePlayer.posZ);
        facts.put("expectedCamera", step.cameraX + "," + step.cameraZ);
        facts.put("expectedSlot", step.slot);
        facts.put("slot", mc.thePlayer.inventory.currentItem);
        facts.put("held", String.valueOf(mc.thePlayer.getHeldItem()));
        facts.put("nativeWrench", Platform.isWrench(mc.thePlayer, mc.thePlayer.getHeldItem(), X, Y, Z));
        facts.put("expectedSneaking", step.sneak);
        facts.put("nativeSneakKey", mc.gameSettings.keyBindSneak.getIsKeyPressed());
        facts.put("movementInputSneak", mc.thePlayer.movementInput.sneak);
        facts.put("actorSneaking", mc.thePlayer.isSneaking());
        facts.put("expectedSelectedSide", step.side.name());
        TileEntity tile = mc.theWorld.getTileEntity(X, Y, Z);
        facts.put(
            "tile",
            tile == null ? null
                : tile.getClass()
                    .getName());
        if (tile instanceof TileCableBus bus) {
            facts.put("centerPresent", QuantumNodePart.centerOf(bus) != null);
            facts.put(
                "northFacadePresent",
                bus.getFacadeContainer()
                    .getFacade(ForgeDirection.NORTH) != null);
            MovingObjectPosition hit = mc.objectMouseOver;
            if (hit != null && hit.hitVec != null && hit.blockX == X && hit.blockY == Y && hit.blockZ == Z) {
                SelectedPart selected = bus.selectPart(hit.hitVec.addVector(-X, -Y, -Z));
                facts.put("selectedSide", selected.side);
                facts.put(
                    "selectedPart",
                    selected.part == null ? null
                        : selected.part.getClass()
                            .getName());
                facts.put(
                    "selectedFacade",
                    selected.facade == null ? null
                        : selected.facade.getClass()
                            .getName());
            }
        }
        return facts;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onHighlight(DrawBlockHighlightEvent event) {
        if (!active || step != Step.PLACE || !matches(event.target)) return;
        QuantumBusTarget target = QuantumTerminalBusSwapHandler.previewTarget(
            event.player,
            event.currentItem,
            event.target.blockX,
            event.target.blockY,
            event.target.blockZ,
            event.target.sideHit);
        previewEvent = target != null && target.x == X && target.y == Y && target.z == Z && target.bus != null;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void onUse(PlayerInteractEvent event) {
        if (!active || !pressed
            || event.entityPlayer != mc.thePlayer
            || event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) return;
        Map<String, Object> use = new LinkedHashMap<>();
        use.put("step", step.name());
        use.put("tick", elapsed);
        use.put("x", event.x);
        use.put("y", event.y);
        use.put("z", event.z);
        use.put("face", event.face);
        use.put("forgeConsumed", event.isCanceled());
        use.put("actorSneaking", mc.thePlayer.isSneaking());
        use.put("movementInputSneak", mc.thePlayer.movementInput.sneak);
        use.put("nativeSneakKey", mc.gameSettings.keyBindSneak.getIsKeyPressed());
        if (step.sneak) {
            TileEntity tile = mc.theWorld.getTileEntity(X, Y, Z);
            use.put(
                "partPresentAfterNativeInteraction",
                tile instanceof TileCableBus bus && bus.getPart(step.side) != null);
        }
        uses.add(use);
    }

    @SubscribeEvent
    public void render(TickEvent.RenderTickEvent event) {
        if (!active || !capture
            || event.phase != TickEvent.Phase.END
            || !matches(mc.objectMouseOver)
            || step == Step.PLACE && !previewEvent) return;
        try {
            String name = "parts-" + step.name()
                .toLowerCase(Locale.ROOT) + ".png";
            ScreenShotHelper.saveScreenshot(directory, name, mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
            Path png = directory.toPath()
                .resolve("screenshots")
                .resolve(name);
            require(Files.isRegularFile(png) && Files.size(png) > 0, "Current framebuffer missing");
            Map<String, Object> frame = new LinkedHashMap<>();
            frame.put("step", step.name());
            frame.put("clientTick", elapsed);
            frame.put("aim", String.valueOf(mc.objectMouseOver));
            frame.put("selectedPart", step.side.name());
            frame.put("sneaking", mc.thePlayer.isSneaking());
            frame.put(
                "frame",
                png.toAbsolutePath()
                    .toString());
            if (step == Step.PLACE) frame.put("nativeHighlightAndPreviewTarget", previewEvent);
            observations.add(frame);
            capture = false;
            captured = true;
        } catch (Exception | LinkageError failure) {
            finish("FAIL", failure.toString());
        }
    }

    private boolean restored() {
        if (mc.thePlayer.dimension != originalDimension || mc.thePlayer.inventory.currentItem != originalSlot
            || Math.abs(mc.thePlayer.posX - originalX) > .3
            || Math.abs(mc.thePlayer.boundingBox.minY - originalY) > .3
            || Math.abs(mc.thePlayer.posZ - originalZ) > .3) return false;
        for (int slot = 0; slot < original.length; slot++) {
            if (!ItemStack.areItemStacksEqual(original[slot], mc.thePlayer.inventory.mainInventory[slot])) return false;
        }
        return true;
    }

    private void finish(String status, String detail) {
        if ("FAIL".equals(status)) result.put("lastTarget", targetFacts());
        restoreWrenchInput();
        setSneak(originalSneakKey);
        active = prepared = false;
        result.put("status", status);
        result.put("detail", detail);
        result.put("inputs", presses);
        result.put("nativeBlockInputs", uses.size());
        result.put("frames", observations.size());
        result.put("lastStep", step == null ? "" : step.name());
        result.put("restoredFromServer", "PASS".equals(status));
        try {
            Files.write(
                directory.toPath()
                    .resolve(OUTPUT),
                new GsonBuilder().setPrettyPrinting()
                    .create()
                    .toJson(result)
                    .getBytes(StandardCharsets.UTF_8));
            result.put("reportWritten", true);
        } catch (Exception failure) {
            result.put("status", "FAIL");
            result.put("detail", "Could not persist " + OUTPUT + ": " + failure);
            result.put("reportWritten", false);
        }
    }

    private static void require(boolean value, String detail) {
        if (!value) throw new IllegalStateException(detail);
    }
}
