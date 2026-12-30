// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.engineering;

/** The union of actual rendering hosts, not an F1-only network switch. */
public final class EngineeringTelemetryConsumers {

    private EngineeringTelemetryConsumers() {}

    public static boolean visible(boolean workbench, boolean dashboard, boolean worldOverlay) {
        return workbench || dashboard || worldOverlay;
    }
}
