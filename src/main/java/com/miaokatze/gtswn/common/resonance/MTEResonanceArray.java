// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlock;
import static gregtech.api.enums.HatchElement.InputBus;
import static gregtech.api.enums.HatchElement.InputHatch;
import static gregtech.api.util.GTStructureUtility.buildHatchAdder;

import java.util.List;
import java.util.UUID;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.structurelib.alignment.IAlignmentLimits;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;

import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEEnhancedMultiBlockBase;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.structure.error.ErrorType;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReason;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.tileentities.machines.RecipeCheckReason;

@IMetaTileEntity.SkipGenerateDescription
@IMetaTileEntity.SkipGenerateName
public final class MTEResonanceArray extends MTEEnhancedMultiBlockBase<MTEResonanceArray>
    implements ISurvivalConstructable, ResonanceProjector {

    private static final String MAIN = "array";
    private static final int DURATION = 600 * 20;

    private static final class Structure {

        static final ResonanceBlocks BLOCK = ResonanceBlocks.block;
        static final IStructureDefinition<MTEResonanceArray> DEFINITION = StructureDefinition
            .<MTEResonanceArray>builder()
            .addShape(MAIN, ResonanceShape.slices())
            .addElement(
                'F',
                buildHatchAdder(MTEResonanceArray.class).atLeast(InputHatch, InputBus)
                    .casingIndex(BLOCK.getTextureIndex(0))
                    .hint(1)
                    .buildAndChain(ofBlock(BLOCK, 0)))
            .addElement('S', ofBlock(BLOCK, 1))
            .addElement('C', ofBlock(BLOCK, 2))
            .addElement('P', ofBlock(BLOCK, 3))
            .build();
    }

    private ResonancePlan plan = ResonancePlan.preset(0);
    private String encoded = plan.encode();
    private ResonanceResult next;
    private List<ResonanceModel.Requirement> bill;
    private int normal, secondary;
    private byte display;
    private UUID published;
    private String missing = "";

    public MTEResonanceArray(int id, String name, String localName) {
        super(id, name, localName);
    }

    private MTEResonanceArray(String name) {
        super(name);
    }

    @Override
    public MTEResonanceArray newMetaEntity(IGregTechTileEntity tile) {
        return new MTEResonanceArray(mName);
    }

    @Override
    public String getLocalName() {
        return StatCollector.translateToLocal("gtswn.machine.resonance_array");
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        return ResonanceTooltip.create();
    }

    @Override
    public IStructureDefinition<MTEResonanceArray> getStructureDefinition() {
        return Structure.DEFINITION;
    }

    @Override
    protected IAlignmentLimits getInitialAlignmentLimits() {
        return (d, r, f) -> d.offsetY == 0 && r.isNotRotated() && f.isNotFlipped();
    }

    @Override
    public void construct(ItemStack stack, boolean hintsOnly) {
        buildPiece(MAIN, stack, hintsOnly, ResonanceShape.LEFT, ResonanceShape.ABOVE, 0);
    }

    @Override
    public int survivalConstruct(ItemStack stack, int budget, ISurvivalBuildEnvironment env) {
        return mMachine ? -1
            : survivalBuildPiece(MAIN, stack, ResonanceShape.LEFT, ResonanceShape.ABOVE, 0, budget, env, false, true);
    }

    @Override
    public void checkMachine(IGregTechTileEntity tile, ItemStack stack, List<StructureError> errors) {
        if (!checkPiece(MAIN, ResonanceShape.LEFT, ResonanceShape.ABOVE, 0, errors)) return;
        if (mInputHatches.isEmpty()) errors.add(StructureErrors.hatchCount(ErrorType.TOO_FEW, InputHatch, 0, 1));
        if (mInputBusses.isEmpty()) errors.add(StructureErrors.hatchCount(ErrorType.TOO_FEW, InputBus, 0, 1));
    }

    @Override
    public boolean getDefaultHasMaintenanceChecks() {
        return false;
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity tile, ForgeDirection side, ForgeDirection facing, int color,
        boolean active, boolean redstone) {
        ITexture frame = Textures.BlockIcons.getCasingTextureForId(ResonanceBlocks.block.getTextureIndex(0));
        return side == facing ? new ITexture[] { frame, active ? ResonanceBlocks.ON : ResonanceBlocks.OFF }
            : new ITexture[] { frame };
    }

    String configuredPlan() {
        return encoded;
    }

    String shortage() {
        return missing;
    }

    void configure(String value) {
        if (encoded.equals(value)) return;
        ResonancePlan candidate = ResonancePlan.decode(value);
        if (candidate == null) return;
        plan = candidate;
        encoded = plan.encode();
        next = null;
        bill = null;
        missing = "";
        markDirty();
        scheduleRecipeCheck(RecipeCheckReason.IMMEDIATE);
    }

    @Override
    public CheckRecipeResult checkProcessing() {
        UUID owner = getBaseMetaTileEntity().getOwnerUuid();
        if (owner == null || (owner.getMostSignificantBits() | owner.getLeastSignificantBits()) == 0)
            return CheckRecipeResultRegistry.NO_RECIPE;
        if (next == null) next = ResonanceModel.calc(plan);
        if (!next.canStart) return CheckRecipeResultRegistry.NO_RECIPE;
        if (bill == null) bill = ResonanceModel.requirements(plan);
        missing = ResonanceInputs.consume(bill, getStoredFluids(), getStoredInputs());
        if (!missing.isEmpty()) return CheckRecipeResultRegistry.NO_RECIPE;
        updateSlots();
        mMaxProgresstime = DURATION;
        mEUt = 0;
        mEfficiencyIncrease = 10000;
        normal = next.R;
        secondary = next.S;
        published = null;
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    @Override
    public void endRecipeProcessing() {
        super.endRecipeProcessing();
        // A processing-aware hatch can reject extraction after the native input pass.
        if (!getCheckRecipeResult().wasSuccessful() && mMaxProgresstime > 0) {
            mMaxProgresstime = 0;
            mProgresstime = 0;
            ResonanceRelief.deactivate(this);
        }
    }

    @Override
    public void onPostTick(IGregTechTileEntity tile, long tick) {
        super.onPostTick(tile, tick);
        if (!tile.isServerSide()) return;
        if (!mMachine || mMaxProgresstime != DURATION || getmStartUpCheck() >= 0) {
            if (display != 0 || published != null) detach();
            return;
        }
        UUID owner = tile.getOwnerUuid();
        if (owner == null) {
            detach();
        } else if (!owner.equals(published)) {
            ResonanceRelief.activate(this, owner, normal, secondary);
            published = owner;
            display = (byte) (1 + (normal + secondary) / 2);
        }
    }

    private void detach() {
        if (published != null) ResonanceRelief.deactivate(this);
        published = null;
        display = 0;
    }

    @Override
    public void stopMachine(ShutDownReason reason) {
        super.stopMachine(reason);
        detach();
    }

    @Override
    public void onRemoval() {
        detach();
        super.onRemoval();
    }

    @Override
    public void onUnload() {
        detach();
        super.onUnload();
    }

    @Override
    public byte getUpdateData() {
        return display;
    }

    @Override
    public void onValueUpdate(byte value) {
        display = value;
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        tag.setString("resonancePlan", encoded);
        tag.setInteger("resonanceNormal", normal);
        tag.setInteger("resonanceSecondary", secondary);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        ResonancePlan loaded = ResonancePlan.decode(tag.getString("resonancePlan"));
        if (loaded != null) {
            plan = loaded;
            encoded = plan.encode();
            next = null;
            bill = null;
        }
        normal = Math.max(0, Math.min(100, tag.getInteger("resonanceNormal")));
        secondary = Math.max(0, Math.min(100, tag.getInteger("resonanceSecondary")));
    }

    @Override
    protected boolean forceUseMui2() {
        return true;
    }

    @Override
    protected MTEMultiBlockBaseGui<?> getGui() {
        return new ResonanceGui(this);
    }
}
