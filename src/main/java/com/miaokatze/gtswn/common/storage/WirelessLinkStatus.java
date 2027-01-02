// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.storage;

import java.math.BigDecimal;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.covers.GTswnCoverWirelessBase;
import com.miaokatze.gtswn.common.covers.GTswn_Cover_EnergyWireless;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;
import com.miaokatze.gtswn.common.resonance.ResonanceRelief;
import com.miaokatze.gtswn.config.Config;

import gregtech.api.enums.GTValues;
import gregtech.api.interfaces.tileentity.ICoverable;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/** A face-mounted node takes precedence over the storage device behind it. */
public final class WirelessLinkStatus {

    private WirelessLinkStatus() {}

    public static Object target(TileEntity tile, int side) {
        if (tile == null || tile.isInvalid() || side < 0 || side >= 6) return null;
        if (tile instanceof ICoverable host) {
            Object cover = host.getCoverAtSide(ForgeDirection.getOrientation(side));
            if (cover instanceof GTswnCoverWirelessBase node && node.isValid()) return node;
        }
        if (tile instanceof IGregTechTileEntity gt && gt.getMetaTileEntity() instanceof WirelessLinkDynamoHatch hatch)
            return hatch;
        return tile instanceof WirelessStorageStatus ? tile : null;
    }

    public static void show(EntityPlayer player, Object target) {
        if (target instanceof GTswnCoverWirelessBase node) {
            boolean energy = node instanceof GTswn_Cover_EnergyWireless;
            if (!node.dashboardConfigured()) {
                String name = energy ? "item.GTswn_Cover_Energy_Wireless.name"
                    : "item.GTswn_Cover_Dynamo_Wireless.name";
                tell(player, "unconfigured", new ChatComponentTranslation(name));
            } else if (energy) {
                tell(
                    player,
                    "energy_node",
                    node.dashboardVoltage(),
                    number(node.getAmperage()),
                    node.dashboardStored(),
                    node.dashboardCapacity(),
                    percent(ResonanceRelief.rates(node.wirelessOwner()).downlink),
                    seconds(node.getRemainingTicks()));
            } else {
                tell(
                    player,
                    "power_node",
                    node.dashboardStored(),
                    node.dashboardCapacity(),
                    percent(ResonanceRelief.rates(node.wirelessOwner()).uplink),
                    seconds(node.getRemainingTicks()));
            }
        } else if (target instanceof WirelessLinkDynamoHatch hatch) {
            int interval = Math.max(1, Config.wirelessLinkDynamoSyncIntervalTicks);
            long remaining = interval - Math.floorMod(
                hatch.getBaseMetaTileEntity()
                    .getTimer(),
                (long) interval);
            tell(
                player,
                "hatch.rated",
                hatch.getEUVar(),
                hatch.maxEUStore(),
                hatch.getWorkingAmperage(),
                percent(
                    ResonanceRelief.rates(
                        hatch.getBaseMetaTileEntity()
                            .getOwnerUuid()).secondaryUplink),
                remaining,
                GTValues.VN[hatch.getWorkingVoltageTier()],
                hatch.maxEUOutput());
        } else if (target instanceof WirelessStorageStatus storage) {
            WirelessStorageKind kind = storage.wirelessKind();
            tell(
                player,
                "storage",
                new ChatComponentTranslation(nameKey(kind)),
                number(storage.wirelessStored()),
                number(storage.wirelessCapacity()),
                kind.isAe() ? "AE" : "RF",
                percent(ResonanceRelief.rates(storage.wirelessOwner()).secondaryDownlink),
                seconds(storage.wirelessTicksRemaining()));
        }
    }

    public static String nameKey(WirelessStorageKind kind) {
        return switch (kind) {
            case ENERGY_CELL -> "tile.gtswn.wireless_link_energy_cell.name";
            case DENSE_ENERGY_CELL -> "tile.gtswn.wireless_link_dense_energy_cell.name";
            case CAPACITOR_BANK -> "tile.gtswn.wireless_link_capacitor_bank.name";
            case VIBRANT_CAPACITOR_BANK -> "tile.gtswn.wireless_link_vibrant_capacitor_bank.name";
        };
    }

    public static String seconds(long ticks) {
        return BigDecimal.valueOf(ticks)
            .multiply(BigDecimal.valueOf(5, 2))
            .stripTrailingZeros()
            .toPlainString();
    }

    public static String percent(float loss) {
        return new BigDecimal(Float.toString(loss)).movePointRight(2)
            .stripTrailingZeros()
            .toPlainString() + "%";
    }

    private static String number(Number amount) {
        return new BigDecimal(amount.toString()).stripTrailingZeros()
            .toPlainString();
    }

    private static void tell(EntityPlayer player, String key, Object... args) {
        player.addChatMessage(new ChatComponentTranslation("gtswn.link.status." + key, args));
    }
}
