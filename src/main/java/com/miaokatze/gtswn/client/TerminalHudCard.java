// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.miaokatze.miaokatzecore.api.ui.hud.MiaoTopHUD;

/** One world card. An accessory cue alone must yield to another mod's held tool. */
public final class TerminalHudCard {

    /** A resolved cue changes only on a new message, language, or binding. */
    public static final class Cue {

        private String title, detail;
        private MiaoTopHUD.Card card;

        public MiaoTopHUD.Card get(String title, String detail) {
            if (card == null || !Objects.equals(title, this.title) || !Objects.equals(detail, this.detail)) {
                this.title = title;
                this.detail = detail;
                card = MiaoTopHUD.card()
                    .title(title)
                    .status(MiaoTopHUD.Tone.TEXT, detail)
                    .build();
            }
            return card;
        }
    }

    private final List<String> previous = new ArrayList<>(4);
    private String wheel;
    private MiaoTopHUD.Card discovery, card;
    private MiaoTopHUD.Priority priority;

    void update(List<String> controls, String equip, MiaoTopHUD.Card cue) {
        if (previous.equals(controls) && Objects.equals(wheel, equip)
            && (discovery == cue || discovery != null && discovery.sameContent(cue))) return;
        previous.clear();
        previous.addAll(controls);
        wheel = equip;
        discovery = cue;
        if (controls.isEmpty() && wheel == null) {
            priority = MiaoTopHUD.Priority.PASSIVE;
            card = cue;
            return;
        }
        priority = MiaoTopHUD.Priority.TOOL;
        MiaoTopHUD.Builder builder = MiaoTopHUD.card();
        for (int i = 0; i < controls.size(); i += 2) {
            if (i + 1 < controls.size()) builder.actions(controls.get(i), controls.get(i + 1));
            else builder.actions(controls.get(i));
        }
        if (wheel != null) builder.actions(wheel);
        if (cue != null) for (String row : cue.rows()) builder.hint(row);
        card = builder.build();
    }

    void offer(MiaoTopHUD.Handle hud) {
        if (card != null) hud.offer(priority, card);
    }
}
