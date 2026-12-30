// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Pure-Java min-heap scheduler ordered by {@code nextTick} with O(1) lazy invalidation on reschedule/remove.
 * Allows idle ticks to sleep in O(1) whenever {@code isEmpty() || now < peekNextTick()}.
 */
public final class IncorporationScheduleHeap<E> {

    private static final class Node<E> implements Comparable<Node<E>> {

        final E item;
        final long dueTick;
        final long seq;
        boolean cancelled;

        Node(E item, long dueTick, long seq) {
            this.item = item;
            this.dueTick = dueTick;
            this.seq = seq;
        }

        @Override
        public int compareTo(Node<E> other) {
            int cmp = Long.compare(this.dueTick, other.dueTick);
            return cmp != 0 ? cmp : Long.compare(this.seq, other.seq);
        }
    }

    private final PriorityQueue<Node<E>> heap = new PriorityQueue<>();
    private final Map<E, Node<E>> active = new IdentityHashMap<>();
    private long nextSeq;

    public void schedule(E item, long dueTick) {
        if (item == null) return;
        Node<E> prev = active.get(item);
        if (prev != null) {
            if (prev.dueTick == dueTick) return;
            prev.cancelled = true;
        }
        Node<E> node = new Node<>(item, dueTick, nextSeq++);
        active.put(item, node);
        heap.add(node);
        compactIfNeeded();
    }

    public boolean remove(E item) {
        if (item == null) return false;
        Node<E> prev = active.remove(item);
        if (prev == null) return false;
        prev.cancelled = true;
        compactIfNeeded();
        return true;
    }

    public boolean isEmpty() {
        pruneTop();
        return heap.isEmpty();
    }

    public int activeSize() {
        return active.size();
    }

    public long peekNextTick() {
        pruneTop();
        Node<E> top = heap.peek();
        return top == null ? Long.MAX_VALUE : top.dueTick;
    }

    public E pollDue(long nowTick) {
        pruneTop();
        Node<E> top = heap.peek();
        if (top == null || top.dueTick > nowTick) return null;
        heap.poll();
        active.remove(top.item);
        return top.item;
    }

    public void clear() {
        heap.clear();
        active.clear();
    }

    private void pruneTop() {
        while (!heap.isEmpty() && heap.peek().cancelled) {
            heap.poll();
        }
    }

    private void compactIfNeeded() {
        if (heap.size() > 64 && heap.size() > active.size() * 4) {
            heap.clear();
            heap.addAll(active.values());
        }
    }
}
