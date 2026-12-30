// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.monitoring.ae;

import java.util.UUID;

import appeng.api.networking.IGridCache;

/** Server-authoritative, persisted monitoring identity; null while native topology is unsettled. */
public interface IMonitorIdentityCache extends IGridCache {

    UUID monitoringIdentity();
}
