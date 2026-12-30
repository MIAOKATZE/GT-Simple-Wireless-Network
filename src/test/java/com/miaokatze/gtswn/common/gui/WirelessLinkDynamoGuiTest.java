// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.gui;

import static com.miaokatze.gtswn.common.gui.DynamoSettingsDraft.pack;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import gregtech.api.enums.VoltageIndex;

public class WirelessLinkDynamoGuiTest {

    @Test
    public void acceptsOnlyValidPairsForTheServer() {
        assertTrue(DynamoSettingsDraft.valid(pack(VoltageIndex.ULV, 1)));
        assertTrue(DynamoSettingsDraft.valid(DynamoSettingsDraft.DEFAULT));
        assertFalse(DynamoSettingsDraft.valid(pack(-1, 1)));
        assertFalse(DynamoSettingsDraft.valid(pack(VoltageIndex.MAX + 1, 1)));
        assertFalse(DynamoSettingsDraft.valid(pack(VoltageIndex.LV, 0)));
        assertFalse(DynamoSettingsDraft.valid(pack(VoltageIndex.LV, -1)));
    }

    @Test
    public void aServerReadbackPreservesTheEditedFieldAndUpdatesTheUneditedOne() {
        DynamoSettingsDraft draft = new DynamoSettingsDraft(DynamoSettingsDraft.DEFAULT);
        assertFalse(draft.ready());
        draft.chooseAmperage(64);
        draft.receive(pack(VoltageIndex.LV, 2));
        assertTrue(draft.ready());
        assertTrue(draft.unsaved());
        assertEquals(pack(VoltageIndex.LV, 64), draft.value());

        draft.request(draft.value());
        draft.chooseAmperage(63);
        draft.receive(pack(VoltageIndex.LV, 64));
        assertTrue(draft.unsaved());
        assertEquals(pack(VoltageIndex.LV, 63), draft.value());
        draft.chooseAmperage(64);
        assertFalse(draft.unsaved());
    }

    @Test
    public void aRapidResetIgnoresAnOlderSaveAcknowledgement() {
        DynamoSettingsDraft draft = new DynamoSettingsDraft(DynamoSettingsDraft.DEFAULT);
        draft.receive(DynamoSettingsDraft.DEFAULT);
        long lv = pack(VoltageIndex.LV, 2);
        draft.request(lv);
        draft.request(DynamoSettingsDraft.DEFAULT);
        draft.receive(lv);
        assertEquals(DynamoSettingsDraft.DEFAULT, draft.value());
        assertTrue(draft.unsaved());
        draft.receive(DynamoSettingsDraft.DEFAULT);
        assertFalse(draft.unsaved());
        draft.receive(pack(VoltageIndex.HV, 23));
        assertEquals(pack(VoltageIndex.HV, 23), draft.value());
    }

    @Test
    public void theCoarseSliderAndTheOneAmpCursorReachBothIntegerLimits() {
        int max = Integer.MAX_VALUE;
        for (int amps : new int[] { 1, 2, 64, 1243, 1244, max - 1, max }) {
            assertEquals(amps, DynamoSettingsDraft.amperageAt(DynamoSettingsDraft.sliderPosition(amps)));
        }
        assertEquals(1, DynamoSettingsDraft.amperageAt(-1));
        assertEquals(max, DynamoSettingsDraft.amperageAt(1.5));
        DynamoSettingsDraft draft = new DynamoSettingsDraft(DynamoSettingsDraft.DEFAULT);
        draft.nudgeAmperage(1);
        assertEquals(max, draft.amperage());
        draft.nudgeAmperage(-1);
        assertEquals(max - 1, draft.amperage());
        draft.chooseAmperage(1);
        draft.nudgeAmperage(-1);
        assertEquals(1, draft.amperage());
        draft.nudgeAmperage(1);
        assertEquals(2, draft.amperage());
    }

    @Test
    public void thePowerReadoutUsesTwoSignificantFiguresAcrossADecade() {
        assertEquals("8.0 × 10⁰", new DynamoRatedPowerFace.Reading(8).text());
        assertEquals("6.4 × 10¹", new DynamoRatedPowerFace.Reading(64).text());
        assertEquals("9.9 × 10³", new DynamoRatedPowerFace.Reading(8L * 1243).text());
        assertEquals("1.0 × 10⁴", new DynamoRatedPowerFace.Reading(8L * 1244).text());
        assertEquals("4.6 × 10¹⁸", new DynamoRatedPowerFace.Reading(2_147_483_640L * Integer.MAX_VALUE).text());
    }
}
