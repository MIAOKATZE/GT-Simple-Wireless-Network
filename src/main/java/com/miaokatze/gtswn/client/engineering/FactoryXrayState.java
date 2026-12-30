// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.engineering;

import com.miaokatze.miaokatzecore.api.camera.HeightSlice;

/** Factory intent only; Core continues to own slicing, its toolbar and rendering. */
final class FactoryXrayState {

    private HeightSlice requested = HeightSlice.disabled();
    private HeightSlice remembered;

    HeightSlice requested() {
        return requested;
    }

    void request(HeightSlice slice) {
        if (slice.automatic()) return;
        requested = slice;
        if (slice.enabled()) remembered = slice;
    }

    void toggle(double anchorY) {
        toggle(anchorY, 256);
    }

    void toggle(double anchorY, int height) {
        if (requested.enabled()) request(HeightSlice.disabled());
        else if (remembered != null) request(remembered);
        else request(HeightSlice.below((int) Math.max(0, Math.min(height - 1, Math.floor(anchorY))) + 1, .25));
    }

    HeightSlice remembered() {
        return remembered;
    }

    void restore(HeightSlice requested, HeightSlice remembered) {
        this.remembered = remembered != null && remembered.enabled() && !remembered.automatic() ? remembered : null;
        request(requested == null || requested.automatic() ? HeightSlice.disabled() : requested);
    }

    void reset() {
        requested = HeightSlice.disabled();
        remembered = null;
    }
}
