// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.engineering;

import java.util.Locale;

import com.miaokatze.gtswn.client.DeviceNameSearch;
import com.miaokatze.gtswn.client.DeviceTerminalNames;
import com.miaokatze.gtswn.network.PacketSyncDeviceTerminalData.Entry;

/** Local, bounded text filter. Never changes server sampling or authorization. */
final class FactoryTextSearch {

    String value = "";
    boolean focused;

    boolean matches(String text) {
        String haystack = normalize(text);
        for (String term : normalize(value).trim()
            .split("\\s+")) if (!haystack.contains(term)) return false;
        return true;
    }

    boolean matchesDevice(Entry entry, String source, boolean fresh) {
        String text = normalize(
            entry.name + " "
                + entry.displayName
                + " "
                + entry.key
                + " "
                + entry.dim
                + " "
                + entry.x
                + "/"
                + entry.y
                + "/"
                + entry.z
                + " "
                + source
                + " "
                + FactoryMachineFilter.status(entry, fresh));
        for (String term : normalize(value).trim()
            .split("\\s+"))
            if (!text.contains(term) && !DeviceNameSearch.matches(
                term,
                DeviceTerminalNames.plainName(entry),
                DeviceTerminalNames.defaultName(entry),
                entry.name)) return false;
        return true;
    }

    private static String normalize(String value) {
        return value == null ? ""
            : value.toLowerCase(Locale.ROOT)
                .replace(',', ' ')
                .replace('/', ' ');
    }

    void character(char character) {
        if (character >= 32 && character != 127 && value.length() < 96) value += character;
    }

    void backspace() {
        if (!value.isEmpty()) value = value.substring(0, value.length() - 1);
    }
}
