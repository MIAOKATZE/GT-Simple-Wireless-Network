// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.testworld;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.MovementInput;
import net.minecraft.util.ScreenShotHelper;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import com.google.gson.GsonBuilder;
import com.miaokatze.gtswn.common.storage.WirelessStorageSettings;
import com.miaokatze.gtswn.common.testworld.WirelessStorageClientRoute;
import com.miaokatze.gtswn.common.testworld.WirelessStorageClientRoute.Step;
import com.miaokatze.gtswn.common.util.DebugTestGate;
import com.miaokatze.gtswn.network.GTSWNPacketHandler;
import com.miaokatze.gtswn.network.PacketRequestQuantumInfo;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** End-to-end observer for the private two-ended wireless storage fixture. */
public final class WirelessStorageClientScenario {

    private static final WirelessStorageClientScenario INSTANCE = new WirelessStorageClientScenario();
    private final Minecraft mc = Minecraft.getMinecraft();
    private final Map<String, Object> result = new LinkedHashMap<>();
    private final Map<String, Object> frames = new LinkedHashMap<>();
    private final List<Object> observations = new ArrayList<>();
    private final List<ChatComponentTranslation> chats = new ArrayList<>();
    private final List<String> windows = new ArrayList<>();
    private final ItemStack[] originalStacks = new ItemStack[9];
    private MovementInput originalMovement, testMovement;
    private WirelessStorageItemCheck items;
    private WirelessStorageParticleCheck particles;
    private WirelessStorageTopCheck tops;
    private GuiScreen opened;
    private Object connection;
    private UUID actor;
    private File directory;
    private String run, capture;
    private Step step;
    private boolean registered, prepared, active, checked, ack, gestures, particleProof;
    private int elapsed, index, started, sent, uses, cancelled, originalSlot, dimension;
    private double x, y, z;
    private float yaw, pitch;
    private boolean hiddenHud;

    public static void prepare() {
        DebugTestGate.requireEnabled();
        INSTANCE.remember();
    }

    private void remember() {
        check(!active && mc.thePlayer != null && mc.getNetHandler() != null, "Missing private client connection");
        if (!registered) {
            FMLCommonHandler.instance()
                .bus()
                .register(this);
            MinecraftForge.EVENT_BUS.register(this);
            registered = true;
        }
        var p = mc.thePlayer;
        connection = mc.getNetHandler();
        actor = p.getUniqueID();
        dimension = p.dimension;
        x = p.posX;
        y = p.boundingBox.minY;
        z = p.posZ;
        yaw = p.rotationYaw;
        pitch = p.rotationPitch;
        originalSlot = p.inventory.currentItem;
        hiddenHud = mc.gameSettings.hideGUI;
        for (int i = 0; i < originalStacks.length; i++)
            originalStacks[i] = ItemStack.copyItemStack(p.inventory.mainInventory[i]);
        prepared = true;
    }

    public static void start(String businessRun, String outputDirectory) {
        INSTANCE.begin(businessRun, outputDirectory);
    }

    private void begin(String businessRun, String outputDirectory) {
        check(prepared && !active, "Expected prepared client");
        run = UUID.fromString(businessRun)
            .toString();
        directory = new File(outputDirectory);
        check(directory.isDirectory(), "Missing owned client capture directory");
        result.clear();
        frames.clear();
        observations.clear();
        result.put("runId", run);
        result.put("actorUuid", actor.toString());
        result.put("status", "RUNNING");
        result.put("screenshots", frames);
        result.put("observations", observations);
        elapsed = 0;
        index = -1;
        step = null;
        capture = null;
        gestures = particleProof = ack = false;
        items = new WirelessStorageItemCheck();
        particles = new WirelessStorageParticleCheck();
        tops = new WirelessStorageTopCheck();
        result.put("topComparisons", tops.evidence());
        result.put("nativeInventoryTooltipBounds", items.renderedBounds());
        result.put("itemTooltips", items.observations());
        result.put("nativeInventoryHoverTrace", items.hoverTrace());
        active = true;
        mc.gameSettings.hideGUI = false;
    }

