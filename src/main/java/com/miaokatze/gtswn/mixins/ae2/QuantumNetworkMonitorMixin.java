// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.miaokatze.gtswn.common.quantum.QuantumInterfaceSubscriptions;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityScopeIndex;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityTopology;
import com.miaokatze.gtswn.common.quantum.QuantumSharedConflict;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.storage.IMEMonitorHandlerReceiver;
import appeng.api.storage.data.IAEStackType;
import appeng.me.cache.NetworkMonitor;
import appeng.util.item.AEFluidStackType;
import appeng.util.item.AEItemStackType;

@Mixin(value = NetworkMonitor.class, remap = false)
public abstract class QuantumNetworkMonitorMixin {

    @Shadow
    @Final
    private Map<IMEMonitorHandlerReceiver, Object> listeners;
    @Shadow
    @Final
    private IAEStackType<?> stackType;

    @Shadow
    public abstract IGrid getGrid();

    @Unique
    private QuantumInterfaceSubscriptions gtswn$interfaceSubscriptions;
    @Unique
    private int gtswn$notificationDepth;
    @Unique
    private boolean gtswn$canParkDuringDispatch;
    @Unique
    private Set<IMEMonitorHandlerReceiver> gtswn$retiredInFrame;

    @ModifyExpressionValue(
        method = { "extractItems", "injectItems" },
        at = @At(value = "FIELD", target = "Lappeng/me/cache/NetworkMonitor;locked:Z", opcode = Opcodes.GETFIELD),
        require = 2,
        allow = 2)
    private boolean gtswn$includeSharedInventoryLock(boolean locked) {
        return locked || QuantumSharedConflict.blocksInventory(getGrid());
    }

    @Unique
    private boolean gtswn$stockChannel() {
        return stackType == AEItemStackType.ITEM_STACK_TYPE || stackType == AEFluidStackType.FLUID_STACK_TYPE;
    }

    @Unique
    private boolean gtswn$quantumGrid(NetworkMonitor<?> upstream) {
        if (!(upstream.getGrid() instanceof QuantumSecurityTopology.TrackedGrid tracked)) return false;
        QuantumSecurityScopeIndex index = tracked.quantumSecurityScopes();
        return index != null && index.hasBoundQuantumMembers();
    }

    @Inject(method = "addListener", at = @At("HEAD"), cancellable = true, require = 1)
    private void gtswn$registerInterface(IMEMonitorHandlerReceiver receiver, Object token, CallbackInfo callback) {
        if (!gtswn$stockChannel()) return;
        if (!(receiver instanceof QuantumInterfaceSubscriptions.Member member) || !member.gtswn$isNativeInterface())
            return;
        NetworkMonitor<?> upstream = (NetworkMonitor<?>) (Object) this;
        boolean managed = gtswn$interfaceSubscriptions != null
            && member.gtswn$subscriptions() == gtswn$interfaceSubscriptions;
        boolean retired = gtswn$retiredInFrame != null && gtswn$retiredInFrame.contains(receiver);
        boolean valid = receiver.isValid(token);
        if (token != upstream || !valid) {
            if (managed) member.gtswn$route(null);
            if (!valid && (managed || retired)) {
                // On a native passthrough a token cannot become valid on this monitor after setInternal removes it.
                // Remember an invalidated registration only until the open native iterator has finished.
                if (gtswn$notificationDepth != 0) {
                    if (gtswn$retiredInFrame == null)
                        gtswn$retiredInFrame = Collections.newSetFromMap(new IdentityHashMap<>(1));
                    gtswn$retiredInFrame.add(receiver);
                }
                callback.cancel();
            }
            return;
        }
        if (retired) {
            gtswn$retiredInFrame.remove(receiver);
            gtswn$park(upstream, member);
            if (!member.gtswn$hasNoObservers()) gtswn$interfaceSubscriptions.observe(receiver);
            callback.cancel();
            return;
        }
        if (managed) {
            callback.cancel();
            return;
        }
        if (upstream.getClass() != NetworkMonitor.class || !member.gtswn$hasNoObservers()
            || listeners.containsKey(receiver)
            || !gtswn$quantumGrid(upstream)) return;
        gtswn$park(upstream, member);
        callback.cancel();
    }

    @Unique
    private void gtswn$park(NetworkMonitor<?> upstream, QuantumInterfaceSubscriptions.Member member) {
        if (gtswn$interfaceSubscriptions == null)
            gtswn$interfaceSubscriptions = new QuantumInterfaceSubscriptions(upstream);
        member.gtswn$route(gtswn$interfaceSubscriptions);
    }

