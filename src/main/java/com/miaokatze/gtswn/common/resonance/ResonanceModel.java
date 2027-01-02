// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import static java.lang.Math.max;
import static java.lang.Math.min;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.miaokatze.gtswn.common.resonance.ResonanceResult.Blend;
import com.miaokatze.gtswn.common.resonance.ResonanceResult.Scope;

/** Deterministic physical model. Inputs are catalogue references, never client-provided scores or item stacks. */
public final class ResonanceModel {

    private static final Catalog CATALOG = readCatalog();
    public static final Material[][] materials = CATALOG.materials;
    public static final Trait[][] traits = CATALOG.traits;
    public static final Bond[][] bonds = CATALOG.bonds;
    public static final String[][] combos = CATALOG.combos;
    public static final Preset[] presets = CATALOG.presets;
    public static final int[] fluidResolution = CATALOG.fluidResolution;
    public static final double[] spreadByFoil = CATALOG.spreadByFoil;
    static final double[] chipBandwidth = CATALOG.chipBandwidth;
    private static final int[] TIER_LIMITS = { 20, 28, 36, 44, 52, 60, 68, 76, 86, 96, 100, 100 };
    private static final int[] PENALTY_SCALE = { 15, 42, 17 };
    private static final String[] LABELS = { "流体", "金属箔", "芯片" };

    private ResonanceModel() {}

