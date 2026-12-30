// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import appeng.parts.CableBusContainer;
import appeng.tile.networking.TileCableBus;

/** Restore the original live container after a failed quantum-node replacement. */
@Mixin(value = TileCableBus.class, remap = false)
public interface TileCableBusAccessor {

    @Accessor("cb")
    void gtswn$setCableBus(CableBusContainer container);
}
