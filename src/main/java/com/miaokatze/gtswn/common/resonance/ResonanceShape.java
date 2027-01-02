// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

/** StructureLib slices, front to back, top to bottom. Only the central bore must stay clear. */
final class ResonanceShape {

    static final int LEFT = 12;
    static final int ABOVE = 4;

    private ResonanceShape() {}

    static String[][] slices() {
        // The two opposite banks have half-turn symmetry except for the controller.
        String[][] front = {
            { "                          ", "                          ", "                          ",
                "                          ", "           P~P F          ", "          FFFF FF         " },
            { "                          ", "                          ", "                          ",
                "                          ", "       CF SFFFPFCC        ", "       FFFFFFFFFFFF       " },
            { "                          ", "                          ", "                          ",
                "        S        CC       ", "     CC S  F      C       ", "     FFFF  F  F  FFF      " },
            { "                          ", "                          ", "        S                 ",
                "       CS         CS      ", "    C  C   F       SSS    ", "    FF  F  F  F    FFF    " },
            { "                          ", "                          ", "       CP        SS       ",
                "       CP CC   SS         ", "   SF  CC CCF SSS  S SS   ", "   FF   FF FF FFF   FFF   " },
            { "                          ", "               C F        ", "              CCSSS       ",
                "   S   C   CC CPCC        ", "  S   CC  CC     C    S   ", "  FF    F FF   FFF    F   " },
            { "                          ", "              PPPS        ", "   S           CS         ",
                "  SS  C         CCC       ", "  S  CCC          CCC  C  ", "  FF  FFF        FFF  FF  " },
            { "               PP         ", "    S          PP         ", "   SS           S         ",
                "   S  CC          CCC     ", "  F  CC           CCCS C  ", " FF  FF           FFF  F  " },
            { "               P          ", "     FS                   ", "    SS               SS   ",
                "    SS               SS   ", " C  SS             F SS S ", " FF FFF             FFFFF " },
            { "       PP--------         ", "     SPP --------         ", "    SSC  --------    P    ",
                "    SCP  --------    SS   ", " C  SF   --------    S  F ", " FF F    --------    F  F " },
            { "       P --------         ", "      PP --------         ", "     CC  --------         ",
                "    SC   --------         ", "F  SS    --------   CC  F ", "FF  F    --------       FF" },
            { "         --------         ", "         --------         ", "         --------         ",
                "         --------    C    ", "FF S     --------   FCCFCF", "FF FF    --------   FF  FF" },
            { "         --------         ", "         --------         ", "         --------         ",
                "         --------   CCCC  ", "PF       --------    CCFF ", "FFFF     --------   FFFFFF" } };
        String[][] shape = new String[front.length * 2][];
        for (int z = 0; z < front.length; z++) {
            shape[z] = front[z];
            String[] back = new String[front[z].length];
            for (int y = 0; y < back.length; y++) {
                back[y] = new StringBuilder(front[z][y]).reverse()
                    .toString()
                    .replace('~', 'F');
            }
            shape[shape.length - 1 - z] = back;
        }
        return shape;
    }
}
