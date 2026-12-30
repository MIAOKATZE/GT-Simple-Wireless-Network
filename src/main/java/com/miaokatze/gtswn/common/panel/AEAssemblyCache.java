// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.panel;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** AE 推送装配缓存（G4 = v1.7.14）：{@code AEMonitorController.pushNow} 重建产物的 */
final class AEAssemblyCache {

    /** 装配产物：走势段 chartKey/chartSamples + 实时监控双 Map 的不可变快照 */
    static final class Assembly {

        final String chartKey;
        final List<AEMonitorSample> chartSamples;
        final Map<String, AEMonitorSample> monitorLatest;
        final Map<String, Double> monitorAvg300s;

        Assembly(String chartKey, List<AEMonitorSample> chartSamples, Map<String, AEMonitorSample> monitorLatest,
            Map<String, Double> monitorAvg300s) {
            this.chartKey = chartKey;
            this.chartSamples = chartSamples;
            this.monitorLatest = monitorLatest;
            this.monitorAvg300s = monitorAvg300s;
        }
    }

    /** 缓存条目上限（每条 ≈ 61 点走势 + ≤2×aeMaxMonitoredItems 双 Map，越界按插入序淘汰最旧） */
    private static final int MAX_ENTRIES = 32;

    /** 单条目类（键字符串 → 弱引用数据集 + 装配产物） */
    private static final class CachedEntry {

        final WeakReference<AEMonitorDataSet> dataSetRef;
        final WeakReference<Object> ownerRef;
        final Assembly assembly;

        CachedEntry(Object owner, AEMonitorDataSet dataSet, Assembly assembly) {
            this.ownerRef = new WeakReference<>(owner);
            this.dataSetRef = new WeakReference<AEMonitorDataSet>(dataSet);
            this.assembly = assembly;
        }
    }

    /** 有界插入序淘汰缓存（匿名子类不可用菱形推断，泛型显式标注） */
    private static final Map<String, CachedEntry> CACHE = Collections
        .synchronizedMap(new LinkedHashMap<String, CachedEntry>(32, 0.75f, false) {

            @Override
            protected boolean removeEldestEntry(Map.Entry<String, CachedEntry> eldest) {
                return size() > MAX_ENTRIES;
            }
        });

    private AEAssemblyCache() {}

    /** 查缓存（命中路径）。 */
    static Assembly lookup(Object owner, AEMonitorDataSet dataSet, String cacheKey) {
        CachedEntry entry = CACHE.get(cacheKey);
        if (entry == null) {
            return null;
        }
        if (entry.ownerRef.get() != owner || entry.dataSetRef.get() != dataSet) {
            CACHE.remove(cacheKey);
            return null;
        }
        return entry.assembly;
    }

    /** 存缓存（失效路径的重建落点）。 */
    static void store(Object owner, AEMonitorDataSet dataSet, String cacheKey, Assembly assembly) {
        CACHE.put(cacheKey, new CachedEntry(owner, dataSet, assembly));
    }
}
