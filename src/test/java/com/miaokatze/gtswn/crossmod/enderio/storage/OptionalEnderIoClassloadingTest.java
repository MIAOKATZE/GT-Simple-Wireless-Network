// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.enderio.storage;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import java.net.URL;
import java.net.URLClassLoader;

import net.minecraft.item.ItemStack;

import org.junit.Test;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;

import com.miaokatze.gtswn.common.storage.WirelessStorageStatus;

public class OptionalEnderIoClassloadingTest {

    @Test
    public void commonRegistrationStatusRecipesAndMixinGuardsLoadWithoutEnderIoOrEnderCore() throws Exception {
        URL classes = WirelessStorageStatus.class.getProtectionDomain()
            .getCodeSource()
            .getLocation();
        try (URLClassLoader isolated = new URLClassLoader(new URL[] { classes }, getClass().getClassLoader()) {

            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("crazypants.enderio.") || name.startsWith("com.enderio.core.")) {
                    throw new ClassNotFoundException(name);
                }
                if (!name.startsWith("com.miaokatze.gtswn.")) return super.loadClass(name, resolve);
                synchronized (getClassLoadingLock(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    if (loaded == null) loaded = findClass(name);
                    if (resolve) resolveClass(loaded);
                    return loaded;
                }
            }

            @Override
            public URL getResource(String name) {
                if (name.startsWith("crazypants/enderio/") || name.startsWith("com/enderio/core/")) return null;
                return super.getResource(name);
            }
        }) {
            Class<?> blocks = Class.forName("com.miaokatze.gtswn.register.WirelessStorageBlocks", true, isolated);
            assertNull(
                blocks.getMethod("kind", ItemStack.class)
                    .invoke(null, (Object) null));
            Class.forName("com.miaokatze.gtswn.recipe.WirelessStorageRecipes", true, isolated)
                .getDeclaredMethods();
            IMixinConfigPlugin plugin = (IMixinConfigPlugin) Class
                .forName("com.miaokatze.gtswn.mixins.GtswnMixinPlugin", true, isolated)
                .getDeclaredConstructor()
                .newInstance();
            assertFalse(
                plugin.shouldApplyMixin(
                    "crazypants.enderio.machine.capbank.network.CapBankNetwork",
                    "com.miaokatze.gtswn.mixins.enderio.WirelessCapBankNetworkMixin"));
            assertFalse(
                plugin.shouldApplyMixin(
                    "crazypants.enderio.machine.capbank.render.CapBankRenderer",
                    "com.miaokatze.gtswn.mixins.enderio.WirelessCapBankItemRenderMixin"));
        }
    }
}