    private static Catalog readCatalog() {
        try (Reader reader = new InputStreamReader(
            ResonanceModel.class.getResourceAsStream("/assets/gtswn/resonance/catalog.json"),
            StandardCharsets.UTF_8)) {
            return new Gson().fromJson(reader, Catalog.class);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static final class Catalog {

        Material[][] materials;
        Trait[][] traits;
        Bond[][] bonds;
        String[][] combos;
        Preset[] presets;
        int[] fluidResolution;
        double[] spreadByFoil, chipBandwidth;
    }

    public static class Trait {

        public String name, tag, hint, source, icon;
        public int unit;
    }

    public static final class Material extends Trait {

        public int rank, tagId;
        public String family, stage;
        public double[] grain;
    }

    public static final class Bond {

        public int a, b;
        public String name, hint;
        Map<String, Double> effect, second;
    }

    public static final class Preset {

        public String name, hint;
        int[][][] mix;
        int[] r, via, spare, z;
        int[][] sprays;
    }

    public static final class Requirement {

        public final int category;
        public final String source, name;
        public int amount;

        private Requirement(int category, Trait g) {
            this.category = category;
            source = g.source;
            name = g.name;
        }
    }

    /** A primary and a supplement can refer to the same physical stack. Charge the combined quantity once. */
    public static List<Requirement> requirements(ResonancePlan d) {
        if (d == null || !d.valid()) return Collections.emptyList();
        Map<String, Requirement> bill = new LinkedHashMap<>();
        for (int i = 0; i < 3; i++) {
            int total = 0;
            for (int[] p : d.mix[i]) {
                charge(bill, i, materials[i][p[0]], p[1]);
                total += p[1];
            }
            if (d.z[i] != 0) charge(bill, i, traits[i][d.z[i]], (total + 9) / 10);
        }
        return new ArrayList<>(bill.values());
    }

    private static void charge(Map<String, Requirement> bill, int i, Trait material, int portions) {
        String id = (i == 0 ? "f:" : "i:") + material.source;
        bill.computeIfAbsent(id, key -> new Requirement(i, material)).amount += material.unit * portions;
    }

    public static double[] voltage(Scope s, double t) {
        return voltage(s, t, 0);
    }

    public static int field(double x, double y) {
        if (Math.abs(x - 50) <= 16 - .19 * Math.abs(y - 50)) return 2;
        return (x < 50 ? 0 : 1) + (y < 50 ? 3 : 0);
    }

    public static double[] voltage(Scope s, double t, double phaseOffset) {
        double a = t * (2 * Math.PI) / 20;
        double b = a + (s.phi + phaseOffset) * (2 * Math.PI) / 360;
        return new double[] { s.ref * Math.sin(a), s.volt * Math.sin(b) + s.harm * Math.sin(3 * b) + s.dc };
    }

    static double clip(double value, double lo, double hi) {
        return min(hi, max(lo, value));
    }

    static double sum(double[] row) {
        double total = 0;
        for (double v : row) total += v;
        return total;
    }

    static BigDecimal precision(double value, int digits) {
        return new BigDecimal(value).round(new MathContext(digits, RoundingMode.HALF_UP));
    }

    public static String bw(double value) {
        if (!Double.isFinite(value)) return "—";
        double a = Math.abs(value);
        double v = a >= 1e6 ? value / 1e6 : a >= 1e3 ? value / 1e3 : value;
        String amount = a > 0 && a < .0001 ? (value > 0 ? "<0.0001" : ">-0.0001")
            : precision(v, Math.abs(v) >= 999.95 ? 6 : 4).stripTrailingZeros()
                .toPlainString();
        return amount + (a >= 1e6 ? " TBps" : a >= 1e3 ? " GBps" : " MBps");
    }

    public static double streamRequired(int points) {
        return ResonanceNetwork.streamRequired(points);
    }

    public static int streamLimit(double rate) {
        return ResonanceNetwork.streamLimit(rate);
    }

    public static ResonanceResult calc(ResonancePlan plan) {
        ResonanceResult e = new ResonanceResult();
        e.valid = plan != null && plan.valid();
        ResonancePlan d = e.valid ? plan : new ResonancePlan();
        int[] z = e.z = d.z.clone();
        e.pair = new boolean[] { z[0] == 2 && z[1] == 1, z[1] == 2 && z[2] == 2, z[0] == 3 && z[2] == 1,
            z[0] == 4 && z[1] == 3, z[0] == 5 && z[1] == 4, z[0] == 6 && z[1] == 6, z[1] == 7 && z[2] == 6,
            z[0] == 1 && z[2] == 8, z[1] == 5 && z[2] == 5, z[0] == 7 && z[2] == 7 };
        e.tier = 11;
        for (int i = 0; i < 3; i++) {
            Blend b = ResonanceBlend.compute(i, d.mix[i]);
            e.blend[i] = b;
            e.progress[i] = b.progress;
            e.tier = min(e.tier, b.tier);
        }
        ResonanceField.sample(d, e);
        ResonancePhase.measure(e);
        ResonanceNetwork.route(d, e);
        score(e);
        return e;
    }

    private static double headroom(Blend b) {
        return b.progress ? max(0, b.tier - 9) * 3 : 0;
    }

    private static int grade(ResonanceResult e, int i, double error) {
        if (!e.valid) return 0;
        double p = Math.hypot(max(0, error - e.band[i]), sum(e.blend[i].excess) * .56);
        if (p < 1e-10) return 100;
        double deduction = 110 * p * p / (PENALTY_SCALE[i] * PENALTY_SCALE[i] + p * p);
        return max(0, 100 - max(1, (int) Math.ceil(deduction - 1e-10)));
    }

    private static void score(ResonanceResult e) {
        Blend f = e.blend[0], m = e.blend[1], c = e.blend[2];
        e.raw[2] = e.runs[0].cost;
        e.band = new double[] {
            max(1, 3 + .58 * f.tier + f.bonus + headroom(f) - (e.sampling.modes == 4 ? 5.2 : 1.5) * e.sampling.overlap),
            4 + .64 * m.tier + headroom(m) - 4.5 * e.scope.bridge, 1 + .38 * c.tier };
        int[] limits = { e.fitLimit, e.phaseLimit, e.lineLimit };
        for (int i = 0; i < 3; i++) {
            e.quality[i] = grade(e, i, e.raw[i]);
            e.score[i] = e.quality[i] * limits[i] / 100;
        }
        e.backupQuality = grade(e, 2, max(0, e.worst.cost - 3));
        e.reserve = min(e.backupQuality * e.spareLimit / 100, e.reserveCeiling);
        int j = (int) e.tier;
        int limit = (int) (TIER_LIMITS[j] + (e.tier - j) * (TIER_LIMITS[min(j + 1, 11)] - TIER_LIMITS[j]) + 1e-9);
        e.ceiling = !e.valid ? 0 : f.progress && m.progress && c.progress ? 100 : min(96, limit);
        e.normalCap = min(e.ceiling, min(e.fitLimit, e.lineLimit));
        e.secondaryCap = min(min(e.ceiling, e.phaseLimit), min(e.spareLimit, e.reserveCeiling));
        e.blockReason = blockReason(e);
        e.canStart = e.blockReason.isEmpty();
        if (e.canStart) {
            e.R = e.normalCap * (7 * e.quality[0] + 3 * e.quality[2]) / 1000;
            e.S = e.secondaryCap * (6 * e.quality[1] + 4 * e.backupQuality) / 1000;
        }
    }

    private static String blockReason(ResonanceResult e) {
        if (!e.valid) return "配方无效";
        for (int i = 0; i < 3; i++) {
            if (e.blend[i].effective.length < 2) return LABELS[i] + "至少两种，各占 15% 以上";
        }
        return e.netOK ? "" : e.netReason;
    }
}
