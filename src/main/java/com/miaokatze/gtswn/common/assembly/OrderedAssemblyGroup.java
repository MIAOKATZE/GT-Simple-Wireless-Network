// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.assembly;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagLong;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblyAdapter;
import com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblyBinding;
import com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblyGeometry;
import com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblySession;
import com.miaokatze.gtswn.common.assembly.pattern.AssemblyRecipeMatch;
import com.miaokatze.gtswn.common.assembly.pattern.OrderedPatternLayout;
import com.miaokatze.gtswn.common.assembly.pattern.PatternValidationException;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import appeng.api.config.Actionable;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.networking.security.MachineSource;
import appeng.me.GridAccessException;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.GTRecipe.RecipeAssemblyLine;
import gregtech.common.tileentities.machines.multi.MTEAssemblyLine;

/** One active processing pattern. Physical members own all consumable resources; this object owns only facts. */
public final class OrderedAssemblyGroup implements NativeAssemblyBinding {

    public enum Stage {
        IDLE,
        STAGED,
        RUNNING,
        LOCAL_FINISHED,
        NATIVE_ABORTED,
        REFUNDING,
        QUARANTINED
    }

    private static final long PERIODIC_RECHECK_TICKS = 100L;
    private static final long UNVERIFIED_TOPOLOGY_RECHECK_TICKS = 40L;

    private NativeAssemblySession session;
    private boolean nativeBound;
    private MatrixAssemblyMember master;
    private final List<MatrixAssemblyMember> items;
    private final List<MatrixAssemblyMember> fluids;
    private List<MatrixAssemblyMember> members;
    private Set<MatrixAssemblyMember> memberSet = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean mirrorGroup;
    private final List<UUID> memberIds = new ArrayList<>();
    private int[][] memberPositions;
    private final int memberDimension;
    private UUID controllerId;
    private int controllerDimension, controllerX, controllerY, controllerZ;
    private com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing alignment;
    private Stage stage = Stage.IDLE;
    private boolean verified;
    private long epoch = 1;
    private UUID batch;
    private String recipeKey = "";
    private int patternSlot = -1;
    // Immutable pattern definitions only, never stock/amount snapshots. Existing schema-2 records
    // rebuild this transient cache from their locked pattern slot after reload.
    private OrderedPatternLayout acceptedLayout;
    private UUID acceptedLayoutBatch;
    private ItemStack acceptedPattern;
    private String reason = "unverified";
    private boolean refunding;
    private long nativeSequence;
    private boolean genericInput;
    private final Set<MTEMultiBlockBase> controllerClaims = java.util.Collections
        .newSetFromMap(new IdentityHashMap<>());
    private MTEMultiBlockBase inputController;
    private int[] machinePosition;
    private UUID networkOrigin;
    private int externalConnections;
    private MatrixAssemblyMember networkEntry;
    private String networkReason = "no_external_connection";
    private long networkCheckedTick = Long.MIN_VALUE;
    private boolean networkDirty = true;
    private NBTTagCompound quarantinedLedger;
    private boolean recoverableLedger;
    private String restoreFaultDetail = "";
    private int[] diagnosticItemTable = new int[0];
    private int[] diagnosticFluidTable = new int[0];
    private long[] diagnosticItemConsumed = new long[0];
    private long[] diagnosticFluidConsumed = new long[0];
    private boolean diagnosticConsumptionObserved;
    private OrderedAssemblyGroup mirrorSource;
    private Map<MatrixAssemblyMember, MatrixAssemblyMember> mirrorMembers;
    private String mirrorReason = "mirror_unbound";
    private final Map<String, NBTTagCompound> sharedRuns = new HashMap<>();
    private String sharedFailure = "";
    private OrderedAssemblyGroup nativeOwner;
    private UUID nativeBatch;
    private final Set<OrderedAssemblyGroup> mirrorConsumers = java.util.Collections
        .newSetFromMap(new IdentityHashMap<>());
    private long mirrorCheckedTick = Long.MIN_VALUE;
    private long mirrorSourceEpoch;
    private long mirrorTopologyRevision = Long.MIN_VALUE;
    private long mirrorSourceTopologyRevision = Long.MIN_VALUE;
    private long topologyCheckedTick = Long.MIN_VALUE;
    private boolean topologyCheckResult;
    private boolean topologyDirty = true;
    private final java.util.concurrent.atomic.AtomicLong topologyRevision = new java.util.concurrent.atomic.AtomicLong();
    private long topologyCheckedRevision = Long.MIN_VALUE;

    private OrderedAssemblyGroup(List<MatrixAssemblyMember> items, List<MatrixAssemblyMember> fluids,
        MatrixAssemblyMember master, NBTTagCompound ledger) {
        this.master = master;
        this.items = ledgerOrder(items, ledger);
        this.fluids = ledgerOrder(fluids, ledger);
        memberDimension = master.getBaseMetaTileEntity()
            .getWorld().provider.dimensionId;
        rememberMembers();
        restore(ledger);
    }

    /** Only a bounded local component is inspected; clean verified groups only run a low-frequency fallback. */
    public static void topologyTick(MatrixAssemblyMember caller, long tick) {
        OrderedAssemblyGroup group = caller.matrixPort()
            .group();
        if (group != null) {
            if (group.verified) {
                if (group.master() != caller) return;
                long interval = group.topologyDirty ? 20L : PERIODIC_RECHECK_TICKS;
                if (tick % interval != 0) return;
            } else {
                if (group.master() != caller && !group.topologyDirty) return;
                long interval = group.topologyDirty ? 20L : UNVERIFIED_TOPOLOGY_RECHECK_TICKS;
                if (tick % interval != 0) return;
            }
        } else if (tick % UNVERIFIED_TOPOLOGY_RECHECK_TICKS != 0) {
            return;
        }
        refreshTopology(caller);
    }

    public static void refreshTopology(MatrixAssemblyMember caller) {
        OrderedAssemblyGroup callerGroup = caller.matrixPort()
            .group();
        boolean callerWasClean = callerGroup != null && callerGroup.verified && !callerGroup.topologyDirty;
        if (callerGroup != null) callerGroup.topologyChanged();
        IGregTechTileEntity origin = caller.getBaseMetaTileEntity();
        if (origin == null || origin.getWorld() == null || origin.isClientSide() || !isPresent(caller)) return;
        List<MatrixAssemblyMember> found = new ArrayList<>();
        found.add(caller);
        for (int i = 0; i < found.size() && found.size() <= 20; i++) {
            IGregTechTileEntity tile = found.get(i)
                .getBaseMetaTileEntity();
            for (ForgeDirection face : ForgeDirection.VALID_DIRECTIONS) {
                MatrixAssemblyMember neighbour = neighbour(tile, face);
                if (neighbour != null && !found.contains(neighbour)) found.add(neighbour);
            }
        }
        Set<OrderedAssemblyGroup> previous = new HashSet<>();
        for (MatrixAssemblyMember member : found) {
            OrderedAssemblyGroup group = member.matrixPort()
                .group();
            if (group != null) previous.add(group);
        }
        boolean singleCleanGroup = previous.size() == 1 && previous.contains(callerGroup) && callerWasClean;
        for (OrderedAssemblyGroup group : previous) group.topologyChanged();
        List<MatrixAssemblyMember> items = new ArrayList<>();
        List<MatrixAssemblyMember> fluids = new ArrayList<>();
        for (MatrixAssemblyMember member : found) (member.matrixFluid() ? fluids : items).add(member);
        Comparator<MatrixAssemblyMember> order = Comparator
            .comparingInt(
                (MatrixAssemblyMember member) -> member.getBaseMetaTileEntity()
                    .getXCoord())
            .thenComparingInt(
                member -> member.getBaseMetaTileEntity()
                    .getYCoord())
            .thenComparingInt(
                member -> member.getBaseMetaTileEntity()
                    .getZCoord());
        items.sort(order);
        fluids.sort(order);
        String topologyFault = topologyFault(items, fluids);
        if (found.size() > 20 || !topologyFault.isEmpty()) {
            for (OrderedAssemblyGroup group : previous)
                group.invalidate(topologyFault.isEmpty() ? "topology_changed" : topologyFault);
            return;
        }
        if (previous.size() == 1) {
            OrderedAssemblyGroup group = previous.iterator()
                .next();
            if (group.samePersistentMembers(items, fluids)) {
                boolean reloaded = !group.memberSet.containsAll(found);
                if (reloaded) group.replaceReloadedMembers(found);
                boolean wasVerified = group.verified;
                group.verified = !reloaded && wasVerified && group.verifyScannedTopology() || group.checkTopology();
                if (group.verified && group.stage == Stage.IDLE) group.reason = "";
                if (reloaded || !wasVerified || !group.verified || !singleCleanGroup) {
                    group.updateConnections();
                    group.networkChanged();
                }
                group.refreshNetwork();
                if (group.verified) group.topologyDirty = false;
                if (wasVerified != group.verified) {
                    group.dirty();
                    group.master.matrixPort()
                        .changed();
                }
                return;
            }
        }
        MatrixAssemblyMember master = null;
        NBTTagCompound ledger = null;
        for (MatrixAssemblyMember member : found) if (member.matrixMirror()) {
            if (master != null) {
                for (OrderedAssemblyGroup old : previous) old.invalidate("mirror_multiple_anchors");
                return;
            }
            master = member;
        }
        for (MatrixAssemblyMember member : found) {
            MatrixAssemblyPort port = member.matrixPort();
            OrderedAssemblyGroup old = port.group();
            // A mover can place the master several ticks before the last member. Binding the first
            // fragment consumed restoredLedger, but its original record is still held in quarantine.
            NBTTagCompound saved = old == null ? port.restoredLedger()
                : old.master == member && !old.recoverableLedger ? old.quarantinedLedger : null;
            if (hasPatterns(member) || saved != null) {
                if (master != null && master != member) {
                    for (OrderedAssemblyGroup group : previous) group.invalidate("controller_conflict");
                    return;
                }
                master = member;
                ledger = saved;
            }
        }
        // Never fold a live batch into a different group. The only exceptions are fragments of the
        // same complete saved group: the waiting master and unclaimed stock that arrived before it.
        boolean rejoining = false;
        for (OrderedAssemblyGroup old : previous) {
            if (old.stage == Stage.IDLE && old.allEmpty() && !old.hasUnloadedMember(origin.getWorld())) continue;
            boolean waitingMaster = old.stage == Stage.QUARANTINED && old.quarantinedLedger == ledger;
            boolean unclaimed = old.stage == Stage.IDLE && old.batch == null && old.master != master && !old.isMirror();
            if (ledger == null || !found.containsAll(old.members) || !(waitingMaster || unclaimed)) {
                old.invalidate("topology_changed");
                return;
            }
            rejoining = true;
        }
        if (master == null && previous.size() == 1) {
            MatrixAssemblyMember incumbent = previous.iterator()
                .next()
                .master();
            if (found.contains(incumbent)) master = incumbent;
        }
        if (master == null) master = items.isEmpty() ? fluids.get(0) : items.get(0);
        for (OrderedAssemblyGroup old : previous)
            if (ledger == null && old.master() == master && old.members.size() == found.size())
                ledger = old.saveLedger();
        OrderedAssemblyGroup group = new OrderedAssemblyGroup(items, fluids, master, ledger);
        if (rejoining
            && (group.quarantinedLedger != null || group.stage == Stage.REFUNDING || !group.checkTopology())) {
            for (OrderedAssemblyGroup old : previous) old.invalidate("topology_changed");
            return;
        }
        for (OrderedAssemblyGroup old : previous) {
            old.invalidate("topology_changed");
            group.epoch = Math.max(group.epoch, old.epoch + 1);
        }
        for (MatrixAssemblyMember member : group.members) member.matrixPort()
            .bind(group);
        group.verified = group.checkTopology();
        if (group.verified && group.stage == Stage.IDLE) group.reason = "";
        group.updateConnections();
        group.refreshNetwork();
        if (group.verified) group.topologyDirty = false;
        if (ledger != null && group.quarantinedLedger == null && group.epoch != ledger.getLong("epoch")) group.dirty();
    }