    public static Map<String, Object> automationSnapshot() {
        return new LinkedHashMap<>(INSTANCE.result);
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (!active || event.phase != TickEvent.Phase.END) return;
        try {
            check(
                mc.getNetHandler() == connection && mc.thePlayer != null && actor.equals(mc.thePlayer.getUniqueID()),
                "Client session changed");
            check(++elapsed < 7100, "Timed out at " + index);
            ItemStack marker = mc.thePlayer.inventory.mainInventory[8];
            NBTTagCompound tag = marker == null ? null : marker.getTagCompound();
            if (tag == null || !run.equals(tag.getString(WirelessStorageClientRoute.RUN))) {
                if (index < 0 || !restored()) return;
                if (index < WirelessStorageClientRoute.STEPS.size() - 1) {
                    finish(false, "Server restored the actor before completing the route at " + step.name(), true);
                } else if (ack) {
                    boolean visible = items.allRendered();
                    finish(
                        visible,
                        visible ? "Restored" : "Missing native inventory tooltip frames; see hover trace",
                        true);
                }
                return;
            }
            int next = tag.getInteger(WirelessStorageClientRoute.INDEX);
            if (next < 0) return;
            if (next != index) {
                check(next == index + 1 && next < WirelessStorageClientRoute.STEPS.size(), "Unexpected step " + next);
                enter(next);
            }
            if (ack) {
                select(index == WirelessStorageClientRoute.STEPS.size() - 1 ? 7 : 6);
                return;
            }
            check(
                elapsed - started < (("particles".equals(step.action()) || "items".equals(step.action())) ? 1600 : 360),
                "Stalled at " + step.name()
                    + " screen="
                    + mc.currentScreen
                    + " uses="
                    + uses
                    + " chats="
                    + chats.size()
                    + " gui="
                    + windows);
            if (checked) {
                if (mc.currentScreen != null) mc.thePlayer.closeScreen();
                releaseSneak();
                ack = true;
                select(index == WirelessStorageClientRoute.STEPS.size() - 1 ? 7 : 6);
                return;
            }
            if ("particles".equals(step.action())) {
                if (elapsed - started < 10 || !WirelessStorageClientInput.aim(mc, step)) return;
                particleProof = particles.tick(mc, this::shot);
                if (particleProof) {
                    result.put("particleMeasurements", particles.measurements());
                    checked = true;
                }
                return;
            }
            if ("turned".equals(step.action()) || "occluded".equals(step.action()) || "removed".equals(step.action())) {
                if (particles.lifecycle(mc, step.action())) checked = true;
                return;
            }
            if ("snapshot".equals(step.action())) {
                if (elapsed - started >= 8) {
                    verifySnapshot(tag);
                    checked = true;
                }
                return;
            }
            if ("items".equals(step.action())) {
                if (elapsed - started < 10) return;
                try {
                    if (!items.tick(mc, this::shot)) return;
                    checked = true;
                } catch (Exception | LinkageError itemFailure) {
                    result.put("inventoryFailure", itemFailure.toString());
                    items.restore(mc);
                    checked = true;
                }
                capture = null;
                return;
            }
            if (sent < 0) {
                int slot = switch (step.action()) {
                    case "tool", "port" -> 5;
                    case "place" -> WirelessStorageTopCheck.slot(step);
                    default -> 0;
                };
                if (!select(slot)) return;
                if (elapsed - started < 8 || !WirelessStorageClientInput.aim(mc, step)) return;
                if ("top".equals(step.action())) {
                    if (!tops.inspect(mc, step)) return;
                    if (shot(step.name())) checked = true;
                    return;
                }
                if ("shift".equals(step.action())) {
                    if (testMovement == null) {
                        originalMovement = mc.thePlayer.movementInput;
                        testMovement = new QuantumNativePartsClientCheck.WrenchMovementInput(
                            originalMovement,
                            () -> true);
                        mc.thePlayer.movementInput = testMovement;
                    }
                    if (!mc.thePlayer.isSneaking()) return;
                }
                sent = elapsed;
                if ("stale".equals(step.action())) {
                    GTSWNPacketHandler.NETWORK.sendToServer(
                        new PacketRequestQuantumInfo(
                            step.x(),
                            step.y(),
                            step.z(),
                            step.face()
                                .getOpposite()
                                .ordinal()));
                } else if ("legacy".equals(step.action())) {
                    GTSWNPacketHandler.NETWORK.sendToServer(new PacketRequestQuantumInfo(step.x(), step.y(), step.z()));
                } else {
                    WirelessStorageClientInput.click(mc, "alt".equals(step.action()), (index & 1) != 0, index == 0);
                }
            } else if (elapsed - sent >= 12) {
                if ("place".equals(step.action()) && !tops.placed(mc, step)) return;
                if ("port".equals(step.action())) {
                    if (!tops.inspect(mc, step) || !select(0) || !shot(step.name())) return;
                }
                verify();
            }
        } catch (Exception | LinkageError failure) {
            finish(false, failure.toString(), false);
        }
    }

