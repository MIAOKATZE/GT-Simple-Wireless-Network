// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.api.monitor;

/** GTSWN 公开监控 API 入口（v1.7.9 引入，v1.7.14 注释口径统一）。 */
public final class GtswnApi {

    /** 内部实现实例（包私有实现类，不属于公共契约，外部勿直接引用） */
    private static final GtswnMonitorApiImpl IMPL = new GtswnMonitorApiImpl();

    private GtswnApi() {}

    /**
     * 获取只读监控 API。
     *
     * @return 只读监控 API 实例（非 null）
     */
    public static IGtswnMonitorApi getMonitorApi() {
        return IMPL;
    }

    /**
     * 获取受控交互 API。
     *
     * @return 受控交互 API 实例（非 null）
     */
    public static IGtswnMonitorControlApi getControlApi() {
        return IMPL;
    }
}
