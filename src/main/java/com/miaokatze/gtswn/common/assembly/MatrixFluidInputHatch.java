// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.assembly;

import static appeng.util.item.AEFluidStackType.FLUID_STACK_TYPE;
import static appeng.util.item.AEItemStackType.ITEM_STACK_TYPE;

import java.util.UUID;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTankInfo;

import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblyBinding;
import com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblySession;

import appeng.api.implementations.IPowerChannelState;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.networking.events.MENetworkBootingStatusChange;
import appeng.api.networking.events.MENetworkChannelsChanged;
import appeng.api.networking.events.MENetworkEventSubscribe;
import appeng.api.networking.events.MENetworkPowerStatusChange;
import appeng.api.storage.data.IAEStackType;
import appeng.api.util.AECableType;
import appeng.api.util.DimensionalCoord;
import appeng.api.util.IInterfaceViewable;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.interfaces.IDataCopyable;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import io.netty.buffer.ByteBuf;

/** One physical ordered fluid store; AE delivers whole packages and downstream consumers may drain. */
@IMetaTileEntity.SkipGenerateDescription
public final class MatrixFluidInputHatch extends MTEHatchInput implements MatrixAssemblyMember, IGridProxyable,
    ICraftingProvider, IPowerChannelState, IInterfaceViewable, IDataCopyable {

    private final MatrixAssemblyPort matrix = new MatrixAssemblyPort(this);
    private final IInventory interfacePatterns = new MatrixPatternInventoryAdapter(matrix);
    private final boolean mirror;
    private final com.gtnewhorizons.modularui.common.fluid.FluidStackTank sealedTank = new com.gtnewhorizons.modularui.common.fluid.FluidStackTank(
        () -> null,
        fluid -> {},
        0);

    public MatrixFluidInputHatch(int id, String name, String localName) {
        this(id, name, localName, false);
    }

    public MatrixFluidInputHatch(int id, String name, String localName, boolean mirror) {
        super(id, 0, name, localName, 6);
        this.mirror = mirror;
    }

    private MatrixFluidInputHatch(String name, String[] description, ITexture[][][] textures, boolean mirror) {
        super(name, 0, 6, description, textures);
        this.mirror = mirror;
    }

    @Override
    public MatrixFluidInputHatch newMetaEntity(IGregTechTileEntity tile) {
        return new MatrixFluidInputHatch(mName, mDescriptionArray, mTextures, mirror);
    }

    @Override
    public String getLocalName() {
        return StatCollector.translateToLocal(mirror ? "gtswn.matrix.fluid.mirror.name" : "gtswn.matrix.fluid.name");
    }

    @Override
    public String[] getDescription() {
        return MatrixAssemblyUi.description(true, mirror);
    }

    @Override
    public MatrixAssemblyPort matrixPort() {
        return matrix;
    }

    @Override
    public UUID orderedMemberId() {
        return matrix.memberId();
    }

    @Override
    public NativeAssemblyBinding orderedAssemblyBinding() {
        return matrix.group();
    }

    @Override
    public void orderedAssemblyStructureChecked(NativeAssemblySession session, boolean formed) {
        matrix.structureChecked(session, formed);
    }

    @Override
    public boolean matrixFluid() {
        return true;
    }

    @Override
    public boolean matrixMirror() {
        return mirror;
    }

    @Override
    public ItemStack[] matrixNativeItems() {
        return new ItemStack[0];
    }

    @Override
    public FluidStack matrixNativeFluid() {
        return mFluid;
    }

    @Override
    public ItemStack matrixItem() {
        return null;
    }

    @Override
    public FluidStack matrixFluidStack() {
        return mFluid == null ? null : mFluid.copy();
    }

    @Override
    public void matrixSetItem(ItemStack stack) {
        if (stack != null) throw new IllegalArgumentException("Fluid member cannot own items");
    }

    @Override
    public void matrixSetFluid(FluidStack fluid) {
        mFluid = fluid;
    }

    @Override
    public FluidStack getFillableStack() {
        return matrix.permitsInputAccess() ? matrix.inputMember()
            .matrixNativeFluid() : null;
    }

    @Override
    public FluidStack getDrainableStack() {
        return getFillableStack();
    }

    @Override
    public FluidStack getFluid() {
        return getFillableStack();
    }

    @Override
    public int getFluidAmount() {
        FluidStack stored = getFillableStack();
        return stored == null ? 0 : stored.amount;
    }

    @Override
    public FluidStack setFillableStack(FluidStack fluid) {
        if (!matrix.permitsMutationAccess()) return getFillableStack();
        FluidStack stored = getFillableStack();
        if (stored != null
            && (fluid == null || fluid.amount >= 0 && fluid.amount <= stored.amount && stored.isFluidEqual(fluid))) {
            matrix.inputMember()
                .matrixSetFluid(fluid);
            matrix.inputMember()
                .matrixPort()
                .changed();
            matrix.changed();
        }
        return getFillableStack();
    }

    @Override
    public FluidStack setDrainableStack(FluidStack fluid) {
        return setFillableStack(fluid);
    }

    @Override
    public int fill(FluidStack fluid, boolean doFill) {
        return 0;
    }

    @Override
    public FluidStack drain(int amount, boolean doDrain) {
        if (amount <= 0) return null;
        if (doDrain && !matrix.permitsMutationAccess()) return null;
        FluidStack stored = getFillableStack();
        if (stored == null) return null;
        FluidStack removed = stored.copy();
        removed.amount = Math.min(amount, stored.amount);
        if (doDrain) {
            stored.amount -= removed.amount;
            if (stored.amount <= 0) matrix.inputMember()
                .matrixSetFluid(null);
            matrix.inputMember()
                .matrixPort()
                .changed();
            matrix.changed();
        }
        return removed;
    }

    @Override
    public FluidStack drain(ForgeDirection side, int amount, boolean doDrain) {
        return side == null ? null : drain(amount, doDrain);
    }

    @Override
    public FluidStack drain(ForgeDirection side, FluidStack fluid, boolean doDrain) {
        FluidStack stored = getFillableStack();
        if (side == null || fluid == null || stored == null || !stored.isFluidEqual(fluid)) return null;
        return drain(fluid.amount, doDrain);
    }

    @Override
    public boolean isLiquidInput(ForgeDirection side) {
        return false;
    }

    @Override
    public boolean isLiquidOutput(ForgeDirection side) {
        return side != null;
    }

    @Override
    public boolean canFill(ForgeDirection side, Fluid fluid) {
        return false;
    }

    @Override
    public boolean canDrain(ForgeDirection side, Fluid fluid) {
        FluidStack stored = getFillableStack();
        return side != null && stored != null && stored.amount > 0 && (fluid == null || stored.getFluid() == fluid);
    }

    @Override
    public FluidTankInfo[] getTankInfo(ForgeDirection side) {
        if (side == null || !matrix.permitsInputAccess()) return new FluidTankInfo[0];
        FluidStack stored = getFillableStack();
        return new FluidTankInfo[] { new FluidTankInfo(stored == null ? null : stored.copy(), getCapacity()) };
    }

    @Override
    public int getCapacity() {
        return Integer.MAX_VALUE;
    }

    @Override
    public boolean canTankBeFilled() {
        return false;
    }

    @Override
    public boolean canTankBeEmptied() {
        return false;
    }

    @Override
    public boolean doesFillContainers() {
        return false;
    }

    @Override
    public boolean doesEmptyContainers() {
        return false;
    }

    @Override
    public com.gtnewhorizons.modularui.common.fluid.FluidStackTank getFluidTank() {
        return sealedTank;
    }

    @Override
    public ItemStack[] getRealInventory() {
        return new ItemStack[0];
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        return null;
    }

    @Override
    public void setInventorySlotContents(int slot, ItemStack stack) {}

    @Override
    public ItemStack decrStackSize(int slot, int amount) {
        return null;
    }

    @Override
    public boolean isItemValidForSlot(int slot, ItemStack stack) {
        return false;
    }

    @Override
    public boolean allowPutStack(IGregTechTileEntity tile, int slot, ForgeDirection side, ItemStack stack) {
        return false;
    }

    @Override
    public boolean allowPullStack(IGregTechTileEntity tile, int slot, ForgeDirection side, ItemStack stack) {
        return false;
    }

    @Override
    public int[] getAccessibleSlotsFromSide(int side) {
        return new int[0];
    }

    @Override
    public void onScrewdriverRightClick(ForgeDirection side, EntityPlayer player, float x, float y, float z,
        ItemStack tool) {
        matrix.open(player);
    }

    @Override
    public boolean onWrenchRightClick(ForgeDirection side, ForgeDirection wrenchSide, EntityPlayer player, float x,
        float y, float z, ItemStack tool) {
        if (!matrix.canDismantle()) {
            player.addChatComponentMessage(new ChatComponentTranslation("gtswn.matrix.dismantle_blocked"));
            return false;
        }
        return super.onWrenchRightClick(side, wrenchSide, player, x, y, z, tool);
    }

    @Override
    public boolean onRightclick(IGregTechTileEntity tile, EntityPlayer player) {
        if (!matrix.tryBindDataStick(player)) matrix.open(player);
        return true;
    }

    @Override
    public void onLeftclick(IGregTechTileEntity tile, EntityPlayer player) {
        matrix.copyToDataStick(player);
    }

    @Override
    protected boolean useMui2() {
        return true;
    }

    @Override
    protected boolean forceUseMui2() {
        return true;
    }

    @Override
    public ModularPanel buildUI(PosGuiData data, PanelSyncManager sync, UISettings settings) {
        return new MatrixAssemblyUi(this).build(data, sync, settings);
    }

    @Override
    public void onFirstTick(IGregTechTileEntity tile) {
        super.onFirstTick(tile);
        matrix.ready();
    }

    @Override
    public void onPostTick(IGregTechTileEntity tile, long timer) {
        if (tile.isServerSide()) {
            updateSlots();
            matrix.tick(timer);
        }
    }

    @Override
    public void updateSlots() {
        if (mFluid != null && mFluid.amount <= 0) mFluid = null;
    }

    @Override
    public void onRemoval() {
        matrix.removed();
        super.onRemoval();
    }

    @Override
    public void onUnload() {
        matrix.removed();
        super.onUnload();
    }

    @Override
    public void onBlockDestroyed() {
        matrix.dropContents();
        super.onBlockDestroyed();
    }

    @Override
    public void saveNBTData(NBTTagCompound nbt) {
        super.saveNBTData(nbt);
        matrix.save(nbt);
    }

    @Override
    public void loadNBTData(NBTTagCompound nbt) {
        super.loadNBTData(nbt);
        matrix.load(nbt);
    }

    @Override
    public void writeToStream(ByteBuf buffer) {
        super.writeToStream(buffer);
        buffer.writeByte(matrix.connectionMask());
    }

    @Override
    public void readFromStream(ByteBuf buffer) {
        super.readFromStream(buffer);
        matrix.readConnectionMask(buffer.readUnsignedByte());
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(IIconRegister register) {
        super.registerIcons(register);
        MatrixAssemblyTextures.init();
    }

    @Override
    public ITexture[] getTexturesActive(ITexture base) {
        return MatrixAssemblyTextures.front(this, base);
    }

    @Override
    public ITexture[] getTexturesInactive(ITexture base) {
        return MatrixAssemblyTextures.front(this, base);
    }

    @Override
    public AENetworkProxy getProxy() {
        return matrix.getProxy();
    }

    @Override
    public IGridNode getGridNode(ForgeDirection side) {
        return matrix.group() != null && matrix.group()
            .isMirror() ? null : matrix.node();
    }

    @Override
    public DimensionalCoord getLocation() {
        return matrix.location();
    }

    @Override
    public int rows() {
        return MatrixPatternInventory.ROWS;
    }

    @Override
    public int rowSize() {
        return MatrixPatternInventory.COLUMNS;
    }

    @Override
    public IInventory getPatterns() {
        return interfacePatterns;
    }

    @Override
    public String getName() {
        return matrix.displayName();
    }

    @Override
    public TileEntity getTileEntity() {
        return (TileEntity) getBaseMetaTileEntity();
    }

    @Override
    public boolean shouldDisplay() {
        return !mirror && matrix.group() != null
            && !matrix.group()
                .isMirror()
            && matrix.group()
                .master() == this;
    }

    @Override
    public boolean allowsPatternOptimization() {
        return false;
    }

    private static final class SupportedStackTypes {

        static final IAEStackType<?>[] ALL = new IAEStackType<?>[] { ITEM_STACK_TYPE, FLUID_STACK_TYPE };
    }

    @Override
    public IAEStackType<?>[] getSupportedStackTypes() {
        return SupportedStackTypes.ALL;
    }

    @Override
    public ItemStack getSelfRep() {
        return getStackForm(1);
    }

    @Override
    public void gridChanged() {
        matrix.networkChanged();
    }

    @MENetworkEventSubscribe
    public void onPowerStatusChange(MENetworkPowerStatusChange event) {
        matrix.networkChanged();
    }

    @MENetworkEventSubscribe
    public void onChannelsChanged(MENetworkChannelsChanged event) {
        matrix.networkChanged();
    }

    @MENetworkEventSubscribe
    public void onBootingStatusChange(MENetworkBootingStatusChange event) {
        matrix.networkChanged();
    }

    @Override
    public void securityBreak() {}

    @Override
    public AECableType getCableConnectionType(ForgeDirection side) {
        return matrix.cableType(side);
    }

    @Override
    public void onFacingChange() {
        super.onFacingChange();
        matrix.facingChanged();
    }

    @Override
    public void onMachineBlockUpdate() {
        super.onMachineBlockUpdate();
        matrix.networkChanged();
    }

    @Override
    public boolean isPowered() {
        return getProxy().isPowered();
    }

    @Override
    public boolean isActive() {
        return getProxy().isActive();
    }

    @Override
    public void provideCrafting(ICraftingProviderHelper helper) {
        matrix.provideCrafting(helper);
    }

    @Override
    public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting table) {
        return matrix.pushPattern(details, table);
    }

    @Override
    public boolean isBusy() {
        return matrix.busy();
    }

    @Override
    public String getCopiedDataIdentifier(EntityPlayer player) {
        return MatrixMirrorLink.DATA_TYPE;
    }

    @Override
    public NBTTagCompound getCopiedData(EntityPlayer player) {
        return matrix.copySource();
    }

    @Override
    public boolean pasteCopiedData(EntityPlayer player, NBTTagCompound nbt) {
        return matrix.bindMirror(nbt);
    }
}
