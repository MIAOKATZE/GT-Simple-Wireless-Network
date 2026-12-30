// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import appeng.me.Grid;
import appeng.me.GridStorage;

/** Read the real native storage without invoking a node's serialization or native save callbacks. */
@Mixin(value = Grid.class, remap = false)
public interface MonitorGridStorageAccessor {

    @Accessor(value = "myStorage", remap = false)
    GridStorage gtswn$getMonitorStorage();
}
