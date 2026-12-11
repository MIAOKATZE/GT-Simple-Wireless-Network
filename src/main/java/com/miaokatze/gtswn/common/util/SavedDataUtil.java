// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.util;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;

import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.storage.MapStorage;

/**
 * WorldSavedData 加载/挂载模板（O2-15，原 SWN-OPT-09 方案 Q2-1），含按 World 弱引用缓存。
 * <p>
 * 挂载目标均为 {@code world.perWorldStorage}（每维度独立落盘），行为与原模板一致：
 * 不存在则构造实例并 setData 挂载。缓存按 World 实例与 {@code perWorldStorage} 身份绑定，
 * 在 {@code WorldEvent.Unload} 与服务器停止阶段主动失效，同时以 {@link WeakHashMap} 防止
 * 合成测试世界泄漏。
 */
public final class SavedDataUtil {

    private static final class CachedWorld {

        final MapStorage storage;
        final Map<String, WorldSavedData> entries = new HashMap<>();

        CachedWorld(MapStorage storage) {
            this.storage = storage;
        }
    }

    private static final Map<World, CachedWorld> CACHE = new WeakHashMap<>();

    private SavedDataUtil() {}

    /**
     * 从世界的 perWorldStorage 取或创建 WorldSavedData（带 per-World 身份缓存）。
     *
     * @param world   目标世界
     * @param name    WorldSavedData 注册名（mapName / 落盘文件名）
     * @param type    数据类（loadData 按类过滤，防跨类型同名串档）
     * @param factory 不存在时的构造器（入参为注册名）
     * @return 已加载或新建并挂载的数据实例
     */
    public static <T extends WorldSavedData> T loadOrCreate(World world, String name, Class<T> type,
        Function<String, T> factory) {
        MapStorage storage = world.perWorldStorage;
        if (storage == null) {
            throw new NullPointerException("world.perWorldStorage is null");
        }
        synchronized (CACHE) {
            CachedWorld cached = CACHE.get(world);
            if (cached != null && cached.storage == storage) {
                WorldSavedData hit = cached.entries.get(name);
                if (hit != null && type.isInstance(hit)) {
                    return type.cast(hit);
                }
            }
        }
        T data = type.cast(storage.loadData(type, name));
        if (data == null) {
            data = factory.apply(name);
            storage.setData(name, data);
        }
        synchronized (CACHE) {
            if (world.perWorldStorage == storage) {
                CachedWorld cached = CACHE.get(world);
                if (cached == null || cached.storage != storage) {
                    cached = new CachedWorld(storage);
                    CACHE.put(world, cached);
                }
                cached.entries.put(name, data);
            }
        }
        return data;
    }

    /** Evict cached WorldSavedData entries for an unloading world. */
    public static void evict(World world) {
        if (world == null) return;
        synchronized (CACHE) {
            CACHE.remove(world);
        }
    }

    /** Clear all cached WorldSavedData entries (server stop / test reset). */
    public static void clearAll() {
        synchronized (CACHE) {
            CACHE.clear();
        }
    }

    static int cachedWorldCount() {
        synchronized (CACHE) {
            return CACHE.size();
        }
    }
}
