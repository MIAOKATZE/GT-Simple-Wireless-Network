// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.fluids.FluidStack;

import com.miaokatze.gtswn.common.hud.MonitorBindings;
import com.miaokatze.gtswn.common.hud.PortableMonitorPins;
import com.miaokatze.gtswn.common.items.PortableWirelessNetworkMonitor;
import com.miaokatze.gtswn.common.panel.AEMonitorDataSet;
import com.miaokatze.gtswn.common.panel.AEMonitorDataStore;
import com.miaokatze.gtswn.common.panel.AEMonitorSample;
import com.miaokatze.gtswn.common.panel.NetworkInfoSample;
import com.miaokatze.gtswn.common.panel.WindowLabel;
import com.miaokatze.gtswn.common.performance.PerformanceAudit;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkInfoPanel;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import baubles.api.BaublesApi;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** At most one pending request/player, 256 globally, 16 serviced/tick, 20t/player. */
public final class PortableMonitorRequestQueue {

    public static final String EU_GRAPH = "$chart:eu", AE_GRAPH = "$chart:ae";
    private static final Map<TileEntityNetworkInfoPanel, RenderCache> RENDER_CACHE = new WeakHashMap<>();
    private static final Map<TileEntityNetworkInfoPanel, RenderCache> AE_RENDER_CACHE = new WeakHashMap<>();
    private static final Map<TileEntityNetworkInfoPanel, java.util.LinkedHashMap<Long, RenderCache>> AE_HISTORY_BASES = new WeakHashMap<>();
    private static final Map<PacketSyncPortableMonitor, List<PanelAuthorization>> AUTHORIZATIONS = new WeakHashMap<>();
    private static long nextRenderVersion, nextMetadataVersion;
    private static final Map<TileEntityNetworkInfoPanel, java.util.LinkedHashMap<Long, RenderCache>> HISTORY_BASES = new WeakHashMap<>();

    private static final ConcurrentHashMap<UUID, Request> PENDING = new ConcurrentHashMap<>();
    private final Map<EntityPlayerMP, Long> nextAllowed = new WeakHashMap<>();
    private final Map<EntityPlayerMP, PacketSyncPortableMonitor> actionReplay = new WeakHashMap<>();
    private final Map<EntityPlayerMP, ActionDelivery> actionPending = new WeakHashMap<>();
    private final Map<EntityPlayerMP, Map<UUID, Delivery>> profileDeliveries = new WeakHashMap<>();
    private final java.util.ArrayDeque<AuthorizationCheck> authorizationChecks = new java.util.ArrayDeque<>();
    private final Map<EntityPlayerMP, Map<UUID, Metadata>> metadata = new WeakHashMap<>();
    private long metadataBytes;
    private long serverTick;
    private static final PortableMonitorRequestQueue INSTANCE = new PortableMonitorRequestQueue();

    public static void clear() {
        PENDING.clear();
        RENDER_CACHE.clear();
        HISTORY_BASES.clear();
        AE_RENDER_CACHE.clear();
        AE_HISTORY_BASES.clear();
        AUTHORIZATIONS.clear();
        INSTANCE.nextAllowed.clear();
        INSTANCE.actionReplay.clear();
        INSTANCE.actionPending.clear();
        INSTANCE.profileDeliveries.clear();
        INSTANCE.authorizationChecks.clear();
        INSTANCE.metadata.clear();
        INSTANCE.metadataBytes = 0;
        INSTANCE.serverTick = 0;
        // Never reuse a history revision while any delayed client message may still exist.
    }

    /** Main-thread ACL changes cancel queued snapshots and explicitly invalidate already received references. */
    public static void invalidateProfile(UUID profileId) {
        for (Map.Entry<EntityPlayerMP, Map<UUID, Delivery>> entry : INSTANCE.profileDeliveries.entrySet()) {
            EntityPlayerMP player = entry.getKey();
            if (player == null || player.playerNetServerHandler == null) continue;
            for (Map.Entry<UUID, Delivery> delivery : entry.getValue()
                .entrySet()) {
                if (!profileId.equals(delivery.getValue().profile) || delivery.getValue().revoked) continue;
                invalidateDelivery(player, delivery.getKey(), delivery.getValue());
            }
            INSTANCE.actionReplay.remove(player);
        }
    }

    private static void invalidateDelivery(EntityPlayerMP player, UUID terminal, Delivery delivery) {
        if (delivery.revoked) return;
        delivery.revoked = true;
        ActionDelivery pending = INSTANCE.actionPending.get(player);
        if (pending != null && terminal.equals(pending.response.terminalId)) INSTANCE.actionPending.remove(player);
        com.miaokatze.gtswn.network.telemetry.TelemetryTransport.cancel(player, "portable:" + terminal);
        com.miaokatze.gtswn.network.telemetry.TelemetryTransport.cancel(player, "portable-action:" + terminal);
        PacketSyncPortableMonitor denied = new PacketSyncPortableMonitor(terminal, delivery.sequence, 0);
        denied.result = 2;
        denied.rawHistory = delivery.raw;
        send(player, denied);
    }