    private void enter(int next) {
        releaseSneak();
        index = next;
        step = WirelessStorageClientRoute.STEPS.get(next);
        result.put("step", step.name());
        started = elapsed;
        sent = -1;
        checked = ack = false;
        opened = null;
        uses = cancelled = 0;
        chats.clear();
        windows.clear();
    }

    private void verify() {
        boolean expected = !step.chat()
            .isEmpty();
        boolean quantum = "quantum".equals(step.chat());
        String key = quantum ? "gtswn.chat.quantum.info.incorporation"
            : "gtswn.link.status." + ("hatch".equals(step.chat()) ? "hatch.rated" : step.chat());
        int found = 0, wirelessMessages = 0, incorporation = 0;
        for (ChatComponentTranslation chat : chats) {
            if ("gtswn.chat.quantum.info.incorporation".equals(chat.getKey())) incorporation++;
            if (chat.getKey()
                .startsWith("gtswn.link.status.")) wirelessMessages++;
            if (expected && key.equals(chat.getKey())) {
                found++;
                if (!quantum) verifyStatus(chat);
            }
        }
        if (expected && found == 0) return;
        if ("combined-wireless-quantum".equals(step.name()) && incorporation == 0) return;
        if ("combined-wireless-quantum".equals(step.name())) check(incorporation == 1, "Duplicate quantum appendix");
        check(
            found == (expected ? 1 : 0) && wirelessMessages == (expected && !quantum ? 1 : 0),
            "Duplicate or wrong reply " + step.name() + ": " + chats);
        if (!step.gui()
            .isEmpty()) {
            if (!nativeWindow(step.gui())) return;
            if (!"shift".equals(step.action())) check(windows.size() == 1, "Duplicate host GUI: " + windows);
        } else {
            check(windows.isEmpty(), "Unexpected host GUI: " + windows);
        }
        if (expected && "alt".equals(step.action())) check(uses == 1 && cancelled == 1, "Alt use count " + uses);
        if ("normal".equals(step.action()) || "alt".equals(step.action()) && !expected)
            check(uses == 1 && cancelled == 0, "Ordinary use did not pass through " + uses + "/" + cancelled);
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("step", step.name());
        record.put("useEvents", uses);
        record.put("cancelled", cancelled);
        record.put("windows", new ArrayList<>(windows));
        List<String> shown = new ArrayList<>();
        for (ChatComponentTranslation chat : chats) shown.add(chat.getKey() + " " + chat.getUnformattedText());
        record.put("messages", shown);
        observations.add(record);
        if ("screwdriver".equals(step.name())) gestures = true;
        checked = true;
    }