    // An interface can register on an ordinary wired grid before that grid gains its first quantum center.
    // Let AE remove its dormant direct entry through its own iterator, at the same point as a retired token.
    @WrapOperation(
        method = { "notifyListenersOfChange", "forceUpdate" },
        at = @At(
            value = "INVOKE",
            target = "Lappeng/api/storage/IMEMonitorHandlerReceiver;isValid(Ljava/lang/Object;)Z"),
        require = 2)
    private boolean gtswn$parkDormantRegistration(IMEMonitorHandlerReceiver receiver, Object token,
        Operation<Boolean> original) {
        boolean valid = original.call(receiver, token);
        if (!valid || !gtswn$canParkDuringDispatch || gtswn$notificationDepth != 1) return valid;
        NetworkMonitor<?> upstream = (NetworkMonitor<?>) (Object) this;
        if (token == upstream && receiver instanceof QuantumInterfaceSubscriptions.Member member
            && member.gtswn$isNativeInterface()
            && member.gtswn$subscriptions() == null
            && member.gtswn$hasNoObservers()
            && gtswn$quantumGrid(upstream)) {
            gtswn$park(upstream, member);
            return false;
        }
        return true;
    }

    @Inject(method = "removeListener", at = @At("HEAD"), cancellable = true, require = 1)
    private void gtswn$unregisterInterface(IMEMonitorHandlerReceiver receiver, CallbackInfo callback) {
        if (gtswn$retiredInFrame != null && gtswn$retiredInFrame.remove(receiver)) {
            callback.cancel();
            return;
        }
        if (gtswn$interfaceSubscriptions != null && receiver instanceof QuantumInterfaceSubscriptions.Member member
            && member.gtswn$subscriptions() == gtswn$interfaceSubscriptions) {
            member.gtswn$route(null);
            callback.cancel();
        }
    }

    @WrapMethod(method = "notifyListenersOfChange")
    private void gtswn$changeFrame(Iterable<?> changes, BaseActionSource source, Operation<Void> original) {
        gtswn$notificationDepth++;
        try {
            original.call(changes, source);
        } finally {
            if (--gtswn$notificationDepth == 0) gtswn$retiredInFrame = null;
        }
    }

    @WrapMethod(method = "forceUpdate")
    private void gtswn$updateFrame(Operation<Void> original) {
        gtswn$notificationDepth++;
        try {
            original.call();
        } finally {
            if (--gtswn$notificationDepth == 0) gtswn$retiredInFrame = null;
        }
    }

    // Native hasChanged is already set. Reattach only before the outermost native iterator is opened.
    @Unique
    private QuantumInterfaceSubscriptions gtswn$currentSubscriptions() {
        QuantumInterfaceSubscriptions current = gtswn$interfaceSubscriptions;
        if (gtswn$notificationDepth != 1) return current;
        NetworkMonitor<?> upstream = (NetworkMonitor<?>) (Object) this;
        gtswn$canParkDuringDispatch = (current != null || !listeners.isEmpty()) && gtswn$stockChannel()
            && upstream.getClass() == NetworkMonitor.class
            && gtswn$quantumGrid(upstream);
        if (current != null && !gtswn$canParkDuringDispatch) {
            gtswn$interfaceSubscriptions = null;
            current.restoreNative();
            return null;
        }
        return current;
    }

    @Inject(
        method = "notifyListenersOfChange",
        at = @At(value = "INVOKE", target = "Lappeng/me/cache/NetworkMonitor;getListeners()Ljava/util/Iterator;"),
        require = 1)
    private void gtswn$notifyInterfaces(Iterable<?> changes, BaseActionSource source, CallbackInfo callback) {
        QuantumInterfaceSubscriptions current = gtswn$currentSubscriptions();
        if (current != null) current.postChange((NetworkMonitor<?>) (Object) this, changes, source);
    }

    @Inject(
        method = "forceUpdate",
        at = @At(value = "INVOKE", target = "Lappeng/me/cache/NetworkMonitor;getListeners()Ljava/util/Iterator;"),
        require = 1)
    private void gtswn$refreshInterfaces(CallbackInfo callback) {
        QuantumInterfaceSubscriptions current = gtswn$currentSubscriptions();
        if (current != null) current.onListUpdate();
    }
}
