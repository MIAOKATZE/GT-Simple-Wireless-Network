// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Arrays;

import net.minecraft.item.ItemStack;

/** Load the whole bridge, including its direct API calls, in a fresh loader for each case. */
public final class RfApiProbe extends URLClassLoader {

    private final String owner;
    private final boolean available;
    private boolean requested;

    private RfApiProbe(Class<?> bridge, boolean available) {
        super(
            new URL[] { bridge.getProtectionDomain()
                .getCodeSource()
                .getLocation() },
            bridge.getClassLoader());
        owner = bridge.getEnclosingClass()
            .getName();
        this.available = available;
    }

    public static void verify(Class<?> bridge, String method, ItemStack... stacks) throws Exception {
        Class<?>[] parameters = new Class<?>[stacks.length];
        Arrays.fill(parameters, ItemStack.class);
        for (boolean available : new boolean[] { true, false }) {
            try (RfApiProbe loader = new RfApiProbe(bridge, available)) {
                Method entry = loader.loadClass(bridge.getName())
                    .getDeclaredMethod(method, parameters);
                entry.setAccessible(true);
                assertEquals(available, entry.invoke(null, (Object[]) stacks));
                assertTrue("RF bridge never requested IEnergyContainerItem", loader.requested);
            }
        }
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (name.equals("cofh.api.energy.IEnergyContainerItem")) requested = true;
        if (!available && name.startsWith("cofh.")) throw new ClassNotFoundException(name);
        if (!name.equals(owner) && !name.startsWith(owner + "$")) return super.loadClass(name, resolve);
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            if (loaded == null) loaded = findClass(name);
            if (resolve) resolveClass(loaded);
            return loaded;
        }
    }
}
