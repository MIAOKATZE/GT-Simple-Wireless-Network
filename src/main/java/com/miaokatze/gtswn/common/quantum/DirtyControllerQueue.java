// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/**
 * Per-world deduplicated FIFO queue of packed controller positions awaiting reconciliation.
 * Backed by fastutil primitive collections so enqueue/dequeue allocates zero boxed {@link Long}s.
 */
public final class DirtyControllerQueue {

    private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
    private final LongOpenHashSet queued = new LongOpenHashSet();

    public boolean enqueue(long packedPos) {
        if (queued.add(packedPos)) {
            queue.enqueue(packedPos);
            return true;
        }
        return false;
    }

    public boolean isEmpty() {
        return queue.isEmpty();
    }

    public int size() {
        return queue.size();
    }

    public long dequeue() {
        long packed = queue.dequeueLong();
        queued.remove(packed);
        return packed;
    }

    public void clear() {
        queue.clear();
        queued.clear();
    }
}
