// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;

import com.miaokatze.gtswn.common.util.ServerTickTaskQueue;
import com.miaokatze.gtswn.network.telemetry.TelemetryTransport;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

/**
 * Wave 6B Stream C property-based proofs for single-pass immutable telemetry freezing
 * and consolidated self-arming network packet queues.
 */
class Wave6BNetworkPropertyTest {

    public static final class MutableTelemetryPayload implements IMessage {

        int encodeCount;
        int marker;
        byte[] data = new byte[0];

        public MutableTelemetryPayload() {}

        MutableTelemetryPayload(int marker, byte[] data) {
            this.marker = marker;
            this.data = data;
        }

        @Override
        public void toBytes(ByteBuf buf) {
            encodeCount++;
            buf.writeInt(marker);
            buf.writeInt(data.length);
            buf.writeBytes(data);
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            marker = buf.readInt();
            int len = buf.readInt();
            data = new byte[len];
            buf.readBytes(data);
        }
    }

    private static final class CoalescedItem {

        final UUID playerId;
        final int seq;

        CoalescedItem(UUID playerId, int seq) {
            this.playerId = playerId;
            this.seq = seq;
        }
    }

    @Property(tries = 200)
    void frozenTelemetrySerializesOnceAndIsImmutableAcrossMutationsAndEncodes(@ForAll int marker,
        @ForAll @Size(min = 0, max = 256) List<Byte> rawBytes, @ForAll @IntRange(min = 2, max = 8) int repeatEncodes) {

        byte[] original = new byte[rawBytes.size()];
        for (int i = 0; i < rawBytes.size(); i++) original[i] = rawBytes.get(i);
        byte[] expectedData = original.clone();

        MutableTelemetryPayload source = new MutableTelemetryPayload(marker, original);
        TelemetryTransport.FrozenSnapshot snapshot = TelemetryTransport.freezeSnapshot(source);

        assertNotNull(snapshot, "Valid payload must freeze cleanly");
        assertEquals(1, source.encodeCount, "freezeSnapshot must serialize the source payload exactly once");
        assertEquals(8 + original.length, snapshot.encodedBytes(), "Cached wire size must match serialized frame");
        assertNotSame(source, snapshot.packet(), "Frozen packet must be isolated from caller instance");

        // Mutate the caller's packet and backing array aggressively after freezing.
        source.marker = marker ^ 0x5A5A5A5A;
        for (int i = 0; i < source.data.length; i++) source.data[i] = (byte) ~source.data[i];

        byte[] baseline = snapshot.copyBytes();
        assertEquals(snapshot.encodedBytes(), baseline.length);

        for (int i = 0; i < repeatEncodes; i++) {
            ByteBuf out = Unpooled.buffer();
            try {
                snapshot.writeTo(out);
                byte[] encoded = new byte[out.readableBytes()];
                out.readBytes(encoded);
                assertArrayEquals(baseline, encoded, "Repeated encodes must be byte-identical");
            } finally {
                out.release();
            }
        }

        assertEquals(1, source.encodeCount, "Repeated encodes must never re-encode the source packet");
        MutableTelemetryPayload frozenCopy = (MutableTelemetryPayload) snapshot.packet();
        assertEquals(marker, frozenCopy.marker, "Caller mutation must not affect frozen marker");
        assertArrayEquals(expectedData, frozenCopy.data, "Caller array mutation must not affect frozen payload");
    }

