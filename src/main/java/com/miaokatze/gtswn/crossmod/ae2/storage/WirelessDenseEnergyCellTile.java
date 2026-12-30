// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.ae2.storage;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.miaokatze.gtswn.common.storage.WirelessStorageKind;

import appeng.api.config.AccessRestriction;
import appeng.tile.TileEvent;
import appeng.tile.events.TileEventType;
import appeng.tile.networking.TileDenseEnergyCell;
import appeng.util.SettingsFrom;

public final class WirelessDenseEnergyCellTile extends TileDenseEnergyCell implements WirelessEnergyCell {

    private final WirelessEnergyCellState wireless = new WirelessEnergyCellState(
        this,
        WirelessStorageKind.DENSE_ENERGY_CELL);

    @Override
    public WirelessEnergyCellState wirelessState() {
        return wireless;
    }

    @Override
    public void onPlacement(ItemStack stack, EntityPlayer player, int side) {
        wireless.place(player, () -> super.onPlacement(stack, player, side));
    }

    @Override
    public void uploadSettings(SettingsFrom from, NBTTagCompound tag) {
        NBTTagCompound accepted = wireless.settingsForInstallation(from, tag);
        if (accepted != null) super.uploadSettings(from, accepted);
    }

    @Override
    public NBTTagCompound downloadSettings(SettingsFrom from) {
        return wireless.forDrop(from, super.downloadSettings(from));
    }

    @Override
    @TileEvent(TileEventType.WORLD_NBT_READ)
    public void readFromNBT_TileEnergyCell(NBTTagCompound tag) {
        super.readFromNBT_TileEnergyCell(wireless.fromSave(tag));
    }

    @Override
    public void onReady() {
        wireless.ensureDeadline();
        super.onReady();
    }

    @Override
    public AccessRestriction getPowerFlow() {
        return AccessRestriction.READ;
    }
}
