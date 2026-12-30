// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.items;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.EnumAction;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

import com.miaokatze.gtswn.common.baubles.TerminalAcquisitionHint;
import com.miaokatze.gtswn.common.baubles.TerminalBaubles;

import appeng.api.features.IWirelessTermHandler;
import appeng.api.util.IConfigManager;
import appeng.util.ConfigManager;
import baubles.api.BaubleType;
import baubles.api.IBauble;
import baubles.api.expanded.IBaubleExpanded;
import cpw.mods.fml.common.Optional;

/** Shared Baubles and AE2 wireless-terminal stub boilerplate for GTSWN handheld tools. */
@Optional.InterfaceList({ @Optional.Interface(iface = "baubles.api.IBauble", modid = "Baubles"),
    @Optional.Interface(iface = "baubles.api.expanded.IBaubleExpanded", modid = "Baubles") })
public abstract class AbstractWirelessHandheldItem extends Item
    implements IBauble, IBaubleExpanded, IWirelessTermHandler {

    private final int baubleTypeIndex;
    private final boolean bowUseAction;

    protected AbstractWirelessHandheldItem(int baubleTypeIndex) {
        this(baubleTypeIndex, true);
    }

    protected AbstractWirelessHandheldItem(int baubleTypeIndex, boolean bowUseAction) {
        this.baubleTypeIndex = baubleTypeIndex;
        this.bowUseAction = bowUseAction;
        setCreativeTab(CreativeTabs.tabMisc);
        setMaxStackSize(1);
    }

    @Override
    public EnumAction getItemUseAction(ItemStack stack) {
        return bowUseAction ? EnumAction.bow : super.getItemUseAction(stack);
    }

    @Override
    public int getMaxItemUseDuration(ItemStack stack) {
        return bowUseAction ? 72000 : super.getMaxItemUseDuration(stack);
    }

    protected static NBTTagCompound ensureStackTag(ItemStack stack) {
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        return stack.getTagCompound();
    }

    @Override
    public void onUpdate(ItemStack stack, World world, Entity entity, int slot, boolean held) {
        TerminalAcquisitionHint.observe(stack, entity);
    }

    @Override
    public boolean canHandle(ItemStack stack) {
        return false;
    }

    @Override
    public boolean hasPower(EntityPlayer player, double amount, ItemStack stack) {
        return false;
    }

    @Override
    public boolean usePower(EntityPlayer player, double amount, ItemStack stack) {
        return false;
    }

    @Override
    public IConfigManager getConfigManager(ItemStack stack) {
        return new ConfigManager((manager, settingName, newValue) -> {});
    }

    @Override
    public String getEncryptionKey(ItemStack stack) {
        return "";
    }

    @Override
    public void setEncryptionKey(ItemStack stack, String key, String name) {}

    @Override
    @Optional.Method(modid = "Baubles")
    public BaubleType getBaubleType(ItemStack stack) {
        return BaubleType.UNIVERSAL;
    }

    @Override
    @Optional.Method(modid = "Baubles")
    public String[] getBaubleTypes(ItemStack stack) {
        return new String[] { TerminalBaubles.TYPES[baubleTypeIndex] };
    }

    @Override
    @Optional.Method(modid = "Baubles")
    public void onWornTick(ItemStack stack, EntityLivingBase player) {
        TerminalAcquisitionHint.observe(stack, player);
    }

    @Override
    @Optional.Method(modid = "Baubles")
    public void onEquipped(ItemStack stack, EntityLivingBase player) {
        TerminalBaubles.onEquipped(stack, player);
    }

    @Override
    @Optional.Method(modid = "Baubles")
    public void onUnequipped(ItemStack stack, EntityLivingBase player) {}

    @Override
    @Optional.Method(modid = "Baubles")
    public boolean canEquip(ItemStack stack, EntityLivingBase player) {
        return stack != null && stack.stackSize == 1;
    }

    @Override
    @Optional.Method(modid = "Baubles")
    public boolean canUnequip(ItemStack stack, EntityLivingBase player) {
        return true;
    }
}
