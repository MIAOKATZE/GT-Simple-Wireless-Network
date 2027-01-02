// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Random;

import org.junit.Test;

import com.miaokatze.gtswn.common.resonance.ResonanceModel.Requirement;
import com.miaokatze.gtswn.common.resonance.ResonanceResult.Run;

public class ResonanceModelTest {

    @Test
    public void referenceTerminalPresets() {
        // Normal, secondary, three instrument scores, five regions, four knobs, main and backup limits.
        int[][] expected = { { 7, 5, 7, 5, 10, 45, 145, 217, 80, 25, -27, 107, 3, 4, 14, 13 },
            { 2, 1, 3, 3, 3, 104, 106, 55, 172, 75, 14, 107, 1, 4, 5, 4 },
            { 3, 4, 1, 6, 7, 40, 161, 259, 5, 47, 34, 106, 2, 1, 8, 7 },
            { 14, 10, 16, 9, 15, 77, 140, 98, 82, 115, -16, 105, 3, 4, 19, 19 },
            { 18, 19, 13, 14, 28, 87, 176, 166, 1, 82, -2, 112, 2, 1, 29, 29 },
            { 25, 24, 22, 17, 39, 193, 49, 102, 126, 42, 11, 107, 2, 1, 39, 38 },
            { 43, 43, 43, 45, 59, 132, 37, 144, 143, 56, 7, 106, 1, 1, 59, 58 },
            { 71, 54, 70, 44, 90, 151, 25, 182, 136, 18, 18, 101, 3, 1, 90, 90 } };
        assertEquals(expected.length, ResonanceModel.presets.length);
        for (int i = 0; i < expected.length; i++) {
            ResonancePlan plan = ResonancePlan.preset(i);
            ResonanceResult e = ResonanceModel.calc(plan);
            assertTrue(e.blockReason, e.canStart);
            assertArrayEquals(
                expected[i],
                new int[] { e.R, e.S, e.score[0], e.score[1], e.score[2], e.counts[0], e.counts[1], e.counts[2],
                    e.counts[3], e.counts[4], e.dials[0], e.dials[1], e.dials[2], e.dials[3], e.lineLimit,
                    e.spareLimit });
            assertEquals(
                plan.encode(),
                ResonancePlan.decode(plan.encode())
                    .encode());
        }
        ResonancePlan mv = ResonancePlan.preset(2);
        mv.r[1] = 0;
        ResonanceResult blocked = ResonanceModel.calc(mv);
        assertFalse(blocked.canStart);
        assertEquals("A 口缺 0.07808 MBps", blocked.blockReason);
    }

    @Test
    public void firstSpacetimeNeedsSeveralBanksAndBackupRouting() {
        ResonancePlan d = new ResonancePlan();
        d.mix = new int[][][] { { { 11, 1 }, { 10, 1 }, { 129, 1 } }, { { 10, 1 }, { 11, 1 }, { 50, 1 } },
            { { 10, 2 }, { 36, 2 }, { 52, 2 } } };
        d.wave[11] = 1;
        d.spare = new int[] { 0, 0, 2 };
        ResonanceResult full = ResonanceModel.calc(d);
        assertEquals(100, full.R);
        assertEquals(100, full.S);
        d.spare = new int[] { 2, 0, 1 };
        ResonanceResult backup = ResonanceModel.calc(d);
        assertEquals(100, backup.R);
        assertFalse(backup.reserveOK);
        assertTrue(backup.S <= 79);
        for (int[] row : d.mix[2]) row[1] = 1;
        ResonanceResult narrow = ResonanceModel.calc(d);
        assertFalse(narrow.canStart);
        assertTrue(narrow.required > narrow.bandwidth);
        assertEquals(0, narrow.R + narrow.S);
    }

