// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** RC2 mixins with quiet class-presence guards for optional integrations. */
public class GtswnMixinPlugin implements IMixinConfigPlugin {

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return shouldApplyMixin(
            targetClassName,
            mixinClassName,
            resource -> getClass().getClassLoader()
                .getResource(resource) != null);
    }

    /** Pure, initialization-free mixin selection rule shared with offline platform contracts. */
    public static boolean shouldApplyMixin(String targetClassName, String mixinClassName,
        Predicate<String> resourceExists) {
        if (mixinClassName.equals("com.miaokatze.gtswn.mixins.ae2.MatrixTerminalVisibilityMixin")
            || mixinClassName.equals("com.miaokatze.gtswn.mixins.ae2.MatrixTerminalAccessor")) {
            return resourceExists.test("appeng/core/sync/packets/PacketToggleInterfaceVisibility.class");
        }
        if (mixinClassName.equals("com.miaokatze.gtswn.mixins.hodgepodge.AEGridIdentitySafeWriteMixin")) {
            return resourceExists.test("com/mitchej123/hodgepodge/mixins/interfaces/SafeWriteNBT.class");
        }
        if (mixinClassName.startsWith("com.miaokatze.gtswn.mixins.baubles.")
            || mixinClassName.startsWith("com.miaokatze.gtswn.mixins.enderio.")
            || mixinClassName.startsWith("com.miaokatze.gtswn.mixins.ic2.")
            || mixinClassName.startsWith("com.miaokatze.gtswn.mixins.journeymap.")
            || mixinClassName.startsWith("com.miaokatze.gtswn.mixins.waila.")) {
            // Optional mod; test resource presence before FML's mod list becomes available.
            return resourceExists.test(targetClassName.replace('.', '/') + ".class");
        }
        if (mixinClassName.startsWith("com.miaokatze.gtswn.mixins.mm.")) {
            // This runs before FML's mod list is ready. Probe class bytes without loading MM types.
            // Both PendingBuildMixin and FSMBuildMixin are independently guarded by target presence.
            return resourceExists.test(targetClassName.replace('.', '/') + ".class");
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblyHooks.applied(mixinClassName);
    }
}
