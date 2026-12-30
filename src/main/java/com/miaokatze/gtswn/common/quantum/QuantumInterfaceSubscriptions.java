// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.storage.IBaseMonitor;
import appeng.api.storage.IMEMonitorHandlerReceiver;

/** Tracks native ME interfaces whose downstream listeners share a quantum grid's item or fluid monitor. */
@SuppressWarnings({ "rawtypes", "unchecked" })
public final class QuantumInterfaceSubscriptions {

    public interface Member {

        void gtswn$markNativeInterface();

        boolean gtswn$isNativeInterface();

        boolean gtswn$hasNoObservers();

        QuantumInterfaceSubscriptions gtswn$subscriptions();

        void gtswn$route(QuantumInterfaceSubscriptions target);
    }

    private static final Registration[] EMPTY = new Registration[0];

    private static final class Registration {

        private final IMEMonitorHandlerReceiver receiver;

        private Registration(IMEMonitorHandlerReceiver receiver) {
            this.receiver = receiver;
        }
    }

    private final IBaseMonitor upstream;
    // Same lifetime as the registrations that would otherwise be in NetworkMonitor.listeners.
    private final Set<IMEMonitorHandlerReceiver> attached = Collections.newSetFromMap(new IdentityHashMap<>(2));
    private Map<IMEMonitorHandlerReceiver, Registration> active;
    private Registration[] snapshot = EMPTY;

    public QuantumInterfaceSubscriptions(IBaseMonitor upstream) {
        this.upstream = upstream;
    }

    public void attach(IMEMonitorHandlerReceiver receiver) {
        attached.add(receiver);
    }

    public void detach(IMEMonitorHandlerReceiver receiver) {
        attached.remove(receiver);
        forget(receiver);
    }

    /** Restore ordinary AE registrations if the last quantum member leaves this same native grid. */
    public void restoreNative() {
        for (IMEMonitorHandlerReceiver receiver : attached.toArray(new IMEMonitorHandlerReceiver[attached.size()])) {
            Member member = (Member) receiver;
            if (member.gtswn$subscriptions() != this) continue;
            member.gtswn$route(null);
            if (receiver.isValid(upstream)) upstream.addListener(receiver, upstream);
        }
    }

    public void observe(IMEMonitorHandlerReceiver receiver) {
        if (active == null) active = new IdentityHashMap<>();
        if (!active.containsKey(receiver)) {
            active.put(receiver, new Registration(receiver));
            snapshot = null;
        }
    }

    public void forget(IMEMonitorHandlerReceiver receiver) {
        if (active == null || active.remove(receiver) == null) return;
        if (active.isEmpty()) active = null;
        snapshot = active == null ? EMPTY : null;
    }

    public void postChange(IBaseMonitor monitor, Iterable change, BaseActionSource source) {
        dispatch(monitor, change, source);
    }

    public void onListUpdate() {
        dispatch(upstream, null, null);
    }

    private void dispatch(IBaseMonitor monitor, Iterable change, BaseActionSource source) {
        if (snapshot == null) snapshot = active.values()
            .toArray(new Registration[active.size()]);
        // A receiver can subscribe, unsubscribe, or change networks from within another receiver's callback.
        for (Registration entry : snapshot) {
            IMEMonitorHandlerReceiver receiver = entry.receiver;
            if (active == null || active.get(receiver) != entry) continue;
            Member member = (Member) receiver;
            if (member.gtswn$subscriptions() != this) {
                forget(receiver);
                continue;
            }
            if (!receiver.isValid(upstream)) {
                member.gtswn$route(null);
                continue;
            }
            if (!member.gtswn$hasNoObservers()) {
                if (change == null) receiver.onListUpdate();
                else receiver.postChange(monitor, change, source);
            }
            if (member.gtswn$hasNoObservers()) forget(receiver);
        }
    }
}
