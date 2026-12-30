// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import appeng.core.worlddata.IWorldPlayerMapping;

@Mixin(targets = "appeng.core.worlddata.PlayerData", remap = false)
public interface QuantumSharedPlayerMappingAccessor {

    @Accessor("playerMapping")
    IWorldPlayerMapping gtswn$sharedPlayerMapping();
}