    public static void structureChecked(MatrixAssemblyMember caller, NativeAssemblySession session, boolean formed) {
        refreshTopology(caller);
        OrderedAssemblyGroup group = caller.matrixPort()
            .group();
        if (group == null) return;
        if (!formed) {
            if (group.session == null && group.inputController == session.controller()) group.session = session;
            if (group.session == session) group.nativeBound = false;
            return;
        }
        group.bindNative(session);
    }

    /** The existing native structure callback supplies controller ownership, including unformed assembly lines. */
    public static void controllerChecked(MatrixAssemblyMember caller, MTEMultiBlockBase controller, boolean attached) {
        OrderedAssemblyGroup group = caller.matrixPort()
            .group();
        if (group == null) {
            refreshTopology(caller);
            group = caller.matrixPort()
                .group();
        }
        if (group == null) return;
        boolean changed = attached ? group.controllerClaims.add(controller) : group.controllerClaims.remove(controller);
        group.refreshController();
        if (changed) group.dirty();
    }

    private void refreshController() {
        // Controller attachment is optional diagnostic information, never a storage permit.
        controllerClaims.removeIf(controller -> !NativeAssemblyAdapter.isLive(controller));
        inputController = controllerClaims.size() == 1 ? controllerClaims.iterator()
            .next() : null;
        if (inputController != null) {
            IGregTechTileEntity tile = inputController.getBaseMetaTileEntity();
            machinePosition = new int[] { tile.getWorld().provider.dimensionId, tile.getXCoord(), tile.getYCoord(),
                tile.getZCoord(), tile.getMetaTileID() };
        } else machinePosition = null;
    }

    private void bindNative(NativeAssemblySession next) {
        if (!verified) {
            nativeBound = false;
            return;
        }
        // This optional binding only arranges this controller's inputs. It cannot reject the storage group.
        String previousReason = reason;
        nativeBound = false;
        if (nativeLayoutMatches(next)) {
            session = next;
            nativeBound = true;
            alignment = next.controller()
                .getExtendedFacing();
        }
        reason = previousReason;
    }

    private boolean nativeLayoutMatches(NativeAssemblySession next) {
        MTEAssemblyLine controller = next.controller();
        if (controller == null || !NativeAssemblyAdapter.isLive(controller)
            || controller.mInputBusses.size() != items.size()
            || !controller.mInputBusses.containsAll(items)
            || controller.mInputHatches.size() != fluids.size()
            || !controller.mInputHatches.containsAll(fluids)) return false;
        if (!checkNativeLayout(controller.getExtendedFacing())) return false;
        orderNativeInputs(controller);
        return true;
    }

    private void rememberMembers() {
        topologyChanged();
        // Updating AE connection sides can synchronously rebuild crafting and reorder the ME intake here.
        // Keep an in-progress traversal of the same physical members stable while publishing the new order.
        List<MatrixAssemblyMember> nextMembers = new ArrayList<>(items);
        nextMembers.addAll(fluids);
        members = nextMembers;
        Set<MatrixAssemblyMember> nextMemberSet = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        boolean hasMirror = false;
        memberIds.clear();
        for (MatrixAssemblyMember member : members) {
            nextMemberSet.add(member);
            if (member.matrixMirror()) hasMirror = true;
            memberIds.add(member.orderedMemberId());
        }
        memberSet = nextMemberSet;
        mirrorGroup = hasMirror;
        memberPositions = positions(members);
    }

    /** Reloaded instances may resume only the same UUIDs at the same positions; live duplicates never take over. */
    private boolean samePersistentMembers(List<MatrixAssemblyMember> nextItems, List<MatrixAssemblyMember> nextFluids) {
        if (nextItems.size() != items.size() || nextFluids.size() != fluids.size()) return false;
        for (int i = 0; i < members.size(); i++) {
            MatrixAssemblyMember before = members.get(i);
            MatrixAssemblyMember after = null;
            for (MatrixAssemblyMember candidate : before.matrixFluid() ? nextFluids : nextItems) if (memberIds.get(i)
                .equals(candidate.orderedMemberId())) {
                    after = candidate;
                    break;
                }
            if (after == null || before != after && isPresent(before)) return false;
            IGregTechTileEntity tile = after.getBaseMetaTileEntity();
            if (tile.getWorld().provider.dimensionId != memberDimension || memberPositions[i][0] != tile.getXCoord()
                || memberPositions[i][1] != tile.getYCoord()
                || memberPositions[i][2] != tile.getZCoord()) return false;
        }
        return true;
    }

    private void replaceReloadedMembers(List<MatrixAssemblyMember> found) {
        String previousReason = reason;
        invalidate("member_unloaded");
        for (int i = 0; i < members.size(); i++) {
            MatrixAssemblyMember before = members.get(i);
            for (MatrixAssemblyMember after : found) if (memberIds.get(i)
                .equals(after.orderedMemberId())) {
                    if (master == before) master = after;
                    if (i < items.size()) items.set(i, after);
                    else fluids.set(i - items.size(), after);
                    break;
                }
        }
        rememberMembers();
        for (MatrixAssemblyMember member : members) member.matrixPort()
            .bind(this);
        reason = previousReason;
    }

    public MatrixAssemblyMember master() {
        return master;
    }

    boolean isVerified() {
        return verified;
    }

    boolean canMemberSleep(MatrixAssemblyMember member) {
        if (!verified || topologyDirty || networkDirty) return false;
        if (member != master) return true;
        return (stage == Stage.IDLE || stage == Stage.STAGED) && !refunding;
    }

    private int wakeSuppressedDepth;

    boolean isWakeSuppressed() {
        return wakeSuppressedDepth > 0;
    }

    void wakeMaster() {
        if (wakeSuppressedDepth > 0) return;
        MatrixAssemblyPort port = master == null ? null : master.matrixPort();
        if (port != null) port.wake();
    }

    public boolean isMirror() {
        return mirrorGroup;
    }

    List<MatrixAssemblyMember> physicalMembers() {
        return members;
    }

    boolean topologyValid() {
        return verified && checkTopology();
    }

    boolean canChangeMirror() {
        if (!verified || stage != Stage.IDLE || !allEmpty()) return false;
        for (MatrixAssemblyMember member : members) if (hasPatterns(member)) return false;
        MatrixMirrorLink link = master.matrixPort()
            .mirrorLink();
        OrderedAssemblyGroup source = link == null ? null
            : link.source(
                master.getBaseMetaTileEntity()
                    .getWorld());
        // An unavailable old source may still own in-flight material. Keep its binding until it can be checked.
        return link == null || source != null && source.editable();
    }

