// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;

import com.miaokatze.miaokatzecore.api.ui.hud.MiaoTopHUD;

public class TerminalHudCardTest {

    private MiaoTopHUD.Card frame(TerminalHudCard hints, MiaoTopHUD.Handle handle) {
        AtomicReference<MiaoTopHUD.Card> shown = new AtomicReference<>();
        hints.offer(handle);
        MiaoTopHUD.finishFrame(true, true, (card, ignored) -> {
            assertNull(shown.getAndSet(card));
            return null;
        });
        return shown.get();
    }

    @Test
    public void passiveCueYieldsToHeldToolAndNeverReturnsAfterDismissal() {
        TerminalHudCard hints = new TerminalHudCard();
        MiaoTopHUD.Card cue = new TerminalHudCard.Cue().get("Grid Teams", "Open");
        MiaoTopHUD.Card tool = MiaoTopHUD.card()
            .title("Projector")
            .build();
        try (MiaoTopHUD.Handle handle = MiaoTopHUD.open("test:terminal");
            MiaoTopHUD.Handle projector = MiaoTopHUD.open("test:projector")) {
            hints.update(Collections.emptyList(), null, cue);
            projector.offer(MiaoTopHUD.Priority.TOOL, tool);
            assertSame(tool, frame(hints, handle));
            assertSame(cue, frame(hints, handle));
            hints.update(Collections.emptyList(), null, null);
            assertNull(frame(hints, handle));
        }
    }

    @Test
    public void allActionsSurviveDiscoveryWithNoStaleKeysOrRebuildOnEqualContent() {
        TerminalHudCard hints = new TerminalHudCard();
        TerminalHudCard.Cue cue = new TerminalHudCard.Cue();
        MiaoTopHUD.Card prompt = cue.get("Factory", "Open");
        List<String> actions = new ArrayList<>();
        try (MiaoTopHUD.Handle handle = MiaoTopHUD.open("test:terminal")) {
            for (int count = 0; count <= 4; count++) {
                String equip = MiaoTopHUD.key("C", "Equip");
                hints.update(actions, equip, prompt);
                MiaoTopHUD.Card card = frame(hints, handle);
                int n = (count + 1) / 2;
                assertEquals(
                    n + 3,
                    card.rows()
                        .size());
                for (int i = 0; i < count; i++) assertTrue(
                    card.rows()
                        .get(i / 2)
                        .contains(actions.get(i)));
                assertFalse(card.optional(n));
                assertEquals(
                    equip,
                    card.rows()
                        .get(n));
                assertTrue(card.optional(n + 1) && card.optional(n + 2));
                hints.update(actions, equip, cue.get("Factory", "Open"));
                assertSame(card, frame(hints, handle));
                actions.add(MiaoTopHUD.key("K" + count, "Action"));
            }
            hints.update(Collections.emptyList(), "Return", null);
            assertEquals(Collections.singletonList("Return"), frame(hints, handle).rows());
        }
    }
}
