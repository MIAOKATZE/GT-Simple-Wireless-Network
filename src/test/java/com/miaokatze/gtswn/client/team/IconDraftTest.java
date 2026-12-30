// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.team;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

public class IconDraftTest {

    @Test
    public void presetsAreDistinctAndDetached() {
        Set<Integer> icons = new HashSet<>();
        for (int i = 0; i < 24; i++) {
            int[] pixels = IconDraft.preset(i);
            assertEquals(256, pixels.length);
            assertTrue(
                Arrays.stream(pixels)
                    .anyMatch(x -> x != 0));
            assertTrue(icons.add(Arrays.hashCode(pixels)));
            assertNotSame(pixels, IconDraft.preset(i));
        }
    }

    @Test
    public void dragHasNoHolesAndIsOneUndoStep() {
        int[] original = new int[256];
        IconDraft draft = new IconDraft(original);
        draft.paint(0, -1, true);
        draft.paint(255, -1, false);
        for (int i = 0; i < 256; i++) assertEquals(i % 17 == 0 ? -1 : 0, draft.pixels[i]);
        draft.undo();
        assertArrayEquals(original, draft.pixels);
        assertFalse(draft.canUndo());
        draft.redo();
        draft.paint(0, 0, true);
        assertEquals(0, draft.pixels[0]);
        assertEquals(-1, draft.pixels[255]);
        draft.undo();
        draft.replace(IconDraft.preset(0));
        assertFalse(draft.canRedo());
        assertEquals(0, original[255]);
    }
}
