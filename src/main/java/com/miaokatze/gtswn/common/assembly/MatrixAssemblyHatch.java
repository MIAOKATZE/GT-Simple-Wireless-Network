// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.assembly;

import static appeng.util.item.AEFluidStackType.FLUID_STACK_TYPE;
import static appeng.util.item.AEItemStackType.ITEM_STACK_TYPE;

import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblyBinding;
import com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblySession;

import appeng.api.implementations.IPowerChannelState;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.storage.data.IAEStackType;
import appeng.api.util.AECableType;
import appeng.api.util.DimensionalCoord;
import appeng.api.util.IInterfaceViewable;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import gregtech.api.interfaces.IDataCopyable;

/** Shared AE2, ordered-assembly, and data-copyable defaults for physical matrix input hatches and buses. */
interface MatrixAssemblyHatch extends MatrixAssemblyMember, IGridProxyable, ICraftingProvider, IPowerChannelState,
    IInterfaceViewable, IDataCopyable {

    final class SupportedStackTypes {

        static final IAEStackType<?>[] ALL = new IAEStackType<?>[] { ITEM_STACK_TYPE, FLUID_STACK_TYPE };

        private SupportedStackTypes() {}
    }

    @Override
    default UUID orderedMemberId() {
        return matrixPort().memberId();
    }

    @Override
    default NativeAssemblyBinding orderedAssemblyBinding() {
        return matrixPort().group();
    }

    @Override
    default void orderedAssemblyStructureChecked(NativeAssemblySession session, boolean formed) {
        matrixPort().structureChecked(session, formed);
    }

    @Override
    default AENetworkProxy getProxy() {
        return matrixPort().getProxy();
    }

    @Override
    default IGridNode getGridNode(ForgeDirection side) {
        MatrixAssemblyPort port = matrixPort();
        return port.group() != null && port.group()
            .isMirror() ? null : port.node();
    }

    @Override
    default DimensionalCoord getLocation() {
        return matrixPort().location();
    }

    @Override
    default int rows() {
        return MatrixPatternInventory.ROWS;
    }

    @Override
    default int rowSize() {
        return MatrixPatternInventory.COLUMNS;
    }

    @Override
    default String getName() {
        return matrixPort().displayName();
    }

    @Override
    default String getRawName() {
        return matrixPort().rawDisplayName();
    }

    @Override
    default TileEntity getTileEntity() {
        return (TileEntity) getBaseMetaTileEntity();
    }

    @Override
    default boolean shouldDisplay() {
        MatrixAssemblyPort port = matrixPort();
        return !matrixMirror() && port.group() != null
            && !port.group()
                .isMirror()
            && port.group()
                .master() == this;
    }

    @Override
    default boolean allowsPatternOptimization() {
        return false;
    }

    @Override
    default IAEStackType<?>[] getSupportedStackTypes() {
        return SupportedStackTypes.ALL;
    }

    @Override
    default void gridChanged() {
        matrixPort().networkChanged();
    }

    @Override
    default void securityBreak() {}

    @Override
    default AECableType getCableConnectionType(ForgeDirection side) {
        return matrixPort().cableType(side);
    }

    @Override
    default boolean isPowered() {
        return getProxy().isPowered();
    }

    @Override
    default boolean isActive() {
        return getProxy().isActive();
    }

    @Override
    default void provideCrafting(ICraftingProviderHelper helper) {
        matrixPort().provideCrafting(helper);
    }

    @Override
    default boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting table) {
        return matrixPort().pushPattern(details, table);
    }

    @Override
    default boolean isBusy() {
        return matrixPort().busy();
    }

    @Override
    default String getCopiedDataIdentifier(EntityPlayer player) {
        return MatrixMirrorLink.DATA_TYPE;
    }

    @Override
    default NBTTagCompound getCopiedData(EntityPlayer player) {
        return matrixPort().copySource();
    }

    @Override
    default boolean pasteCopiedData(EntityPlayer player, NBTTagCompound nbt) {
        return matrixPort().bindMirror(nbt);
    }
}
