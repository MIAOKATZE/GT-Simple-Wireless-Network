// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import static java.lang.Math.max;
import static java.lang.Math.min;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;

import com.miaokatze.gtswn.common.resonance.ResonanceModel.Bond;
import com.miaokatze.gtswn.common.resonance.ResonanceModel.Material;
import com.miaokatze.gtswn.common.resonance.ResonanceResult.Blend;

/** Stable catalogue order makes all ties independent of slot order, including chip stacking and suppression. */
final class ResonanceBlend {

    private ResonanceBlend() {}

    static Blend compute(int i, int[][] row) {
        Material[] g = ResonanceModel.materials[i];
        int size = g.length;
        Blend b = new Blend();
        int[] amounts = new int[size];
        b.active = new int[row.length];
        b.share = new double[size];
        b.excess = new double[size];
        b.attrs = new double[size][];
        b.suppressed = new boolean[size];
        b.suppressor = new int[size];
        Arrays.fill(b.suppressor, -1);
        for (int j = 0; j < row.length; j++) {
            int k = b.active[j] = row[j][0];
            int count = amounts[k] = row[j][1];
            b.n += count;
            b.tier += g[k].rank * count;
        }
        Arrays.sort(b.active);
        b.tier /= max(1, b.n);
        b.effective = Arrays.stream(b.active)
            .filter(k -> amounts[k] * 100 >= b.n * 15)
            .toArray();
        b.progress = b.tier >= 8 && Arrays.stream(b.effective)
            .filter(k -> g[k].rank >= 8)
            .count() >= 3;
        for (int k : b.active) {
            b.share[k] = amounts[k] / (double) b.n;
            double excess = 100 * b.share[k] - (60 + b.tier);
            if (excess > 1e-9) b.excess[k] = excess;
        }
        suppress(b, amounts, g);
        for (int k : b.active) {
            Material material = g[k];
            double[] a = b.attrs[k] = material.grain.clone();
            int tag = material.tagId;
            String title = material.name + " · " + material.tag;
            if (b.suppressed[k]) {
                Material suppressor = g[b.suppressor[k]];
                b.notes.add(title + " 被 " + suppressor.name + "的" + suppressor.tag + "压制");
            } else if (tag >= 2 || Arrays.binarySearch(b.effective, k) >= 0) {
                double penalty = min(2, 200.0 * amounts[k] / (15 * b.n));
                String hint = i == 0 && tag == 3 && penalty < 2 ? "拟合容差减 " + ResonanceModel.precision(penalty, 2)
                    .stripTrailingZeros()
                    .toPlainString() : material.hint;
                b.notes.add(title + "  " + hint);
                applyTag(b, i, tag, a, penalty);
            }
            for (int j = 0; j < 3; j++) b.v[j] += b.share[k] * a[j];
        }
        if (i == 2) stack(b, amounts);
        bonds(i, b);
        return b;
    }

    private static void suppress(Blend b, int[] amounts, Material[] g) {
        Comparator<Integer> quantity = Comparator.comparingInt(k -> -amounts[k]);
        Comparator<Integer> priority = Comparator.<Integer>comparingInt(k -> g[k].rank)
            .thenComparing(quantity)
            .thenComparingInt(k -> k);
        int[] bad = Arrays.stream(b.active)
            .filter(k -> g[k].tagId >= 2)
            .boxed()
            .sorted(quantity.thenComparing(priority))
            .mapToInt(Integer::intValue)
            .toArray();
        Integer[] tags = Arrays.stream(b.effective)
            .filter(k -> g[k].tagId < 2)
            .boxed()
            .sorted(priority)
            .toArray(Integer[]::new);
        for (int k : tags) {
            for (int j : bad) {
                if (b.suppressed[j] || g[j].tagId != g[k].tagId + 2 || g[j].rank >= g[k].rank) continue;
                b.suppressed[j] = true;
                b.suppressor[j] = k;
                break;
            }
        }
    }

    private static void applyTag(Blend b, int i, int tag, double[] a, double penalty) {
        if (i == 0) {
            a[2] = ResonanceModel.clip(a[2] + (tag == 0 ? -25 : tag == 2 ? 30 : 0), 0, 100);
            b.bonus += tag == 1 ? 2 : tag == 3 ? -penalty : 0;
        } else if (i == 1) {
            a[0] = ResonanceModel.clip(tag == 0 ? a[0] / 2 : a[0] + (tag == 2 ? 18 : 0), -90, 90);
            a[2] = ResonanceModel.clip(a[2] + (tag == 1 ? 1 : tag == 3 ? -2 : 0), 0, 4);
        } else {
            a[0] *= tag == 1 ? 1.25 : tag == 3 ? .70 : 1;
            a[1] = max(0, a[1] + (tag == 0 ? -2 : tag == 2 ? 3 : 0));
        }
    }

    private static void stack(Blend b, int[] amounts) {
        b.rated = new double[amounts.length];
        b.stacked = new double[amounts.length];
        Arrays.fill(b.v, 0);
        for (int k : b.active) b.rated[k] = b.attrs[k][0];
        for (int k : b.effective) {
            double capacity = b.stacked[k] = b.rated[k] * (1 + 1.5 * (1 - Math.scalb(1.0, 1 - amounts[k])));
            b.v[0] += capacity;
            b.v[1] += capacity * b.attrs[k][1];
            b.v[2] += capacity * b.attrs[k][2];
        }
        if (b.v[0] > 0) {
            b.v[1] /= b.v[0];
            b.v[2] /= b.v[0];
        }
    }

    private static void bonds(int i, Blend b) {
        Bond[] row = ResonanceModel.bonds[i];
        b.bond = new double[row.length];
        for (int j = 0; j < row.length; j++) {
            Bond pair = row[j];
            double w = b.bond[j] = min(1, min(b.share[pair.a], b.share[pair.b]) * 5);
            if (w == 0 || pair.effect == null) continue;
            if (i == 0) {
                add(b.shifts.computeIfAbsent(pair.a, k -> new HashMap<>()), pair.effect, w);
                add(
                    b.shifts.computeIfAbsent(pair.b, k -> new HashMap<>()),
                    pair.second == null ? pair.effect : pair.second,
                    w);
            } else add(b.extra, pair.effect, w);
        }
    }

    private static void add(Map<String, Double> dest, Map<String, Double> effect, double weight) {
        effect.forEach((key, v) -> dest.merge(key, v * weight, Double::sum));
    }
}
