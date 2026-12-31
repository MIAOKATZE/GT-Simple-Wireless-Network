// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.engineering;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.Collections;

import org.junit.Test;

import com.miaokatze.gtswn.client.TerminalHudCard;
import com.miaokatze.miaokatzecore.api.ui.component.UiRect;
import com.miaokatze.miaokatzecore.api.ui.hud.MiaoTopHUD;
import com.miaokatze.miaokatzecore.api.ui.hud.TopHudLayout;

public class FactoryEntryHintLayoutTest {

    @Test
    public void worldDiscoveryYieldsToTheMapEvenOnNarrowCanvases() {
        MiaoTopHUD.Card cue = new TerminalHudCard.Cue().get("Factory mode [F12]", "Open factory mode");
        for (int w : new int[] { 180, 320, 854, 1280 }) {
            UiRect map = new UiRect(w - 100, 4, 96, 48);
            TopHudLayout layout = TopHudLayout
                .place(cue, s -> s.length() * 5, new UiRect(4, 8, w - 8, 130), Collections.singletonList(map));
            assertNotNull(layout);
            UiRect box = layout.bounds;
            assertTrue(box.x >= 4 && box.right() <= w - 4);
            assertTrue(box.y >= 8 && box.bottom() <= 138);
            assertTrue(
                box.intersect(map)
                    .empty());
        }
    }

    @Test
    public void factoryBindingStripSurvivesBothSidebars() {
        for (int w : new int[] { 496, 512, 640, 768, 900 }) for (int mask = 0; mask < 8; mask++) {
            WorkbenchLayout frame = new WorkbenchLayout(
                w,
                320,
                (mask & 1) != 0,
                (mask & 2) != 0,
                (mask & 4) != 0,
                false);
            WorkbenchLayout.Rect box = frame.topHint;
            assertTrue(box.w >= 120 && box.h >= 32);
            assertTrue(box.x >= 0 && box.x + box.w <= w);
            for (int x = box.x; x < box.x + box.w; x++)
                for (int y = box.y; y < box.y + 32; y++) assertTrue(!frame.contains(x, y));
        }
    }

    @Test
    public void themeCueLeavesTheActualDesktopToolbarClear() {
        MiaoTopHUD.Card card = new TerminalHudCard.Cue().get("Themes", "Edit in the toolbar");
        for (int w : new int[] { 180, 320, 640, 1280 }) for (boolean edit : new boolean[] { true, false }) {
            DesktopToolbarGeometry toolbar = new DesktopToolbarGeometry(w, edit);
            UiRect viewport = new UiRect(4, toolbar.height + 4, w - 8, 60);
            TopHudLayout layout = TopHudLayout.place(card, s -> s.length() * 6, viewport, Collections.emptyList());
            assertNotNull(layout);
            assertTrue(layout.bounds.y >= toolbar.height + 4);
            for (UiRect control : toolbar.controls.values()) assertTrue(
                layout.bounds.intersect(control)
                    .empty());
        }
    }
}