    @Test
    public void supplementsShareTheSameBillAndRoundUpPerTenPortions() {
        ResonancePlan d = ResonancePlan.preset(0);
        for (int i = 0; i < 3; i++) {
            d.z[i] = ResonanceModel.traits[i].length - 1;
            String source = ResonanceModel.traits[i][d.z[i]].source;
            int k = 0;
            while (!source.equals(ResonanceModel.materials[i][k].source)) k++;
            d.mix[i] = new int[][] { { k, 11 } };
        }
        assertFalse(ResonanceModel.calc(d).canStart);
        List<Requirement> bill = ResonanceModel.requirements(d);
        assertEquals(3, bill.size());
        assertEquals(1300, bill.get(0).amount);
        assertEquals(208, bill.get(1).amount);
        assertEquals(13, bill.get(2).amount);
    }

    @Test
    public void malformedPlansCannotOpenTheGateOrChargeMaterials() {
        ResonancePlan d = ResonancePlan.preset(0);
        String wire = d.encode();
        for (int n = 0; n < wire.length() - 2; n++) assertNull(ResonancePlan.decode(wire.substring(0, n)));
        assertNull(ResonancePlan.decode(wire + wire));
        assertNull(ResonancePlan.decode(null));
        assertNull(ResonancePlan.decode("!"));
        byte[] data = Base64.getDecoder()
            .decode(wire);
        for (int i = 0; i < data.length; i++) {
            byte before = data[i];
            data[i] = (byte) 200;
            assertNull(
                ResonancePlan.decode(
                    Base64.getEncoder()
                        .encodeToString(data)));
            data[i] = before;
        }
        d.mix[1][1][0] = d.mix[1][0][0];
        assertFalse(ResonanceModel.calc(d).canStart);
        assertTrue(
            ResonanceModel.requirements(d)
                .isEmpty());
        assertNull(ResonancePlan.decode(d.encode()));
    }

    @Test
    public void samplesAndThroughputAreConservedAcrossSlotReordering() {
        Random random = new Random(0x5a7c5b3L);
        for (int n = 0; n < 256; n++) {
            ResonancePlan d = new ResonancePlan();
            for (int i = 0; i < 3; i++) {
                d.z[i] = random.nextInt(ResonanceModel.traits[i].length);
                d.r[i] = random.nextInt(3);
                d.via[i] = random.nextInt(3);
                d.spare[i] = (1 + d.via[i] + random.nextInt(2)) % 3;
                int size = ResonanceModel.materials[i].length;
                int start = random.nextInt(size);
                d.mix[i] = new int[2 + random.nextInt(6)][2];
                for (int j = 0; j < d.mix[i].length; j++) {
                    int k = (start + j) % size;
                    d.mix[i][j] = new int[] { k, 1 + random.nextInt(99) };
                    if (i != 0) continue;
                    d.wave[k] = random.nextInt(5);
                    d.nozzle[k] = new int[] { random.nextInt(11) - 5, random.nextInt(11) - 5 };
                }
            }
            ResonanceResult e = ResonanceModel.calc(d);
            assertEquals(
                512,
                Arrays.stream(e.counts)
                    .sum());
            for (int k : e.blend[0].active) assertTrue(
                Arrays.stream(e.byType[k])
                    .sum() > 0);
            assertTrue(e.R <= e.normalCap && e.S <= e.secondaryCap);
            for (Run run : e.runs) {
                for (int k = 0; k < 3; k++) assertTrue(run.tx[k] >= 0 && run.tx[k] <= e.load[k]);
                assertEquals(run.ok, run.over < 1e-8);
            }
            ResonancePlan copy = ResonancePlan.decode(d.encode());
            assertNotNull(copy);
            for (int[][] row : copy.mix) java.util.Collections.reverse(Arrays.asList(row));
            ResonanceResult reversed = ResonanceModel.calc(copy);
            assertArrayEquals(e.counts, reversed.counts);
            assertArrayEquals(e.score, reversed.score);
            assertEquals(e.R, reversed.R);
            assertEquals(e.S, reversed.S);
        }
    }
}
