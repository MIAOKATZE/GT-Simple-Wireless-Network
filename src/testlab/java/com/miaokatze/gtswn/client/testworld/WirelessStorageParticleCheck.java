// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.testworld;

import static com.miaokatze.gtswn.client.testworld.WirelessStorageClientScenario.check;
import static com.miaokatze.gtswn.common.testworld.WirelessStorageClientRoute.PARTICLE_HATCH;
import static com.miaokatze.gtswn.common.testworld.WirelessStorageClientRoute.PARTICLE_HV;
import static com.miaokatze.gtswn.common.testworld.WirelessStorageClientRoute.PARTICLE_LV;
import static com.miaokatze.gtswn.common.testworld.WirelessStorageClientRoute.PARTICLE_Y;
import static com.miaokatze.gtswn.common.testworld.WirelessStorageClientRoute.PARTICLE_Z;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import net.minecraft.client.Minecraft;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.client.LinkNodeVisualHandler;
import com.miaokatze.gtswn.config.Config;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/** Counts births in the real renderer; the sample includes every elapsed client tick even when a source emits zero. */
final class WirelessStorageParticleCheck {

    private final LinkNodeVisualHandler handler = LinkNodeVisualHandler.INSTANCE;
    private final Map<Class<?>, Map<String, Field>> fields = new HashMap<>();
    private final Map<String, Object> result = new LinkedHashMap<>();
    private final Map<Object, Double> positions = new IdentityHashMap<>();
    private final int[][] births = new int[3][3];
    private final boolean[] purple = new boolean[2];
    private final int[] machineColors = { -1, -1 };
    private boolean initialized, complete, outward, enabled, voltage, rotated;
    private int normalSetting, density, distance, tick, lifecycleTicks;
    private String material, lastPhase = "";
    private TileEntity hatch;

    private void configure(Minecraft mc) {
        normalSetting = mc.gameSettings.particleSetting;
        enabled = Config.tapParticlesEnabled;
        density = Config.tapParticleDensityPercent;
        voltage = Config.tapVoltageColorsEnabled;
        distance = Config.tapRenderDistance;
        material = Config.tapMaterial;
        mc.gameSettings.particleSetting = 0;
        Config.tapParticlesEnabled = true;
        Config.tapParticleDensityPercent = 0;
        Config.tapRenderDistance = 64;
        Config.tapMaterial = "high";
        Config.tapVoltageColorsEnabled = true;
        initialized = true;
    }

    boolean tick(Minecraft mc, Predicate<String> shot) throws Exception {
        if (!initialized) {
            configure(mc);
            hatch = mc.theWorld.getTileEntity(PARTICLE_HATCH, PARTICLE_Y, PARTICLE_Z);
            check(hatch != null, "Missing particle hatch");
            return false;
        }
        if (complete) return true;
        tick++;
        int sample = tick <= 16 ? 0 : tick <= 216 ? 1 : 2;
        if (tick <= 416) observe(sample);
        if (tick == 16) Config.tapParticleDensityPercent = 100;
        if (tick == 216) Config.tapParticleDensityPercent = 200;
        if (tick == 316) Config.tapVoltageColorsEnabled = false;
        if (tick >= 80 && tick < 120) shot.test("particles-100");
        if (tick >= 270 && tick < 310) shot.test("particles-200");
        if (tick < 416) return false;
        for (int i = 0; i < 3; i++) {
            check(
                births[0][i] == 0 && births[1][i] >= 15
                    && births[1][i] <= 75
                    && births[2][i] >= 48
                    && births[2][i] <= 120
                    && births[2][i] > births[1][i],
                "Unexpected density samples at source " + i + ": " + Arrays.deepToString(births));
        }
        check(
            Math.abs(births[1][0] - (births[1][1] + births[1][2]) / 2D) <= 28
                && Math.abs(births[2][0] - (births[2][1] + births[2][2]) / 2D) <= 32,
            "Hatch/node cadence differs");
        check(
            purple[0] && purple[1]
                && outward
                && machineColors[0] >= 0
                && machineColors[1] >= 0
                && machineColors[0] != machineColors[1],
            "Missing color, motion or voltage observations");
        result.put("sourceOrder", Arrays.asList("hatch", "LV node", "HV node"));
        result.put("samplesAt0_100_200", births);
        result.put("ticksPerWindow", Arrays.asList(16, 200, 200));
        result.put("nodeVoltageColors", machineColors);
        result.put("fixedPurpleWithVoltageColorsOnAndOff", true);
        result.put("outwardMotion", true);
        complete = true;
        return true;
    }

