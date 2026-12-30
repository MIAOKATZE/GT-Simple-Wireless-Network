// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.gui;

import java.util.function.Function;
import java.util.function.LongPredicate;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widgets.Dialog;
import com.miaokatze.gtswn.common.gui.GtswnMuiTheme;
import com.miaokatze.gtswn.common.gui.GtswnV9;
import com.miaokatze.gtswn.common.monitoring.MonitorProfile;
import com.miaokatze.miaoui.skin.UiSkin;
import com.miaokatze.miaoui.widget.MiaoButton;
import com.miaokatze.miaoui.widget.MiaoDisplay.MiaoBadge;
import com.miaokatze.miaoui.widget.MiaoDisplay.MiaoCard;
import com.miaokatze.miaoui.widget.MiaoDisplay.StatusTone;
import com.miaokatze.miaoui.widget.MiaoNavigation.MiaoTextField;

import codegt.mui2.v7.modules.AsyncFormController;

/** The independently opened profile name screen. The host validates input and owns navigation. */
final class MonitorProfileRename {

    private final ModularPanel panel;
    private final MiaoTextField draft;
    private final AsyncFormController form;
    private final Function<String, String> text;
    private final ToLongFunction<String> save;
    private final LongPredicate retry;
    private long pendingRequest;
    private String submittedDraft;
    private boolean canRetry;
    private boolean finished;

    public MonitorProfileRename(UiSkin.Context skin, Function<String, String> text, String currentName,
        ToLongFunction<String> save, LongPredicate retry, int viewportWidth) {
        this.form = new AsyncFormController(currentName);
        this.text = text;
        this.save = save;
        this.retry = retry;
        boolean wide = viewportWidth >= 480;
        int width = Math.min(wide ? 336 : 280, viewportWidth - 16);
        int height = wide ? 88 : 98;
        panel = GtswnMuiTheme.fit(GtswnV9.style(new Dialog<>("monitor_profile_rename").size(width, height)));
        MiaoCard card = new MiaoCard(skin).title(text.apply("title"))
            .name("profile.rename.title")
            .size(width, height);
        panel.child(card);
        draft = new MiaoTextField(skin, currentName, "", null);
        draft.setMaxLength(MonitorProfile.MAX_NAME_LENGTH)
            .setFocusOnGuiOpen(true)
            .name("profile.rename.name")
            .pos(7, 20)
            .size(width - 14, 19);
        card.child(draft);
        card.child(
            new MiaoBadge(
                skin,
                () -> draft.getText()
                    .length() + "/"
                    + MonitorProfile.MAX_NAME_LENGTH,
                () -> StatusTone.INFO).name("profile.rename.length")
                    .pos(width - 61, 3)
                    .size(54, 12));
        card.child(
            IKey.dynamic(this::hint)
                .asWidget()
                .alignment(Alignment.TopLeft)
                .name("profile.rename.hint")
                .pos(7, 42)
                .size(width - 14, wide ? 18 : 28));

        int button = wide ? 91 : (width - 16) / 2;
        card.child(
            button(skin, () -> text.apply(canRetry ? "retry" : "save"), this::save).variant(MiaoButton.Variant.PRIMARY)
                .availableIf(this::saveAvailable)
                .name("profile.rename.save")
                .pos(width - 7 - button, height - 23)
                .size(button, 18));
        card.child(
            button(skin, () -> text.apply("cancel"), this::cancel).name("profile.rename.cancel")
                .pos(wide ? width - 10 - button * 2 : 7, height - 23)
                .size(button, 18));
        panel.onCloseAction(this::cancel);
    }

    public ModularPanel panel() {
        return panel;
    }

    private MiaoButton button(UiSkin.Context skin, Supplier<String> label, Runnable action) {
        return new MiaoButton(skin).label(label)
            .onMouseTapped(button -> {
                if (button != 0) return false;
                action.run();
                return true;
            });
    }

    private String hint() {
        if (form.isPending()) return text.apply(canRetry ? "timeout" : "pending");
        return form.bannerMessage()
            .isEmpty() ? text.apply("hint") : form.bannerMessage();
    }

    public boolean saveAvailable() {
        return !finished && (!form.isPending() || canRetry);
    }

    public void retryAvailable(long request, boolean available) {
        canRetry = form.isPending() && request == pendingRequest && available;
    }

    public void save() {
        if (!saveAvailable()) return;
        if (form.isPending()) {
            if (retry.test(pendingRequest)) canRetry = false;
            return;
        }
        form.editDraft(draft.getText());
        form.beginSubmit(null, (token, value) -> {
            submittedDraft = value;
            pendingRequest = save.applyAsLong(value);
            if (pendingRequest == 0) finish();
            if (pendingRequest < 0) form.onRejectReceipt(token, text.apply("invalid"));
        }, text.apply("pending"));
    }

    public boolean expectsReceipt(long request) {
        return !finished && form.isPending() && request == pendingRequest;
    }

    public void receive(long request, boolean accepted, String name, String message) {
        if (!expectsReceipt(request)) return;
        canRetry = false;
        if (accepted) {
            form.onAcceptReceipt(form.activeToken(), name, message);
            String latest = draft.getText();
            if (submittedDraft.equals(latest)) finish();
            else {
                form.cancelToCommitted(text.apply("new-draft"));
                form.editDraft(latest);
            }
        } else {
            form.onRejectReceipt(form.activeToken(), message.isEmpty() ? text.apply("rejected") : message);
        }
    }

    private void finish() {
        finished = true;
        panel.closeIfOpen();
    }

    public void cancel() {
        if (finished) return;
        finished = true;
        form.cancelToCommitted("");
        panel.closeIfOpen();
    }
}
