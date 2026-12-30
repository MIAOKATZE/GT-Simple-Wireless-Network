// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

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
