// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.gui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class WirelessLinkDynamoGuiTest {

    @Test
    public void acceptsTheFullPositiveIntRangeAndKeepsInvalidDraftsOutOfTheHatch() {
        assertEquals(1, WirelessLinkDynamoGui.parseDraft("1"));
        assertEquals(64, WirelessLinkDynamoGui.parseDraft("64"));
        assertEquals(Integer.MAX_VALUE, WirelessLinkDynamoGui.parseDraft("2147483647"));
        for (String invalid : new String[] { "", "0", "-1", "+1", "1.5", "2,000", "2147483648", "99999999999" }) {
            assertEquals(invalid, -1, WirelessLinkDynamoGui.parseDraft(invalid));
        }
    }
}
