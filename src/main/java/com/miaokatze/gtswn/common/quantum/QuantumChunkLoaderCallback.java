// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import java.util.List;

import net.minecraft.world.World;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.common.ForgeChunkManager.LoadingCallback;
import net.minecraftforge.common.ForgeChunkManager.Ticket;

import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

/** 清理旧版本量子节点遗留的 ForgeChunkManager Ticket。 */
public class QuantumChunkLoaderCallback implements LoadingCallback {

    @Override
    public void ticketsLoaded(List<Ticket> tickets, World world) {
        int released = 0;
        for (Ticket ticket : tickets) {
            ForgeChunkManager.releaseTicket(ticket);
            released++;
        }
        if (released > 0) {
            GTSimpleWirelessNetwork.LOG.info(
                "[Quantum Node] Released {} legacy ForgeChunkManager ticket(s); natural chunk loading is now used",
                released);
        }
    }
}
