// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/** Positive and negative contract tests for PlatformLinkageContracts selection and linkage checks. */
public class PlatformLinkageContractsTest {

    private static final String PENDING_BUILD = "com/recursive_pineapple/matter_manipulator/common/building/PendingBuild";
    private static final String FSM_BUILD = "com/recursive_pineapple/matter_manipulator/common/building/fsm/FSMBuild";
    private static final String PENDING_BUILD_MIXIN = "com/miaokatze/gtswn/mixins/mm/PendingBuildMixin";
    private static final String FSM_BUILD_MIXIN = "com/miaokatze/gtswn/mixins/mm/FSMBuildMixin";

    @Test
    public void oldGraphSelectsOnlyPendingBuildAnd293SelectsBothWithoutMutualExclusion() {
        Map<String, ClassNode> compiled = baseCompiled();
        PlatformLinkageContracts.MixinRegistry registry = baseRegistry();

        Map<String, ClassNode> platform292 = basePlatform(false);
        PlatformLinkageContracts.Report report292 = PlatformLinkageContracts
            .verify("2.9.2", compiled, platform292, registry);
        assertTrue("2.9.2 expected clean: " + report292.failures, report292.failures.isEmpty());
        assertTrue(report292.selectedMixins.contains(PENDING_BUILD_MIXIN));
        assertFalse(report292.selectedMixins.contains(FSM_BUILD_MIXIN));
        assertTrue(report292.unselectedMixins.contains(FSM_BUILD_MIXIN));
        assertTrue(report292.selectedWithoutMm.isEmpty());

        Map<String, ClassNode> platform293 = basePlatform(true);
        PlatformLinkageContracts.Report report293 = PlatformLinkageContracts
            .verify("2.9.3", compiled, platform293, registry);
        assertTrue("2.9.3 expected clean: " + report293.failures, report293.failures.isEmpty());
        assertTrue(report293.selectedMixins.contains(PENDING_BUILD_MIXIN));
        assertTrue(report293.selectedMixins.contains(FSM_BUILD_MIXIN));
        assertTrue(report293.unselectedMixins.isEmpty());
        assertTrue(report293.selectedWithoutMm.isEmpty());
    }

    @Test
    public void negativeMissingTargetMethodFails() {
        Map<String, ClassNode> compiled = baseCompiled();
        Map<String, ClassNode> platform = basePlatform(true);
        platform.get(FSM_BUILD).methods.clear();
        PlatformLinkageContracts.Report report = PlatformLinkageContracts
            .verify("2.9.3", compiled, platform, baseRegistry());
        assertFalse(report.failures.isEmpty());
        assertTrue(
            report.failures.stream()
                .anyMatch(f -> f.contains("Mixin selector missing")));
    }

    @Test
    public void negativeUnregisteredCompiledMixinFails() {
        Map<String, ClassNode> compiled = baseCompiled();
        PlatformLinkageContracts.MixinRegistry registry = baseRegistry();
        registry.entries.remove(FSM_BUILD_MIXIN);
        PlatformLinkageContracts.Report report = PlatformLinkageContracts
            .verify("2.9.3", compiled, basePlatform(true), registry);
        assertFalse(report.failures.isEmpty());
        assertTrue(
            report.failures.stream()
                .anyMatch(f -> f.contains("missing from mixins.gtswn.json")));
    }

    @Test
    public void negativeWrongStaticnessOnHandlerFails() {
        Map<String, ClassNode> compiled = baseCompiled();
        Map<String, ClassNode> platform = basePlatform(true);
        // Make target method static while mixin handler remains non-static
        platform.get(FSM_BUILD).methods.get(0).access |= Opcodes.ACC_STATIC;
        PlatformLinkageContracts.Report report = PlatformLinkageContracts
            .verify("2.9.3", compiled, platform, baseRegistry());
        assertFalse(report.failures.isEmpty());
        assertTrue(
            report.failures.stream()
                .anyMatch(f -> f.contains("must be static")));
    }

