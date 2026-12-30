// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.engineering;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;

import com.miaokatze.gtswn.common.device.DeviceTerminalDataStore;
import com.miaokatze.gtswn.common.device.DeviceTerminalDataStore.MachineRecord;
import com.miaokatze.gtswn.common.device.DeviceTerminalDataStore.TerminalData;
import com.miaokatze.gtswn.common.device.KeyFormat;
import com.miaokatze.gtswn.common.engineering.EngineeringSnapshot.Cell;
import com.miaokatze.gtswn.common.engineering.EngineeringSnapshot.Power;
import com.miaokatze.gtswn.common.items.ItemDeviceInfoTerminal;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.network.PacketEngineeringSubscribe;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/** Bound-machine evidence only; never enumerates chunks, serializes native NBT or consumes flow windows. */
public final class EngineeringBoundPowerCollector {

    private final Map<TileEntity, Long> identities = new WeakHashMap<>();
    private long sequence;

    public EngineeringBoundPowerCollector() {}

    public EngineeringPowerResult collect(EntityPlayerMP player, ItemStack terminal, PacketEngineeringSubscribe view,
        boolean axisPattern) {
        TerminalData data = DeviceTerminalDataStore.get(player.worldObj)
            .getTerminal(ItemDeviceInfoTerminal.readTerminalId(terminal));
        Map<Long, Accumulator> cells = new LinkedHashMap<>();
        for (int x = view.minCellX; x <= view.maxCellX; x++)
            for (int z = view.minCellZ; z <= view.maxCellZ; z++) cells.put(key(x, z), new Accumulator(x, z));
        Map<String, Power> samples = new LinkedHashMap<>();
        int unknown = 0, inspected = 0, eligible = 0;
        double totalInstIn = 0, totalInstOut = 0, totalAvgIn = 0, totalAvgOut = 0;
        boolean truncated = false;
        if (data != null) for (String key : data.boundKeys) {
            if (++inspected > 1024) {
                truncated = true;
                break;
            }
            int[] pos = parse(key);
            if (pos == null || pos[0] != view.dim) continue;
            int x = EngineeringGrid.cellOfBlock(pos[1], view.gtGrid, axisPattern);
            int z = EngineeringGrid.cellOfBlock(pos[3], view.gtGrid, axisPattern);
            Accumulator cell = cells.get(key(x, z));
            if (cell == null) continue;
            eligible++;
            MachineRecord record = data.records.get(key);
            World world = DimensionManager.getWorld(pos[0]);
            TileEntity tile = resolveUsableTile(record, world, pos[1], pos[2], pos[3]);
            if (tile == null) {
                unknown++;
                cell.unknown++;
                continue;
            }
            String sampleKey = key + "@" + identities.computeIfAbsent(tile, ignored -> ++sequence);
            if (samples.containsKey(sampleKey)) continue;
            Power power = new Power(record.instIn, record.instOut, record.inAvg, record.outAvg);
            samples.put(sampleKey, power);
            cell.add(power);
            cell.monitored++;
            totalInstIn = saturatingSum(totalInstIn, power.instIn);
            totalInstOut = saturatingSum(totalInstOut, power.instOut);
            totalAvgIn = saturatingSum(totalAvgIn, power.avgIn);
            totalAvgOut = saturatingSum(totalAvgOut, power.avgOut);
        }
        Power total = samples.isEmpty() ? Power.ZERO : new Power(totalInstIn, totalInstOut, totalAvgIn, totalAvgOut);
        List<Cell> result = new ArrayList<>(cells.size());
        for (Accumulator cell : cells.values())
            result.add(new Cell(cell.x, cell.z, cell.monitored, cell.unknown, cell.toPower()));
        return new EngineeringPowerResult(
            total,
            result,
            samples,
            unknown,
            eligible,
            truncated,
            true,
            0,
            0,
            0,
            0,
            false);
    }

    static boolean usable(MachineRecord record, World world, int x, int y, int z) {
        return resolveUsableTile(record, world, x, y, z) != null;
    }

    private static TileEntity resolveUsableTile(MachineRecord record, World world, int x, int y, int z) {
        if (record == null || world == null
            || world.getChunkProvider() == null
            || !world.getChunkProvider()
                .chunkExists(x >> 4, z >> 4)
            || !world.blockExists(x, y, z)) return null;
        TileEntity tile = world.getTileEntity(x, y, z);
        if (!(tile instanceof IGregTechTileEntity gt) || tile.isInvalid()
            || !record.sampledFrom(tile)
            || gt.getMetaTileID() != record.metaTileId
            || gt.getMetaTileEntity() == null) return null;
        long age = world.getTotalWorldTime() - record.lastSampleTick;
        long freshness = Math.max(200L, (long) Config.deviceSampleIntervalSeconds * 40L + 100L);
        boolean valid = record.lastSampleTick >= 0 && age >= 0
            && age <= freshness
            && record.evidenceKind <= 1
            && record.count > 0
            && !record.recognitionWarmup
            && record.state != DeviceTerminalDataStore.STATE_IGNORED
            && Double.isFinite(record.inAvg)
            && Double.isFinite(record.outAvg);
        return valid ? tile : null;
    }

    static int[] parse(String key) {
        if (key == null || key.length() > 64) return null;
        return KeyFormat.parse(key);
    }

    private static double saturatingSum(double first, double second) {
        double result = first + second;
        return Double.isInfinite(result) ? Math.copySign(Double.MAX_VALUE, result) : result;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    private static final class Accumulator {

        final int x, z;
        int monitored, unknown;
        double instIn, instOut, avgIn, avgOut;

        Accumulator(int x, int z) {
            this.x = x;
            this.z = z;
        }

        void add(Power power) {
            instIn = saturatingSum(instIn, power.instIn);
            instOut = saturatingSum(instOut, power.instOut);
            avgIn = saturatingSum(avgIn, power.avgIn);
            avgOut = saturatingSum(avgOut, power.avgOut);
        }

        Power toPower() {
            return monitored == 0 ? Power.ZERO : new Power(instIn, instOut, avgIn, avgOut);
        }
    }
}
