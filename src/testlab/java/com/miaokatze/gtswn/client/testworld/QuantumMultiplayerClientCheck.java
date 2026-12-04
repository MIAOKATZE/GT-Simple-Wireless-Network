// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.testworld;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.Container;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C0BPacketEntityAction;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.input.Keyboard;

import com.google.gson.Gson;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.testworld.TestDimension;
import com.miaokatze.gtswn.common.testworld.TestLabIdentity;
import com.miaokatze.gtswn.common.util.DebugTestGate;

import appeng.api.storage.data.IAEItemStack;
import appeng.client.gui.AEBaseGui;
import appeng.client.gui.implementations.GuiMEMonitorable;
import appeng.client.gui.slots.VirtualMEMonitorableSlot;
import appeng.client.gui.slots.VirtualMESlot;
import appeng.container.implementations.ContainerMEMonitorable;
import appeng.parts.reporting.PartTerminal;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** Native AE terminal transactions from a real Forge client connected to the owned Testlab server. */
public final class QuantumMultiplayerClientCheck {

    private static final Gson GSON = new Gson();
    private static QuantumMultiplayerClientCheck active;

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Object connection = mc.getNetHandler();
    private final UUID actor = mc.thePlayer.getUniqueID();
    private final boolean operator = "MiaoHostQA".equals(mc.thePlayer.getCommandSenderName());
    private final Path output;
    private final String hostRun;
    private final ItemStack[] original = new ItemStack[36];
    private final int originalSlot = mc.thePlayer.inventory.currentItem;
    private final int originalDimension = mc.thePlayer.dimension;
    private final ConcurrentLinkedQueue<String> cues = new ConcurrentLinkedQueue<>();
    private final List<Map<String, Object>> steps = new ArrayList<>();
    private final Map<String, Object> result = new LinkedHashMap<>();
    private UUID business;
    private Cue cue;
    private long receivedAt;
    private long sentNanos;
    private int receivedTick;
    private int ticks;
    private int sentAt = -1;
    private int drawCount;
    private int before;
    private boolean captured;
    private boolean conflictStoneVisible;
    private boolean conflictDecisionStoneVisible;
    private boolean preserveWindow;
    private GuiMEMonitorable heldScreen;
    private Container heldContainer;
    private int heldWindow;
    private GuiMEMonitorable freshScreen;
    private Container freshContainer;
    private Exception frameFailure;
    private boolean finished;

    private QuantumMultiplayerClientCheck(Path output, String hostRun) {
        this.output = output;
        this.hostRun = hostRun;
        for (int index = 0; index < original.length; index++) {
            ItemStack held = mc.thePlayer.inventory.mainInventory[index];
            original[index] = held == null ? null : held.copy();
        }
        result.put("status", "RUNNING");
        result.put("hostRunId", hostRun);
        result.put("actorUuid", actor.toString());
        result.put("actor", mc.thePlayer.getCommandSenderName());
        result.put("artifact", TestLabIdentity.ARTIFACT);
        result.put("steps", steps);
    }

    public static void prepare(String directory, String hostRun, String expectedActor) throws Exception {
        DebugTestGate.requireEnabled();
        Minecraft mc = Minecraft.getMinecraft();
        require(
            active == null && !mc.isIntegratedServerRunning() && mc.thePlayer != null && mc.getNetHandler() != null,
            "Multiplayer checks require one real dedicated-server connection per JVM");
        require(
            expectedActor.equals(
                mc.thePlayer.getUniqueID()
                    .toString()),
            "The connected test identity differs");
        require(
            UUID.fromString(hostRun)
                .toString()
                .equals(hostRun),
            "Expected the exact host UUID");
        require(mc.thePlayer.inventory.getItemStack() == null, "Original test actor cursor must be empty");
        active = new QuantumMultiplayerClientCheck(
            Paths.get(directory)
                .toAbsolutePath(),
            hostRun);
        MinecraftForge.EVENT_BUS.register(active);
        FMLCommonHandler.instance()
            .bus()
            .register(active);
        active.write("multiplayer-client-ready.json", active.result);
    }

    public static void bind(String businessRun) {
        require(active != null && active.business == null, "Multiplayer assignment is already occupied");
        active.business = UUID.fromString(businessRun);
        active.result.put("businessRunId", active.business.toString());
    }

    public static Map<String, Object> automationSnapshot() {
        return new LinkedHashMap<>(active.result);
    }

