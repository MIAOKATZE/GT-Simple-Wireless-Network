// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.enderio;

import java.util.List;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.miaokatze.gtswn.crossmod.enderio.storage.WirelessCapBankNetworkAccess;
import com.miaokatze.gtswn.crossmod.enderio.storage.WirelessCapBankTile;

import crazypants.enderio.machine.capbank.TileCapBank;
import crazypants.enderio.machine.capbank.network.CapBankNetwork;
import crazypants.enderio.machine.capbank.network.ICapBankNetwork;

@Mixin(value = CapBankNetwork.class, remap = false)
public abstract class WirelessCapBankNetworkMixin implements WirelessCapBankNetworkAccess {

    @Shadow
    @Final
    private List<TileCapBank> capBanks;

    @Shadow
    private long energyStored;

    @Shadow
    private void distributeEnergyToBanks() {
        throw new AssertionError();
    }

    @Unique
    private long gtswn$lastDistributed;

    @Unique
    private int gtswn$lastMemberCount;

    @Inject(method = "doNetworkTick", at = @At("HEAD"), cancellable = true, require = 1)
    private void gtswn$refill(CallbackInfo ci) {
        if (capBanks.isEmpty()) {
            // A network dismantled after registration can still have an end-of-tick callback queued.
            if (gtswn$lastMemberCount > 0) ci.cancel();
        } else if (capBanks.get(0) instanceof WirelessCapBankTile) {
            ((WirelessCapBankTile) capBanks.get(0)).tickWirelessNetwork((ICapBankNetwork) (Object) this);
        }
    }

    @Inject(method = "distributeEnergyToBanks", at = @At("HEAD"), cancellable = true, require = 1)
    private void gtswn$preserveRemainder(CallbackInfo ci) {
        int count = capBanks.size();
        if (count == 0 || !(capBanks.get(0) instanceof WirelessCapBankTile)) return;
        gtswn$lastDistributed = energyStored;
        gtswn$lastMemberCount = count;
        int perBank = (int) (energyStored / count);
        int remainder = (int) (energyStored % count);
        // Native assigns the remainder to the first member; its setter clamps at the single-block limit.
        if ((long) perBank + remainder <= capBanks.get(0)
            .getMaxEnergyStored()) return;
        for (int i = 0; i < count; i++) {
            capBanks.get(i)
                .setEnergyStored(perBank + (i < remainder ? 1 : 0));
        }
        ci.cancel();
    }

    @Override
    public void gtswn$flushWirelessShares() {
        if (gtswn$lastDistributed != energyStored || gtswn$lastMemberCount != capBanks.size()) {
            distributeEnergyToBanks();
        }
    }
}