    private void verifyStatus(ChatComponentTranslation msg) {
        Object[] args = msg.getFormatArgs();
        String loss = switch (step.chat()) {
            case "storage" -> "50%";
            case "hatch" -> "12.5%";
            case "energy_node" -> "37.5%";
            default -> "25%";
        };
        int dueIndex = "hatch".equals(step.chat()) ? 4 : args.length - 1;
        check(args.length > dueIndex && loss.equals(String.valueOf(args[dueIndex - 1])), "Wrong server fee " + msg);
        check(Double.parseDouble(String.valueOf(args[dueIndex])) >= 0, "Negative due time");
        if ("storage".equals(step.chat())) {
            boolean ae = step.x() == WirelessStorageClientRoute.AE || step.x() == WirelessStorageClientRoute.DENSE;
            long capacity = step.x() == WirelessStorageClientRoute.DENSE ? 16_000_000L
                : step.x() == WirelessStorageClientRoute.AE ? 2_000_000L
                    : step.x() == WirelessStorageClientRoute.BANK ? 5_000_000L : 25_000_000L;
            if ("shared-bank-balance".equals(step.name())) {
                capacity = 10_000_000L;
                long available = Long.parseLong(String.valueOf(args[1]));
                check(available >= 5_000_000L && available <= capacity, "Wrong shared balance " + msg);
            }
            check(capacity == Long.parseLong(String.valueOf(args[2])), "Wrong native capacity " + msg);
            check((ae ? "AE" : "RF").equals(String.valueOf(args[3])), "Wrong native unit");
        }
        if ("hatch".equals(step.chat())) check(
            String.valueOf(Long.MAX_VALUE)
                .equals(String.valueOf(args[1]))
                && String.valueOf(Integer.MAX_VALUE)
                    .equals(String.valueOf(args[2]))
                && args.length == 7
                && "MAX".equals(args[5])
                && "2147483640".equals(
                    String.valueOf(args[6])
                        .replace(",", "")),
            "Wrong hatch capacity, current or working voltage");
    }

    private void verifySnapshot(NBTTagCompound marker) {
        WirelessStorageSettings snapshot = WirelessStorageSettings.client();
        boolean legacy = "legacy-tooltip-settings".equals(step.name());
        int hatch = marker.getInteger("hatchPeriod"), node = marker.getInteger("nodePeriod");
        check(
            snapshot != null && snapshot.cellIntervalTicks == 41
                && snapshot.denseCellIntervalTicks == 23
                && snapshot.bankIntervalTicks == 61
                && snapshot.vibrantIntervalTicks == 83
                && snapshot.dynamoIntervalTicks == hatch
                && snapshot.nodeIntervalTicks == (legacy ? 0 : node),
            "Incorrect live server settings at " + step.name()
                + ", hatch/node="
                + (snapshot == null ? "none" : snapshot.dynamoIntervalTicks + "/" + snapshot.nodeIntervalTicks)
                + ", server="
                + hatch
                + "/"
                + node);
        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("step", step.name());
        observed.put("serverHatchTicks", hatch);
        observed.put("serverNodeTicks", node);
        observed.put("connectionSnapshot", snapshot);
        Map<String, Object> rows = new LinkedHashMap<>();
        observed.put("itemTooltips", rows);
        observations.add(observed);
        Map<Integer, String> hotbar = new LinkedHashMap<>();
        for (int slot = 0; slot < 9; slot++)
            hotbar.put(slot, WirelessTooltipReview.identity(mc.thePlayer.inventory.mainInventory[slot]));
        observed.put("receivedHotbar", hotbar);
        for (WirelessTooltipReview item : WirelessTooltipReview.values()) {
            ItemStack stack = mc.thePlayer.inventory.mainInventory[item.slot];
            item.verifySample(stack);
            List<String> lines = WirelessTooltipReview.read(mc, stack);
            rows.put(item.id(), lines);
            boolean cover = item == WirelessTooltipReview.ENERGY || item == WirelessTooltipReview.POWER;
            String period = cover ? (legacy ? "…" : Integer.toString(node))
                : Integer.toString(item == WirelessTooltipReview.HATCH ? hatch : item.ticks);
            String text = WirelessTooltipReview.plain(String.join(" ", lines));
            check(
                text.contains(period + "tick") && text.contains(item.loss),
                "Incorrect period or loss after " + step.name() + " for " + item + ": " + lines);
        }
    }

    private boolean nativeWindow(String kind) {
        if (mc.currentScreen == null) return false;
        if ("bank".equals(kind)) return mc.currentScreen.getClass()
            .getName()
            .contains("GuiCapBank");
        if ("machine".equals(kind)) return mc.currentScreen instanceof GuiContainer;
        if (!UiModularSnapshot.supports(mc.currentScreen)) return false;
        String panel = UiModularSnapshot.wrappedScreen(mc.currentScreen)
            .getMainPanel()
            .getName();
        return "hatch".equals(kind) ? "wireless_link_dynamo".equals(panel) : panel.contains("cover");
    }

