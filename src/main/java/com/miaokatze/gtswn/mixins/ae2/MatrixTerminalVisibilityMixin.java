// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.sugar.Local;
import com.miaokatze.gtswn.common.assembly.MatrixAssemblyMember;

import appeng.api.config.SecurityPermissions;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.parts.IInterfaceTerminal;
import appeng.api.util.IInterfaceViewable;
import appeng.container.implementations.ContainerInterfaceTerminal;
import appeng.core.sync.AppEngPacket;
import appeng.core.sync.network.INetworkInfo;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/** AE2's Alt button sends the same request for every entry, but only handles IInterfaceHost itself. */
@Pseudo
@Mixin(targets = "appeng.core.sync.packets.PacketToggleInterfaceVisibility", remap = false)
public abstract class MatrixTerminalVisibilityMixin {

    @Shadow
    @Final
    private int dim;
    @Shadow
    @Final
    private int side;

    @Inject(
        method = "serverPacketData(Lappeng/core/sync/network/INetworkInfo;Lappeng/core/sync/AppEngPacket;Lnet/minecraft/entity/player/EntityPlayer;)V",
        at = @At(
            value = "INVOKE",
            target = "Lappeng/util/Platform;getPartFromTE(Lnet/minecraft/tileentity/TileEntity;Lnet/minecraftforge/common/util/ForgeDirection;)Lappeng/api/parts/IPart;"),
        require = 1)
    private void gtswn$toggleMatrix(INetworkInfo network, AppEngPacket packet, EntityPlayer player,
        CallbackInfo callback, @Local TileEntity tile) {
        if (side != ForgeDirection.UNKNOWN.ordinal() || !(tile instanceof IGregTechTileEntity)
            || !(player.openContainer instanceof ContainerInterfaceTerminal)) return;
        Object machine = ((IGregTechTileEntity) tile).getMetaTileEntity();
        if (!(machine instanceof MatrixAssemblyMember) || !(machine instanceof IInterfaceViewable)) return;
        ContainerInterfaceTerminal terminal = (ContainerInterfaceTerminal) player.openContainer;
        MatrixTerminalAccessor access = (MatrixTerminalAccessor) (Object) terminal;
        IInterfaceViewable entry = (IInterfaceViewable) machine;
        if (tile.isInvalid() || tile.getWorldObj().provider.dimensionId != dim
            || entry.getTileEntity() != tile
            || !terminal.isValidContainer()
            || terminal.getPlayerInv().player != player
            || !access.gtswn$tracked()
                .containsKey(entry))
            return;

        IGridNode anchor = ((IInterfaceTerminal) terminal.getTarget()).getActionableNode();
        IGridNode target = entry.getGridNode(ForgeDirection.UNKNOWN);
        if (anchor == null || !anchor.isActive()
            || anchor.getGrid() != access.gtswn$terminalGrid()
            || target == null
            || !target.isActive()) return;
        IGrid grid = target.getGrid();
        if (grid != anchor.getGrid() && !access.gtswn$reachableGrids()
            .contains(grid)) return;
        ISecurityGrid origin = anchor.getGrid()
            .getCache(ISecurityGrid.class);
        ISecurityGrid destination = grid.getCache(ISecurityGrid.class);
        if (!origin.hasPermission(player, SecurityPermissions.BUILD)
            || !destination.hasPermission(player, SecurityPermissions.BUILD)) return;

        if (((MatrixAssemblyMember) machine).matrixPort()
            .setTerminalVisible(!entry.shouldDisplay())) terminal.scheduleUpdate();
    }
}
