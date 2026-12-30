// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.miaokatze.gtswn.common.quantum.QuantumInterfaceSubscriptions;

import appeng.api.networking.security.BaseActionSource;
import appeng.helpers.DualityInterface;
import appeng.me.storage.MEMonitorPassThrough;

/** Mark only the pass-through objects actually constructed by native ME interfaces. */
@Mixin(value = DualityInterface.class, remap = false)
public abstract class QuantumDualityInterfaceMixin {

    @WrapOperation(
        method = "<init>",
        at = @At(
            value = "INVOKE",
            target = "Lappeng/me/storage/MEMonitorPassThrough;setChangeSource(Lappeng/api/networking/security/BaseActionSource;)V"),
        require = 1)
    private void gtswn$markInterfaceMonitor(MEMonitorPassThrough<?> monitor, BaseActionSource source,
        Operation<Void> original) {
        original.call(monitor, source);
        if (monitor.getClass() == MEMonitorPassThrough.class)
            ((QuantumInterfaceSubscriptions.Member) monitor).gtswn$markNativeInterface();
    }
}
