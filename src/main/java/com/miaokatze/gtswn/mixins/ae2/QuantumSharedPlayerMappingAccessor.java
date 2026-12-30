// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import appeng.core.worlddata.IWorldPlayerMapping;

@Mixin(targets = "appeng.core.worlddata.PlayerData", remap = false)
public interface QuantumSharedPlayerMappingAccessor {

    @Accessor("playerMapping")
    IWorldPlayerMapping gtswn$sharedPlayerMapping();
}
