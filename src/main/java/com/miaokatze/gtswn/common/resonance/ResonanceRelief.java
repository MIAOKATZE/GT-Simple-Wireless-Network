// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

import com.github.bsideup.jabel.Desugar;
import com.miaokatze.gtswn.common.panel.NetworkInfoDataStore;
import com.miaokatze.gtswn.common.util.LinkLossRates;

/** Server thread only. The running GT controllers own the paid cycles, this index only projects their rates. */
public final class ResonanceRelief {

    private static final Map<Object, Source> ACTIVE = new IdentityHashMap<>();
    private static final Map<UUID, LinkLossRates> ACCOUNTS = new HashMap<>();
    private static final Set<BooleanSupplier> DORMANT = Collections.newSetFromMap(new WeakHashMap<>());
    private static LinkLossRates base;

    private ResonanceRelief() {}

    @Desugar
    private record Source(UUID owner, int normal, int secondary) {}

    public static void activate(Object controller, UUID owner, int normal, int secondary) {
        if (controller == null || owner == null
            || owner.getMostSignificantBits() == 0 && owner.getLeastSignificantBits() == 0
            || normal < 0
            || normal > 100
            || secondary < 0
            || secondary > 100
            || normal + secondary == 0) {
            deactivate(controller);
            return;
        }
        Source next = new Source(owner, normal, secondary);
        if (!next.equals(ACTIVE.put(controller, next))) refresh();
    }

    public static void deactivate(Object controller) {
        if (ACTIVE.remove(controller) != null) refresh();
    }

    /** GT just changed a native team. A controller may follow its owner to a different account. */
    public static void membershipChanged() {
        if (!ACTIVE.isEmpty()) refresh();
    }

    private static void refresh() {
        base = LinkLossRates.configured();
        ACCOUNTS.clear();
        for (Source source : ACTIVE.values()) {
            UUID account = NetworkInfoDataStore.resolveAccountReadOnly(source.owner());
            if (account != null) {
                ACCOUNTS.merge(account, base.reduced(source.normal(), source.secondary()), ResonanceRelief::best);
            }
        }
        if (!ACCOUNTS.isEmpty()) DORMANT.removeIf(BooleanSupplier::getAsBoolean);
    }

    // Independently select the strongest ordinary and secondary compensation. Never multiply reductions.
    private static LinkLossRates best(LinkLossRates a, LinkLossRates b) {
        return new LinkLossRates(
            Math.min(a.uplink, b.uplink),
            Math.min(a.downlink, b.downlink),
            Math.min(a.secondaryUplink, b.secondaryUplink),
            Math.min(a.secondaryDownlink, b.secondaryDownlink));
    }

    /** Resolve the actual payer/recipient at settlement time, including owners who are offline. */
    public static LinkLossRates rates(UUID owner) {
        LinkLossRates fixed = LinkLossRates.configured();
        if (owner == null || ACTIVE.isEmpty()) return fixed;
        if (base != fixed) refresh();
        return ACCOUNTS.getOrDefault(NetworkInfoDataStore.resolveAccountReadOnly(owner), fixed);
    }

    /** A non-empty dynamo can sleep when rounding leaves zero EU. Wake it only if a new rate permits credit. */
    public static void awaitUpload(BooleanSupplier ready) {
        DORMANT.add(ready);
    }

    public static void clear() {
        ACTIVE.clear();
        ACCOUNTS.clear();
        DORMANT.clear();
        base = null;
    }
}
