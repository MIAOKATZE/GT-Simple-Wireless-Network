// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.testworld;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.menu.AbstractMenuButton;
import com.cleanroommc.modularui.widgets.menu.DropdownWidget;
import com.cleanroommc.modularui.widgets.menu.Menu;

/** Resolves and proves only three observed production device dropdown controls. */
final class UiDeviceDropdownProbe {

    private static final String DROPDOWN_CLASS = "com.miaokatze.gtswn.client.gui.GuiDeviceInfoTerminal$DeviceDropdown";

    private UiDeviceDropdownProbe() {}

    static boolean allowed(IWidget target) {
        if (!"com.miaokatze.gtswn.client.gui.GuiDeviceInfoTerminal$DeviceDropdown".equals(
            target.getClass()
                .getName()))
            return false;
        return Arrays.asList("device.filter.count", "device.filter.power", "device.filter.sort")
            .contains(target.getName());
    }

    static boolean open(Minecraft mc, GuiScreen wrapper, String name) {
        try {
            return dropdown(mc, wrapper, name).isOpen();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    static Integer value(Minecraft mc, GuiScreen wrapper, String name) {
        try {
            return (Integer) dropdown(mc, wrapper, name).getValue()
                .getValue();
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    static Map<String, Object> select(Minecraft mc, GuiScreen wrapper, String name, int expected, boolean contrasting) {
        try {
            ModularScreen screen = UiModularSnapshot.wrappedScreen(wrapper);
            DropdownWidget<?, ?> source = dropdown(mc, wrapper, name);
            if (!source.isOpen()) throw new IllegalStateException("Exact source dropdown is not open");
            Object before = source.getValue()
                .getValue();
            Method access = AbstractMenuButton.class.getDeclaredMethod("getMenu");
            access.setAccessible(true);
            Menu<?> menu = (Menu<?>) access.invoke(source);
            if (menu == null || menu.getMenuSource() != source
                || menu.getChildren()
                    .size() != 1)
                throw new IllegalStateException("Observed native menu does not belong to exact named dropdown");
            Field valuesField = DropdownWidget.class.getDeclaredField("values");
            valuesField.setAccessible(true);
            List<?> values = (List<?>) valuesField.get(source);
            int code = contrasting ? values.stream()
                .filter(value -> value instanceof Integer && !value.equals(before) && !value.equals(expected))
                .map(Integer.class::cast)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No differing native menu option before final choice"))
                : expected;
            if (Integer.valueOf(code)
                .equals(before)) throw new IllegalStateException("Target value already selected: " + code);
            int index = values.indexOf(code);
            List<IWidget> buttons = menu.getChildren()
                .get(0)
                .getChildren();
            if (index < 0 || values.size() != buttons.size() || !(buttons.get(index) instanceof ButtonWidget<?>))
                throw new IllegalStateException(
                    "Expected production menu code is absent or its option factory changed");
            IWidget option = buttons.get(index);
            String path = pathTo(screen, option);
            Map<String, Object> result = UiModularInput.clickDropdownOption(mc, wrapper, path, menu, option);
            result.put("operation", "native-device-dropdown-choice");
            result.put("sourceDropdown", name);
            result.put("beforeValue", before);
            result.put("expectedValue", code);
            return result;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            return UiDebugSnapshot.map(
                "status",
                "NOT_RUN",
                "reason",
                unavailable.getMessage(),
                "pressAttempted",
                false,
                "releaseAttempted",
                false);
        }
    }

    private static DropdownWidget<?, ?> dropdown(Minecraft mc, GuiScreen wrapper, String name) {
        String path = UiModularSnapshot.namedPath(mc, wrapper, name, DROPDOWN_CLASS);
        IWidget original = UiModularInput.resolve(UiModularSnapshot.wrappedScreen(wrapper), path);
        if (original == null || !allowed(original) || !name.equals(original.getName()))
            throw new IllegalStateException("Exact observed production dropdown unavailable: " + name);
        return (DropdownWidget<?, ?>) original;
    }

    private static String pathTo(ModularScreen screen, IWidget current) {
        StringBuilder path = new StringBuilder();
        for (int depth = 0; depth < 32; depth++) {
            int panel = screen.getPanelManager()
                .getOpenPanels()
                .indexOf(current);
            if (panel >= 0) return "panel[" + panel + "]" + path;
            IWidget parent = current.getParent();
            int index = parent == null ? -1
                : parent.getChildren()
                    .indexOf(current);
            if (index < 0 || parent == current) break;
            path.insert(0, "/child[" + index + "]");
            current = parent;
        }
        throw new IllegalStateException("Current production option is not in the observed panel tree");
    }
}
