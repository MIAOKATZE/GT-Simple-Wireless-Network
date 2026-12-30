// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import java.util.HashMap;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.miaokatze.gtswn.common.quantum.QuantumInterfaceSubscriptions;

import appeng.api.storage.IMEMonitorHandlerReceiver;
import appeng.me.storage.MEMonitorPassThrough;

@Mixin(value = MEMonitorPassThrough.class, remap = false)
public abstract class QuantumInterfaceMonitorMixin implements QuantumInterfaceSubscriptions.Member {

    @Shadow
    @Final
    private HashMap<IMEMonitorHandlerReceiver, Object> listeners;
    @Unique
    private boolean gtswn$nativeInterface;
    @Unique
    private QuantumInterfaceSubscriptions gtswn$route;

    @Override
    public void gtswn$markNativeInterface() {
        gtswn$nativeInterface = true;
    }

    @Override
    public boolean gtswn$isNativeInterface() {
        return gtswn$nativeInterface;
    }

    @Override
    public boolean gtswn$hasNoObservers() {
        return listeners != null && listeners.isEmpty();
    }

    @Override
    public QuantumInterfaceSubscriptions gtswn$subscriptions() {
        return gtswn$route;
    }

    @Override
    public void gtswn$route(QuantumInterfaceSubscriptions target) {
        IMEMonitorHandlerReceiver receiver = (IMEMonitorHandlerReceiver) (Object) this;
        if (gtswn$route != null) gtswn$route.detach(receiver);
        gtswn$route = target;
        if (target != null) target.attach(receiver);
    }

    @Inject(method = "addListener", at = @At("RETURN"), require = 1)
    private void gtswn$observe(IMEMonitorHandlerReceiver receiver, Object token, CallbackInfo callback) {
        if (gtswn$route != null) gtswn$route.observe((IMEMonitorHandlerReceiver) (Object) this);
    }

    @Inject(method = "removeListener", at = @At("RETURN"), require = 1)
    private void gtswn$forget(IMEMonitorHandlerReceiver receiver, CallbackInfo callback) {
        if (gtswn$route != null && listeners.isEmpty()) gtswn$route.forget((IMEMonitorHandlerReceiver) (Object) this);
    }
}