    @Property(tries = 200)
    void coalescingQueuePreservesFifoCoalescingAndBoundedCapacity(@ForAll @IntRange(min = 1, max = 24) int maxPending,
        @ForAll @IntRange(min = 1, max = 6) int maxPerPlayer, @ForAll @IntRange(min = 1, max = 12) int tickBudget,
        @ForAll @Size(min = 1, max = 60) List<@IntRange(min = 0, max = 15) Integer> opCodes) {

        UUID[] players = new UUID[4];
        for (int i = 0; i < players.length; i++) players[i] = new UUID(0L, i + 1L);

        Queue<Runnable> scheduled = new ArrayDeque<>();
        List<Integer> observed = new ArrayList<>();
        NetworkPacketQueue.Coalescing<CoalescedItem> queue = NetworkPacketQueue.Coalescing.withBudget(
            maxPending,
            maxPerPlayer,
            tickBudget,
            item -> item.playerId,
            item -> observed.add(item.seq),
            scheduled::add);

        // Reference oracle matching LinkedHashMap coalescing + per-player/global caps.
        LinkedHashMap<String, CoalescedItem> oracle = new LinkedHashMap<>();
        Map<UUID, Integer> oracleCounts = new HashMap<>();
        int seq = 0;

        for (int code : opCodes) {
            UUID playerId = players[code & 3];
            String key = playerId + ":k" + ((code >> 2) & 3);
            CoalescedItem item = new CoalescedItem(playerId, seq++);
            queue.offer(playerId, key, item);

            int count = oracleCounts.getOrDefault(playerId, 0);
            if (!oracle.containsKey(key)) {
                if (oracle.size() < maxPending && count < maxPerPlayer) {
                    oracleCounts.put(playerId, count + 1);
                    oracle.put(key, item);
                }
            } else {
                oracle.put(key, item);
            }
        }

        List<Integer> expected = new ArrayList<>(oracle.size());
        for (CoalescedItem item : oracle.values()) expected.add(item.seq);

        int ticks = 0;
        while (!scheduled.isEmpty() && ticks++ < 1000) {
            int before = observed.size();
            List<Runnable> batch = new ArrayList<>(scheduled);
            scheduled.clear();
            for (Runnable task : batch) task.run();
            assertTrue(
                observed.size() - before <= tickBudget,
                "Single tick drain must never exceed configured tickBudget");
        }

        assertEquals(
            expected,
            observed,
            "Coalescing queue must match FIFO first-key order and latest-value replacement");
        assertTrue(queue.isEmpty(), "Queue must be empty after draining");
        assertFalse(queue.isArmed(), "Queue must disarm once empty");
    }

    @Property(tries = 200)
    void boundedFifoPreservesStrictFifoAndCapacityCaps(@ForAll @IntRange(min = 1, max = 32) int capacity,
        @ForAll @IntRange(min = 1, max = 12) int tickBudget,
        @ForAll @Size(min = 1, max = 64) List<@IntRange(min = 0, max = 1000) Integer> values) {

        Queue<Runnable> scheduled = new ArrayDeque<>();
        List<Integer> observed = new ArrayList<>();
        NetworkPacketQueue.BoundedFifo<Integer> fifo = new NetworkPacketQueue.BoundedFifo<>(
            capacity,
            tickBudget,
            observed::add,
            null,
            scheduled::add);

        List<Integer> accepted = new ArrayList<>();
        for (Integer value : values) {
            boolean ok = fifo.offer(value);
            if (accepted.size() < capacity) {
                assertTrue(ok, "Offer below capacity must succeed");
                accepted.add(value);
            } else {
                assertFalse(ok, "Offer at capacity must be rejected");
            }
        }

        int ticks = 0;
        while (!scheduled.isEmpty() && ticks++ < 1000) {
            int before = observed.size();
            List<Runnable> batch = new ArrayList<>(scheduled);
            scheduled.clear();
            for (Runnable task : batch) task.run();
            assertTrue(observed.size() - before <= tickBudget, "BoundedFifo must respect tickBudget per drain");
        }

        assertEquals(accepted, observed, "BoundedFifo must drain accepted items in strict FIFO order");
        assertTrue(fifo.isEmpty());
        assertFalse(fifo.isArmed());
    }