    @SubscribeEvent
    public void receive(ClientChatReceivedEvent event) {
        String text = event.message.getUnformattedText();
        if (text.startsWith("GTSWN-MP ")) cues.add(text);
    }

    @SubscribeEvent
    public void drawn(GuiScreenEvent.DrawScreenEvent.Post event) {
        if (cue == null || event.gui != mc.currentScreen || !(event.gui instanceof GuiMEMonitorable screen)) return;
        drawCount++;
        if (captured) return;
        boolean conflict = "CONFLICT".equals(cue.step) && !operator;
        if (conflict && screen == heldScreen && !((ContainerMEMonitorable) heldContainer).isPowered()
            || cue.step.startsWith("OPEN") && sentAt >= 0
            || "TAKE_HELD".equals(cue.step) && !operator && sentAt < 0) {
            try {
                if (conflict || visibleStone(screen) != null) {
                    if (conflict) conflictStoneVisible = visibleStone(screen) != null;
                    capture();
                    captured = true;
                }
            } catch (Exception failure) {
                frameFailure = failure;
            }
        }
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || finished || business == null) return;
        try {
            require(
                mc.thePlayer != null && actor.equals(mc.thePlayer.getUniqueID()) && connection == mc.getNetHandler(),
                "Original dedicated-server connection changed");
            if (preserveWindow) requireHeldWindow();
            ticks++;
            if (cue == null) {
                String text = cues.poll();
                if (text == null) return;
                cue = Cue.parse(text, business);
                receivedAt = System.nanoTime();
                receivedTick = ticks;
                drawCount = 0;
                sentAt = -1;
                captured = false;
                before = cursorCount();
            }
            require(System.nanoTime() - receivedAt < 15_000_000_000L, "Native phase timed out: " + cue.step);
            if (frameFailure != null) throw frameFailure;
            if ("DONE".equals(cue.step)) {
                restored();
            } else if (TestDimension.isTest(mc.theWorld)) {
                advance();
            }
        } catch (Exception | LinkageError failure) {
            if (cue != null && mc.thePlayer != null && connection == mc.getNetHandler()) send("FAIL");
            result.put("failure", failure.toString());
            result.put("status", "FAIL");
            finish();
        }
    }

    private void advance() throws Exception {
        switch (cue.step) {
            case "OPEN", "OPEN_REVOKED", "OPEN_RESTORED", "OPEN_FRESH" -> {
                if ("OPEN_FRESH".equals(cue.step)) {
                    if (operator) {
                        acknowledge("OPERATOR_OBSERVED");
                        return;
                    }
                    if (preserveWindow) {
                        requireHeldWindow();
                        preserveWindow = false;
                        mc.thePlayer.closeScreen();
                    }
                }
                if (sentAt < 0) {
                    if (!(mc.currentScreen instanceof GuiMEMonitorable) && !open()) return;
                    sentAt = ticks;
                }
                if (mc.currentScreen instanceof GuiMEMonitorable current && visibleStone(current) != null && captured) {
                    if ("OPEN".equals(cue.step)) {
                        heldScreen = current;
                        heldContainer = mc.thePlayer.openContainer;
                        heldWindow = heldContainer.windowId;
                    } else if ("OPEN_FRESH".equals(cue.step)) {
                        require(
                            current != heldScreen && mc.thePlayer.openContainer != heldContainer
                                && mc.thePlayer.openContainer.windowId != heldWindow,
                            "Fresh window was not actually reopened");
                        freshScreen = current;
                        freshContainer = mc.thePlayer.openContainer;
                    }
                    acknowledge("WINDOW_OPEN");
                }
            }
            case "SUSPEND", "RESUME" -> {
                if (operator) {
                    if (mc.currentScreen instanceof GuiMEMonitorable) mc.thePlayer.closeScreen();
                    ItemStack held = mc.thePlayer.getHeldItem();
                    if (held == null || !(held.getItem() instanceof ItemNetworkQuantumTerminal)
                        || !(mc.theWorld.getTileEntity(cue.x, cue.y, cue.z) instanceof TileController)) return;
                    if (!useTarget("SUSPEND".equals(cue.step))) return;
                    sentAt = ticks;
                    acknowledge("CONTROLLER_USE_SENT");
                } else {
                    requireHeldWindow();
                    preserveWindow = true;
                    acknowledge("ORIGINAL_WINDOW_HELD");
                }
            }
            case "CONFLICT" -> {
                if (operator) {
                    acknowledge("OPERATOR_OBSERVED");
                    return;
                }
                requireHeldWindow();
                require(cursorCount() == 0, "The peer extracted a stone from the conflicted window");
                if (!captured || ((ContainerMEMonitorable) heldContainer).isPowered()) return;
                if (sentAt >= 0) {
                    if (System.nanoTime() - sentNanos >= 1_200_000_000L) acknowledge("DENIAL_ATTEMPT_SENT");
                    return;
                }
                VirtualMESlot slot = visibleStone(heldScreen);
                conflictDecisionStoneVisible = slot != null;
                if (slot == null) {
                    acknowledge("NO_VISIBLE_STOCK");
                    return;
                }
                takeSingle(heldScreen, slot);
                sentAt = ticks;
                sentNanos = System.nanoTime();
            }
            case "TAKE_BOTH", "PUT_BOTH", "TAKE_REVOKED", "PUT_OWNER", "TAKE_RESTORED", "PUT_RESTORED", "TAKE_HELD", "PUT_HELD", "TAKE_FRESH", "PUT_FRESH" -> {
                if (operator && (cue.step.endsWith("_HELD") || cue.step.endsWith("_FRESH"))) {
                    acknowledge("OPERATOR_OBSERVED");
                    return;
                }
                if (cue.step.endsWith("_FRESH")) {
                    require(
                        mc.currentScreen == freshScreen && mc.thePlayer.openContainer == freshContainer,
                        "The fresh window must stay open through both stock transfers");
                }
                if (sentAt < 0) {
                    if (!(mc.currentScreen instanceof GuiMEMonitorable current)) {
                        throw new IllegalStateException("Native AE window was closed before " + cue.step);
                    }
                    VirtualMESlot slot = visibleStone(current);
                    if (slot == null || drawCount == 0 || "TAKE_HELD".equals(cue.step) && !captured) return;
                    if ("PUT_OWNER".equals(cue.step) && !"MiaoHostQA".equals(mc.thePlayer.getCommandSenderName())) {
                        require(before == 0, "The revoked actor still holds stock");
                        acknowledge("PEER_OBSERVED");
                        return;
                    }
                    boolean taking = cue.step.startsWith("TAKE");
                    require(taking ? before == 0 : before == 1, "Unexpected cursor before " + cue.step);
                    if (taking) takeSingle(current, slot);
                    else putSingle(current, slot);
                    sentAt = ticks;
                    sentNanos = System.nanoTime();
                }
                int cursor = cursorCount();
                if ("TAKE_REVOKED".equals(cue.step) && !"MiaoHostQA".equals(mc.thePlayer.getCommandSenderName())) {
                    require(cursor == 0, "The revoked actor extracted stock into its actual cursor");
                    if (System.nanoTime() - sentNanos >= 1_200_000_000L) acknowledge("DENIAL_ATTEMPT_SENT");
                } else {
                    int expected = cue.step.startsWith("TAKE") ? 1 : 0;
                    require(cursor == before || cursor == expected, "Native cursor changed by the wrong amount");
                    if (cursor == expected) acknowledge("ACTION_SENT");
                }
            }
            default -> throw new IllegalArgumentException("Unexpected multiplayer step " + cue.step);
        }
    }

    private boolean open() {
        TileEntity tile = mc.theWorld.getTileEntity(cue.x, cue.y, cue.z);
        if (!(tile instanceof TileCableBus cable) || !(cable.getPart(ForgeDirection.SOUTH) instanceof PartTerminal))
            return false;
        return useTarget(false);
    }

    private boolean useTarget(boolean sneak) {
        Vec3 face = Vec3.createVectorHelper(cue.x + 0.5D, cue.y + 0.5D, cue.z + 1.0D);
        Vec3 eyes = mc.thePlayer.getPosition(1.0F);
        Vec3 inside = face.addVector(0, 0, -0.02D);
        MovingObjectPosition hit = mc.theWorld.rayTraceBlocks(eyes, inside);
        if (hit == null || hit.blockX != cue.x
            || hit.blockY != cue.y
            || hit.blockZ != cue.z
            || hit.sideHit != ForgeDirection.SOUTH.ordinal()) return false;
        double x = face.xCoord - eyes.xCoord;
        double y = face.yCoord - eyes.yCoord;
        double z = face.zCoord - eyes.zCoord;
        mc.thePlayer.rotationYaw = (float) Math.toDegrees(Math.atan2(z, x)) - 90.0F;
        mc.thePlayer.rotationPitch = (float) -Math.toDegrees(Math.atan2(y, Math.hypot(x, z)));
        boolean originalSneak = mc.thePlayer.isSneaking();
        if (originalSneak != sneak) {
            mc.thePlayer.setSneaking(sneak);
            mc.thePlayer.sendQueue.addToSendQueue(new C0BPacketEntityAction(mc.thePlayer, sneak ? 1 : 2));
        }
        try {
            mc.playerController.onPlayerRightClick(
                mc.thePlayer,
                mc.theWorld,
                mc.thePlayer.getHeldItem(),
                hit.blockX,
                hit.blockY,
                hit.blockZ,
                hit.sideHit,
                hit.hitVec);
        } finally {
            if (originalSneak != sneak) {
                mc.thePlayer.setSneaking(originalSneak);
                mc.thePlayer.sendQueue.addToSendQueue(new C0BPacketEntityAction(mc.thePlayer, originalSneak ? 1 : 2));
            }
        }
        return true;
    }

    private void requireHeldWindow() {
        require(
            mc.currentScreen == heldScreen && mc.thePlayer.openContainer == heldContainer
                && heldContainer.windowId == heldWindow,
            "The original client GUI, container or window ID changed");
    }

    private static VirtualMESlot visibleStone(GuiMEMonitorable current) throws ReflectiveOperationException {
        Field slots = field(AEBaseGui.class, "virtualSlots");
        for (Object entry : (List<?>) slots.get(current)) {
            if (entry instanceof VirtualMEMonitorableSlot slot && !slot.isHidden()
                && slot.getAEStack() instanceof IAEItemStack stack
                && stone(stack.getItemStack())
                && stack.getStackSize() > 0) return slot;
        }
        return null;
    }

    private static boolean stone(ItemStack stack) {
        return stack != null && stack.getItem() == Item.getItemFromBlock(Blocks.stone) && stack.getItemDamage() == 0;
    }

    private int cursorCount() {
        ItemStack carried = mc.thePlayer.inventory.getItemStack();
        require(carried == null || stone(carried), "A non-target item appeared on the native cursor");
        return carried == null ? 0 : carried.stackSize;
    }

    private static void takeSingle(GuiMEMonitorable screen, VirtualMESlot target) throws Exception {
        ModContainer lwjgl = Loader.instance()
            .getIndexedModList()
            .get("lwjgl3ify");
        require(
            lwjgl != null && "3.1.0".equals(lwjgl.getVersion()),
            "Only the inspected private SDL bridge is enabled");
        require(
            !GuiScreen.isShiftKeyDown() && !GuiScreen.isCtrlKeyDown(),
            "Unexpected ambient input in private client");
        Field pressed = Class.forName("org.lwjglx.input.Keyboard")
            .getField("sdlKeyPressedArray");
        Method scancode = Class.forName("org.lwjglx.input.KeyCodes")
            .getMethod("lwjglToSdlScancode", int.class);
        int shift = (Integer) scancode.invoke(null, Keyboard.KEY_LSHIFT);
        ByteBuffer originalKeys = (ByteBuffer) pressed.get(null);
        require(
            originalKeys != null && shift > 0 && shift < originalKeys.limit(),
            "Native SDL key mapping is unavailable");
        ByteBuffer synthetic = ByteBuffer.allocate(originalKeys.limit());
        ByteBuffer readable = originalKeys.duplicate();
        readable.position(0);
        synthetic.put(readable)
            .position(0);
        synthetic.put(shift, (byte) 1);
        Field hovered = field(AEBaseGui.class, "hoveredVirtualSlot");
        Object originalHover = hovered.get(screen);
        Method wheel = method(GuiMEMonitorable.class, "mouseWheelEvent", int.class, int.class, int.class);
        try {
            // Only this JVM sees a temporary synthetic reference. The underlying SDL buffer is read-only here.
            hovered.set(screen, target);
            pressed.set(null, synthetic);
            require(
                GuiScreen.isShiftKeyDown() && Boolean.TRUE.equals(
                    wheel.invoke(
                        screen,
                        screen.getGuiLeft() + target.getX() + 8,
                        screen.getGuiTop() + target.getY() + 8,
                        -1)),
                "The AE terminal did not dispatch its one-step native ROLL_UP");
        } finally {
            pressed.set(null, originalKeys);
            hovered.set(screen, originalHover);
        }
    }

    private static void putSingle(GuiMEMonitorable screen, VirtualMESlot target) throws Exception {
        require(
            !GuiScreen.isShiftKeyDown() && !GuiScreen.isCtrlKeyDown(),
            "Unexpected ambient input in private client");
        Method click = method(GuiMEMonitorable.class, "handleVirtualSlotClick", VirtualMESlot.class, int.class);
        require(Boolean.TRUE.equals(click.invoke(screen, target, 0)), "The AE terminal refused its native slot click");
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Method method(Class<?> owner, String name, Class<?>... types) throws ReflectiveOperationException {
        Method method = owner.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method;
    }

    private void capture() {
        String file = "multiplayer-" + steps.size() + "-" + cue.step + ".png";
        ScreenShotHelper.saveScreenshot(output.toFile(), file, mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
        require(
            Files.isRegularFile(
                output.resolve("screenshots")
                    .resolve(file)),
            "Natural AE terminal framebuffer is absent");
    }

    private void acknowledge(String observation) throws Exception {
        long observedAt = System.nanoTime();
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("step", cue.step);
        step.put("observed", observation);
        step.put("window", mc.thePlayer.openContainer.windowId);
        step.put(
            "screen",
            mc.currentScreen == null ? null
                : mc.currentScreen.getClass()
                    .getName());
        step.put("beforeCursor", before);
        step.put("cursor", cursorCount());
        if ("CONFLICT".equals(cue.step) && !operator) {
            step.put("nativeWindowPowered", ((ContainerMEMonitorable) heldContainer).isPowered());
            step.put("stoneVisibleInCapturedFrame", conflictStoneVisible);
            step.put("stoneVisibleAtDecision", conflictDecisionStoneVisible);
            step.put("businessInputDispatched", sentAt >= 0);
        }
        if (heldContainer != null) {
            step.put(
                "originalGuiAndContainer",
                mc.currentScreen == heldScreen && mc.thePlayer.openContainer == heldContainer);
        }
        if (freshContainer != null) {
            step.put(
                "freshGuiAndContainer",
                mc.currentScreen == freshScreen && mc.thePlayer.openContainer == freshContainer);
        }
        step.put("naturalDraws", drawCount);
        step.put("receivedClientTick", receivedTick);
        step.put("dispatchedClientTick", sentAt < 0 ? null : sentAt);
        step.put("observedClientTick", ticks);
        step.put("cueProcessingMs", (observedAt - receivedAt) / 1_000_000D);
        if ("ACTION_SENT".equals(observation))
            step.put("inputReturnToCursorChangeMs", (observedAt - sentNanos) / 1_000_000D);
        if ("DENIAL_ATTEMPT_SENT".equals(observation))
            step.put("deniedObservationMs", (observedAt - sentNanos) / 1_000_000D);
        steps.add(step);
        write("multiplayer-client.json", result);
        send("CONFLICT".equals(cue.step) && !operator ? observation : "OK");
        cue = null;
    }

    private void send(String disposition) {
        mc.thePlayer.sendChatMessage("GTSWN-MP-ACK " + business + " " + cue.step + " " + disposition);
    }

    private void restored() throws Exception {
        if (mc.thePlayer.dimension != originalDimension) return;
        if (mc.thePlayer.inventory.currentItem != originalSlot || cursorCount() != 0) return;
        for (int index = 0; index < original.length; index++) {
            if (!ItemStack.areItemStacksEqual(original[index], mc.thePlayer.inventory.mainInventory[index])) return;
        }
        result.put("originalInventoryRestored", true);
        result.put("status", "PASS");
        finish();
    }

    private void finish() {
        finished = true;
        MinecraftForge.EVENT_BUS.unregister(this);
        FMLCommonHandler.instance()
            .bus()
            .unregister(this);
        try {
            write("multiplayer-client.json", result);
        } catch (Exception error) {
            result.put("status", "FAIL");
            result.put("failure", error.toString());
        }
    }

    private void write(String name, Map<String, Object> value) throws Exception {
        Path target = output.resolve(name);
        Path staging = output.resolve(name + ".tmp");
        Files.write(
            staging,
            GSON.toJson(value)
                .getBytes(StandardCharsets.UTF_8));
        Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static final class Cue {

        private final String step;
        private final int x;
        private final int y;
        private final int z;

        private Cue(String step, int x, int y, int z) {
            this.step = step;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        static Cue parse(String text, UUID business) {
            String[] pieces = text.split(" ");
            require(
                pieces.length == 6 && business.toString()
                    .equals(pieces[1]),
                "Unexpected or foreign multiplayer cue");
            return new Cue(
                pieces[2],
                Integer.parseInt(pieces[3]),
                Integer.parseInt(pieces[4]),
                Integer.parseInt(pieces[5]));
        }
    }
}
