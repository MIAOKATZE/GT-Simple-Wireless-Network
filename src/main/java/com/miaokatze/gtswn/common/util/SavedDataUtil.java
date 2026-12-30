// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.util;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.storage.MapStorage;

/** WorldSavedData 加载/挂载模板（O2-15，原 SWN-OPT-09 方案 Q2-1），含服务端主线程无锁快路径与按 World 弱引用缓存。 */
public final class SavedDataUtil {

    private static final class CachedWorld {

        final MapStorage storage;
        final ConcurrentHashMap<String, WorldSavedData> entries = new ConcurrentHashMap<>();
        final ConcurrentHashMap<String, Object> keyLocks = new ConcurrentHashMap<>();

        CachedWorld(MapStorage storage) {
            this.storage = storage;
        }

        Object lockFor(String name) {
            return keyLocks.computeIfAbsent(name, k -> new Object());
        }
    }

    private static final Map<World, CachedWorld> CACHE = new WeakHashMap<>();

    /**
     * Lock-free server-thread mirror cache. Accessed strictly on {@link #serverThread},
     * cleared/evicted on {@code WorldEvent.Unload} and {@link #clearAll()}.
     */
    private static volatile Thread serverThread;
    private static volatile boolean mainThreadCacheDirty;
    private static final Map<World, CachedWorld> MAIN_THREAD_CACHE = new IdentityHashMap<>();

    private SavedDataUtil() {}

    /** Bind the dedicated/integrated server tick thread to enable the lock-free fast path. */
    public static void bindServerThread(Thread thread) {
        if (serverThread != thread) {
            mainThreadCacheDirty = true;
            serverThread = thread;
        }
    }

    /** 从世界的 perWorldStorage 取或创建 WorldSavedData（服务端主线程无锁快路径 + 跨线程安全回退）。 */
    public static <T extends WorldSavedData> T loadOrCreate(World world, String name, Class<T> type,
        Function<String, T> factory) {
        MapStorage storage = world.perWorldStorage;
        if (storage == null) {
            throw new NullPointerException("world.perWorldStorage is null");
        }
        boolean onServerThread = Thread.currentThread() == serverThread;
        if (onServerThread) {
            if (mainThreadCacheDirty) {
                MAIN_THREAD_CACHE.clear();
                mainThreadCacheDirty = false;
            }
            CachedWorld fast = MAIN_THREAD_CACHE.get(world);
            if (fast != null && fast.storage == storage) {
                WorldSavedData hit = fast.entries.get(name);
                if (hit != null && type.isInstance(hit)) {
                    return type.cast(hit);
                }
            }
        }
        CachedWorld cached;
        synchronized (CACHE) {
            cached = CACHE.get(world);
            if (cached == null || cached.storage != storage) {
                cached = new CachedWorld(storage);
                CACHE.put(world, cached);
            }
            WorldSavedData hit = cached.entries.get(name);
            if (hit != null && type.isInstance(hit)) {
                if (onServerThread) {
                    MAIN_THREAD_CACHE.put(world, cached);
                }
                return type.cast(hit);
            }
        }
        T data;
        synchronized (cached.lockFor(name)) {
            WorldSavedData hit = cached.entries.get(name);
            if (hit != null && type.isInstance(hit)) {
                if (onServerThread) {
                    MAIN_THREAD_CACHE.put(world, cached);
                }
                return type.cast(hit);
            }
            data = type.cast(storage.loadData(type, name));
            if (data == null) {
                data = factory.apply(name);
                storage.setData(name, data);
            }
            if (world.perWorldStorage == storage) {
                cached.entries.put(name, data);
            }
        }
        if (onServerThread && world.perWorldStorage == storage) {
            MAIN_THREAD_CACHE.put(world, cached);
        }
        return data;
    }

    /** Evict cached WorldSavedData entries for an unloading world. */
    public static void evict(World world) {
        if (world == null) return;
        if (Thread.currentThread() == serverThread) {
            MAIN_THREAD_CACHE.remove(world);
        } else {
            mainThreadCacheDirty = true;
        }
        synchronized (CACHE) {
            CACHE.remove(world);
        }
    }

    /** Clear all cached WorldSavedData entries (server stop / test reset). */
    public static void clearAll() {
        if (Thread.currentThread() == serverThread) {
            MAIN_THREAD_CACHE.clear();
            mainThreadCacheDirty = false;
        } else {
            mainThreadCacheDirty = true;
        }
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