    private static final class Delivery {

        final UUID profile;
        final int sequence;
        final boolean raw;
        boolean revoked;

        Delivery(UUID profile, int sequence, boolean raw) {
            this.profile = profile;
            this.sequence = sequence;
            this.raw = raw;
        }
    }

    private static final class AuthorizationCheck {

        final java.lang.ref.WeakReference<EntityPlayerMP> player;
        final UUID terminal;
        final Delivery delivery;
        long nextTick;

        AuthorizationCheck(EntityPlayerMP player, UUID terminal, Delivery delivery, long nextTick) {
            this.player = new java.lang.ref.WeakReference<>(player);
            this.terminal = terminal;
            this.delivery = delivery;
            this.nextTick = nextTick;
        }
    }

    private void checkAuthorizations() {
        int remaining = Math.min(16, authorizationChecks.size());
        while (remaining-- > 0) {
            AuthorizationCheck check = authorizationChecks.removeFirst();
            EntityPlayerMP player = check.player.get();
            Map<UUID, Delivery> current = profileDeliveries.get(player);
            if (player == null || player.worldObj == null
                || player.playerNetServerHandler == null
                || current == null
                || current.get(check.terminal) != check.delivery
                || check.delivery.revoked) continue;
            if (serverTick >= check.nextTick) {
                check.nextTick = serverTick + 20;
                if (find(player, check.terminal) == null
                    || !com.miaokatze.gtswn.common.monitoring.MonitoringProfiles.get(player.worldObj)
                        .canRead(player.getUniqueID(), check.delivery.profile)) {
                    invalidateDelivery(player, check.terminal, check.delivery);
                    continue;
                }
            }
            authorizationChecks.addLast(check);
        }
    }

    public static void register() {
        FMLCommonHandler.instance()
            .bus()
            .register(INSTANCE);
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue.registerEndHook(
            "PortableMonitorRequestQueue",
            () -> INSTANCE.onServerTick(com.miaokatze.gtswn.common.util.ServerTickTaskQueue.END_EVENT));
    }