    void mirrorChanged() {
        topologyChanged();
        mirrorSource = null;
        mirrorMembers = null;
        epoch++;
        for (MatrixAssemblyMember member : members) member.matrixPort()
            .refreshConnectionSides();
        dirty();
    }

    void memberChanged() {
        mirrorCheckedTick = Long.MIN_VALUE;
    }

    /** Geometry/identity changes invalidate read certificates; ordinary stock decrements do not. */
    void topologyChanged() {
        topologyRevision.incrementAndGet();
        topologyDirty = true;
        topologyCheckedTick = Long.MIN_VALUE;
        mirrorCheckedTick = Long.MIN_VALUE;
        invalidateMirrorConsumers();
        wakeMaster();
    }

    private void invalidateMirrorConsumers() {
        if (mirrorConsumers == null || mirrorConsumers.isEmpty()) return;
        for (OrderedAssemblyGroup consumer : mirrorConsumers) consumer.mirrorCheckedTick = Long.MIN_VALUE;
    }

    /** Public writes and native consumption recheck every physical member, even within the same tick. */
    boolean prepareMutationAccess() {
        topologyChanged();
        if (!verified || !checkTopology()) return false;
        if (isMirror()) {
            if (!refreshMirror()) return false;
            mirrorSource.topologyChanged();
            if (!mirrorSource.verified || !mirrorSource.checkTopology()) return false;
        }
        return permitsMachineWork();
    }

    public int[] mirrorSourcePosition() {
        MatrixMirrorLink link = master.matrixPort()
            .mirrorLink();
        return link == null ? null : link.address();
    }

    private boolean refreshMirror() {
        if (!isMirror()) return true;
        if (master.getBaseMetaTileEntity() == null || master.getBaseMetaTileEntity()
            .getWorld() == null) return false;
        long tick = master.getBaseMetaTileEntity()
            .getWorld()
            .getTotalWorldTime();
        if (mirrorCheckedTick != Long.MIN_VALUE && tick >= mirrorCheckedTick
            && tick - mirrorCheckedTick < PERIODIC_RECHECK_TICKS
            && verified
            && !topologyDirty
            && !networkDirty
            && topologyRevision.get() == mirrorTopologyRevision
            && mirrorSource != null
            && mirrorSource.verified
            && !mirrorSource.topologyDirty
            && !mirrorSource.networkDirty
            && mirrorSource.epoch == mirrorSourceEpoch
            && mirrorSource.topologyRevision.get() == mirrorSourceTopologyRevision
            && allMembersAlive()
            && isAlive(mirrorSource.master)) return true;
        mirrorMembers = null;
        mirrorSource = null;
        if (!verified || !checkTopology()) return false;
        refreshNetwork();
        if (externalConnections != 0) {
            mirrorReason = "mirror_external_connection";
            return false;
        }
        if (!allEmpty()) {
            mirrorReason = "mirror_local_materials";
            return false;
        }
        for (MatrixAssemblyMember member : members) if (hasPatterns(member)) {
            mirrorReason = "mirror_local_patterns";
            return false;
        }
        MatrixMirrorLink link = master.matrixPort()
            .mirrorLink();
        if (link == null) {
            mirrorReason = "mirror_unbound";
            return false;
        }
        OrderedAssemblyGroup source = link.source(
            master.getBaseMetaTileEntity()
                .getWorld());
        if (source == null || source == this) {
            mirrorReason = "mirror_source_unavailable";
            return false;
        }
        Map<MatrixAssemblyMember, MatrixAssemblyMember> mapping = link.mapping(source, this, master);
        if (mapping == null) {
            mirrorReason = "mirror_layout_mismatch";
            return false;
        }
        mirrorSource = source;
        mirrorMembers = mapping;
        if (source.mirrorConsumers.add(this)) source.dirty();
        source.refreshNetwork();
        // The intake's ME-origin ordering is the one recipe ordering at every destination.
        List<MatrixAssemblyMember> nextItems = mappedOrder(source.items, mapping);
        List<MatrixAssemblyMember> nextFluids = mappedOrder(source.fluids, mapping);
        if (!items.equals(nextItems) || !fluids.equals(nextFluids)) {
            items.clear();
            items.addAll(nextItems);
            fluids.clear();
            fluids.addAll(nextFluids);
            rememberMembers();
            if (nativeBound) orderNativeInputs();
            dirty();
        }
        mirrorReason = "";
        mirrorSourceEpoch = source.epoch;
        mirrorTopologyRevision = topologyRevision.get();
        mirrorSourceTopologyRevision = source.topologyRevision.get();
        mirrorCheckedTick = tick;
        return true;
    }

    private static List<MatrixAssemblyMember> mappedOrder(List<MatrixAssemblyMember> source,
        Map<MatrixAssemblyMember, MatrixAssemblyMember> mapping) {
        Map<MatrixAssemblyMember, MatrixAssemblyMember> reverse = new IdentityHashMap<>(mapping.size());
        for (Map.Entry<MatrixAssemblyMember, MatrixAssemblyMember> entry : mapping.entrySet())
            reverse.put(entry.getValue(), entry.getKey());
        List<MatrixAssemblyMember> result = new ArrayList<>(source.size());
        for (MatrixAssemblyMember original : source) {
            MatrixAssemblyMember mapped = reverse.get(original);
            if (mapped != null) result.add(mapped);
        }
        return result;
    }

    MatrixAssemblyMember materialMember(MatrixAssemblyMember member) {
        return isMirror() ? mirrorMembers == null ? null : mirrorMembers.get(member) : member;
    }

    public MatrixAssemblyMember diagnosticMaterialMember(MatrixAssemblyMember member) {
        if (isMirror() && !refreshMirror()) return member;
        return materialMember(member);
    }

    MatrixAssemblyMember patternOwner() {
        return isMirror() && refreshMirror() ? mirrorSource.master : master;
    }

    public int externalConnectionCount() {
        refreshNetwork();
        return externalConnections;
    }

    public int[] networkEntryPosition() {
        refreshNetwork();
        if (networkEntry == null) return null;
        IGregTechTileEntity tile = networkEntry.getBaseMetaTileEntity();
        return new int[] { tile.getWorld().provider.dimensionId, tile.getXCoord(), tile.getYCoord(), tile.getZCoord() };
    }

    private void refreshNetwork() {
        if (!isPresent(master)) {
            externalConnections = 0;
            networkEntry = null;
            networkReason = "member_unloaded";
            return;
        }
        long tick = master.getBaseMetaTileEntity()
            .getWorld()
            .getTotalWorldTime();
        if (!networkDirty && networkCheckedTick != Long.MIN_VALUE
            && tick >= networkCheckedTick
            && tick - networkCheckedTick < PERIODIC_RECHECK_TICKS) return;
        networkCheckedTick = tick;
        networkDirty = false;
        Set<IGridNode> nodes = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (MatrixAssemblyMember member : members) {
            if (!isPresent(member)) continue;
            IGridNode node = member.matrixPort()
                .node();
            if (node != null) nodes.add(node);
        }
        int count = 0;
        MatrixAssemblyMember entry = null;
        for (MatrixAssemblyMember member : members) {
            if (!isPresent(member)) continue;
            IGridNode node = member.matrixPort()
                .node();
            if (node == null) continue;
            for (IGridConnection connection : node.getConnections()) {
                if (!nodes.contains(connection.getOtherSide(node))) {
                    count++;
                    entry = member;
                }
            }
        }
        externalConnections = count;
        networkEntry = count == 1 ? entry : null;
        String fault = count == 0 ? "no_external_connection" : count > 1 ? "multiple_external_connections" : "";
        if (fault.isEmpty()) {
            UUID nextOrigin = entry.orderedMemberId();
            boolean pending = stage != Stage.IDLE || !allEmpty();
            if (pending && (networkOrigin == null || !networkOrigin.equals(nextOrigin))) {
                // An already staged current group can first see its entry after stock arrives. Adopt only if its
                // physical order is
                // already identical; otherwise refund can recover them without guessing a new recipe order.
                if (networkOrigin == null && orderedFrom(entry, items).equals(items)
                    && orderedFrom(entry, fluids).equals(fluids)) networkOrigin = nextOrigin;
                else fault = "entry_changed";
            } else if (!pending && !nextOrigin.equals(networkOrigin)) {
                List<MatrixAssemblyMember> nextItems = orderedFrom(entry, items);
                List<MatrixAssemblyMember> nextFluids = orderedFrom(entry, fluids);
                boolean orderChanged = !items.equals(nextItems) || !fluids.equals(nextFluids);
                items.clear();
                items.addAll(nextItems);
                fluids.clear();
                fluids.addAll(nextFluids);
                networkOrigin = nextOrigin;
                rememberMembers();
                if (orderChanged) epoch++;
                if (nativeBound) orderNativeInputs();
                dirty();
            }
            if (fault.isEmpty() && !master.matrixPort()
                .getProxy()
                .isActive()) fault = "network_offline";
        }
        if (!fault.equals(networkReason)) {
            networkReason = fault;
            dirty();
        }
    }

