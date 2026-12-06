// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.testworld;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;

import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.widgets.SliderWidget;
import com.miaokatze.gtswn.common.gui.DynamoCursors;

/** Mouse input to the production CRT panel, through its native transform, hit test, press, drag and release. */
final class DynamoCrtClientControls {

    private DynamoCrtClientControls() {}

    static Map<String, Object> move(Minecraft mc, String path, int from, int to) throws ReflectiveOperationException {
        ModularScreen screen = UiModularSnapshot.wrappedScreen(mc.currentScreen);
        IWidget target = UiModularInput.resolve(screen, path);
        boolean vertical = target instanceof DynamoCursors.TierCursor;
        boolean trim = target instanceof DynamoCursors.TrimCursor;
        if (!(vertical || trim || target instanceof SliderWidget))
            throw new IllegalStateException("Expected one of the actual CRT cursor/slider widgets: " + path);
        var center = UiModularSnapshot.actionTarget(mc, mc.currentScreen, path);
        if (center == null) throw new IllegalStateException("Clipped CRT control " + path);
        int midX = ((Number) center.get("x")).intValue(), midY = ((Number) center.get("y")).intValue();
        int height = target.getArea().height, width = target.getArea().width;
        int x1 = vertical ? midX : midX + (trim ? from * 8 : from * (width / 2 - 1));
        int x2 = vertical ? midX : midX + (trim ? to * 8 : to * (width / 2 - 1));
        int y1 = vertical ? midY - height / 2 + 5 + Math.round((height - 12) * (14 - from) / 14F) : midY;
        int y2 = vertical ? midY - height / 2 + 5 + Math.round((height - 12) * (14 - to) / 14F) : midY;
        ModularGuiContext context = screen.getContext();
        ModularPanel panel = target.getPanel();
        var hover = ModularPanel.class.getDeclaredMethod("findHoveredWidgets");
        hover.setAccessible(true);
        int oldX = context.getAbsMouseX(), oldY = context.getAbsMouseY();
        float partial = context.getPartialTicks();
        boolean pressed = false;
        Map<String, Object> trace = new LinkedHashMap<>();
        trace.put("widget", target.getName());
        trace.put("pressXY", new int[] { x1, y1 });
        trace.put("releaseXY", new int[] { x2, y2 });
        try {
            context.updateState(x1, y1, partial);
            hover.invoke(panel);
            context.onFrameUpdate();
            if (screen.getPanelManager()
                .getTopHoveredPanel() != panel || panel.getAllHoveringList(false)
                    .stream()
                    .noneMatch(located -> located.getElement() == target))
                throw new IllegalStateException("Native pointer missed " + path);
            pressed = true;
            if (!screen.onMousePressed(0)) throw new IllegalStateException("CRT press refused " + path);
            if (x1 != x2 || y1 != y2) {
                context.updateState(x2, y2, partial);
                hover.invoke(panel);
                context.onFrameUpdate();
                screen.onMouseDrag(0, 50);
            }
            if (trim) {
                int holding = ((DynamoCursors.TrimCursor) target).position();
                trace.put("whileHeld", holding);
                if (holding != to) throw new IllegalStateException("Trim did not follow held cursor: " + holding);
            }
        } finally {
            if (pressed) {
                screen.onMouseRelease(0);
                trace.put("release", true);
            }
            context.updateState(oldX, oldY, partial);
            hover.invoke(panel);
            context.onFrameUpdate();
        }
        if (trim && ((DynamoCursors.TrimCursor) target).position() != 0)
            throw new IllegalStateException("Trim did not spring back to center on release");
        return trace;
    }
}