    private boolean select(int slot) {
        if (mc.thePlayer.inventory.currentItem == slot) return true;
        if (elapsed % 3 == 0) KeyBinding.onTick(mc.gameSettings.keyBindsHotbar[slot].getKeyCode());
        return false;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void use(PlayerInteractEvent event) {
        if (!active || sent < 0
            || event.entityPlayer != mc.thePlayer
            || event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) return;
        uses++;
        if (event.isCanceled()) cancelled++;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void chat(ClientChatReceivedEvent event) {
        if (active && sent >= 0 && event.message instanceof ChatComponentTranslation message) chats.add(message);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void gui(GuiOpenEvent event) {
        if (active && sent >= 0 && event.gui != null && event.gui != opened) {
            opened = event.gui;
            windows.add(
                opened.getClass()
                    .getName());
        }
    }

    private boolean shot(String name) {
        if (frames.containsKey(name)) return true;
        capture = name;
        return false;
    }

    @SubscribeEvent
    public void overlay(net.minecraftforge.client.event.RenderGameOverlayEvent.Post event) {
        if (!active || step == null
            || !"top".equals(step.action())
            || event.type != net.minecraftforge.client.event.RenderGameOverlayEvent.ElementType.ALL
            || mc.currentScreen != null
            || !tops.hasComparison(step)) return;
        tops.drawItem(mc, step);
    }

    @SubscribeEvent
    public void draw(TickEvent.RenderTickEvent event) {
        if (!active || event.phase != TickEvent.Phase.END || capture == null) return;
        if ("top".equals(step.action()) && !tops.drewItem(step)) return;
        if ("items".equals(step.action()) && !items.rendered(capture)) return;
        try {
            String name = capture;
            ScreenShotHelper.saveScreenshot(
                directory,
                "wireless-storage-" + name + ".png",
                mc.displayWidth,
                mc.displayHeight,
                mc.getFramebuffer());
            var path = directory.toPath()
                .resolve("screenshots")
                .resolve("wireless-storage-" + name + ".png");
            check(Files.isRegularFile(path) && Files.size(path) > 0, "Missing screenshot " + name);
            frames.put(
                name,
                path.toAbsolutePath()
                    .toString());
            capture = null;
        } catch (Exception | LinkageError failure) {
            finish(false, failure.toString(), false);
        }
    }

    private void releaseSneak() {
        if (testMovement != null && mc.thePlayer != null && mc.thePlayer.movementInput == testMovement)
            mc.thePlayer.movementInput = originalMovement;
        testMovement = originalMovement = null;
    }

    private boolean restored() {
        var p = mc.thePlayer;
        if (p.dimension != dimension || p.inventory.currentItem != originalSlot
            || Math.abs(x - p.posX) > .3
            || Math.abs(y - p.boundingBox.minY) > .3
            || Math.abs(z - p.posZ) > .3) return false;
        for (int i = 0; i < originalStacks.length; i++)
            if (!ItemStack.areItemStacksEqual(originalStacks[i], p.inventory.mainInventory[i])) return false;
        return true;
    }

    private void finish(boolean pass, String detail, boolean serverRestored) {
        active = prepared = false;
        mc.gameSettings.hideGUI = hiddenHud;
        releaseSneak();
        try {
            items.restore(mc);
            particles.restore(mc);
            if (mc.thePlayer != null) {
                mc.thePlayer.rotationYaw = mc.thePlayer.prevRotationYaw = yaw;
                mc.thePlayer.rotationPitch = mc.thePlayer.prevRotationPitch = pitch;
            }
            result.put("status", pass ? "PASS" : "FAIL");
            result.put("detail", detail);
            result.put("gesturesVerified", gestures);
            result.put("particlesVerified", particleProof);
            result.put("restoredFromServer", serverRestored);
            result.put("frames", frames.size());
            result.put("reportWritten", true);
            Files.write(
                directory.toPath()
                    .resolve("wireless-storage-client.json"),
                new GsonBuilder().setPrettyPrinting()
                    .create()
                    .toJson(result)
                    .getBytes(StandardCharsets.UTF_8));
        } catch (Exception error) {
            result.put("status", "FAIL");
            result.put("reportWritten", false);
            result.put("detail", detail + " / " + error);
        }
    }

    static void check(boolean ok, String detail) {
        if (!ok) throw new IllegalStateException(detail);
    }
}