    private static List<MatrixAssemblyMember> orderedFrom(MatrixAssemblyMember origin,
        List<MatrixAssemblyMember> input) {
        IGregTechTileEntity start = origin.getBaseMetaTileEntity();
        List<MatrixAssemblyMember> result = new ArrayList<>(input);
        result.sort(Comparator.comparingLong((MatrixAssemblyMember member) -> {
            IGregTechTileEntity tile = member.getBaseMetaTileEntity();
            return Math.abs((long) tile.getXCoord() - start.getXCoord())
                + Math.abs((long) tile.getYCoord() - start.getYCoord())
                + Math.abs((long) tile.getZCoord() - start.getZCoord());
        })
            .thenComparingInt(
                member -> member.getBaseMetaTileEntity()
                    .getXCoord())
            .thenComparingInt(
                member -> member.getBaseMetaTileEntity()
                    .getYCoord())
            .thenComparingInt(
                member -> member.getBaseMetaTileEntity()
                    .getZCoord()));
        return result;
    }

    private void orderNativeInputs() {
        if (session == null) return;
        orderNativeInputs(session.controller());
    }

    private void orderNativeInputs(MTEAssemblyLine controller) {
        if (controller.mInputBusses.size() != items.size() || !controller.mInputBusses.containsAll(items)
            || controller.mInputHatches.size() != fluids.size()
            || !controller.mInputHatches.containsAll(fluids)) return;
        boolean ordered = true;
        for (int i = 0; i < items.size(); i++) ordered &= controller.mInputBusses.get(i) == items.get(i);
        for (int i = 0; i < fluids.size(); i++) ordered &= controller.mInputHatches.get(i) == fluids.get(i);
        if (ordered) return;
        controller.mInputBusses.clear();
        for (MatrixAssemblyMember member : items)
            controller.mInputBusses.add((gregtech.api.metatileentity.implementations.MTEHatchInputBus) member);
        controller.mInputHatches.clear();
        for (MatrixAssemblyMember member : fluids)
            controller.mInputHatches.add((gregtech.api.metatileentity.implementations.MTEHatchInput) member);
    }

    void networkChanged() {
        topologyChanged();
        networkDirty = true;
        mirrorCheckedTick = Long.MIN_VALUE;
    }

    private boolean hasActiveStorageState() {
        return verified && checkTopology()
            && !refunding
            && stage != Stage.QUARANTINED
            && stage != Stage.REFUNDING
            && stage != Stage.NATIVE_ABORTED;
    }

    /** Storage access is independent of every downstream machine and its research/progress. */
    public boolean permitsMachineWork() {
        return isMirror() ? hasActiveStorageState() && refreshMirror() && mirrorSource.supplyReady() : supplyReady();
    }

    boolean permitsOrdinaryInput() {
        if (!permitsMachineWork()) return false;
        OrderedAssemblyGroup owner = isMirror() ? mirrorSource : this;
        return owner.stage == Stage.STAGED && owner.sharedFailure.isEmpty();
    }

    private boolean supplyReady() {
        if (!hasActiveStorageState()) return false;
        refreshNetwork();
        return networkReason.isEmpty();
    }

    public List<MatrixAssemblyMember> itemMembers() {
        return java.util.Collections.unmodifiableList(items);
    }

    public List<MatrixAssemblyMember> fluidMembers() {
        return java.util.Collections.unmodifiableList(fluids);
    }

    public Stage stage() {
        return isMirror() && refreshMirror() ? mirrorSource.stage : stage;
    }

    public String reason() {
        if (!verified) return reason;
        if (isMirror()) return refreshMirror() ? mirrorSource.reason() : mirrorReason;
        refreshNetwork();
        return networkReason.isEmpty() ? reason : networkReason;
    }

    public String faultDetail() {
        for (MatrixAssemblyMember member : members) {
            if (member.matrixPort()
                .quarantined()
                && !member.matrixPort()
                    .faultDetail()
                    .isEmpty())
                return member.matrixPort()
                    .faultDetail();
        }
        if (isMirror() && refreshMirror()) {
            String sourceDetail = mirrorSource.faultDetail();
            if (!sourceDetail.isEmpty()) return sourceDetail;
        }
        return restoreFaultDetail;
    }

    public String recipeKey() {
        return isMirror() && refreshMirror() ? mirrorSource.recipeKey : recipeKey;
    }

    public long epoch() {
        return epoch;
    }

    public NativeAssemblySession session() {
        return session;
    }

    public int patternSlot() {
        return isMirror() && refreshMirror() ? mirrorSource.patternSlot : patternSlot;
    }

    /** Intake diagnostics only. The validated payload bounds these arrays to 16 item and 4 fluid positions. */
    void recordAcceptedDiagnostics(OrderedPatternLayout.Payload payload) {
        diagnosticItemTable = new int[payload.items()
            .size()];
        diagnosticFluidTable = new int[payload.fluids()
            .size()];
        for (int i = 0; i < diagnosticItemTable.length; i++) diagnosticItemTable[i] = payload.items()
            .get(i)
            .tableIndex();
        for (int i = 0; i < diagnosticFluidTable.length; i++) diagnosticFluidTable[i] = payload.fluids()
            .get(i)
            .tableIndex();
        diagnosticItemConsumed = new long[0];
        diagnosticFluidConsumed = new long[0];
        diagnosticConsumptionObserved = false;
    }

    public int diagnosticTableIndex(boolean fluid, int ordinal) {
        int[] indices = fluid ? diagnosticFluidTable : diagnosticItemTable;
        return ordinal < indices.length ? indices[ordinal] : -1;
    }

    public boolean diagnosticConsumptionObserved() {
        return diagnosticConsumptionObserved;
    }

    public long diagnosticConsumed(boolean fluid, int ordinal) {
        long[] amounts = fluid ? diagnosticFluidConsumed : diagnosticItemConsumed;
        return ordinal < amounts.length ? amounts[ordinal] : 0;
    }

    public int[] diagnosticMemberPosition(boolean fluid, int ordinal) {
        return memberPositions[(fluid ? items.size() : 0) + ordinal].clone();
    }

    public int[] diagnosticControllerPosition() {
        if (machinePosition != null) return Arrays.copyOf(machinePosition, 4);
        return controllerId == null ? null : new int[] { controllerDimension, controllerX, controllerY, controllerZ };
    }

    public int[] diagnosticProgress() {
        MTEMultiBlockBase machine = inputController != null ? inputController
            : session == null ? null : session.controller();
        return machine == null || !NativeAssemblyAdapter.isLive(machine) ? null
            : new int[] { machine.mProgresstime, machine.mMaxProgresstime };
    }

    /** A preview validates only the physical allocation, never a downstream recipe or research permit. */
    public String previewReason(OrderedPatternLayout layout) {
        if (isMirror()) return refreshMirror() ? mirrorSource.previewReason(layout) : mirrorReason;
        return capacityReason(layout);
    }

    private void recordConsumptionDiagnostics(long[] itemConsumed, long[] fluidConsumed) {
        diagnosticItemConsumed = Arrays.copyOf(itemConsumed, Math.min(itemConsumed.length, 16));
        diagnosticFluidConsumed = Arrays.copyOf(fluidConsumed, Math.min(fluidConsumed.length, 4));
        diagnosticConsumptionObserved = true;
    }

    public boolean editable() {
        refreshBatch();
        return !isMirror() && verified && checkTopology() && stage == Stage.IDLE && !refunding && allEmpty();
    }

    public boolean accepting() {
        refreshBatch();
        if (isMirror()) return false;
        if (!sharedFailure.isEmpty()) return false;
        if (stage != Stage.IDLE && stage != Stage.STAGED && stage != Stage.RUNNING && stage != Stage.LOCAL_FINISHED)
            return false;
        if (!supplyReady()) return false;
        if (stage == Stage.IDLE && !allEmpty()) return reject("untracked_materials");
        return true;
    }

    public void invalidate(String message) {
        invalidate(message, true);
    }

    void invalidateForUnload(String message) {
        invalidate(message, false);
    }

    private void invalidate(String message, boolean allowWake) {
        if (!allowWake) wakeSuppressedDepth++;
        try {
            topologyChanged();
            boolean wasVerified = verified;
            verified = false;
            reason = message;
            networkChanged();
            for (MatrixAssemblyMember member : members) member.matrixPort()
                .connectionMask(0);
            if (wasVerified) {
                dirty();
                if (isPresent(master)) master.matrixPort()
                    .changed();
            }
        } finally {
            if (!allowWake) wakeSuppressedDepth--;
        }
    }

    private boolean allEmpty() {
        for (MatrixAssemblyMember member : members) {
            ItemStack[] nativeItems = member.matrixNativeItems();
            if (nativeItems != null && nativeItems.length > 0 && nativeItems[0] != null && nativeItems[0].stackSize > 0)
                return false;
            FluidStack fluid = member.matrixNativeFluid();
            if (fluid != null && fluid.amount > 0) return false;
        }
        return true;
    }