    public static void enqueue(EntityPlayerMP player, PacketRequestPortableMonitor message) {
        if (player == null) return;
        synchronized (PENDING) {
            if (PENDING.size() >= 256) return;
            PENDING.putIfAbsent(player.getUniqueID(), new Request(player, message));
        }
    }

    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        serverTick++;
        checkAuthorizations();
        drainActions();
        int remaining = 16;
        for (Map.Entry<UUID, Request> entry : PENDING.entrySet()) {
            Request request = entry.getValue();
            EntityPlayerMP player = request.player;
            if (player.playerNetServerHandler == null || player.worldObj == null) {
                PENDING.remove(entry.getKey(), request);
                continue;
            }
            // Preserve the previous action's ordered result before accepting another request/mutation.
            if (actionPending.containsKey(player) || actionPending.size() >= 256) continue;
            // A valid single-flight action must survive the cooldown, not wait for a transport retry.
            if (serverTick < nextAllowed.getOrDefault(player, 0L)) continue;
            if (remaining-- <= 0) break;
            if (!PENDING.remove(entry.getKey(), request)) continue;
            nextAllowed.put(player, serverTick + 20);
            try {
                process(player, request.message);
            } catch (RuntimeException failure) {
                GTSimpleWirelessNetwork.LOG.error("Portable monitor snapshot failed", failure);
            }
        }
    }

    private void process(EntityPlayerMP player, PacketRequestPortableMonitor request) {
        ItemStack stack = find(player, request.terminalId);
        if (stack == null) return;
        com.miaokatze.gtswn.common.monitoring.MonitoringProfiles profiles = com.miaokatze.gtswn.common.monitoring.MonitoringProfiles
            .get(player.worldObj);
        if (!profiles.canUsePortable(player.getUniqueID(), stack)) {
            PacketSyncPortableMonitor revoked = new PacketSyncPortableMonitor(request.terminalId, request.sequence, 0);
            revoked.result = 2;
            revoked.rawHistory = request.rawHistory;
            revoked.bindingRevision = MonitorBindings.revision(stack);
            send(player, revoked);
            return;
        }
        // Viewing follows possession of a physically bound terminal; mutation requires its current owner.
        boolean owner = player.getUniqueID()
            .toString()
            .equals(PortableWirelessNetworkMonitor.getOwnerUUID(stack))
            && profiles.canModifyPortable(player.getUniqueID(), stack);
        PacketSyncPortableMonitor previous = actionReplay.get(player);
        if (request.action != 0 && previous != null
            && previous.terminalId.equals(request.terminalId)
            && previous.sequence == request.sequence) {
            send(player, previous);
            return;
        }
        // Older retries must never remove a screen rebound after a later acknowledged action.
        if (request.action != 0 && previous != null && request.sequence - previous.sequence <= 0) return;
        int result = request.action == 0 ? 0 : owner ? 1 : 2;
        if (request.action == 1 && owner) {
            boolean bound = false;
            for (MonitorBindings.Binding binding : MonitorBindings.read(stack))
                if (binding.panelId.equals(request.targetPanel)) {
                    bound = true;
                    break;
                }
            if (!bound) result = 3;
            else if (!profiles.detachPortablePanel(player.getUniqueID(), stack, request.targetPanel)) result = 2;
            else if (!MonitorBindings.remove(stack, request.targetPanel)) result = 3;
        }
        if (request.action == 2 && owner)
            stack.stackTagCompound.setInteger(PortableWirelessNetworkMonitor.NBT_HUD_MODE, request.value);
        if (request.action != 0 && owner) {
            MonitorBindings.synchronize(player);
        }
        PacketSyncPortableMonitor response = new PacketSyncPortableMonitor(
            request.terminalId,
            request.sequence,
            PortableWirelessNetworkMonitor.getHudMode(stack));
        response.rawHistory = request.rawHistory;
        response.result = result;
        response.bindingRevision = MonitorBindings.revision(stack);
        List<MonitorBindings.Binding> bindings = MonitorBindings.read(stack);
        int selected = selectedIndex(request, bindings, owner, result);
        List<PanelAuthorization> authorizations = new ArrayList<>();
        int panelIndex = 0;
        for (MonitorBindings.Binding binding : bindings) {
            PacketSyncPortableMonitor.Panel data = new PacketSyncPortableMonitor.Panel();
            data.binding = binding;
            World world = DimensionManager.getWorld(binding.dimension);
            // blockExists tests loaded chunks. Never load a dimension or chunk for remote viewing.
            if (world == null || !world.blockExists(binding.x, binding.y, binding.z)) {
                data.state = 1;
            } else {
                TileEntity tile = world.getTileEntity(binding.x, binding.y, binding.z);
                if (!(tile instanceof TileEntityNetworkInfoPanel)) {
                    data.state = 2;
                } else {
                    TileEntityNetworkInfoPanel panel = (TileEntityNetworkInfoPanel) tile;
                    if (!binding.panelId.equals(panel.getPortableMonitorId())) data.state = 3;
                    else {
                        Set<String> pins = request.pins.getOrDefault(binding.panelId, java.util.Collections.emptySet());
                        boolean detail = selected == panelIndex;
                        UUID account = panel.getOwnerUUID() == null ? null
                            : com.miaokatze.gtswn.common.panel.NetworkInfoDataStore
                                .resolveAccount(panel.getOwnerUUID());
                        boolean euAllowed = profiles.canReadPortableEU(player.getUniqueID(), stack, account);
                        authorizations.add(new PanelAuthorization(binding, account, euAllowed));
                        PacketRequestPortableMonitor.HistoryCursor cursor = request.action == 0
                            ? request.historyCursors.get(binding.panelId)
                            : null;
                        if (detail || !pins.isEmpty()) {
                            fill(
                                data,
                                panel,
                                detail,
                                pins,
                                request.charts,
                                request.rawHistory ? cursor == null ? 0 : cursor.version
                                    : request.action == 0 ? request.knownRenderVersion : 0,
                                request.action == 0 && request.reuseCharts,
                                request.rawHistory,
                                request.rawHistory ? cursor == null ? 0 : cursor.configVersion
                                    : request.knownConfigVersion,
                                cursor == null ? 0 : cursor.fields,
                                euAllowed);
                        } else fillSummary(data, panel);
                    }
                }
            }
            if (request.rawHistory) {
                Metadata previousMetadata = metadataFor(player, binding.panelId, PortablePanelMetadata.identity(data));
                data.metadataVersion = previousMetadata.version;
                data.metadataUnchanged = request.action == 0
                    && request.metadataVersions.getOrDefault(binding.panelId, 0L) == data.metadataVersion;
            }
            response.panels.add(data);
            panelIndex++;
        }
        UUID profileId = com.miaokatze.gtswn.common.monitoring.MonitoringProfiles.readProfileReference(stack);
        if (profileId != null) {
            Map<UUID, Delivery> deliveries = profileDeliveries.computeIfAbsent(player, ignored -> new HashMap<>());
            if (deliveries.size() >= 32 && !deliveries.containsKey(request.terminalId)) deliveries.clear();
            Delivery delivery = new Delivery(profileId, request.sequence, request.rawHistory);
            deliveries.put(request.terminalId, delivery);
            if (authorizationChecks.size() >= 1024) authorizationChecks.removeFirst();
            authorizationChecks.addLast(new AuthorizationCheck(player, request.terminalId, delivery, serverTick + 20));
        }
        AUTHORIZATIONS.put(response, authorizations);
        if (request.action != 0) actionReplay.put(player, response);
        send(player, response);
    }

    private static void send(EntityPlayerMP player, PacketSyncPortableMonitor response) {
        cpw.mods.fml.common.network.simpleimpl.IMessage packet = response.rawHistory
            ? new PacketSyncPortableHistory(response)
            : response;
        if (lightweightControl(response)) {
            // Only tiny acknowledgements/revocations bypass telemetry debt, never history-bearing responses.
            com.miaokatze.gtswn.network.telemetry.TelemetryTransport.control(player, packet);
        } else if (response.result != 0) {
            com.miaokatze.gtswn.network.telemetry.TelemetryTransport.cancel(player, "portable:" + response.terminalId);
            ActionDelivery delivery = new ActionDelivery(response, player.playerNetServerHandler);
            INSTANCE.actionPending.put(player, delivery);
            INSTANCE.flushAction(player, delivery);
        } else com.miaokatze.gtswn.network.telemetry.TelemetryTransport
            .offer(player, "portable:" + response.terminalId, packet, () -> {
                ItemStack actual = find(player, response.terminalId);
                return authorizedResponse(player, actual, response);
            }, () -> {});
    }

    static boolean lightweightControl(PacketSyncPortableMonitor response) {
        return response.result != 0 && response.panels.isEmpty();
    }

    /** One retained FIFO result per connection; never coalesces action ACKs or repeats a mutation. */
    static final class ActionDelivery {

        final PacketSyncPortableMonitor response;
        final Object connection;
        boolean queued;

        ActionDelivery(PacketSyncPortableMonitor response, Object connection) {
            this.response = response;
            this.connection = connection;
        }

        void recordAdmission(com.miaokatze.gtswn.network.telemetry.TelemetryTransport.Admission admission) {
            queued = admission != com.miaokatze.gtswn.network.telemetry.TelemetryTransport.Admission.REJECTED;
        }
    }

    private void drainActions() {
        for (Map.Entry<EntityPlayerMP, ActionDelivery> entry : new ArrayList<>(actionPending.entrySet())) {
            EntityPlayerMP player = entry.getKey();
            if (player == null || player.playerNetServerHandler != entry.getValue().connection
                || !com.miaokatze.gtswn.network.telemetry.MonitorCapabilities.connected(player)) {
                actionPending.remove(player);
                continue;
            }
            flushAction(player, entry.getValue());
        }
    }

    private void flushAction(EntityPlayerMP player, ActionDelivery delivery) {
        ItemStack actual = find(player, delivery.response.terminalId);
        boolean authorized = authorizedResponse(player, actual, delivery.response);
        // Authorization may invalidate this exact delivery reentrantly.
        if (actionPending.get(player) != delivery) return;
        if (!authorized) {
            actionPending.remove(player);
            com.miaokatze.gtswn.network.telemetry.TelemetryTransport
                .cancel(player, "portable-action:" + delivery.response.terminalId);
            PacketSyncPortableMonitor denied = new PacketSyncPortableMonitor(
                delivery.response.terminalId,
                delivery.response.sequence,
                0);
            denied.result = 2;
            denied.rawHistory = delivery.response.rawHistory;
            send(player, denied);
            return;
        }
        if (delivery.queued) return;
        com.miaokatze.gtswn.network.telemetry.TelemetryTransport.Admission admission = com.miaokatze.gtswn.network.telemetry.TelemetryTransport
            .offerStatus(
                player,
                "portable-action:" + delivery.response.terminalId,
                delivery.response.rawHistory ? new PacketSyncPortableHistory(delivery.response) : delivery.response,
                () -> {
                    ItemStack held = find(player, delivery.response.terminalId);
                    return actionPending.get(player) == delivery && authorizedResponse(player, held, delivery.response);
                },
                () -> { if (actionPending.get(player) == delivery) actionPending.remove(player); });
        delivery.recordAdmission(admission);
    }

    /** A queued/replayed snapshot retains its original source authorization, never a newer terminal's authority. */
    private static boolean authorizedResponse(EntityPlayerMP player, ItemStack actual,
        PacketSyncPortableMonitor response) {
        if (actual == null || player.worldObj == null || MonitorBindings.revision(actual) != response.bindingRevision)
            return false;
        com.miaokatze.gtswn.common.monitoring.MonitoringProfiles profiles = com.miaokatze.gtswn.common.monitoring.MonitoringProfiles
            .get(player.worldObj);
        if (!profiles.canUsePortable(player.getUniqueID(), actual)) return false;
        List<PanelAuthorization> authorizations = AUTHORIZATIONS.get(response);
        if (authorizations == null) return false;
        for (PanelAuthorization authorization : authorizations) {
            MonitorBindings.Binding binding = authorization.binding;
            World world = DimensionManager.getWorld(binding.dimension);
            if (world == null || !world.blockExists(binding.x, binding.y, binding.z)) return false;
            TileEntity tile = world.getTileEntity(binding.x, binding.y, binding.z);
            if (!(tile instanceof TileEntityNetworkInfoPanel)) return false;
            TileEntityNetworkInfoPanel panel = (TileEntityNetworkInfoPanel) tile;
            if (!binding.panelId.equals(panel.getPortableMonitorId())) return false;
            UUID account = panel.getOwnerUUID() == null ? null
                : com.miaokatze.gtswn.common.panel.NetworkInfoDataStore.resolveAccount(panel.getOwnerUUID());
            if (!sameEUAuthorization(
                authorization.account,
                authorization.euAllowed,
                account,
                profiles.canReadPortableEU(player.getUniqueID(), actual, account))) return false;
        }
        return true;
    }

    static boolean sameEUAuthorization(UUID expected, boolean allowed, UUID current, boolean currentlyAllowed) {
        return java.util.Objects.equals(expected, current) && allowed == currentlyAllowed;
    }

    private static final class PanelAuthorization {

        final MonitorBindings.Binding binding;
        final UUID account;
        final boolean euAllowed;

        PanelAuthorization(MonitorBindings.Binding binding, UUID account, boolean euAllowed) {
            this.binding = binding;
            this.account = account;
            this.euAllowed = euAllowed;
        }
    }

    static int selectedIndex(PacketRequestPortableMonitor request, List<MonitorBindings.Binding> bindings) {
        if (request.selected < 0) return -1;
        if (!request.selectedPanel.equals(new UUID(0, 0))) {
            for (int i = 0; i < bindings.size(); i++)
                if (bindings.get(i).panelId.equals(request.selectedPanel)) return i;
            return -1;
        }
        return Math.min(request.selected, bindings.size() - 1);
    }

    /** Only an acknowledged removal of the selected screen may select its remaining neighbour. */
    static int selectedIndex(PacketRequestPortableMonitor request, List<MonitorBindings.Binding> bindings,
        boolean owner, int result) {
        int selected = selectedIndex(request, bindings);
        if (selected < 0 && request.selected >= 0
            && owner
            && result == 1
            && request.action == 1
            && request.selectedPanel.equals(request.targetPanel)
            && !bindings.isEmpty()) return Math.min(request.selected, bindings.size() - 1);
        return selected;
    }

    private static ItemStack find(EntityPlayerMP player, UUID id) {
        ItemStack held = player.getHeldItem();
        if (id.equals(MonitorBindings.id(held))) return held;
        try {
            IInventory baubles = BaublesApi.getBaubles(player);
            if (baubles != null) for (int i = 0; i < baubles.getSizeInventory(); i++) {
                ItemStack stack = baubles.getStackInSlot(i);
                if (id.equals(MonitorBindings.id(stack))) return stack;
            }
        } catch (NoClassDefFoundError ignored) {}
        for (ItemStack stack : player.inventory.mainInventory) if (id.equals(MonitorBindings.id(stack))) return stack;
        return null;
    }

    private static void fill(PacketSyncPortableMonitor.Panel data, TileEntityNetworkInfoPanel panel, boolean detail,
        Set<String> requestedPins, boolean charts, long knownRenderVersion, boolean reuseCharts, boolean rawHistory,
        long knownConfigVersion, int knownFields, boolean euAllowed) {
        data.detail = detail;
        fillSummary(data, panel);
        fillEU(data, panel, euAllowed && (detail || requestedPins.contains("eu")));
        AEMonitorDataSet set = AEMonitorDataStore.get(panel.getWorldObj())
            .getIfPresent(panel.getAEMonitorDataKey());
        String chartKey;
        long rowsStarted = PerformanceAudit.startSlice();
        try {
            Map<String, PacketSyncPortableMonitor.Row> keys = new HashMap<>();
            addItem(data, keys, set, panel.getChartItem(), detail, requestedPins, false);
            addFluid(data, keys, set, panel.getChartFluid(), detail, requestedPins, false);
            for (ItemStack item : panel.getMonitoredItems())
                addItem(data, keys, set, item, detail, requestedPins, true);
            for (FluidStack fluid : panel.getMonitoredFluids())
                addFluid(data, keys, set, fluid, detail, requestedPins, true);
            chartKey = panel.getChartItem() != null ? TileEntityNetworkInfoPanel.getAEKey(panel.getChartItem())
                : panel.getChartFluid() != null ? TileEntityNetworkInfoPanel.getAEKey(panel.getChartFluid()) : null;
            data.chartKey = chartKey == null ? "" : chartKey;
            data.aeWindow = aeWindow(set, chartKey, panel.getAETrackingWindow());
            if (requestedPins.contains(AE_GRAPH) || requestedPins.contains(PortableMonitorPins.AE_TITLE)
                || requestedPins.contains(PortableMonitorPins.AE_PLOT)) {
                addItem(data, keys, set, panel.getChartItem(), true, requestedPins, false);
                addFluid(data, keys, set, panel.getChartFluid(), true, requestedPins, false);
            }
        } finally {
            PerformanceAudit.endSlice("gtswn.monitor.portableRows", rowsStarted);
        }
        boolean euGraph = euAllowed && needsEUChart(detail, requestedPins, charts);
        boolean aeGraph = needsAEChart(detail, requestedPins);
        if (euGraph || aeGraph) {
            long historyStarted = PerformanceAudit.startSlice();
            try {
                RenderCache cache = renderCache(panel, set, chartKey, euAllowed);
                if (rawHistory) {
                    data.historyFields = (euGraph ? 1 : 0) | (aeGraph ? 2 : 0);
                    RenderCache base = knownFields == data.historyFields ? historyBases(euAllowed).get(panel)
                        .get(knownRenderVersion) : null;
                    if (base != null && base.configVersion != knownConfigVersion) base = null;
                    data.renderVersion = cache.version;
                    data.configVersion = cache.configVersion;
                    data.historyPatch = PortableHistoryPatch.between(base, cache, euGraph, aeGraph);
                } else publishRender(data, cache, euGraph, aeGraph, knownRenderVersion, reuseCharts);
            } finally {
                PerformanceAudit.endSlice("gtswn.monitor.portableHistory", historyStarted);
            }
        }
    }

    /** EU scalar projection has the same source permission as raw and normalized histories. */
    static void fillEU(PacketSyncPortableMonitor.Panel data, TileEntityNetworkInfoPanel panel, boolean allowed) {
        if (!allowed) return;
        BigInteger energy = panel.getCachedEu();
        String exactEnergy = energy.toString();
        data.currentEnergy = exactEnergy.length() <= 4096 ? exactEnergy : "";
        PacketSyncPortableMonitor.Row eu = new PacketSyncPortableMonitor.Row();
        eu.key = "eu";
        eu.name = "EU";
        eu.amount = exactEnergy;
        if (eu.amount.length() > 512) eu.amount = com.miaokatze.gtswn.common.util.FormatUtil.formatScientific(energy);
        List<NetworkInfoSample> samples = panel.getCachedSamples();
        if (!samples.isEmpty()) {
            NetworkInfoSample newest = samples.get(samples.size() - 1);
            data.sampleTime = newest.timeMs;
            eu.sampleTime = newest.timeMs;
            eu.sampleTick = newest.tick;
            eu.rate = newest.eut;
            if (samples.size() > 1) {
                NetworkInfoSample first = samples.get(0);
                long ticks = newest.tick - first.tick;
                if (ticks > 0) eu.average = new BigDecimal(newest.eu.subtract(first.eu))
                    .divide(BigDecimal.valueOf(ticks), MathContext.DECIMAL64)
                    .doubleValue();
            }
        }
        eu.rate = panel.getCachedEut();
        data.rows.add(eu);
    }

    /** Real loaded-screen state without reading rows, histories, stores or render caches. */
    static void fillSummary(PacketSyncPortableMonitor.Panel data, TileEntityNetworkInfoPanel panel) {
        data.ownerName = panel.getOwnerName();
        data.window = panel.getWindowName();
        data.aeWindow = WindowLabel.formatSpan(0L);
        data.displayMode = panel.getDisplayMode();
        data.palette = panel.getTrendLinePalette();
        data.tab = panel.getCurrentTab();
        data.aeConnected = panel.isAEConnected();
    }

    public static boolean needsEUChart(boolean detail, Set<String> pins, boolean legacyCharts) {
        return detail || pins.contains(EU_GRAPH) || pins.contains(PortableMonitorPins.EU_PLOT);
    }

    static String aeWindow(AEMonitorDataSet set, String key, int window) {
        return WindowLabel.formatSpan(set == null || key == null ? 0L : set.spanTicks(key, window));
    }

    public static boolean needsAEChart(boolean detail, Set<String> pins) {
        return detail || pins.contains(AE_GRAPH) || pins.contains(PortableMonitorPins.AE_PLOT);
    }

    static RenderCache renderCache(TileEntityNetworkInfoPanel panel, AEMonitorDataSet set, String chartKey) {
        return renderCache(panel, set, chartKey, true);
    }

    /** Distinct revisions/baselines prevent an AE-only projection from reusing previously authorized EU data. */
    static RenderCache renderCache(TileEntityNetworkInfoPanel panel, AEMonitorDataSet set, String chartKey,
        boolean euAllowed) {
        Map<TileEntityNetworkInfoPanel, RenderCache> caches = euAllowed ? RENDER_CACHE : AE_RENDER_CACHE;
        net.minecraft.nbt.NBTTagCompound config = panel.getPortableRenderConfig();
        if (!euAllowed) {
            config = (net.minecraft.nbt.NBTTagCompound) config.copy();
            for (String key : new String[] { "showBriefEnergy", "showBriefStatus", "showChartEnergy", "showChartStatus",
                "portableCold", "portableLongSilent" }) config.setBoolean(key, false);
        }
        List<NetworkInfoSample> eu = euAllowed ? tail(panel.getCachedSamples()) : java.util.Collections.emptyList();
        List<AEMonitorSample> ae = set == null || chartKey == null ? java.util.Collections.emptyList()
            : tail(set.query(chartKey, panel.getAETrackingWindow()));
        String key = chartKey == null ? "" : chartKey;
        UUID account = !euAllowed || panel.getOwnerUUID() == null ? null
            : com.miaokatze.gtswn.common.panel.NetworkInfoDataStore.resolveAccount(panel.getOwnerUUID());
        String euSource = account == null ? "" : account.toString();
        if (panel.getWorldObj() != null && account != null)
            euSource = new com.miaokatze.gtswn.common.monitoring.SourceKey(
                com.miaokatze.gtswn.common.monitoring.SourceKey.Kind.EU,
                com.miaokatze.gtswn.common.monitoring.MonitoringProfiles.get(panel.getWorldObj())
                    .epoch(),
                euSource,
                1).toString();
        com.miaokatze.gtswn.common.monitoring.SourceKey aeIdentity = panel.getAEMonitorSourceKey();
        String aeSource = aeIdentity == null ? "" : aeIdentity.toString();
        RenderCache old = caches.get(panel);
        // Compare the actual selected window, not a hash or the newest sample of a different window.
        // Time and interior samples matter even when the normalized chart shape is unchanged.
        if (old != null && old.render.config.equals(config)
            && old.render.chartKey.equals(key)
            && old.render.euSource.equals(euSource)
            && old.render.aeSource.equals(aeSource)
            && PortablePanelRenderData.sameEU(old.eu, eu)
            && PortablePanelRenderData.sameAE(old.ae, ae)) return old;
        RenderCache cache = new RenderCache();
        cache.version = nextVersion(nextRenderVersion);
        nextRenderVersion = cache.version;
        cache.configVersion = old != null && old.render.config.equals(config) ? old.configVersion : cache.version;
        cache.eu = new ArrayList<>(eu);
        cache.ae = new ArrayList<>(ae);
        cache.render.config = (net.minecraft.nbt.NBTTagCompound) config.copy();
        cache.render.chartKey = key;
        cache.render.euSource = euSource;
        cache.render.aeSource = aeSource;
        String currentEnergy = euAllowed ? panel.getCachedEu()
            .toString() : "";
        cache.render.currentEnergy = currentEnergy.length() <= 4096 ? currentEnergy : "";
        for (NetworkInfoSample sample : eu) {
            if (sample.eu.toString()
                .length() <= 512) cache.render.eu.add(sample);
        }
        for (AEMonitorSample sample : ae) cache.render.ae.add(sample);
        caches.put(panel, cache);
        java.util.LinkedHashMap<Long, RenderCache> bases = historyBases(euAllowed)
            .computeIfAbsent(panel, ignored -> new java.util.LinkedHashMap<>());
        bases.put(cache.version, cache);
        while (bases.size() > 9) bases.remove(
            bases.keySet()
                .iterator()
                .next());
        return cache;
    }

    private static Map<TileEntityNetworkInfoPanel, java.util.LinkedHashMap<Long, RenderCache>> historyBases(
        boolean euAllowed) {
        return euAllowed ? HISTORY_BASES : AE_HISTORY_BASES;
    }

    private static <T> List<T> tail(List<T> values) {
        return values.subList(Math.max(0, values.size() - PacketSyncPortableMonitor.MAX_SAMPLES), values.size());
    }

    static long nextVersion(long previous) {
        if (previous < 0 || previous == Long.MAX_VALUE)
            throw new IllegalStateException("Portable render revision exhausted");
        return previous + 1;
    }

    static void publishRender(PacketSyncPortableMonitor.Panel data, RenderCache cache, boolean euGraph, boolean aeGraph,
        long knownRenderVersion, boolean reuseCharts) {
        data.renderVersion = cache.version;
        data.chartsUnchanged = reuseCharts && data.detail
            && knownRenderVersion > 0
            && knownRenderVersion == cache.version;
        if (data.chartsUnchanged) return;
        if (euGraph) {
            if (cache.euChart == null) {
                List<BigDecimal> energy = new ArrayList<>(), power = new ArrayList<>();
                for (NetworkInfoSample sample : cache.eu) {
                    energy.add(new BigDecimal(sample.eu));
                    power.add(BigDecimal.valueOf(Double.isFinite(sample.eut) ? sample.eut : 0));
                }
                cache.euChart = normalize(energy);
                cache.euRateChart = normalize(power);
            }
            data.euChart = cache.euChart.clone();
            data.euRateChart = cache.euRateChart.clone();
        }
        if (aeGraph) {
            if (cache.aeChart == null) {
                List<BigDecimal> amounts = new ArrayList<>(), rates = new ArrayList<>();
                for (AEMonitorSample sample : cache.ae) {
                    amounts.add(BigDecimal.valueOf(sample.amount));
                    rates.add(BigDecimal.valueOf(Double.isFinite(sample.rate) ? sample.rate : 0));
                }
                cache.aeChart = normalize(amounts);
                cache.aeRateChart = normalize(rates);
            }
            data.aeChart = cache.aeChart.clone();
            data.aeRateChart = cache.aeRateChart.clone();
        }
        if (data.detail && knownRenderVersion != cache.version) data.render = cache.render.copy();
    }

    static final class RenderCache {

        long version, configVersion;
        List<NetworkInfoSample> eu;
        List<AEMonitorSample> ae;
        final PortablePanelRenderData render = new PortablePanelRenderData();
        double[] euChart, euRateChart, aeChart, aeRateChart;
    }

    private static void addItem(PacketSyncPortableMonitor.Panel data, Map<String, PacketSyncPortableMonitor.Row> keys,
        AEMonitorDataSet set, ItemStack item, boolean detail, Set<String> pins, boolean monitored) {
        if (item == null) return;
        String key = TileEntityNetworkInfoPanel.getAEKey(item);
        if (detail || pins.contains(key)) {
            PacketSyncPortableMonitor.Row row = addRow(data, keys, set, key, 1, monitored);
            if (row != null) {
                row.name = item.getDisplayName();
                row.icon = PortableMonitorIcon.cached(item);
            }
        }
    }

    private static void addFluid(PacketSyncPortableMonitor.Panel data, Map<String, PacketSyncPortableMonitor.Row> keys,
        AEMonitorDataSet set, FluidStack fluid, boolean detail, Set<String> pins, boolean monitored) {
        if (fluid == null) return;
        String key = TileEntityNetworkInfoPanel.getAEKey(fluid);
        if (detail || pins.contains(key)) {
            PacketSyncPortableMonitor.Row row = addRow(data, keys, set, key, 2, monitored);
            if (row != null) {
                row.name = fluid.getLocalizedName();
                row.icon = PortableMonitorIcon.cached(fluid);
            }
        }
    }

    private static PacketSyncPortableMonitor.Row addRow(PacketSyncPortableMonitor.Panel data,
        Map<String, PacketSyncPortableMonitor.Row> keys, AEMonitorDataSet set, String key, int kind,
        boolean monitored) {
        PacketSyncPortableMonitor.Row existing = keys.get(key);
        if (existing != null) {
            existing.monitored |= monitored;
            return null;
        }
        if (data.rows.size() >= PacketSyncPortableMonitor.MAX_ROWS) return null;
        PacketSyncPortableMonitor.Row row = new PacketSyncPortableMonitor.Row();
        row.key = key;
        row.kind = kind;
        row.monitored = monitored;
        AEMonitorSample latest = set == null ? null : set.newest(key);
        row.amount = latest == null ? "..." : Long.toString(latest.amount);
        row.rate = latest == null ? 0 : latest.rate;
        row.sampleTime = latest == null ? 0 : latest.timeMs;
        row.sampleTick = latest == null ? 0 : latest.tick;
        row.average = set == null ? 0 : set.averageRate(key);
        data.rows.add(row);
        keys.put(key, row);
        return row;
    }

    /** Normalize before conversion to double so arbitrary-size EU does not overflow charts. */
    static double[] normalize(List<BigDecimal> values) {
        int count = Math.min(PacketSyncPortableMonitor.MAX_SAMPLES, values.size());
        double[] normalized = new double[count];
        if (count == 0) return normalized;
        List<BigDecimal> tail = values.subList(values.size() - count, values.size());
        BigDecimal min = tail.get(0), max = min;
        for (BigDecimal value : tail) {
            min = min.min(value);
            max = max.max(value);
        }
        BigDecimal range = max.subtract(min);
        for (int i = 0; i < count; i++) normalized[i] = range.signum() == 0 ? .5
            : tail.get(i)
                .subtract(min)
                .divide(range, MathContext.DECIMAL64)
                .doubleValue();
        return normalized;
    }

    private Metadata metadataFor(EntityPlayerMP player, UUID panel, byte[] identity) {
        Map<UUID, Metadata> dictionaries = metadata.computeIfAbsent(player, ignored -> new HashMap<>());
        Metadata previous = dictionaries.get(panel);
        if (previous != null && java.util.Arrays.equals(identity, previous.identity)) return previous;
        long playerBytes = 0;
        for (Metadata value : dictionaries.values()) playerBytes += value.identity.length;
        if (playerBytes + identity.length - (previous == null ? 0 : previous.identity.length) > 2 * 1024 * 1024
            || dictionaries.size() >= 32 && previous == null) {
            metadataBytes -= playerBytes;
            dictionaries.clear();
            previous = null;
        }
        if (metadataBytes + identity.length - (previous == null ? 0 : previous.identity.length) > 16 * 1024 * 1024) {
            metadata.clear();
            metadataBytes = 0;
            previous = null;
            dictionaries = new HashMap<>();
            metadata.put(player, dictionaries);
        }
        metadataBytes += identity.length - (previous == null ? 0 : previous.identity.length);
        Metadata next = new Metadata(nextMetadataVersion = nextVersion(nextMetadataVersion), identity);
        dictionaries.put(panel, next);
        return next;
    }

    @SubscribeEvent
    public void logout(cpw.mods.fml.common.gameevent.PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING.remove(event.player.getUniqueID());
        nextAllowed.remove(event.player);
        actionReplay.remove(event.player);
        actionPending.remove(event.player);
        profileDeliveries.remove(event.player);
        Map<UUID, Metadata> removed = metadata.remove(event.player);
        if (removed != null) for (Metadata value : removed.values()) metadataBytes -= value.identity.length;
    }

    private static final class Metadata {

        final long version;
        final byte[] identity;

        Metadata(long version, byte[] identity) {
            this.version = version;
            this.identity = identity;
        }
    }

    private static final class Request {

        final EntityPlayerMP player;
        final PacketRequestPortableMonitor message;

        Request(EntityPlayerMP player, PacketRequestPortableMonitor message) {
            this.player = player;
            this.message = message;
        }
    }
}