    private void observe(int sample) throws Exception {
        List<?> particles = (List<?>) field(handler, "particles");
        positions.keySet()
            .retainAll(particles);
        for (Object particle : particles) {
            Object source = field(particle, "source");
            TileEntity tile = (TileEntity) field(source, "host");
            if (tile.yCoord != PARTICLE_Y || tile.zCoord != PARTICLE_Z) continue;
            int i = tile.xCoord == PARTICLE_HATCH ? 0
                : tile.xCoord == PARTICLE_LV ? 1 : tile.xCoord == PARTICLE_HV ? 2 : -1;
            if (i < 0) continue;
            if (sample == 0) throw new IllegalStateException("Decorative particle survived disabled density");
            if (((Number) field(particle, "age")).intValue() == 0) births[sample][i]++;
            int rgb = ((Number) field(source, "machineRgb")).intValue();
            if (i > 0) {
                machineColors[i - 1] = rgb;
                continue;
            }
            check(rgb == -1 && Boolean.FALSE.equals(field(source, "energy")), "Voltage-tinted or inward hatch source");
            if (!Boolean.TRUE.equals(field(particle, "render"))) continue;
            float red = ((Number) field(particle, "red")).floatValue(),
                green = ((Number) field(particle, "green")).floatValue(),
                blue = ((Number) field(particle, "blue")).floatValue();
            check(Math.abs(red - .95F) < .001F && Math.abs(green - .35F) < .001F && blue == 1F, "Wrong hatch RGB");
            purple[Config.tapVoltageColorsEnabled ? 0 : 1] = true;
            double depth = tile.zCoord - ((Number) field(particle, "z")).doubleValue();
            Double previous = positions.put(particle, depth);
            if (previous != null && depth - previous > .002) outward = true;
        }
    }

    boolean lifecycle(Minecraft mc, String phase) throws Exception {
        if (!phase.equals(lastPhase)) {
            lastPhase = phase;
            lifecycleTicks = 0;
        }
        if (++lifecycleTicks < 6) return false;
        TileEntity current = mc.theWorld.getTileEntity(PARTICLE_HATCH, PARTICLE_Y, PARTICLE_Z);
        if ("removed".equals(phase)) {
            if (current != null) return false;
        } else {
            if (current != hatch || ((IGregTechTileEntity) current).getFrontFacing() != ForgeDirection.EAST)
                return false;
            boolean air = mc.theWorld.isAirBlock(PARTICLE_HATCH + 1, PARTICLE_Y, PARTICLE_Z);
            if (air != "turned".equals(phase)) return false;
        }
        int living = 0;
        for (Object particle : (List<?>) field(handler, "particles")) {
            Object source = field(particle, "source");
            if (field(source, "host") != hatch) continue;
            if (((Number) field(source, "side")).intValue() != ForgeDirection.EAST.ordinal())
                throw new IllegalStateException("Old-facing hatch particle survived");
            living++;
        }
        if ("turned".equals(phase)) {
            if (living == 0) return false;
            rotated = true;
        } else if (living > 0) return false;
        boolean retained = ((Set<?>) field(handler, "dynamos")).contains(hatch);
        check(rotated && retained != "removed".equals(phase), "Incorrect emitter lifecycle: " + phase);
        result.put(phase + "LiveParticles", living);
        result.put(phase + "Registered", retained);
        return true;
    }

    private Object field(Object instance, String key) throws ReflectiveOperationException {
        Class<?> type = instance.getClass();
        Map<String, Field> map = fields.computeIfAbsent(type, unused -> new HashMap<>());
        Field f = map.get(key);
        if (f == null) {
            f = type.getDeclaredField(key);
            f.setAccessible(true);
            map.put(key, f);
        }
        return f.get(instance);
    }

    Map<String, Object> measurements() {
        return result;
    }

    void restore(Minecraft mc) {
        if (!initialized) return;
        mc.gameSettings.particleSetting = normalSetting;
        Config.tapParticlesEnabled = enabled;
        Config.tapParticleDensityPercent = density;
        Config.tapVoltageColorsEnabled = voltage;
        Config.tapRenderDistance = distance;
        Config.tapMaterial = material;
        initialized = false;
    }
}