    private boolean checkTopology() {
        if (master.getBaseMetaTileEntity() == null || master.getBaseMetaTileEntity()
            .getWorld() == null) return false;
        long tick = master.getBaseMetaTileEntity()
            .getWorld()
            .getTotalWorldTime();
        long revision = topologyRevision.get();
        if (topologyCheckedRevision == revision && topologyCheckedTick != Long.MIN_VALUE
            && tick >= topologyCheckedTick) {
            if (topologyCheckedTick == tick) return topologyCheckResult;
            if (topologyCheckResult && !topologyDirty
                && tick - topologyCheckedTick < PERIODIC_RECHECK_TICKS
                && allMembersAlive()) return true;
        }
        boolean valid = checkTopologyNow();
        // A GT notification during validation must not be overwritten by a newly cached result.
        if (topologyRevision.get() != revision) return false;
        topologyCheckedTick = tick;
        topologyCheckedRevision = revision;
        topologyCheckResult = valid;
        if (valid) topologyDirty = false;
        return valid;
    }

    /** Reuses a fresh BFS component scan in refreshTopology without re-reading all six neighbours per member. */
    private boolean verifyScannedTopology() {
        if (master.getBaseMetaTileEntity() == null || master.getBaseMetaTileEntity()
            .getWorld() == null) return false;
        long tick = master.getBaseMetaTileEntity()
            .getWorld()
            .getTotalWorldTime();
        long revision = topologyRevision.get();
        Set<UUID> ids = new HashSet<>();
        for (int i = 0; i < members.size(); i++) {
            MatrixAssemblyMember member = members.get(i);
            IGregTechTileEntity tile = member.getBaseMetaTileEntity();
            if (!isAlive(member)) return false;
            int[] expected = memberPositions[i];
            if (tile.getWorld().provider.dimensionId != memberDimension || expected[0] != tile.getXCoord()
                || expected[1] != tile.getYCoord()
                || expected[2] != tile.getZCoord()) return false;
            if (!ids.add(member.orderedMemberId()) || !memberIds.get(i)
                .equals(member.orderedMemberId())) return false;
            if (member.matrixPort()
                .quarantined())
                return reject(
                    member.matrixPort()
                        .fault());
        }
        if (topologyRevision.get() != revision) return false;
        topologyCheckedTick = tick;
        topologyCheckedRevision = revision;
        topologyCheckResult = true;
        topologyDirty = false;
        return true;
    }

    /** Full bounded geometry/neighbour check, shared by stable reads in this world tick. */
    private boolean checkTopologyNow() {
        String topologyFault = topologyFault(items, fluids);
        if (!topologyFault.isEmpty()) return reject(topologyFault);
        Set<UUID> ids = new HashSet<>();
        for (int i = 0; i < members.size(); i++) {
            MatrixAssemblyMember member = members.get(i);
            IGregTechTileEntity tile = member.getBaseMetaTileEntity();
            if (!isPresent(member)) return reject("member_unloaded");
            int[] expected = memberPositions[i];
            if (tile.getWorld().provider.dimensionId != memberDimension || expected[0] != tile.getXCoord()
                || expected[1] != tile.getYCoord()
                || expected[2] != tile.getZCoord()) return reject("member_replaced");
            if (!ids.add(member.orderedMemberId())) return reject("duplicate_identity");
            if (!memberIds.get(i)
                .equals(member.orderedMemberId())) return reject("member_replaced");
            if (member.matrixPort()
                .quarantined())
                return reject(
                    member.matrixPort()
                        .fault());
            for (ForgeDirection face : ForgeDirection.VALID_DIRECTIONS) {
                MatrixAssemblyMember other = neighbour(tile, face);
                if (other != null && !memberSet.contains(other)) return reject("topology_changed");
            }
        }
        return true;
    }

    private boolean checkNativeLayout(com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing facing) {
        for (MatrixAssemblyMember member : members) {
            if (member.matrixPort()
                .group() != this) return reject("controller_conflict");
            if (member.getBaseMetaTileEntity()
                .getFrontFacing() != facing.getRelativeDownInWorld()) return reject("member_facing");
        }
        int[][] physicalItems = sortedPositions(items), physicalFluids = sortedPositions(fluids);
        if (!items.isEmpty() && !NativeAssemblyGeometry.isOrderedColumn(physicalItems, facing, 1, true))
            return reject("item_column");
        if (!fluids.isEmpty() && !NativeAssemblyGeometry.isOrderedColumn(physicalFluids, facing, 1, false))
            return reject("fluid_column");
        return true;
    }

    static String topologyFault(List<MatrixAssemblyMember> items, List<MatrixAssemblyMember> fluids) {
        int mirrors = 0;
        for (MatrixAssemblyMember member : items) if (member.matrixMirror()) mirrors++;
        for (MatrixAssemblyMember member : fluids) if (member.matrixMirror()) mirrors++;
        if (mirrors > 1) return "mirror_multiple_anchors";
        if (items.size() < 2 && fluids.size() < 2) return "minimum_two";
        if (items.size() > 16) return "item_column";
        if (fluids.size() > 4) return "fluid_column";
        int[][] itemPositions = sortedPositions(items), fluidPositions = sortedPositions(fluids);
        int[][] longest = itemPositions.length >= 2 ? itemPositions : fluidPositions;
        ForgeDirection axis = longest[0][0] != longest[1][0] ? ForgeDirection.EAST
            : longest[0][1] != longest[1][1] ? ForgeDirection.UP : ForgeDirection.SOUTH;
        if (itemPositions.length != 0 && !NativeAssemblyGeometry.isOrderedColumn(itemPositions, axis, 1, true))
            return "item_column";
        if (fluidPositions.length != 0 && !NativeAssemblyGeometry.isOrderedColumn(fluidPositions, axis, 1, false))
            return "fluid_column";
        List<MatrixAssemblyMember> all = new ArrayList<>(items);
        all.addAll(fluids);
        return NativeAssemblyGeometry.isFaceConnected(positions(all)) ? "" : "disconnected_members";
    }

    private static MatrixAssemblyMember neighbour(IGregTechTileEntity tile, ForgeDirection face) {
        int x = tile.getXCoord() + face.offsetX, y = tile.getYCoord() + face.offsetY,
            z = tile.getZCoord() + face.offsetZ;
        if (!tile.getWorld()
            .blockExists(x, y, z)) return null;
        TileEntity neighbour = tile.getWorld()
            .getTileEntity(x, y, z);
        return neighbour instanceof IGregTechTileEntity gt
            && gt.getMetaTileEntity() instanceof MatrixAssemblyMember member
            && member.getBaseMetaTileEntity() == gt ? member : null;
    }

    private static boolean isAlive(MatrixAssemblyMember member) {
        IGregTechTileEntity tile = member.getBaseMetaTileEntity();
        return tile != null && tile.getWorld() != null && !tile.isDead() && tile.getMetaTileEntity() == member;
    }

    private boolean allMembersAlive() {
        for (MatrixAssemblyMember member : members) if (!isAlive(member)) return false;
        return true;
    }

    static boolean isPresent(MatrixAssemblyMember member) {
        IGregTechTileEntity tile = member.getBaseMetaTileEntity();
        return tile != null && tile.getWorld() != null
            && tile.getWorld()
                .blockExists(tile.getXCoord(), tile.getYCoord(), tile.getZCoord())
            && tile.getWorld()
                .getTileEntity(tile.getXCoord(), tile.getYCoord(), tile.getZCoord()) == tile
            && tile.getMetaTileEntity() == member;
    }

    private boolean hasUnloadedMember(net.minecraft.world.World world) {
        for (int[] position : memberPositions)
            if (!world.blockExists(position[0], position[1], position[2])) return true;
        return false;
    }

    private static boolean hasPatterns(MatrixAssemblyMember member) {
        for (int i = 0; i < MatrixPatternInventory.SIZE; i++) if (member.matrixPort()
            .patterns()
            .getStackInSlot(i) != null) return true;
        return false;
    }

    private static List<MatrixAssemblyMember> ledgerOrder(List<MatrixAssemblyMember> members, NBTTagCompound ledger) {
        List<MatrixAssemblyMember> ordered = new ArrayList<>();
        if (ledger != null) {
            NBTTagList saved = ledger.getTagList("members", 10);
            for (int i = 0; i < saved.tagCount(); i++) {
                String id = saved.getCompoundTagAt(i)
                    .getString("id");
                for (MatrixAssemblyMember member : members) if (member.orderedMemberId()
                    .toString()
                    .equals(id) && !ordered.contains(member)) ordered.add(member);
            }
        }
        return ordered.size() == members.size() ? ordered : new ArrayList<>(members);
    }

    private static int[][] positions(List<MatrixAssemblyMember> members) {
        int[][] result = new int[members.size()][3];
        for (int i = 0; i < members.size(); i++) {
            IGregTechTileEntity tile = members.get(i)
                .getBaseMetaTileEntity();
            result[i] = new int[] { tile.getXCoord(), tile.getYCoord(), tile.getZCoord() };
        }
        return result;
    }

    private static int[][] sortedPositions(List<MatrixAssemblyMember> members) {
        int[][] positions = positions(members);
        Arrays.sort(
            positions,
            Comparator.comparingInt((int[] position) -> position[0])
                .thenComparingInt(position -> position[1])
                .thenComparingInt(position -> position[2]));
        return positions;
    }

    private boolean reject(String message) {
        reason = message;
        return false;
    }

