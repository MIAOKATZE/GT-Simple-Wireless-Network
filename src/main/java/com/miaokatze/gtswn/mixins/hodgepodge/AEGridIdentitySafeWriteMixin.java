// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.hodgepodge;

import org.spongepowered.asm.mixin.Mixin;

import com.miaokatze.gtswn.common.monitoring.ae.AEGridIdentityData;
import com.mitchej123.hodgepodge.mixins.interfaces.SafeWriteNBT;

@Mixin(value = AEGridIdentityData.class, remap = false)
public abstract class AEGridIdentitySafeWriteMixin implements SafeWriteNBT {
}
