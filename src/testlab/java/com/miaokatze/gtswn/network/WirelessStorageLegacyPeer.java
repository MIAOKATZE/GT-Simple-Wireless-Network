// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.network;

import net.minecraft.entity.player.EntityPlayerMP;

import com.miaokatze.gtswn.common.storage.WirelessStorageSettings;

/** Send only the compatibility frame, as a server predating the node-period extension would. */
public final class WirelessStorageLegacyPeer {

    private WirelessStorageLegacyPeer() {}

    public static void sendTo(EntityPlayerMP player) {
        GTSWNPacketHandler.NETWORK
            .sendTo(new PacketSyncWirelessStorageSettings(WirelessStorageSettings.configured(), false), player);
    }
}
