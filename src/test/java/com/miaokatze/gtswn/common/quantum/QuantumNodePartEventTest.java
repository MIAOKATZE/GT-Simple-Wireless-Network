// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.Test;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.networking.events.MENetworkEventSubscribe;

public class QuantumNodePartEventTest {

    @Test
    public void nativeGridMachineSubscribesToTheSameEventsAsTheLegacyTile() {
        Set<Class<?>> legacyEvents = events(TileEntityNetworkQuantumNode.class);
        assertFalse(legacyEvents.isEmpty());
        assertEquals(legacyEvents, events(QuantumNodePart.class));
    }

    private static Set<Class<?>> events(Class<?> machine) {
        return Arrays.stream(machine.getMethods())
            .filter(method -> method.isAnnotationPresent(MENetworkEventSubscribe.class))
            .map(Method::getParameterTypes)
            .map(parameters -> {
                assertEquals(1, parameters.length);
                return parameters[0];
            })
            .collect(Collectors.toSet());
    }
}