    /** Independent storage advertises valid installed layouts, including while the current pattern is busy. */
    public void provideCrafting(ICraftingProviderHelper helper) {
        if (isMirror() || !supplyReady()) return;
        MatrixPatternInventory bank = master().matrixPort()
            .patterns();
        net.minecraft.world.World world = master().getBaseMetaTileEntity()
            .getWorld();
        for (int i = 0; i < MatrixPatternInventory.SIZE; i++) {
            OrderedPatternLayout layout = bank.cachedLayout(i, world);
            if (layout != null && capacityReason(layout).isEmpty())
                helper.addCraftingOption((ICraftingProvider) master(), layout.details());
        }
    }

    private String capacityReason(OrderedPatternLayout layout) {
        if (layout.items()
            .size() > items.size()
            || layout.fluids()
                .size() > fluids.size())
            return "not_enough_members";
        for (OrderedPatternLayout.Input fluid : layout.fluids()) {
            if (fluid.amount()
                > ((gregtech.api.metatileentity.implementations.MTEHatchInput) fluids.get(fluid.kindOrdinal()))
                    .getCapacity())
                return "fluid_capacity";
        }
        return "";
    }

    public boolean accept(ICraftingPatternDetails details, InventoryCrafting table) {
        if (!accepting()) return false;
        return acceptAlreadyVerified(details, table);
    }

    boolean acceptAlreadyVerified(ICraftingPatternDetails details, InventoryCrafting table) {
        try {
            ItemStack requested = details == null ? null : details.getPattern();
            if (requested == null) {
                OrderedPatternLayout.decode(details);
                return reject("pattern_not_installed");
            }
            MatrixPatternInventory bank = master().matrixPort()
                .patterns();
            net.minecraft.world.World world = master().getBaseMetaTileEntity()
                .getWorld();
            if (stage != Stage.IDLE && patternSlot >= 0 && patternSlot < MatrixPatternInventory.SIZE) {
                ItemStack activePattern = bank.getStackInSlot(patternSlot);
                if (activePattern != null && ItemStack.areItemStacksEqual(activePattern, requested)) {
                    OrderedPatternLayout layout = acceptedLayout != null
                        && java.util.Objects.equals(batch, acceptedLayoutBatch)
                        && ItemStack.areItemStacksEqual(acceptedPattern, activePattern) ? acceptedLayout
                            : decodeSlotLayout(bank, patternSlot, activePattern, world);
                    return acceptInstalledVerified(layout, table, patternSlot);
                }
                return reject("different_pattern");
            }
            for (int i = 0; i < MatrixPatternInventory.SIZE; i++) {
                ItemStack pattern = bank.getStackInSlot(i);
                if (pattern != null && ItemStack.areItemStacksEqual(pattern, requested)) {
                    OrderedPatternLayout layout = decodeSlotLayout(bank, i, pattern, world);
                    return acceptInstalledVerified(layout, table, i);
                }
            }
            return reject("pattern_not_installed");
        } catch (PatternValidationException ex) {
            return reject(
                ex.reason()
                    .name()
                    .toLowerCase(java.util.Locale.ROOT));
        }
    }

    private static OrderedPatternLayout decodeSlotLayout(MatrixPatternInventory bank, int slot, ItemStack pattern,
        net.minecraft.world.World world) {
        OrderedPatternLayout cached = bank.cachedLayout(slot, world);
        return cached != null ? cached : OrderedPatternLayout.decode(pattern, world);
    }

    private boolean acceptInstalledVerified(OrderedPatternLayout layout, InventoryCrafting table, int slot) {
        long intakeEpoch = epoch;
        OrderedPatternLayout.Payload payload;
        try {
            payload = layout.validateTable(table);
            String capacityReason = capacityReason(layout);
            if (!capacityReason.isEmpty()) return reject(capacityReason);
        } catch (PatternValidationException ex) {
            return reject(
                ex.reason()
                    .name()
                    .toLowerCase(java.util.Locale.ROOT));
        }
        // Check every physical position in long space and allocate detached results before the first write.
        // Equal ingredients in distinct pattern positions deliberately remain in distinct members.
        List<ItemStack> itemCopies = new ArrayList<>();
        List<FluidStack> fluidCopies = new ArrayList<>();
        for (OrderedPatternLayout.Input input : payload.items()) {
            ItemStack next = input.itemStack(), stored = items.get(input.kindOrdinal())
                .matrixItem();
            if (stored != null && stored.stackSize > 0) {
                if (stored.getItem() != next.getItem() || stored.getItemDamage() != next.getItemDamage()
                    || !ItemStack.areItemStackTagsEqual(stored, next)) return reject("member_resource_conflict");
                long amount = (long) stored.stackSize + next.stackSize;
                if (amount > Integer.MAX_VALUE) return reject("amount_overflow");
                next.stackSize = (int) amount;
            }
            itemCopies.add(next);
        }
        for (OrderedPatternLayout.Input input : payload.fluids()) {
            FluidStack next = input.fluidStack(), stored = fluids.get(input.kindOrdinal())
                .matrixFluidStack();
            if (stored != null && stored.amount > 0) {
                if (!stored.isFluidEqual(next)) return reject("member_resource_conflict");
                long amount = (long) stored.amount + next.amount;
                if (amount > Integer.MAX_VALUE) return reject("amount_overflow");
                next.amount = (int) amount;
            }
            fluidCopies.add(next);
        }
        if (!prepareMutationAccess() || intakeEpoch != epoch) return false;
        UUID nextBatch = batch == null ? UUID.randomUUID() : batch;
        if (acceptedLayout == null || !nextBatch.equals(acceptedLayoutBatch)) {
            acceptedLayout = layout;
            acceptedLayoutBatch = nextBatch;
            acceptedPattern = layout.pattern()
                .copy();
        }
        if (stage == Stage.IDLE) recordAcceptedDiagnostics(payload);
        for (int i = 0; i < itemCopies.size(); i++) items.get(i)
            .matrixSetItem(itemCopies.get(i));
        for (int i = 0; i < fluidCopies.size(); i++) fluids.get(i)
            .matrixSetFluid(fluidCopies.get(i));
        batch = nextBatch;
        genericInput = true;
        recipeKey = "";
        patternSlot = slot;
        stage = Stage.STAGED;
        reason = "";
        wakeMaster();
        try {
            dirty();
            requestConsumerChecks();
        } catch (RuntimeException ex) {
            stage = Stage.QUARANTINED;
            reason = "notification_failed";
            GTSimpleWirelessNetwork.LOG
                .error("Matrix input committed; materials retained after notification failure", ex);
        }
        return true;
    }

    private void requestConsumerChecks() {
        refreshController();
        for (MTEMultiBlockBase controller : controllerClaims)
            if (controller.mMachine) controller.scheduleRecipeCheckImmediate();
        mirrorConsumers.removeIf(
            consumer -> !isPresent(consumer.master) || consumer.master.matrixPort()
                .group() != consumer);
        for (OrderedAssemblyGroup consumer : mirrorConsumers) {
            if (consumer.refreshMirror() && consumer.mirrorSource == this) {
                consumer.refreshController();
                for (MTEMultiBlockBase controller : consumer.controllerClaims)
                    if (controller.mMachine) controller.scheduleRecipeCheckImmediate();
            }
        }
    }

    @Override
    public boolean validateNativeState(NativeAssemblySession nativeSession) {
        if (!permitsMachineWork()) return false;
        String previousReason = reason;
        boolean layout = nativeLayoutMatches(nativeSession);
        reason = previousReason;
        OrderedAssemblyGroup owner = isMirror() ? mirrorSource : this;
        return layout && owner.stage == Stage.STAGED && owner.sharedFailure.isEmpty();
    }

    @Override
    public boolean acceptsNativeCandidate(NativeAssemblySession nativeSession, RecipeAssemblyLine recipe) {
        OrderedAssemblyGroup owner = isMirror() ? mirrorSource : this;
        if (owner == null || owner.stage != Stage.STAGED || !owner.sharedFailure.isEmpty()) return false;
        try {
            // GT already selected this candidate from its own research sources. The independent
            // provider checks only its accepted pattern, not the research catalogue or uniqueness.
            if (!AssemblyRecipeMatch.matchesCandidate(owner.acceptedLayout(), recipe)) return false;
            if (!validateNativeState(nativeSession)) return false;
            // Only the immediate synchronous consumption callback may affect this exact batch.
            nativeOwner = owner;
            nativeBatch = owner.batch;
            return true;
        } catch (PatternValidationException | IllegalStateException rejected) {
            return false;
        }
    }

    private OrderedPatternLayout acceptedLayout() {
        if (acceptedLayout == null || !java.util.Objects.equals(batch, acceptedLayoutBatch)) {
            if (batch == null || patternSlot < 0 || patternSlot >= MatrixPatternInventory.SIZE)
                throw new IllegalStateException("Missing accepted matrix pattern identity");
            ItemStack pattern = master.matrixPort()
                .patterns()
                .getStackInSlot(patternSlot);
            acceptedLayout = OrderedPatternLayout.decode(
                pattern,
                master.getBaseMetaTileEntity()
                    .getWorld());
            acceptedLayoutBatch = batch;
            acceptedPattern = pattern.copy();
        }
        return acceptedLayout;
    }

    @Override
    public boolean validateNativeConsumption(NativeAssemblySession nativeSession) {
        if (!prepareMutationAccess() || !validateNativeState(nativeSession)) return false;
        OrderedAssemblyGroup owner = isMirror() ? mirrorSource : this;
        return nativeOwner == owner && nativeBatch != null
            && nativeBatch.equals(owner.batch)
            && owner.acceptedLayout != null
            && ItemStack.areItemStacksEqual(
                owner.acceptedPattern,
                owner.master.matrixPort()
                    .patterns()
                    .getStackInSlot(owner.patternSlot));
    }

