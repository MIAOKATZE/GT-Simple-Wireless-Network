// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.minecraft;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.miaokatze.gtswn.common.quantum.QuantumControllerIdentity;
import com.miaokatze.gtswn.common.quantum.QuantumIncorporationIdentity;
import com.miaokatze.gtswn.common.quantum.QuantumPolicyEpoch;
import com.miaokatze.gtswn.common.quantum.QuantumTileLifecycle;

@Mixin(TileEntity.class)
public abstract class QuantumIncorporationIdentityMixin implements QuantumIncorporationIdentity,
    QuantumControllerIdentity, QuantumPolicyEpoch.TrackedController, QuantumTileLifecycle.LifecycleTrackable {

    @Unique
    private String gtswn$incorporationIdentity = "";

    @Unique
    private String gtswn$controllerIdentity = "";

    @Unique
    private boolean gtswn$networkSafetyEnabled;

    @Unique
    private boolean gtswn$lifecycleValidated;

    @Override
    public boolean gtswn$isLifecycleValidated() {
        return gtswn$lifecycleValidated;
    }

    @Override
    public void gtswn$setLifecycleValidated(boolean validated) {
        gtswn$lifecycleValidated = validated;
    }

    @Override
    public boolean gtswn$isNetworkSafetyEnabled() {
        return gtswn$networkSafetyEnabled;
    }

    @Override
    public void gtswn$setNetworkSafetyEnabled(boolean enabled) {
        if (gtswn$networkSafetyEnabled == enabled) return;
        gtswn$networkSafetyEnabled = enabled;
        QuantumPolicyEpoch.controllerChanged((TileEntity) (Object) this);
    }

    @Override
    public String gtswn$getControllerIdentity() {
        return gtswn$controllerIdentity;
    }

    @Override
    public void gtswn$setControllerIdentity(String identity) {
        if (gtswn$controllerIdentity.equals(identity)) return;
        gtswn$controllerIdentity = identity;
        QuantumPolicyEpoch.controllerChanged((TileEntity) (Object) this);
    }

    @Override
    public String gtswn$getIncorporationIdentity() {
        return gtswn$incorporationIdentity;
    }

    @Override
    public void gtswn$setIncorporationIdentity(String identity) {
        gtswn$incorporationIdentity = identity;
    }

    @Inject(method = "writeToNBT", at = @At("RETURN"))
    private void gtswn$writeIdentity(NBTTagCompound tag, CallbackInfo callback) {
        boolean hasTags = !tag.hasNoTags();
        if (!gtswn$incorporationIdentity.isEmpty())
            tag.setString("GTSWN_IncorporationIdentity", gtswn$incorporationIdentity);
        else if (hasTags) tag.removeTag("GTSWN_IncorporationIdentity");
        if (!gtswn$controllerIdentity.isEmpty()) tag.setString("GTSWN_ControllerIdentity", gtswn$controllerIdentity);
        else if (hasTags) tag.removeTag("GTSWN_ControllerIdentity");
        if (gtswn$networkSafetyEnabled) tag.setBoolean("GTSWN_NetworkSafetyEnabled", true);
        else if (hasTags) tag.removeTag("GTSWN_NetworkSafetyEnabled");
    }

    @Inject(method = "readFromNBT", at = @At("RETURN"))
    private void gtswn$readIdentity(NBTTagCompound tag, CallbackInfo callback) {
        gtswn$incorporationIdentity = tag.getString("GTSWN_IncorporationIdentity");
        gtswn$controllerIdentity = tag.getString("GTSWN_ControllerIdentity");
        gtswn$networkSafetyEnabled = tag.getBoolean("GTSWN_NetworkSafetyEnabled");
        QuantumPolicyEpoch.controllerChanged((TileEntity) (Object) this);
    }

    @Inject(method = "invalidate", at = @At("HEAD"))
    private void gtswn$removeRegistration(CallbackInfo callback) {
        gtswn$lifecycleValidated = false;
        QuantumTileLifecycle.removed((TileEntity) (Object) this);
    }

    @Inject(method = "onChunkUnload", at = @At("HEAD"), remap = false)
    private void gtswn$unloadRegistration(CallbackInfo callback) {
        gtswn$lifecycleValidated = false;
        QuantumTileLifecycle.unloaded((TileEntity) (Object) this);
    }

    @Inject(method = "validate", at = @At("HEAD"))
    private void gtswn$validateRegistration(CallbackInfo callback) {
        TileEntity self = (TileEntity) (Object) this;
        if (gtswn$lifecycleValidated && self.getWorldObj() != null) return;
        if (self.getWorldObj() != null) gtswn$lifecycleValidated = true;
        QuantumTileLifecycle.validated(self);
    }
}
