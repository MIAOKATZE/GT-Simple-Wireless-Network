// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.*;

import org.junit.Test;

public class QuantumSecurityFeedbackTest {

    @Test
    public void onlyRepeatedSameTargetAndCauseAreThrottled() {
        String target = java.util.UUID.randomUUID()
            .toString();
        assertTrue(QuantumSecurityFeedback.allow(target, "missing", 10L));
        assertFalse(QuantumSecurityFeedback.allow(target, "missing", 11L));
        assertTrue(QuantumSecurityFeedback.allow(target, "permission", 11L));
        assertTrue(QuantumSecurityFeedback.allow(target + ":other", "missing", 11L));
        assertTrue(QuantumSecurityFeedback.allow(target, "missing", 2_000_000_010L));
    }
}
