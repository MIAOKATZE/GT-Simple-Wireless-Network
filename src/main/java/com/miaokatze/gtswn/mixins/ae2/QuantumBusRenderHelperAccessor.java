// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import appeng.client.render.BusRenderHelper;

@Mixin(value = BusRenderHelper.class, remap = false)
public interface QuantumBusRenderHelperAccessor {

    @Invoker("renderThis")
    boolean gtswn$renderThis();
}
