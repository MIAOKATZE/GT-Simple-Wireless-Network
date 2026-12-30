// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.machine;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Set;

import com.miaokatze.gtswn.common.util.ServerTickTaskQueue;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/**
 * Lightweight server-tick scheduler for loaded {@link MTEWirelessEnergyMonitor} instances.
 * Allows idle monitors to disable BaseMetaTileEntity per-tick updates via {@code tryDisableTicking()}
 * while preserving exact 2-tick balance redstone liveness and 100-tick EU/t sampling.
 */
public final class WirelessEnergyMonitorScheduler {

    private static final Set<MTEWirelessEnergyMonitor> MONITORS = Collections.newSetFromMap(new IdentityHashMap<>());

    private WirelessEnergyMonitorScheduler() {}

    public static void registerHook() {
        ServerTickTaskQueue.registerEndHook("WirelessEnergyMonitorScheduler", WirelessEnergyMonitorScheduler::tick);
    }

    public static void register(MTEWirelessEnergyMonitor monitor) {
        if (monitor != null) MONITORS.add(monitor);
    }

    public static void unregister(MTEWirelessEnergyMonitor monitor) {
        if (monitor != null) MONITORS.remove(monitor);
    }

    public static void clear() {
        MONITORS.clear();
    }

    static int activeCount() {
        return MONITORS.size();
    }

    static void tick() {
        if (MONITORS.isEmpty()) return;
        for (Iterator<MTEWirelessEnergyMonitor> it = MONITORS.iterator(); it.hasNext();) {
            MTEWirelessEnergyMonitor monitor = it.next();
            IGregTechTileEntity base = monitor.getBaseMetaTileEntity();
            if (base == null || base.isDead() || base.getWorld() == null || base.getMetaTileEntity() != monitor) {
                it.remove();
                continue;
            }
            if (base.isServerSide()) {
                monitor.stepServer(base);
            }
        }
    }
}
