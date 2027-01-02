// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.UUID;

import org.junit.Test;

import com.miaokatze.gtswn.common.util.LinkLossRates;
import com.miaokatze.gtswn.config.Config;

import gregtech.common.misc.spaceprojects.SpaceProjectManager;

public class ResonanceRuntimeTest {

    @Test
    public void twoIndependentLossRatesRemainProportionalForEveryDialSetting() {
        LinkLossRates base = new LinkLossRates(.125f, .15f, .1f, 1.5f);
        for (int r = 0; r <= 100; r++) for (int s = 0; s <= 100; s++) {
            LinkLossRates applied = base.reduced(r, s);
            assertEquals(.125 * (100 - r) / 100, applied.uplink, 1e-6);
            assertEquals(.15 * (100 - r) / 100, applied.downlink, 1e-6);
            assertEquals(.1 * (100 - s) / 100, applied.secondaryUplink, 1e-6);
            assertEquals(1.5 * (100 - s) / 100, applied.secondaryDownlink, 1e-6);
        }
    }

    @Test
    public void membershipsAndDepartingSourcesMoveReliefWithoutCompounding() {
        UUID leader = UUID.randomUUID(), member = UUID.randomUUID(), other = UUID.randomUUID();
        Object first = new Object(), second = new Object();
        float down = Config.downlinkLossEU, up = Config.secondaryUplinkLossEU;
        try {
            Config.downlinkLossEU = .15f;
            Config.secondaryUplinkLossEU = .1f;
            LinkLossRates fixed = LinkLossRates.configured();
            SpaceProjectManager.spaceTeams.put(member, leader);
            ResonanceRelief.activate(first, member, 80, 20);
            ResonanceRelief.activate(second, leader, 40, 60);
            assertEquals(.03, ResonanceRelief.rates(leader).downlink, 1e-6);
            assertEquals(.04, ResonanceRelief.rates(member).secondaryUplink, 1e-6);
            assertSame(fixed, ResonanceRelief.rates(other));
            SpaceProjectManager.spaceTeams.put(member, other);
            ResonanceRelief.membershipChanged();
            assertEquals(.09, ResonanceRelief.rates(leader).downlink, 1e-6);
            assertEquals(.08, ResonanceRelief.rates(other).secondaryUplink, 1e-6);
            ResonanceRelief.deactivate(first);
            assertSame(fixed, ResonanceRelief.rates(member));
            ResonanceRelief.deactivate(second);
            assertSame(fixed, ResonanceRelief.rates(leader));
        } finally {
            SpaceProjectManager.spaceTeams.remove(member);
            Config.downlinkLossEU = down;
            Config.secondaryUplinkLossEU = up;
            ResonanceRelief.clear();
        }
    }

    @Test
    public void sixLayersKeepTheBoreClearAndTheControllerOnTheFront() {
        String[][] pattern = ResonanceShape.slices();
        int[] counts = new int[128];
        assertEquals(26, pattern.length);
        for (int z = 0; z < 26; z++) {
            assertEquals(6, pattern[z].length);
            for (String layer : pattern[z]) {
                assertEquals(26, layer.length());
                for (int x = 0; x < 26; x++) {
                    counts[layer.charAt(x)]++;
                    if (x >= 9 && x < 17 && z >= 9 && z < 17) assertEquals('-', layer.charAt(x));
                }
            }
        }
        assertEquals(277, counts['F']);
        assertEquals(152, counts['C']);
        assertEquals(128, counts['S']);
        assertEquals(48, counts['P']);
        assertEquals(384, counts['-']);
        assertEquals(1, counts['~']);
        assertTrue(pattern[0][ResonanceShape.ABOVE].charAt(ResonanceShape.LEFT) == '~');
    }
}
