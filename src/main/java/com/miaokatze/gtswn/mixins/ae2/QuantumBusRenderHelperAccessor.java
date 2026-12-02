// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import appeng.client.render.BusRenderHelper;

@Mixin(value = BusRenderHelper.class, remap = false)
public interface QuantumBusRenderHelperAccessor {

    @Invoker("renderThis")
    boolean gtswn$renderThis();
}