    @Override
    public void onNativeConsumption(NativeAssemblySession nativeSession, RecipeAssemblyLine recipe, int parallel,
        long[] itemConsumed, long[] fluidConsumed, boolean complete) {
        OrderedAssemblyGroup owner = nativeOwner;
        if (owner == null || nativeBatch == null || !nativeBatch.equals(owner.batch)) return;
        nativeOwner = null;
        nativeBatch = null;
        owner.clearDepletedSlots();
        owner.recordConsumptionDiagnostics(itemConsumed, fluidConsumed);
        if (!complete || parallel != 1) {
            owner.sharedFailure = "partial_consumption";
            owner.stage = Stage.QUARANTINED;
            owner.reason = "partial_consumption";
        }
        // Do not settle here: GT may still inspect real inputs before its synchronous consume sequence returns.
        owner.wakeMaster();
        owner.dirty();
    }

    private void clearDepletedSlots() {
        for (MatrixAssemblyMember member : members) {
            ItemStack[] nativeItems = member.matrixNativeItems();
            if (nativeItems != null && nativeItems.length > 0
                && nativeItems[0] != null
                && nativeItems[0].stackSize <= 0) {
                member.matrixSetItem(null);
            }
            FluidStack fluid = member.matrixNativeFluid();
            if (fluid != null && fluid.amount <= 0) {
                member.matrixSetFluid(null);
            }
        }
    }

    @Override
    public void onNativeFinished(NativeAssemblySession nativeSession) {
        // Materials already left storage. Completion must not touch a later batch.
    }

    @Override
    public void onNativeStopped(NativeAssemblySession nativeSession, String message) {
        // A downstream stop cannot change the identity or ownership of stock still in storage.
    }

    /** Refresh before intake/edit as native consumers may decrement real objects without a setter callback. */
    private void refreshBatch() {
        if (isMirror() || !verified || refunding) return;
        if ((stage != Stage.STAGED && stage != Stage.RUNNING && stage != Stage.LOCAL_FINISHED)
            || !sharedFailure.isEmpty()
            || !allEmpty()) return;
        if (!checkTopology()) return;
        clearDepletedSlots();
        stage = Stage.IDLE;
        batch = null;
        acceptedLayout = null;
        acceptedLayoutBatch = null;
        acceptedPattern = null;
        recipeKey = "";
        patternSlot = -1;
        genericInput = false;
        sharedRuns.clear();
        reason = "";
        epoch++;
        dirty();
    }

    public void tick() {
        if (!verified) return;
        if (isMirror()) {
            refreshMirror();
            return;
        }
        refreshBatch();
        if (!networkDirty && networkCheckedTick != Long.MIN_VALUE && isAlive(master)) {
            long tick = master.getBaseMetaTileEntity()
                .getWorld()
                .getTotalWorldTime();
            if (tick >= networkCheckedTick && tick - networkCheckedTick < PERIODIC_RECHECK_TICKS) return;
        }
        refreshNetwork();
    }

    /** Transfer only actual unconsumed contents. AE CPU jobs are not cancelled by this action. */
    public void refund() {
        // Recovery/refund has its own quarantine policy; refresh topology without applying the
        // normal supply gate, which deliberately rejects these recoverable states.
        topologyChanged();
        if (isMirror()) {
            if (refreshMirror()) mirrorSource.refund();
            return;
        }
        if (!verified || !checkTopology() || quarantinedLedger != null && !recoverableLedger) return;
        if (stage == Stage.IDLE && allEmpty()) return;
        refreshNetwork();
        if (externalConnections != 1 || !master.matrixPort()
            .getProxy()
            .isActive()) return;
        Stage previousStage = stage;
        stage = Stage.REFUNDING;
        refunding = true;
        wakeMaster();
        try {
            MatrixAssemblyPort port = master().matrixPort();
            MachineSource source = new MachineSource(
                (appeng.api.networking.security.IActionHost) master().getBaseMetaTileEntity());
            for (MatrixAssemblyMember member : members) {
                ItemStack item = member.matrixItem();
                if (item != null && item.stackSize > 0) {
                    var remainder = port.getProxy()
                        .getStorage()
                        .getItemInventory()
                        .injectItems(AEItemStack.create(item.copy()), Actionable.MODULATE, source);
                    member.matrixSetItem(remainder == null ? null : remainder.getItemStack());
                    member.matrixPort()
                        .changed();
                }
                FluidStack fluid = member.matrixFluidStack();
                if (fluid != null && fluid.amount > 0) {
                    var remainder = port.getProxy()
                        .getStorage()
                        .getFluidInventory()
                        .injectItems(AEFluidStack.create(fluid.copy()), Actionable.MODULATE, source);
                    member.matrixSetFluid(remainder == null ? null : remainder.getFluidStack());
                    member.matrixPort()
                        .changed();
                }
            }
            boolean empty = allEmpty();
            reason = empty ? "refund_cpu_still_waiting" : "refund_network_full";
            if (empty) {
                quarantinedLedger = null;
                recoverableLedger = false;
                stage = Stage.IDLE;
                batch = null;
                acceptedLayout = null;
                acceptedLayoutBatch = null;
                acceptedPattern = null;
                recipeKey = "";
                patternSlot = -1;
                genericInput = false;
                sharedFailure = "";
            } else {
                stage = quarantinedLedger != null ? Stage.QUARANTINED
                    : previousStage == Stage.REFUNDING ? Stage.STAGED : previousStage;
            }
        } catch (GridAccessException ex) {
            reason = "refund_network_offline";
            stage = quarantinedLedger != null ? Stage.QUARANTINED
                : previousStage == Stage.REFUNDING ? Stage.STAGED : previousStage;
        } finally {
            refunding = false;
            dirty();
        }
    }

    public NBTTagCompound saveLedger() {
        if (quarantinedLedger != null) return (NBTTagCompound) quarantinedLedger.copy();
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("distributionSchema", 2);
        if (controllerId != null) {
            tag.setIntArray(
                "controllerPosition",
                new int[] { controllerDimension, controllerX, controllerY, controllerZ });
            tag.setString("controller", controllerId.toString());
        }
        tag.setString(
            "master",
            master.orderedMemberId()
                .toString());
        tag.setString("stage", stage.name());
        tag.setLong("epoch", epoch);
        tag.setLong("nativeSequence", nativeSequence);
        tag.setBoolean("genericInput", genericInput);
        tag.setString("sharedFailure", sharedFailure);
        NBTTagList runs = new NBTTagList();
        for (Map.Entry<String, NBTTagCompound> entry : sharedRuns.entrySet()) {
            NBTTagCompound run = (NBTTagCompound) entry.getValue()
                .copy();
            run.setString("key", entry.getKey());
            runs.appendTag(run);
        }
        tag.setTag("sharedRuns", runs);
        if (machinePosition != null) tag.setIntArray("machinePosition", machinePosition.clone());
        if (networkOrigin != null) tag.setString("networkOrigin", networkOrigin.toString());
        tag.setIntArray("diagnosticItemTable", diagnosticItemTable.clone());
        tag.setIntArray("diagnosticFluidTable", diagnosticFluidTable.clone());
        tag.setTag("diagnosticItemConsumed", saveDiagnosticAmounts(diagnosticItemConsumed));
        tag.setTag("diagnosticFluidConsumed", saveDiagnosticAmounts(diagnosticFluidConsumed));
        tag.setBoolean("diagnosticConsumptionObserved", diagnosticConsumptionObserved);
        if (batch != null) tag.setString("batch", batch.toString());
        tag.setString("recipe", recipeKey);
        tag.setInteger("patternSlot", patternSlot);
        tag.setString("reason", reason);
        NBTTagList ids = new NBTTagList();
        for (int i = 0; i < memberIds.size(); i++) {
            NBTTagCompound member = new NBTTagCompound();
            member.setString(
                "id",
                memberIds.get(i)
                    .toString());
            member.setIntArray("position", memberPositions[i].clone());
            ids.appendTag(member);
        }
        tag.setTag("members", ids);
        return tag;
    }

    /** A move recreates tiles from their NBT, leaving the old absolute positions in the master's ledger. */
    private boolean translatedMembers(NBTTagCompound tag) {
        NBTTagList ids = tag.getTagList("members", 10);
        if (ids.tagCount() != memberIds.size()) throw new IllegalArgumentException("topology_changed");
        long[] offset = new long[3];
        for (int i = 0; i < ids.tagCount(); i++) {
            NBTTagCompound saved = ids.getCompoundTagAt(i);
            int[] before = saved.getIntArray("position");
            if (before.length != 3 || !memberIds.get(i)
                .toString()
                .equals(saved.getString("id"))) throw new IllegalArgumentException("member_replaced");
            for (int axis = 0; axis < 3; axis++) {
                long delta = (long) memberPositions[i][axis] - before[axis];
                if (i == 0) offset[axis] = delta;
                else if (offset[axis] != delta) throw new IllegalArgumentException("member_replaced");
            }
        }
        if (offset[0] == 0 && offset[1] == 0 && offset[2] == 0) return false;
        if (!tag.hasKey("master", 8) || new HashSet<>(memberIds).size() != memberIds.size())
            throw new IllegalArgumentException("member_replaced");
        // Reject a copy while an original is still present. Never force-load the old chunks.
        var world = master.getBaseMetaTileEntity()
            .getWorld();
        for (int i = 0; i < ids.tagCount(); i++) {
            int[] before = ids.getCompoundTagAt(i)
                .getIntArray("position");
            if (world.blockExists(before[0], before[1], before[2])
                && world.getTileEntity(before[0], before[1], before[2]) instanceof IGregTechTileEntity gt
                && gt.getMetaTileEntity() instanceof MatrixAssemblyMember original
                && memberIds.get(i)
                    .equals(original.orderedMemberId()))
                throw new IllegalArgumentException("member_replaced");
        }
        return true;
    }

