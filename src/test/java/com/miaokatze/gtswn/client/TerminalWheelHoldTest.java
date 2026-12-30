// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TerminalWheelHoldTest {

    @Test
    public void openingTapOnlyOpensWithoutCyclingOnPressOrRelease() {
        TerminalWheelHold hold = new TerminalWheelHold();
        assertEquals(TerminalWheelHold.IGNORED, hold.press(false, false));
        for (int tick = 0; tick < 3; tick++) assertEquals(TerminalWheelHold.IGNORED, hold.tick(true));
        assertEquals(TerminalWheelHold.IGNORED, hold.release());
        assertEquals(TerminalWheelHold.IGNORED, hold.tick(false));
        assertEquals(TerminalWheelHold.IGNORED, hold.release());
        assertEquals(0, hold.progress(), 0);
    }

    @Test
    public void openingHoldNeverConfirmsRegardlessOfDuration() {
        TerminalWheelHold hold = new TerminalWheelHold();
        for (int tick = 1; tick < TerminalWheelHold.CONFIRM_TICKS; tick++) {
            assertEquals(TerminalWheelHold.IGNORED, hold.press(false, false));
            assertEquals(TerminalWheelHold.IGNORED, hold.tick(true));
        }
        assertEquals(TerminalWheelHold.IGNORED, hold.tick(true));
        for (int tick = 0; tick < 80; tick++) {
            assertEquals(TerminalWheelHold.IGNORED, hold.press(false, false));
            assertEquals(TerminalWheelHold.IGNORED, hold.tick(true));
        }
        assertEquals(TerminalWheelHold.IGNORED, hold.release());
        assertEquals(TerminalWheelHold.IGNORED, hold.tick(false));
        assertEquals(0, hold.progress(), 0);
    }

    @Test
    public void laterTapCyclesOnReleaseAndHoldConfirmsTheUnchangedSelection() {
        TerminalWheelHold hold = new TerminalWheelHold();
        hold.release();
        assertEquals(TerminalWheelHold.IGNORED, hold.press(false, false));
        assertEquals(TerminalWheelHold.CYCLE, hold.release());
        assertEquals(TerminalWheelHold.IGNORED, hold.tick(false));
        assertEquals(TerminalWheelHold.IGNORED, hold.press(false, false));
        for (int tick = 1; tick < TerminalWheelHold.CONFIRM_TICKS; tick++) {
            assertEquals(TerminalWheelHold.IGNORED, hold.press(false, false));
            assertEquals(TerminalWheelHold.IGNORED, hold.tick(true));
        }
        assertEquals(TerminalWheelHold.CONFIRM, hold.tick(true));
        assertEquals(TerminalWheelHold.IGNORED, hold.tick(true));
        assertEquals(TerminalWheelHold.IGNORED, hold.release());
        assertEquals(TerminalWheelHold.IGNORED, hold.press(false, false));
    }

    @Test
    public void separateShortPressesDoNotAccumulateHoldTime() {
        TerminalWheelHold hold = new TerminalWheelHold();
        for (int press = 0; press < 4; press++) {
            hold.release();
            assertEquals(TerminalWheelHold.IGNORED, hold.press(false, false));
            for (int tick = 0; tick < 5; tick++) assertEquals(TerminalWheelHold.IGNORED, hold.tick(true));
            assertEquals(TerminalWheelHold.CYCLE, press % 2 == 0 ? hold.release() : hold.tick(false));
            assertEquals(TerminalWheelHold.IGNORED, press % 2 == 0 ? hold.tick(false) : hold.release());
        }
    }

    @Test
    public void eitherShiftTakesTheCurrentSelectionWithoutCyclingAndOpeningDoesNotTake() {
        TerminalWheelHold hold = new TerminalWheelHold();
        assertEquals(TerminalWheelHold.IGNORED, hold.press(true, true));
        assertEquals(TerminalWheelHold.IGNORED, hold.release());
        assertEquals(TerminalWheelHold.TAKE, hold.press(true, false));
        assertEquals(TerminalWheelHold.IGNORED, hold.press(true, false));
        assertEquals(TerminalWheelHold.IGNORED, hold.release());
        assertEquals(TerminalWheelHold.TAKE, hold.press(false, true));
        for (int tick = 0; tick < 25; tick++) assertEquals(TerminalWheelHold.IGNORED, hold.tick(true));
        assertEquals(TerminalWheelHold.IGNORED, hold.release());
        assertEquals(TerminalWheelHold.IGNORED, hold.press(false, false));
        assertEquals(TerminalWheelHold.CYCLE, hold.release());
    }

    @Test
    public void maintainModeOnlyClosesOnReleaseAndDisablesEveryWheelKeyAction() {
        TerminalWheelHold hold = new TerminalWheelHold(true);
        for (int tick = 0; tick < 100; tick++) {
            assertEquals(TerminalWheelHold.IGNORED, hold.press(true, true));
            assertEquals(TerminalWheelHold.IGNORED, hold.tick(true));
        }
        assertEquals(0, hold.progress(), 0);
        assertEquals(TerminalWheelHold.CLOSE, hold.release());
        assertEquals(TerminalWheelHold.IGNORED, hold.tick(false));
        assertEquals(TerminalWheelHold.IGNORED, hold.press(true, false));
        assertEquals(TerminalWheelHold.CLOSE, hold.tick(false));
    }

    @Test
    public void switchingToMaintainWithoutTheKeyDownWaitsForAFreshHold() {
        TerminalWheelHold hold = new TerminalWheelHold();
        hold.mode(true, false);
        assertEquals(TerminalWheelHold.IGNORED, hold.tick(false));
        assertEquals(TerminalWheelHold.IGNORED, hold.tick(true));
        assertEquals(TerminalWheelHold.CLOSE, hold.tick(false));
    }

    @Test
    public void switchingToMaintainWhileDownClosesOnRelease() {
        TerminalWheelHold hold = new TerminalWheelHold();
        hold.mode(true, true);
        assertEquals(TerminalWheelHold.CLOSE, hold.release());
    }

    @Test
    public void switchingToToggleFencesTheCurrentPressButNotTheNextOne() {
        TerminalWheelHold hold = new TerminalWheelHold(true);
        hold.mode(false, true);
        for (int tick = 0; tick < 100; tick++) assertEquals(TerminalWheelHold.IGNORED, hold.tick(true));
        assertEquals(TerminalWheelHold.IGNORED, hold.release());
        assertEquals(TerminalWheelHold.IGNORED, hold.press(false, false));
        assertEquals(TerminalWheelHold.CYCLE, hold.release());
        hold.mode(false, false);
        hold.press(false, false);
        for (int tick = 1; tick < TerminalWheelHold.CONFIRM_TICKS; tick++) hold.tick(true);
        assertEquals(TerminalWheelHold.CONFIRM, hold.tick(true));
    }
}
