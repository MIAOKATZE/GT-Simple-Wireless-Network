// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import java.util.Map;
import java.util.Set;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import appeng.api.networking.IGrid;
import appeng.api.util.IInterfaceViewable;
import appeng.container.implementations.ContainerInterfaceTerminal;

@Mixin(value = ContainerInterfaceTerminal.class, remap = false)
public interface MatrixTerminalAccessor {

    @Accessor("tracked")
    Map<IInterfaceViewable, ?> gtswn$tracked();

    @Accessor("grid")
    IGrid gtswn$terminalGrid();

    @Invoker("collectReachableGrids")
    Set<IGrid> gtswn$reachableGrids();
}
