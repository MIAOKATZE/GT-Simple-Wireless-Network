// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.gui;

import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;

import gregtech.api.enums.VoltageIndex;

/** The two controls share a server snapshot and keep edits private to one open window. */
final class DynamoSettingsDraft {

    static final long DEFAULT = pack(VoltageIndex.MAX, Integer.MAX_VALUE);
    private static final double LOG_MAX_AMPS = Math.log(Integer.MAX_VALUE);
    private static final long NO_REQUEST = -1;

    private long saved;
    private long draft;
    private long requested = NO_REQUEST;
    private boolean received;

    DynamoSettingsDraft(long initial) {
        saved = draft = valid(initial) ? initial : DEFAULT;
    }

    static long pack(int tier, int amps) {
        return (long) tier << 32 | amps & 0xffffffffL;
    }

    static int tier(long settings) {
        return (int) (settings >>> 32);
    }

    static int amperage(long settings) {
        return (int) settings;
    }

    static boolean valid(long settings) {
        return WirelessLinkDynamoHatch.acceptsWorkingSettings(tier(settings), amperage(settings));
    }

    static double sliderPosition(int amps) {
        return Math.log(amps) / LOG_MAX_AMPS;
    }

    static int amperageAt(double position) {
        if (!(position > 0)) return 1;
        if (position >= 1) return Integer.MAX_VALUE;
        return (int) Math.round(Math.exp(position * LOG_MAX_AMPS));
    }

    int tier() {
        return tier(draft);
    }

    int amperage() {
        return amperage(draft);
    }

    void chooseTier(int tier) {
        draft = pack(tier, amperage());
    }

    void chooseAmperage(int amps) {
        draft = pack(tier(), amps);
    }

    void nudgeAmperage(int direction) {
        int amps = amperage();
        if (direction < 0 && amps > 1) chooseAmperage(amps - 1);
        if (direction > 0 && amps < Integer.MAX_VALUE) chooseAmperage(amps + 1);
    }

    long value() {
        return draft;
    }

    boolean ready() {
        return received;
    }

    boolean unsaved() {
        return draft != saved || requested != NO_REQUEST;
    }

    void request(long settings) {
        draft = requested = settings;
    }

    void receive(long settings) {
        if (!valid(settings)) return;
        if (requested == NO_REQUEST) {
            // Another viewer can change either field while this player is editing the other one.
            int tier = tier(draft) == tier(saved) ? tier(settings) : tier(draft);
            int amps = amperage(draft) == amperage(saved) ? amperage(settings) : amperage(draft);
            draft = pack(tier, amps);
        } else if (requested == settings) {
            requested = NO_REQUEST;
        }
        saved = settings;
        received = true;
    }
}