    @Test
    public void negativeSharedClassHardLinkingFsmBuildFails() {
        Map<String, ClassNode> compiled = baseCompiled();
        ClassNode shared = new ClassNode();
        shared.name = "com/miaokatze/gtswn/crossmod/mm/LeakySharedHelper";
        MethodNode m = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "touch", "()V", null, null);
        m.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FSM_BUILD, "finishBuild", "()V", false));
        shared.methods.add(m);
        compiled.put(shared.name, shared);

        PlatformLinkageContracts.Report report = PlatformLinkageContracts
            .verify("2.9.2", compiled, basePlatform(false), baseRegistry());
        assertFalse(report.failures.isEmpty());
        assertTrue(
            report.failures.stream()
                .anyMatch(f -> f.contains("hard-links 2.9.3-only type")));
    }

    @Test
    public void negativeOldGraphSelectingFsmBuildMixinFails() {
        // Inject FSMBuild into a 2.9.2 graph to verify the fixed expected matrix catches old-graph pollution.
        PlatformLinkageContracts.Report report = PlatformLinkageContracts
            .verify("2.9.2", baseCompiled(), basePlatform(true), baseRegistry());
        assertFalse(report.failures.isEmpty());
        assertTrue(
            report.failures.stream()
                .anyMatch(f -> f.contains("FSMBuildMixin selection mismatch")));
    }

    @Test
    public void negative293MissingFsmBuildTargetFails() {
        // 2.9.3 graph without FSMBuild must fail because FSMBuildMixin is expected to be selected on 2.9.3.
        PlatformLinkageContracts.Report report = PlatformLinkageContracts
            .verify("2.9.3", baseCompiled(), basePlatform(false), baseRegistry());
        assertFalse(report.failures.isEmpty());
        assertTrue(
            report.failures.stream()
                .anyMatch(f -> f.contains("FSMBuildMixin selection mismatch")));
    }

    private static Map<String, ClassNode> baseCompiled() {
        Map<String, ClassNode> map = new LinkedHashMap<>();
        map.put(PENDING_BUILD_MIXIN, mixinNode(PENDING_BUILD_MIXIN, PENDING_BUILD, "onStopped"));
        map.put(FSM_BUILD_MIXIN, mixinNode(FSM_BUILD_MIXIN, FSM_BUILD, "finishBuild"));
        return map;
    }

    private static PlatformLinkageContracts.MixinRegistry baseRegistry() {
        PlatformLinkageContracts.MixinRegistry reg = new PlatformLinkageContracts.MixinRegistry();
        reg.entries.put(PENDING_BUILD_MIXIN, PlatformLinkageContracts.Side.COMMON);
        reg.entries.put(FSM_BUILD_MIXIN, PlatformLinkageContracts.Side.COMMON);
        return reg;
    }

    private static Map<String, ClassNode> basePlatform(boolean includeFsm) {
        Map<String, ClassNode> map = new LinkedHashMap<>();
        map.put(PENDING_BUILD, targetNode(PENDING_BUILD, "onStopped", "()V"));
        if (includeFsm) map.put(FSM_BUILD, targetNode(FSM_BUILD, "finishBuild", "()V"));
        return map;
    }

    private static ClassNode targetNode(String name, String methodName, String desc) {
        ClassNode node = new ClassNode();
        node.name = name;
        node.superName = "java/lang/Object";
        node.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, methodName, desc, null, null));
        return node;
    }

    private static ClassNode mixinNode(String name, String targetInternal, String targetMethod) {
        ClassNode node = new ClassNode();
        node.name = name;
        node.superName = "java/lang/Object";
        AnnotationNode mixinAnn = new AnnotationNode("Lorg/spongepowered/asm/mixin/Mixin;");
        mixinAnn.values = Arrays.asList("targets", Collections.singletonList(targetInternal.replace('/', '.')));
        node.visibleAnnotations = Collections.singletonList(mixinAnn);

        MethodNode handler = new MethodNode(Opcodes.ACC_PRIVATE, "gtswn$hook", "()V", null, null);
        AnnotationNode injectAnn = new AnnotationNode("Lorg/spongepowered/asm/mixin/injection/Inject;");
        injectAnn.values = Arrays.asList("method", Collections.singletonList(targetMethod));
        handler.visibleAnnotations = Collections.singletonList(injectAnn);
        node.methods.add(handler);
        return node;
    }
}
