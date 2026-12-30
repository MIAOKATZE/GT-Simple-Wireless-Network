// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.panel;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

import com.miaokatze.gtswn.common.util.SavedDataUtil;

import gregtech.common.misc.spaceprojects.SpaceProjectManager;

/** 网络信息屏数据集存储（每世界一份，perWorldStorage 落盘）。 */
public class NetworkInfoDataStore extends AbstractDataSetStore<NetworkInfoDataSet> {

    private static final String DATA_NAME = "gtswn_network_info_data";
    private static final String NATIVE_PREFIX = "eu:account:";

    /** 数据集结构修订号（O2-28）：{@link #remove} / {@link #cleanupStale} 实际移除条目时 +1。 */
    private int revision = 0;

    public NetworkInfoDataStore(String name) {
        super(name);
    }

    public static NetworkInfoDataStore get(World world) {
        return SavedDataUtil.loadOrCreate(world, DATA_NAME, NetworkInfoDataStore.class, NetworkInfoDataStore::new);
    }

    /** 仅查询不创建：返回指定 ownerUUID 的数据集，不存在则返回 null（v1.7.9 引入，v1.7.14 注释口径统一）。 */
    @Override
    public NetworkInfoDataSet getIfPresent(String id) {
        return super.getIfPresent(id);
    }

    /** Resolve the actual native wireless account, never substitute a member UUID on failure. */
    public static UUID resolveAccount(UUID owner) {
        return resolveAccount(owner, SpaceProjectManager::getLeader);
    }

    /** Read-only counterpart: GT's getLeader initializes missing teams and marks its world data dirty. */
    public static UUID resolveAccountReadOnly(UUID owner) {
        return resolveAccount(owner, id -> SpaceProjectManager.spaceTeams.getOrDefault(id, id));
    }

    static UUID resolveAccount(UUID owner, Function<UUID, UUID> resolver) {
        if (owner == null) return null;
        try {
            return resolver.apply(owner);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    public static String nativeKey(UUID account) {
        if (account == null) throw new IllegalArgumentException("Native EU account required");
        return NATIVE_PREFIX + account;
    }

    /** Legacy owner UUIDs are deliberately not accepted as proven native sampling identities. */
    public static UUID nativeAccount(String key) {
        if (key == null || !key.startsWith(NATIVE_PREFIX)) return null;
        try {
            String id = key.substring(NATIVE_PREFIX.length());
            UUID account = UUID.fromString(id);
            return account.toString()
                .equals(id) ? account : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    public NetworkInfoDataSet getOrCreateNative(UUID account) {
        return account == null ? null : getOrCreate(nativeKey(account));
    }

    public NetworkInfoDataSet getNativeIfPresent(UUID account) {
        return account == null ? null : getIfPresent(nativeKey(account));
    }

    @Override
    protected NetworkInfoDataSet createDataSet() {
        return new NetworkInfoDataSet();
    }

    @Override
    protected void readDataSet(NetworkInfoDataSet dataSet, NBTTagCompound data) {
        dataSet.readFromNBT(data);
    }

    @Override
    protected NBTTagCompound writeDataSet(NetworkInfoDataSet dataSet) {
        return dataSet.toNBT();
    }

    /** 获取当前活跃的 dataSet 条目（已加载屏/便携/档案短租约或旧 API 租约未到期）。 */
    public List<Map.Entry<String, NetworkInfoDataSet>> getActiveEntries(long currentTick) {
        List<Map.Entry<String, NetworkInfoDataSet>> result = new ArrayList<>();
        for (Map.Entry<String, NetworkInfoDataSet> entry : dataSets.entrySet()) {
            if (entry.getValue()
                .isRequestActive(currentTick)) {
                // HashMap entries are live mutable views: setValue would replace the stored dataset
                // without dirty/revision invalidation. Freeze the key/value pair, not the dataset.
                result.add(new AbstractMap.SimpleImmutableEntry<>(entry));
            }
        }
        return result;
    }

    /** A clock epoch applies even to currently inactive history; this never activates a data set. */
    void resetSampleClocks(long tick) {
        for (NetworkInfoDataSet dataSet : dataSets.values()) dataSet.resetSampleClock(tick);
        if (!dataSets.isEmpty()) markDirty();
    }

    /** 移除指定 ownerUUID 的数据集，释放内存。 */
    public boolean remove(String id) {
        if (removeEntry(id)) {
            revision++;
            return true;
        }
        return false;
    }

    /** 获取数据集结构修订号（O2-28：remove/cleanupStale 移除条目时推进，供 TE 缓存校验）。 */
    public int getRevision() {
        return revision;
    }

    /** Reload replaces every dataset object, so already-resolved panel references must expire too. */
    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        revision++;
    }

    /** 清理超过指定时间未采样的数据集（v1.5.15 新增）。 */
    public int cleanupStale(long cutoffMs) {
        int removed = 0;
        Iterator<Map.Entry<String, NetworkInfoDataSet>> it = dataSets.entrySet()
            .iterator();
        while (it.hasNext()) {
            Map.Entry<String, NetworkInfoDataSet> entry = it.next();
            if (entry.getValue()
                .getLastSampleTimeMs() < cutoffMs) {
                it.remove();
                removed++;
            }
        }
        if (removed > 0) {
            revision++;
            markDirty();
        }
        return removed;
    }
}
