// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.team;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;

/** A stroke is one undo step, including fast drags that cross several cells in a single frame. */
final class IconDraft {

    // Seven 7-bit rows, drawn at 2x with a one pixel margin. The editor uses all 256 cells.
    private static final String[] GLYPHS = { "060c183e0c1830", "081c3e7f1c1414", "08081c7f3e1422", "1c22494949221c",
        "1c22417f41221c", "0022554941221c", "14147f415d417f", "08082a1c2a0808", "3e222a2a2a223e", "081c2a492a1c08",
        "1c3e6b7f3e2a22", "3e497f49417f3e", "04244e7f7f3e1c", "081c1c3e7f361c", "22221408142222", "3e413e083e413e",
        "1c22227f775d7f", "2a7f2222227f2a", "22147f081c2a49", "7f414949491408", "00225522081422", "4122147f141422",
        "44446e6e7f557f", "08083e7f2a3e08" };
    static final int[] COLORS = { 0xffffbc48, 0xff55ddef, 0xff6ad592, 0xffbc92ff, 0xffff7068, 0xff649cff, 0xffeeeeee,
        0xff334155, 0xff0e1422 };
    int[] pixels;
    private final Deque<int[]> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private int last = -1;

    IconDraft(int[] source) {
        pixels = source.clone();
    }

    static int[] preset(int index) {
        int[] result = new int[256];
        long rows = Long.parseLong(GLYPHS[index], 16);
        int color = COLORS[index % 6];
        for (int y = 0; y < 7; y++) {
            for (int x = 0; x < 7; x++) {
                if ((rows & (1L << ((6 - y) * 8 + 6 - x))) == 0) continue;
                int pos = 17 + 32 * y + 2 * x;
                result[pos] = result[pos + 1] = result[pos + 16] = color;
                result[pos + 17] = (color & 0xff000000) | ((color & 0xfefefe) >>> 1);
            }
        }
        return result;
    }

    private void checkpoint() {
        redo.clear();
        if (undo.size() == 64) undo.removeFirst();
        undo.addLast(pixels.clone());
    }

    void replace(int[] image) {
        if (Arrays.equals(image, pixels)) return;
        checkpoint();
        pixels = image.clone();
    }

    void undo() {
        move(undo, redo);
    }

    void redo() {
        move(redo, undo);
    }

    boolean canUndo() {
        return !undo.isEmpty();
    }

    boolean canRedo() {
        return !redo.isEmpty();
    }

    private void move(Deque<int[]> from, Deque<int[]> to) {
        if (from.isEmpty()) return;
        to.addLast(pixels);
        pixels = from.removeLast();
    }

    void paint(int cell, int color, boolean start) {
        if (start) {
            checkpoint();
            last = -1;
        }
        if (cell >= 0 && cell < 256) {
            int x = cell % 16, y = cell / 16;
            if (last >= 0) {
                int dx = last % 16 - x, dy = last / 16 - y;
                int n = Math.max(Math.abs(dx), Math.abs(dy));
                for (int i = 1; i < n; i++) {
                    int xx = x + Math.round(dx * i / (float) n), yy = y + Math.round(dy * i / (float) n);
                    pixels[yy * 16 + xx] = color;
                }
            }
            pixels[cell] = color;
        }
        last = cell;
    }
}
