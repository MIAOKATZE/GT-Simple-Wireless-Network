// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.crossmod.enderio.storage;

import net.minecraft.nbt.NBTTagCompound;

import com.miaokatze.gtswn.common.storage.WirelessStorageKind;

import crazypants.enderio.machine.capbank.CapBankType;

/** Distinct network UIDs without adding metadata to Ender IO's block or creative tab. */
final class WirelessCapBankType extends CapBankType {

    static final WirelessCapBankType STANDARD = new WirelessCapBankType(
        2,
        "wireless_link_capacitor_bank",
        CapBankType.ACTIVATED,
        WirelessStorageKind.CAPACITOR_BANK);
    static final WirelessCapBankType VIBRANT = new WirelessCapBankType(
        3,
        "wireless_link_vibrant_capacitor_bank",
        CapBankType.VIBRANT,
        WirelessStorageKind.VIBRANT_CAPACITOR_BANK);

    final int meta;
    final WirelessStorageKind kind;
    private final CapBankType original;

    private WirelessCapBankType(int meta, String id, CapBankType original, WirelessStorageKind kind) {
        super(
            "gtswn:" + id,
            "tile.gtswn." + id,
            original.getMaxIO(),
            original.getMaxEnergyStored(),
            true,
            false,
            original.getIcon(),
            original.getBorderIcon(),
            original.getInputIcon(),
            original.getOutputIcon(),
            original.getLockedIcon());
        this.meta = meta;
        this.kind = kind;
        this.original = original;
    }

    static WirelessCapBankType fromMeta(int meta) {
        return meta == 3 ? VIBRANT : STANDARD;
    }

    @Override
    public void writeTypeToNBT(NBTTagCompound tag) {
        original.writeTypeToNBT(tag);
    }
}