    @Property(tries = 200)
    void consolidatedQueuesSurviveCrossSaveGenerationResetWithoutWedging(
        @ForAll @IntRange(min = 1, max = 6) int saveSwitches, @ForAll @IntRange(min = 1, max = 8) int itemsPerSave) {

        Queue<Runnable> fifoTasks = new ArrayDeque<>();
        List<Integer> fifoObserved = new ArrayList<>();
        NetworkPacketQueue.BoundedFifo<Integer> fifo = new NetworkPacketQueue.BoundedFifo<>(
            64,
            16,
            fifoObserved::add,
            null,
            fifoTasks::add);

        Queue<Runnable> coalescingTasks = new ArrayDeque<>();
        List<Integer> coalescingObserved = new ArrayList<>();
        NetworkPacketQueue.Coalescing<CoalescedItem> coalescing = NetworkPacketQueue.Coalescing.withBudget(
            64,
            16,
            16,
            item -> item.playerId,
            item -> coalescingObserved.add(item.seq),
            coalescingTasks::add);

        Queue<Runnable> mapTasks = new ArrayDeque<>();
        List<Integer> mapObserved = new ArrayList<>();
        NetworkPacketQueue.SinglePerPlayerMap<Integer> mapQueue = new NetworkPacketQueue.SinglePerPlayerMap<>(
            new ConcurrentHashMap<>(),
            mapObserved::add,
            null,
            mapTasks::add);

        for (int save = 0; save < saveSwitches; save++) {
            UUID id = new UUID(save, 1L);
            // Enqueue and arm under the current generation, then simulate server stop discarding pending tasks.
            assertTrue(fifo.offer(save * 100));
            coalescing.offer(id, "k", new CoalescedItem(id, save * 100));
            mapQueue.enqueueIfAbsent(id, save * 100);
            assertTrue(fifo.isArmed());
            assertTrue(coalescing.isArmed());
            assertTrue(mapQueue.isArmed());

            // Server stop: ServerTickTaskQueue.clearTasks() increments GENERATION and discards queued runnables.
            ServerTickTaskQueue.clearTasks();
            fifoTasks.clear();
            coalescingTasks.clear();
            mapTasks.clear();
            fifo.clear();
            coalescing.clear();
            mapQueue.clear();
            fifoObserved.clear();
            coalescingObserved.clear();
            mapObserved.clear();

            assertFalse(fifo.isArmed(), "Generation bump must invalidate stale BoundedFifo latch");
            assertFalse(coalescing.isArmed(), "Generation bump must invalidate stale Coalescing latch");
            assertFalse(mapQueue.isArmed(), "Generation bump must invalidate stale SinglePerPlayerMap latch");

            // Next save: new enqueues must re-arm and drain completely without wedging.
            for (int i = 0; i < itemsPerSave; i++) {
                UUID playerId = new UUID(save + 100L, i + 1L);
                assertTrue(fifo.offer(i));
                coalescing.offer(playerId, "k:" + i, new CoalescedItem(playerId, i));
                mapQueue.enqueueIfAbsent(playerId, i);
            }
            assertFalse(fifoTasks.isEmpty(), "BoundedFifo must re-arm after generation reset");
            assertFalse(coalescingTasks.isEmpty(), "Coalescing must re-arm after generation reset");
            assertFalse(mapTasks.isEmpty(), "SinglePerPlayerMap must re-arm after generation reset");

            while (!fifoTasks.isEmpty()) fifoTasks.poll()
                .run();
            while (!coalescingTasks.isEmpty()) coalescingTasks.poll()
                .run();
            while (!mapTasks.isEmpty()) mapTasks.poll()
                .run();

            assertEquals(itemsPerSave, fifoObserved.size(), "All post-reset BoundedFifo items must drain");
            assertEquals(itemsPerSave, coalescingObserved.size(), "All post-reset Coalescing items must drain");
            assertEquals(itemsPerSave, mapObserved.size(), "All post-reset SinglePerPlayerMap items must drain");
        }
    }
}