    private void validateMovedLedger(NBTTagCompound tag) {
        if (stage == Stage.REFUNDING || stage == Stage.QUARANTINED
            || stage == Stage.NATIVE_ABORTED
            || !sharedFailure.isEmpty()
            || !sharedRuns.isEmpty()) throw new IllegalArgumentException("topology_changed");
        if (!tag.hasKey("patternSlot", 3) || (stage == Stage.IDLE ? batch != null || patternSlot != -1
            : master.matrixPort()
                .patterns()
                .getStackInSlot(patternSlot) == null))
            throw new IllegalArgumentException("ledger_missing_batch");
        if (networkOrigin != null) {
            int index = memberIds.indexOf(networkOrigin);
            if (index < 0 || !orderedFrom(members.get(index), items).equals(items)
                || !orderedFrom(members.get(index), fluids).equals(fluids))
                throw new IllegalArgumentException("member_replaced");
        } else if (!Arrays.deepEquals(positions(items), sortedPositions(items))
            || !Arrays.deepEquals(positions(fluids), sortedPositions(fluids))) {
                throw new IllegalArgumentException("member_replaced");
            }
    }

    private void restore(NBTTagCompound tag) {
        acceptedLayout = null;
        acceptedLayoutBatch = null;
        acceptedPattern = null;
        topologyChanged();
        if (tag == null) return;
        try {
            if (!tag.hasKey("distributionSchema", 3) || tag.getInteger("distributionSchema") != 2)
                throw new IllegalArgumentException("unknown_schema");
            quarantinedLedger = null;
            recoverableLedger = false;
            sharedRuns.clear();
            if (tag.hasKey("controller") || tag.hasKey("controllerPosition")) {
                int[] position = tag.getIntArray("controllerPosition");
                if (position.length != 4 || position[0] != memberDimension)
                    throw new IllegalArgumentException("controller_replaced");
                controllerId = UUID.fromString(tag.getString("controller"));
                controllerDimension = position[0];
                controllerX = position[1];
                controllerY = position[2];
                controllerZ = position[3];
            }
            if (tag.hasKey("master") && !master.orderedMemberId()
                .toString()
                .equals(tag.getString("master"))) throw new IllegalArgumentException("member_replaced");
            boolean translated = translatedMembers(tag);
            stage = Stage.valueOf(tag.getString("stage"));
            epoch = tag.getLong("epoch");
            nativeSequence = tag.getLong("nativeSequence");
            genericInput = tag.getBoolean("genericInput");
            sharedFailure = tag.getString("sharedFailure");
            if (tag.hasKey("sharedRuns") && !tag.hasKey("sharedRuns", 9))
                throw new IllegalArgumentException("ledger_shared_runs");
            NBTTagList runs = tag.getTagList("sharedRuns", 10);
            if (runs.tagCount() > 0 && runs.func_150303_d() != 10)
                throw new IllegalArgumentException("ledger_shared_runs");
            for (int i = 0; i < runs.tagCount(); i++) {
                NBTTagCompound run = runs.getCompoundTagAt(i);
                if (run.getIntArray("position").length != 5 || run.getIntArray("position")[0] != memberDimension
                    || !run.hasKey("key", 8)
                    || sharedRuns.put(run.getString("key"), (NBTTagCompound) run.copy()) != null)
                    throw new IllegalArgumentException("ledger_shared_runs");
            }
            if (tag.hasKey("machinePosition")) {
                machinePosition = tag.getIntArray("machinePosition");
                if (machinePosition.length != 5 || machinePosition[0] != memberDimension)
                    throw new IllegalArgumentException("controller_replaced");
            }
            if (tag.hasKey("networkOrigin")) networkOrigin = UUID.fromString(tag.getString("networkOrigin"));
            diagnosticItemTable = loadDiagnosticIndices(tag, "diagnosticItemTable", 16);
            diagnosticFluidTable = loadDiagnosticIndices(tag, "diagnosticFluidTable", 4);
            diagnosticItemConsumed = loadDiagnosticAmounts(tag, "diagnosticItemConsumed", 16);
            diagnosticFluidConsumed = loadDiagnosticAmounts(tag, "diagnosticFluidConsumed", 4);
            diagnosticConsumptionObserved = tag.getBoolean("diagnosticConsumptionObserved")
                && diagnosticItemConsumed.length == items.size()
                && diagnosticFluidConsumed.length == fluids.size();
            recipeKey = tag.getString("recipe");
            patternSlot = tag.getInteger("patternSlot");
            reason = tag.getString("reason");
            if (tag.hasKey("batch")) batch = UUID.fromString(tag.getString("batch"));
            if ((stage == Stage.STAGED || stage == Stage.RUNNING
                || stage == Stage.LOCAL_FINISHED
                || stage == Stage.NATIVE_ABORTED)
                && (batch == null || patternSlot < 0 || patternSlot >= MatrixPatternInventory.SIZE))
                throw new IllegalArgumentException("ledger_missing_batch");
            if (translated) {
                validateMovedLedger(tag);
                epoch++;
            }
            if (stage == Stage.QUARANTINED || stage == Stage.NATIVE_ABORTED || !sharedFailure.isEmpty()) {
                quarantinedLedger = (NBTTagCompound) tag.copy();
                recoverableLedger = true;
                if (!sharedFailure.isEmpty()) stage = Stage.QUARANTINED;
            } else {
                sharedRuns.clear();
                controllerId = null;
                machinePosition = null;
                recipeKey = "";
                if (stage != Stage.REFUNDING) reason = "";
                if (stage == Stage.RUNNING || stage == Stage.LOCAL_FINISHED) stage = Stage.STAGED;
            }
        } catch (IllegalArgumentException ex) {
            recoverableLedger = false;
            quarantinedLedger = (NBTTagCompound) tag.copy();
            if (patternSlot < 0 || patternSlot >= MatrixPatternInventory.SIZE) patternSlot = -1;
            stage = Stage.QUARANTINED;
            String msg = ex.getMessage();
            if ("unknown_schema".equals(msg) || "controller_replaced".equals(msg)
                || "member_replaced".equals(msg)
                || "topology_changed".equals(msg)) {
                reason = msg;
                restoreFaultDetail = "";
            } else {
                reason = "invalid_saved_data";
                restoreFaultDetail = msg == null ? "" : msg;
            }
        }
    }

    private void dirty() {
        for (MatrixAssemblyMember member : members) if (isAlive(member)) member.matrixPort()
            .stateChanged();
        if (isMirror() && mirrorSource != null && isAlive(mirrorSource.master)) mirrorSource.master.matrixPort()
            .stateChanged();
    }

    private static NBTTagList saveDiagnosticAmounts(long[] amounts) {
        NBTTagList list = new NBTTagList();
        for (long amount : amounts) list.appendTag(new NBTTagLong(amount));
        return list;
    }

    /** Optional display data never changes the restored batch's authorization or state. */
    private static int[] loadDiagnosticIndices(NBTTagCompound tag, String key, int limit) {
        if (!tag.hasKey(key, 11)) return new int[0];
        int[] values = tag.getIntArray(key);
        if (values.length > limit) return new int[0];
        for (int value : values) if (value < -1) return new int[0];
        return values.clone();
    }

    private static long[] loadDiagnosticAmounts(NBTTagCompound tag, String key, int limit) {
        if (!tag.hasKey(key, 9)) return new long[0];
        NBTTagList list = (NBTTagList) tag.getTag(key);
        if (list.tagCount() > limit || list.tagCount() > 0 && list.func_150303_d() != 4) return new long[0];
        NBTTagList copy = (NBTTagList) list.copy();
        long[] values = new long[copy.tagCount()];
        for (int i = values.length - 1; i >= 0; i--)
            values[i] = ((NBTBase.NBTPrimitive) copy.removeTag(i)).func_150291_c();
        return values;
    }

    private void updateConnections() {
        for (MatrixAssemblyMember member : members) {
            OrderedAssemblyGroup owner = member.matrixPort()
                .group();
            if (owner != null && owner != this) continue;
            int mask = 0;
            if (verified && member.matrixPort()
                .group() == this && isPresent(member)) {
                IGregTechTileEntity tile = member.getBaseMetaTileEntity();
                for (ForgeDirection face : ForgeDirection.VALID_DIRECTIONS) {
                    MatrixAssemblyMember other = neighbour(tile, face);
                    if (other != null && other.matrixPort()
                        .group() == this && members.contains(other)) mask |= face.flag;
                }
            }
            member.matrixPort()
                .connectionMask(mask);
        }
    }
}
