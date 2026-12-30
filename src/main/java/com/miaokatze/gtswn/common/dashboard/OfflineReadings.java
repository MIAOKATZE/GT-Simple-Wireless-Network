// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.dashboard;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;

import com.miaokatze.gtswn.common.device.DeviceTerminalDataStore;
import com.miaokatze.gtswn.common.monitoring.MonitorProfile;
import com.miaokatze.gtswn.common.monitoring.MonitoringProfiles;
import com.miaokatze.gtswn.common.monitoring.NativeWirelessEUSnapshot;
import com.miaokatze.gtswn.common.monitoring.PortableProfileAdapter;
import com.miaokatze.gtswn.common.monitoring.SourceKey;
import com.miaokatze.gtswn.common.panel.NetworkInfoDataStore;

final class OfflineReadings {

    private OfflineReadings() {}

    static void refresh(World world, UUID owner, Board board, boolean web) {
        Map<UUID, MonitorProfile> checked = new HashMap<>();
        World root = DimensionManager.getWorld(0);
        if (root == null) return;
        MonitoringProfiles profiles = MonitoringProfiles.getIfPresent(root);
        Map<UUID, int[]> counts = new HashMap<>();
        for (Board.Card c : board.cards) {
            if ("CLOCK".equals(c.kind)) {
                if (c.metric.isEmpty()) continue;
                long time = Math.floorMod(world.getWorldTime() + 6000, 24000);
                List<String> fields = new ArrayList<>();
                for (String field : c.metric.split(",")) {
                    if ("gameTime".equals(field))
                        fields.add(String.format(Locale.ROOT, "%02d:%02d", time / 1000, time % 1000 * 60 / 1000));
                    if ("gameDay".equals(field))
                        fields.add(Long.toString(Math.floorDiv(world.getWorldTime(), 24000L) + 1));
                }
                if (fields.isEmpty()) continue;
                c.seconds = time * 3.6;
                c.value = String.join("\n", fields);
                c.cached = false;
                continue;
            }
            if ("WIRELESS".equals(c.kind) || "HISTORY".equals(c.kind)) {
                UUID account = NetworkInfoDataStore.resolveAccountReadOnly(owner);
                if (account == null || !account.toString()
                    .equals(c.key)) continue;
                NativeWirelessEUSnapshot s = NativeWirelessEUSnapshot.read(root, owner);
                if (s == null || !account.equals(s.account)) continue;
                c.value = s.amount + " EU";
                if (c.target > 0) c.fraction = ratio(s.amount.doubleValue(), c.target);
                c.cached = false;
                if ("HISTORY".equals(c.kind) || "netRate".equals(c.metric)) {
                    String locator = "eu|" + account;
                    SourceKey key = new SourceKey(SourceKey.Kind.EU, new UUID(0, 0), account.toString(), 1);
                    PortableProfileAdapter.renew(locator, key, true);
                    c.trend = tail(
                        PortableProfileAdapter.export(locator, key, 1)
                            .get(0)
                            .history());
                    if ("netRate".equals(c.metric)) {
                        c.value = rate(account);
                        c.fraction = -1;
                    }
                }
                continue;
            }
            if (c.source.isEmpty() || profiles == null) continue;
            UUID id = UUID.fromString(c.source);
            if (!checked.containsKey(id)) {
                if (checked.size() >= 4) continue;
                checked.put(id, profiles.observeDisplay(owner, id, web));
            }
            MonitorProfile profile = checked.get(id);
            if (profile == null) continue;
            if ("RESOURCES".equals(c.kind)) {
                Long amount = PortableProfileAdapter.displayAmount(profile, c.panel, c.key);
                if (amount != null) {
                    c.value = Long.toString(amount);
                    c.cached = false;
                }
                continue;
            }
            if ("MACHINES".equals(c.kind)) {
                if (!counts.containsKey(id)) counts.put(id, machineCounts(root, profile, id));
                int[] n = counts.get(id);
                if (n == null) continue;
                int count = "running".equals(c.metric) ? n[1]
                    : "idle".equals(c.metric) ? n[0]
                        : "stopped".equals(c.metric) ? n[2] : "unknown".equals(c.metric) ? n[3] : n[4];
                c.value = Integer.toString(count);
                c.detail = "";
                c.foot = n[1] + " / " + n[4];
                c.fraction = c.target > 0 ? ratio(count, c.target) : ratio(n[1], n[4]);
                c.cached = false;
                continue;
            }
            if (!"DEVICE".equals(c.kind) && !"INPUT".equals(c.kind) && !"OUTPUT".equals(c.kind)) continue;
            if (!profile.sources()
                .containsKey(c.key)) continue;
            DeviceTerminalDataStore.TerminalData data = DeviceTerminalDataStore.get(root)
                .getTerminal(id);
            DeviceTerminalDataStore.MachineRecord r = data == null ? null : data.records.get(c.key);
            if (r == null || r.lastSampleTick < 0 || r.evidenceKind >= 2 || r.recognitionMode == 2) continue;
            if (!fresh(r, profile)) continue;
            double amount = "averageInput".equals(c.metric) ? r.inAvg
                : "averageOutput".equals(c.metric) ? r.outAvg
                    : "output".equals(c.metric) || "instantOutput".equals(c.metric) ? r.instOut : r.instIn;
            c.fraction = ratio(amount, c.target);
            c.value = ("averageInput".equals(c.metric) ? Double.toString(r.inAvg)
                : "averageOutput".equals(c.metric) ? Double.toString(r.outAvg)
                    : "output".equals(c.metric) || "instantOutput".equals(c.metric) ? Long.toString(r.instOut)
                        : Long.toString(r.instIn))
                + " EU/t";
            c.cached = false;
        }
    }

    static double ratio(double amount, double target) {
        return target > 0 && Double.isFinite(amount) ? Math.min(1, Math.max(0, amount / target)) : -1;
    }

    private static int[] machineCounts(World root, MonitorProfile profile, UUID id) {
        DeviceTerminalDataStore.TerminalData data = DeviceTerminalDataStore.get(root)
            .getTerminal(id);
        if (data == null || !data.profileManaged
            || !profile.sources()
                .keySet()
                .equals(data.records.keySet()))
            return null;
        int[] counts = new int[5];
        counts[4] = data.records.size();
        for (DeviceTerminalDataStore.MachineRecord r : data.records.values()) {
            if (r.recognitionMode == 2 || r.state == 3) continue;
            if (!fresh(r, profile)) return null;
            if (r.state >= 0 && r.state <= 2) counts[r.state]++;
            if (r.evidenceKind == 3) counts[3]++;
        }
        return counts;
    }

    private static boolean fresh(DeviceTerminalDataStore.MachineRecord r, MonitorProfile profile) {
        World deviceWorld = DimensionManager.getWorld(r.dim);
        if (r.lastSampleTick < 0 || deviceWorld == null
            || !deviceWorld.blockExists(r.x, r.y, r.z)
            || !r.sampledFrom(deviceWorld.getTileEntity(r.x, r.y, r.z))) return false;
        long age = deviceWorld.getTotalWorldTime() - r.lastSampleTick;
        return age >= 0 && age <= Math.max(100, profile.intervalTicks() * 2);
    }

    static double[] tail(double[] values) {
        return Arrays.stream(values, Math.max(0, values.length - 48), values.length)
            .filter(Double::isFinite)
            .toArray();
    }

    private static String rate(UUID account) {
        return com.miaokatze.gtswn.api.monitor.GtswnApi.getMonitorApi()
            .getNetworkSnapshot(account)
            .map(s -> s.eut + " EU/t")
            .orElse("—");
    }
}
