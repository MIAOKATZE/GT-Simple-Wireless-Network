// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.ae2;

import net.minecraft.nbt.NBTTagCompound;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.miaokatze.gtswn.common.quantum.QuantumNativeCellFilter;
import com.miaokatze.gtswn.common.quantum.QuantumSidePartProxyPersistence;

import appeng.api.networking.IGridNode;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;

@Mixin(value = AENetworkProxy.class, remap = false)
public abstract class QuantumSidePartProxyPersistenceMixin implements QuantumNativeCellFilter.NativeProxy {

    @Shadow
    @Final
    private IGridProxyable gp;

    @Shadow
    @Final
    private String nbtName;

    @Shadow
    private NBTTagCompound data;

    @Shadow
    private IGridNode node;

    @Override
    public IGridNode gtswn$existingCellHostNode() {
        return node;
    }

    @Inject(method = "writeToNBT", at = @At("RETURN"))
    private void gtswn$saveDeferredQuantumSideProxy(NBTTagCompound tag, CallbackInfo callback) {
        QuantumSidePartProxyPersistence.writeDeferred(gp, node, nbtName, data, tag);
    }
}
