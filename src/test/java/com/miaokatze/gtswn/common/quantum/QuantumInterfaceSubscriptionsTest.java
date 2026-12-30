// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.*;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;

import org.junit.Test;

import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.storage.IBaseMonitor;
import appeng.api.storage.IMEMonitorHandlerReceiver;
import appeng.api.storage.data.IAEItemStack;

public class QuantumInterfaceSubscriptionsTest {

    private final Map<IMEMonitorHandlerReceiver, Object> nativeListeners = new IdentityHashMap<>();
    private final IBaseMonitor<IAEItemStack> upstream = new IBaseMonitor<>() {

        @Override
        public void addListener(IMEMonitorHandlerReceiver receiver, Object token) {
            assertNull(nativeListeners.put(receiver, token));
        }

        @Override
        public void removeListener(IMEMonitorHandlerReceiver receiver) {
            nativeListeners.remove(receiver);
        }
    };
    private final QuantumInterfaceSubscriptions subscriptions = new QuantumInterfaceSubscriptions(upstream);
    private final BaseActionSource source = new BaseActionSource();
    private final Iterable<IAEItemStack> changes = Collections.emptyList();

    @Test
    public void lateRegistrationDuringNotificationReceivesOnlyFollowingChanges() {
        Receiver active = new Receiver(), late = new Receiver();
        active.afterChange = () -> subscriptions.observe(late);
        subscriptions.observe(active);
        subscriptions.postChange(upstream, changes, source);
        assertEquals(1, active.changesSeen);
        assertEquals(0, late.changesSeen);
        subscriptions.onListUpdate();
        assertEquals(1, active.refreshes);
        assertEquals(1, late.refreshes);
        subscriptions.postChange(upstream, changes, source);
        assertEquals(1, late.changesSeen);
        subscriptions.forget(active);
        subscriptions.onListUpdate();
        assertEquals(1, active.refreshes);
        assertEquals(2, late.refreshes);
    }

    @Test
    public void expiredDownstreamAndReboundInterfaceStopReceivingOldUpdates() {
        Receiver receiver = new Receiver();
        receiver.afterChange = () -> receiver.empty = true;
        subscriptions.observe(receiver);
        subscriptions.postChange(upstream, changes, source);
        receiver.empty = false;
        subscriptions.onListUpdate();
        assertEquals(0, receiver.refreshes);
        subscriptions.observe(receiver);
        subscriptions.onListUpdate();
        assertEquals(1, receiver.refreshes);
        receiver.gtswn$route(null);
        subscriptions.postChange(upstream, changes, source);
        assertEquals(1, receiver.changesSeen);
    }

    @Test
    public void replacingASubscriptionDuringDeliverySkipsItsOldRegistration() {
        Receiver first = new Receiver(), second = new Receiver();
        first.afterChange = () -> replace(second);
        second.afterChange = () -> replace(first);
        subscriptions.observe(first);
        subscriptions.observe(second);
        subscriptions.postChange(upstream, changes, source);
        assertEquals(1, first.changesSeen + second.changesSeen);
        subscriptions.onListUpdate();
        assertEquals(1, first.refreshes);
        assertEquals(1, second.refreshes);
    }

    private void replace(Receiver receiver) {
        subscriptions.forget(receiver);
        subscriptions.observe(receiver);
    }

    @Test
    public void invalidTokenRetiresBothTheRegistrationAndTheParkedInterface() {
        Receiver receiver = new Receiver();
        subscriptions.observe(receiver);
        receiver.valid = false;
        subscriptions.postChange(upstream, changes, source);
        assertEquals(0, receiver.changesSeen);
        assertNull(receiver.gtswn$subscriptions());
        receiver.valid = true;
        subscriptions.onListUpdate();
        subscriptions.restoreNative();
        assertEquals(0, receiver.refreshes);
        assertTrue(nativeListeners.isEmpty());
    }

    @Test
    public void ordinaryGridRestoresDormantAndActiveNativeListenersWithTheirOriginalToken() {
        Receiver active = new Receiver(), dormant = new Receiver(), invalid = new Receiver();
        dormant.empty = true;
        invalid.valid = false;
        subscriptions.observe(active);
        subscriptions.restoreNative();
        subscriptions.restoreNative();
        assertEquals(2, nativeListeners.size());
        assertSame(upstream, nativeListeners.get(active));
        assertSame(upstream, nativeListeners.get(dormant));
        assertNull(invalid.gtswn$subscriptions());
        assertNull(active.gtswn$subscriptions());
        assertNull(dormant.gtswn$subscriptions());
        subscriptions.onListUpdate();
        nativeListeners.keySet()
            .forEach(IMEMonitorHandlerReceiver::onListUpdate);
        assertEquals(1, active.refreshes);
        assertEquals(1, dormant.refreshes);
        assertEquals(0, invalid.refreshes);
    }

    private class Receiver implements IMEMonitorHandlerReceiver<IAEItemStack>, QuantumInterfaceSubscriptions.Member {

        private QuantumInterfaceSubscriptions route;
        private Runnable afterChange = () -> {};
        private boolean empty;
        private boolean valid = true;
        private int changesSeen, refreshes;

        private Receiver() {
            gtswn$route(subscriptions);
        }

        @Override
        public void gtswn$markNativeInterface() {}

        @Override
        public boolean gtswn$isNativeInterface() {
            return true;
        }

        @Override
        public boolean gtswn$hasNoObservers() {
            return empty;
        }

        @Override
        public QuantumInterfaceSubscriptions gtswn$subscriptions() {
            return route;
        }

        @Override
        public void gtswn$route(QuantumInterfaceSubscriptions target) {
            if (route != null) route.detach(this);
            route = target;
            if (route != null) route.attach(this);
        }

        @Override
        public boolean isValid(Object token) {
            return valid && token == upstream;
        }

        @Override
        public void postChange(IBaseMonitor<IAEItemStack> monitor, Iterable<IAEItemStack> delta,
            BaseActionSource actualSource) {
            assertSame(upstream, monitor);
            assertSame(changes, delta);
            assertSame(source, actualSource);
            changesSeen++;
            afterChange.run();
        }

        @Override
        public void onListUpdate() {
            refreshes++;
        }
    }
}
