// SPDX-License-Identifier: AGPL-3.0-only
package com.miaokatze.gtswn.mixins;

import java.io.File;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Checks compiled GTSWN bytecode against each isolated GTNH release graph without initializing game classes.
 * Separates the full compiled mixin set from the graph/side/optional-mod selected set.
 */
public final class PlatformLinkageContracts {

    private static final String QUANTUM_SWAP_METHOD = "swapCable";
    private static final String QUANTUM_SWAP_DESC = "(Lnet/minecraftforge/event/entity/player/PlayerInteractEvent;)V";
    private static final String PART_CABLE = "appeng/parts/networking/PartCable";
    private static final String PART_STACK_DESC = "(Lappeng/api/parts/PartItemStack;)Lnet/minecraft/item/ItemStack;";
    private static final String FSM_BUILD_INTERNAL = "com/recursive_pineapple/matter_manipulator/common/building/fsm/FSMBuild";
    private static final String MM_PREFIX = "com/recursive_pineapple/matter_manipulator/";
    private static final String PENDING_BUILD_MIXIN = "com/miaokatze/gtswn/mixins/mm/PendingBuildMixin";
    private static final String FSM_BUILD_MIXIN = "com/miaokatze/gtswn/mixins/mm/FSMBuildMixin";
    private static final Set<String> CORE_MM_MIXINS = Collections.unmodifiableSet(
        new LinkedHashSet<>(
            Arrays.asList(
                "com/miaokatze/gtswn/mixins/mm/GTAnalysisResultMixin",
                "com/miaokatze/gtswn/mixins/mm/AEAnalysisResultMixin",
                "com/miaokatze/gtswn/mixins/mm/MMUtilsMixin",
                "com/miaokatze/gtswn/mixins/mm/MMInventoryMixin",
                "com/miaokatze/gtswn/mixins/mm/AbstractBuildableMixin",
                "com/miaokatze/gtswn/mixins/mm/PendingMoveMixin",
                "com/miaokatze/gtswn/mixins/mm/PendingBlockMixin",
                PENDING_BUILD_MIXIN)));
    private static final Set<String> SUPPORTED_RELEASES = Collections
        .unmodifiableSet(new LinkedHashSet<>(Arrays.asList("2.9.0", "2.9.1", "2.9.2", "2.9.3")));

    enum Side {
        COMMON,
        SERVER,
        CLIENT
    }

    static final class MixinRegistry {

        final Map<String, Side> entries = new LinkedHashMap<>();
        final List<String> duplicates = new ArrayList<>();

        static MixinRegistry parse(Path jsonPath) throws Exception {
            MixinRegistry registry = new MixinRegistry();
            try (Reader reader = Files.newBufferedReader(jsonPath, StandardCharsets.UTF_8)) {
                JsonObject root = new JsonParser().parse(reader)
                    .getAsJsonObject();
                String pkg = root.get("package")
                    .getAsString()
                    .replace('.', '/');
                addGroup(registry, pkg, root.getAsJsonArray("mixins"), Side.COMMON);
                addGroup(registry, pkg, root.getAsJsonArray("server"), Side.SERVER);
                addGroup(registry, pkg, root.getAsJsonArray("client"), Side.CLIENT);
            }
            return registry;
        }

        private static void addGroup(MixinRegistry registry, String pkg, JsonArray array, Side side) {
            if (array == null) return;
            for (JsonElement element : array) {
                String internal = pkg + "/"
                    + element.getAsString()
                        .replace('.', '/');
                if (registry.entries.putIfAbsent(internal, side) != null) registry.duplicates.add(internal);
            }
        }
    }

    static final class Report {

        final List<String> failures;
        final Set<String> compiledMixins;
        final Set<String> selectedMixins;
        final Set<String> unselectedMixins;
        final Set<String> selectedWithoutMm;
        final int references;
        final int selectors;
        final int dynamoSites;

        Report(List<String> failures, Set<String> compiledMixins, Set<String> selectedMixins,
            Set<String> unselectedMixins, Set<String> selectedWithoutMm, int references, int selectors,
            int dynamoSites) {
            this.failures = Collections.unmodifiableList(new ArrayList<>(failures));
            this.compiledMixins = Collections.unmodifiableSet(new LinkedHashSet<>(compiledMixins));
            this.selectedMixins = Collections.unmodifiableSet(new LinkedHashSet<>(selectedMixins));
            this.unselectedMixins = Collections.unmodifiableSet(new LinkedHashSet<>(unselectedMixins));
            this.selectedWithoutMm = Collections.unmodifiableSet(new LinkedHashSet<>(selectedWithoutMm));
            this.references = references;
            this.selectors = selectors;
            this.dynamoSites = dynamoSites;
        }
    }

    private final String release;
    private final Map<String, ClassNode> compiled;
    private final Map<String, ClassNode> platform;
    private final MixinRegistry registry;
    private final List<String> failures = new ArrayList<>();
    private final Set<String> compiledMixins = new LinkedHashSet<>();
    private final Set<String> selectedMixins = new LinkedHashSet<>();
    private final Set<String> unselectedMixins = new LinkedHashSet<>();
    private final Set<String> selectedWithoutMm = new LinkedHashSet<>();
    private int references, selectors, dynamoSites;

    private PlatformLinkageContracts(String release, Map<String, ClassNode> compiled, Map<String, ClassNode> platform,
        MixinRegistry registry) {
        this.release = release;
        this.compiled = compiled;
        this.platform = platform;
        this.registry = registry;
    }

    public static void main(String[] args) throws Exception {
        String release = args[0];
        Map<String, ClassNode> platform = loadPlatformJars(args[2]);
        Map<String, ClassNode> compiled = loadCompiledClasses(args[1]);
        Path mixinJson = args.length >= 4 ? new File(args[3]).toPath()
            : new File("src/main/resources/mixins.gtswn.json").toPath();
        MixinRegistry registry = MixinRegistry.parse(mixinJson);

        Report report = verify(release, compiled, platform, registry);
        if (!report.failures.isEmpty()) throw new AssertionError(String.join("\n", report.failures));
        if (report.references < 100 || report.selectors < 10 || report.dynamoSites < 10)
            throw new AssertionError("Incomplete platform coverage");
        System.out.println(
            "GTNH " + release
                + ": "
                + report.references
                + " external member links, "
                + report.selectors
                + " Mixin selectors, "
                + report.dynamoSites
                + " wireless dynamo injection sites, "
                + report.compiledMixins.size()
                + " compiled / "
                + report.selectedMixins.size()
                + " selected / "
                + report.unselectedMixins.size()
                + " unselected mixins verified; no game/GL execution");
    }

    static Report verify(String release, Map<String, ClassNode> compiled, Map<String, ClassNode> platform,
        MixinRegistry registry) {
        PlatformLinkageContracts contract = new PlatformLinkageContracts(release, compiled, platform, registry);
        contract.run();
        return new Report(
            contract.failures,
            contract.compiledMixins,
            contract.selectedMixins,
            contract.unselectedMixins,
            contract.selectedWithoutMm,
            contract.references,
            contract.selectors,
            contract.dynamoSites);
    }

    private static Map<String, ClassNode> loadPlatformJars(String classpath) throws Exception {
        Map<String, ClassNode> platform = new HashMap<>();
        for (String path : classpath.split(File.pathSeparator)) {
            if (path.isEmpty() || !new File(path).isFile()) continue;
            try (JarFile jar = new JarFile(path)) {
                // GT ships different controller bytecode for Java 17, 21 and 25. Testlab boots Java 26.
                boolean gtMultiRelease = new File(path).getName()
                    .startsWith("GT5-Unofficial-")
                    && jar.getManifest() != null
                    && "true".equalsIgnoreCase(
                        jar.getManifest()
                            .getMainAttributes()
                            .getValue("Multi-Release"));
                Map<String, Integer> selectedLevels = new HashMap<>();
                java.util.Enumeration<java.util.jar.JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    java.util.jar.JarEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (!name.endsWith(".class")) continue;
                    int level = 0;
                    if (name.startsWith("META-INF/")) {
                        String prefix = "META-INF/versions/";
                        if (!gtMultiRelease || !name.startsWith(prefix)) continue;
                        int slash = name.indexOf('/', prefix.length());
                        level = Integer.parseInt(name.substring(prefix.length(), slash));
                        if (level < 9 || level > 26) continue;
                        name = name.substring(slash + 1);
                    }
                    if (name.equals("module-info.class") || level < selectedLevels.getOrDefault(name, 0)) continue;
                    if (level > 0) selectedLevels.put(name, level);
                    try (InputStream in = jar.getInputStream(entry)) {
                        ClassNode type = read(in);
                        platform.put(type.name, type);
                    }
                }
            }
        }
        return platform;
    }

    private static Map<String, ClassNode> loadCompiledClasses(String roots) throws Exception {
        Map<String, ClassNode> compiled = new LinkedHashMap<>();
        for (String root : roots.split(File.pathSeparator)) {
            if (!new File(root).isDirectory()) continue;
            try (Stream<Path> paths = Files.walk(new File(root).toPath())) {
                for (Path path : (Iterable<Path>) paths.filter(
                    p -> p.toString()
                        .endsWith(".class"))::iterator) {
                    try (InputStream in = Files.newInputStream(path)) {
                        ClassNode node = read(in);
                        compiled.put(node.name, node);
                    }
                }
            }
        }
        return compiled;
    }

    private void run() {
        if (!SUPPORTED_RELEASES.contains(release)) {
            failures.add("Unsupported GTNH release graph: " + release);
            return;
        }
        for (String dup : registry.duplicates) {
            failures.add("Duplicate mixin registration in mixins.gtswn.json: " + dup);
        }

        // 1. Full compiled mixin set vs mixins.gtswn.json
        for (ClassNode node : compiled.values()) {
            if (isMixinClass(node)) compiledMixins.add(node.name);
        }
        for (String compiledMixin : compiledMixins) {
            if (!registry.entries.containsKey(compiledMixin)) {
                failures.add("Compiled @Mixin class missing from mixins.gtswn.json: " + compiledMixin);
            }
        }
        for (String registered : registry.entries.keySet()) {
            if (!compiled.containsKey(registered)) {
                failures.add("Registered mixin in mixins.gtswn.json has no compiled class: " + registered);
            } else if (!compiledMixins.contains(registered)) {
                failures.add("Registered mixin in mixins.gtswn.json lacks @Mixin annotation: " + registered);
            }
        }

        // 2. Graph-isolated, initialization-free selection via production GtswnMixinPlugin logic
        Predicate<String> graphResourceExists = this::hasGraphResource;
        Predicate<String> withoutMmResourceExists = resource -> !resource.startsWith(MM_PREFIX)
            && hasGraphResource(resource);

        for (String mixinInternal : registry.entries.keySet()) {
            ClassNode mixinNode = compiled.get(mixinInternal);
            if (mixinNode == null) continue;
            List<String> targets = mixinTargets(mixinNode);
            if (targets.isEmpty()) {
                failures.add("Mixin has no declared targets: " + mixinInternal);
                continue;
            }
            String mixinDot = mixinInternal.replace('/', '.');
            boolean appliedInGraph = false;
            boolean appliedWithoutMm = false;
            for (String targetInternal : targets) {
                String targetDot = targetInternal.replace('/', '.');
                if (GtswnMixinPlugin.shouldApplyMixin(targetDot, mixinDot, graphResourceExists)) {
                    appliedInGraph = true;
                }
                if (GtswnMixinPlugin.shouldApplyMixin(targetDot, mixinDot, withoutMmResourceExists)) {
                    appliedWithoutMm = true;
                }
            }
            if (appliedInGraph) selectedMixins.add(mixinInternal);
            else unselectedMixins.add(mixinInternal);
            if (appliedWithoutMm) selectedWithoutMm.add(mixinInternal);
        }

        verifyExpectedSelectionMatrix();

        // 3. Check shared (non-mixin) classes and selected mixins; verify unselected mixins and 2.9.3-only types stay
        // unreachable from shared/selected code.
        for (ClassNode source : compiled.values()) {
            if (compiledMixins.contains(source.name)) {
                if (selectedMixins.contains(source.name)) {
                    checkMemberLinks(source, false);
                    checkMixinTargetAndSelectors(source);
                }
            } else {
                checkMemberLinks(source, true);
            }
        }
    }

    private void verifyExpectedSelectionMatrix() {
        boolean mmPresentInGraph = hasGraphResource(
            "com/recursive_pineapple/matter_manipulator/common/building/PendingBuild.class");
        if (mmPresentInGraph) {
            for (String coreMm : CORE_MM_MIXINS) {
                if (registry.entries.containsKey(coreMm) && !selectedMixins.contains(coreMm)) {
                    failures.add("GTNH " + release + ": expected MM mixin to be selected: " + coreMm);
                }
            }
            boolean expectFsm = "2.9.3".equals(release);
            boolean fsmSelected = selectedMixins.contains(FSM_BUILD_MIXIN);
            if (registry.entries.containsKey(FSM_BUILD_MIXIN) && fsmSelected != expectFsm) {
                failures.add(
                    "GTNH " + release
                        + ": FSMBuildMixin selection mismatch (selected="
                        + fsmSelected
                        + ", expected="
                        + expectFsm
                        + ")");
            }
            if ("2.9.3".equals(release) && registry.entries.containsKey(PENDING_BUILD_MIXIN)
                && !selectedMixins.contains(PENDING_BUILD_MIXIN)) {
                failures.add("GTNH 2.9.3: PendingBuildMixin must remain selected alongside FSMBuildMixin");
            }
        }
        for (String mixin : selectedWithoutMm) {
            if (mixin.startsWith("com/miaokatze/gtswn/mixins/mm/")) {
                failures.add("MM mixin remained selected when MatterManipulator is absent: " + mixin);
            }
        }
    }

    private boolean hasGraphResource(String resourcePath) {
        if (resourcePath == null || !resourcePath.endsWith(".class")) return false;
        String internalName = resourcePath.substring(0, resourcePath.length() - 6);
        if (platform.containsKey(internalName)) return true;
        if (owned(internalName)) return false;
        return type(internalName) != null;
    }

    private static boolean isMixinClass(ClassNode node) {
        for (AnnotationNode annotation : allAnnotations(node)) {
            if ("Lorg/spongepowered/asm/mixin/Mixin;".equals(annotation.desc)) return true;
        }
        return false;
    }

    private static List<AnnotationNode> allAnnotations(ClassNode node) {
        List<AnnotationNode> annotations = new ArrayList<>();
        if (node.visibleAnnotations != null) annotations.addAll(node.visibleAnnotations);
        if (node.invisibleAnnotations != null) annotations.addAll(node.invisibleAnnotations);
        return annotations;
    }

    private static List<String> mixinTargets(ClassNode node) {
        List<String> targets = new ArrayList<>();
        for (AnnotationNode annotation : allAnnotations(node)) {
            if (!"Lorg/spongepowered/asm/mixin/Mixin;".equals(annotation.desc) || annotation.values == null) continue;
            for (int i = 0; i < annotation.values.size(); i += 2) {
                String key = (String) annotation.values.get(i);
                if (!"targets".equals(key) && !"value".equals(key)) continue;
                for (Object value : (List<?>) annotation.values.get(i + 1)) {
                    String owner = value instanceof Type ? ((Type) value).getInternalName()
                        : value.toString()
                            .replace('.', '/');
                    targets.add(owner);
                }
            }
        }
        return targets;
    }

    private static ClassNode read(InputStream in) throws Exception {
        ClassNode node = new ClassNode();
        new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return node;
    }

    private static boolean owned(String owner) {
        return owner.startsWith("appeng/") || owner.startsWith("baubles/")
            || owner.startsWith("crazypants/enderio/")
            || owner.startsWith("com/enderio/core/")
            || owner.startsWith("cofh/api/energy/")
            || owner.startsWith(MM_PREFIX)
            || owner.startsWith("mcp/mobius/waila/")
            || owner.startsWith("com/mitchej123/hodgepodge/")
            || owner.startsWith("com/gtnewhorizon/structurelib/")
            || owner.startsWith("com/gtnewhorizons/modularui/")
            || owner.startsWith("gregtech/")
            || owner.startsWith("gtPlusPlus/")
            || owner.startsWith("tectech/")
            || owner.startsWith("kekztech/")
            || owner.startsWith("goodgenerator/")
            || owner.startsWith("bartworks/")
            || owner.startsWith("betterquesting/")
            || owner.startsWith("com/cleanroommc/modularui/")
            || owner.startsWith("com/gtnewhorizon/gtnhlib/")
            || owner.startsWith("codechicken/nei/")
            || owner.startsWith("com/gtnewhorizons/angelica/")
            || owner.startsWith("com/slprime/chromatictooltips/");
    }

    private ClassNode type(String name) {
        ClassNode node = platform.get(name);
        if (node != null || owned(name)
            || name.startsWith("java/")
            || name.startsWith("javax/")
            || name.startsWith("sun/")
            || name.startsWith("jdk/")) return node;
        try (InputStream in = getClass().getClassLoader()
            .getResourceAsStream(name + ".class")) {
            return in == null ? null : read(in);
        } catch (Exception e) {
            throw new AssertionError(name, e);
        }
    }

    private Integer member(String owner, String name, String desc, boolean field, Set<String> visited) {
        if (owner == null || !visited.add(owner)) return null;
        if (owner.startsWith("java/") || owner.startsWith("javax/")) {
            return jdkMember(owner, name, desc, field);
        }
        ClassNode node = type(owner);
        if (node == null) return null;
        if (field) {
            for (FieldNode f : node.fields) if (f.name.equals(name) && f.desc.equals(desc)) return f.access;
        } else {
            for (MethodNode m : node.methods)
                if (m.name.equals(name) && (desc == null || m.desc.equals(desc))) return m.access;
            if ("<init>".equals(name)) return null;
        }
        Integer result = member(node.superName, name, desc, field, visited);
        if (result != null) return result;
        for (String itf : node.interfaces) {
            result = member(itf, name, desc, field, visited);
            if (result != null) return result;
        }
        return null;
    }

    private static Integer jdkMember(String owner, String name, String desc, boolean field) {
        try {
            Class<?> cls = Class.forName(owner.replace('/', '.'), false, null);
            return jdkMember(cls, name, desc, field, new HashSet<>());
        } catch (ClassNotFoundException ignored) {
            return null;
        }
    }

    private static Integer jdkMember(Class<?> cls, String name, String desc, boolean field, Set<Class<?>> visited) {
        if (cls == null || !visited.add(cls)) return null;
        if (field) {
            for (java.lang.reflect.Field f : cls.getDeclaredFields()) {
                if (f.getName()
                    .equals(name)
                    && org.objectweb.asm.Type.getDescriptor(f.getType())
                        .equals(desc))
                    return f.getModifiers();
            }
        } else if ("<init>".equals(name)) {
            for (java.lang.reflect.Constructor<?> c : cls.getDeclaredConstructors()) {
                if (desc == null || org.objectweb.asm.Type.getConstructorDescriptor(c)
                    .equals(desc)) return c.getModifiers();
            }
            return null;
        } else {
            for (java.lang.reflect.Method m : cls.getDeclaredMethods()) {
                if (m.getName()
                    .equals(name)
                    && (desc == null || org.objectweb.asm.Type.getMethodDescriptor(m)
                        .equals(desc)))
                    return m.getModifiers();
            }
        }
        Integer found = jdkMember(cls.getSuperclass(), name, desc, field, visited);
        if (found != null) return found;
        for (Class<?> iface : cls.getInterfaces()) {
            found = jdkMember(iface, name, desc, field, visited);
            if (found != null) return found;
        }
        return null;
    }

    private void checkReachability(String source, String targetOwner, boolean sharedClass) {
        if (unselectedMixins.contains(targetOwner)) {
            failures.add(source + " references unselected mixin " + targetOwner + " on GTNH " + release);
        }
        if (sharedClass && FSM_BUILD_INTERNAL.equals(targetOwner)) {
            failures.add("Shared class " + source + " hard-links 2.9.3-only type " + targetOwner);
        }
    }

    private void link(String source, String owner, String name, String desc, boolean field, boolean isStatic,
        boolean sharedClass) {
        checkReachability(source, owner, sharedClass);
        if (!owned(owner)) return;
        references++;
        Integer access = member(owner, name, desc, field, new HashSet<>());
        if (access == null || ((access & Opcodes.ACC_STATIC) != 0) != isStatic)
            failures.add(source + " -> " + owner + "." + name + desc + " missing or staticness changed");
    }

    private void checkMemberLinks(ClassNode source, boolean sharedClass) {
        for (MethodNode method : source.methods) {
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (instruction instanceof MethodInsnNode) {
                    MethodInsnNode call = (MethodInsnNode) instruction;
                    link(
                        source.name,
                        call.owner,
                        call.name,
                        call.desc,
                        false,
                        call.getOpcode() == Opcodes.INVOKESTATIC,
                        sharedClass);
                } else if (instruction instanceof InvokeDynamicInsnNode) {
                    InvokeDynamicInsnNode call = (InvokeDynamicInsnNode) instruction;
                    for (Object argument : call.bsmArgs) {
                        if (argument instanceof Handle) linkHandle(source.name, (Handle) argument, sharedClass);
                    }
                } else if (instruction instanceof FieldInsnNode) {
                    FieldInsnNode call = (FieldInsnNode) instruction;
                    link(
                        source.name,
                        call.owner,
                        call.name,
                        call.desc,
                        true,
                        call.getOpcode() == Opcodes.GETSTATIC || call.getOpcode() == Opcodes.PUTSTATIC,
                        sharedClass);
                }
            }
        }
    }

    private void checkMixinTargetAndSelectors(ClassNode source) {
        for (String owner : mixinTargets(source)) {
            if (!owned(owner)) continue;
            if (type(owner) == null) {
                failures.add(source.name + " selected Mixin target missing on GTNH " + release + ": " + owner);
                continue;
            }
            for (FieldNode field : source.fields) {
                if (hasAnnotation(field.visibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
                    Integer access = member(owner, field.name, field.desc, true, new HashSet<>());
                    boolean shadowStatic = (field.access & Opcodes.ACC_STATIC) != 0;
                    if (access == null || ((access & Opcodes.ACC_STATIC) != 0) != shadowStatic) {
                        failures.add(
                            source.name + " @Shadow field missing or staticness mismatch: "
                                + owner
                                + "."
                                + field.name
                                + ":"
                                + field.desc);
                    }
                }
            }
            for (MethodNode method : source.methods) {
                checkSelectors(source.name, owner, method);
            }
        }
    }

    private static boolean hasAnnotation(List<AnnotationNode> annotations, String desc) {
        if (annotations == null) return false;
        for (AnnotationNode a : annotations) {
            if (desc.equals(a.desc)) return true;
        }
        return false;
    }

    private void linkHandle(String source, Handle handle, boolean sharedClass) {
        int tag = handle.getTag();
        boolean field = tag >= Opcodes.H_GETFIELD && tag <= Opcodes.H_PUTSTATIC;
        boolean isStatic = tag == Opcodes.H_GETSTATIC || tag == Opcodes.H_PUTSTATIC || tag == Opcodes.H_INVOKESTATIC;
        link(source, handle.getOwner(), handle.getName(), handle.getDesc(), field, isStatic, sharedClass);
    }

    private void checkSelectors(String source, String owner, MethodNode handler) {
        List<AnnotationNode> annotations = handler.visibleAnnotations;
        if (annotations == null) return;
        boolean handlerStatic = (handler.access & Opcodes.ACC_STATIC) != 0;
        for (AnnotationNode annotation : annotations) {
            if (annotation.values == null) continue;
            for (int i = 0; i < annotation.values.size(); i += 2) {
                if (!annotation.values.get(i)
                    .equals("method")) continue;
                Object values = annotation.values.get(i + 1);
                for (Object value : values instanceof List<?> ? (List<?>) values : Collections.singletonList(values)) {
                    String selector = value.toString();
                    int descriptor = selector.indexOf('(');
                    String name = descriptor < 0 ? selector : selector.substring(0, descriptor);
                    String desc = descriptor < 0 ? null : selector.substring(descriptor);
                    selectors++;
                    Integer access = member(owner, name, desc, false, new HashSet<>());
                    if (quantumCableSwap(source, owner, selector, annotation)) {
                        verifyQuantumCableSwap(owner, access, annotation);
                        // AE2 1095 is the only supported release without the native cable swap.
                        if (access == null && "2.9.0".equals(release)) continue;
                    }
                    if (access == null) {
                        failures.add(source + " Mixin selector missing: " + owner + "." + selector);
                        continue;
                    }
                    boolean targetStatic = (access & Opcodes.ACC_STATIC) != 0;
                    if (targetStatic && !handlerStatic) {
                        failures.add(
                            source + "."
                                + handler.name
                                + " must be static to target static method "
                                + owner
                                + "."
                                + selector);
                    }
                    if (source.startsWith("com/miaokatze/gtswn/mixins/gregtech/WirelessDynamo")) {
                        checkDynamoSites(type(owner), name, desc, annotation);
                    }
                }
            }
        }
    }

    private void checkDynamoSites(ClassNode controller, String method, String descriptor, AnnotationNode injection) {
        Object at = annotationValue(injection, "at");
        if (at == null) return;
        int matches = 0;
        for (Object value : at instanceof List<?>list ? list : Collections.singletonList(at)) {
            AnnotationNode point = (AnnotationNode) value;
            String target = (String) annotationValue(point, "target");
            Object kind = annotationValue(point, "value");
            if (target == null || !("FIELD".equals(kind) || "INVOKE".equals(kind))) return;
            Integer opcode = (Integer) annotationValue(point, "opcode");
            Integer ordinal = (Integer) annotationValue(point, "ordinal");
            int found = 0;
            for (MethodNode nativeMethod : controller.methods) {
                if (!nativeMethod.name.equals(method) || (descriptor != null && !descriptor.equals(nativeMethod.desc)))
                    continue;
                for (AbstractInsnNode insn : nativeMethod.instructions.toArray()) {
                    if (opcode != null && opcode >= 0 && insn.getOpcode() != opcode) continue;
                    if (insn instanceof FieldInsnNode f && target.equals("L" + f.owner + ";" + f.name + ":" + f.desc))
                        found++;
                    if (insn instanceof MethodInsnNode m && target.equals("L" + m.owner + ";" + m.name + m.desc))
                        found++;
                }
            }
            if (found == 0 || (ordinal != null && ordinal >= found)) {
                failures
                    .add(controller.name + "." + method + ": missing dynamo site " + target + " ordinal " + ordinal);
            }
            matches += ordinal != null && ordinal >= 0 ? 1 : found;
            dynamoSites++;
        }
        Object methods = annotationValue(injection, "method");
        if (annotationValue(injection, "slice") != null || (methods instanceof List<?>list && list.size() != 1)) return;
        Integer require = (Integer) annotationValue(injection, "require");
        Integer allow = (Integer) annotationValue(injection, "allow");
        if ((require != null && matches < require) || (allow != null && allow > 0 && matches > allow)) {
            failures.add(
                controller.name + "."
                    + method
                    + ": found "
                    + matches
                    + " dynamo sites, expected "
                    + require
                    + ".."
                    + allow);
        }
    }

    private static boolean quantumCableSwap(String source, String owner, String selector, AnnotationNode annotation) {
        return "com/miaokatze/gtswn/mixins/ae2/QuantumNativePartPlacementMixin".equals(source)
            && "appeng/parts/PartPlacement".equals(owner)
            && (QUANTUM_SWAP_METHOD + QUANTUM_SWAP_DESC).equals(selector)
            && "Lorg/spongepowered/asm/mixin/injection/Inject;".equals(annotation.desc);
    }

    private void verifyQuantumCableSwap(String owner, Integer access, AnnotationNode annotation) {
        Object atSites = annotationValue(annotation, "at");
        if (!(atSites instanceof List<?>sites) || sites.size() != 1
            || !(sites.get(0) instanceof AnnotationNode site)
            || !"INVOKE".equals(annotationValue(site, "value"))
            || !("L" + PART_CABLE + ";getItemStack" + PART_STACK_DESC).equals(annotationValue(site, "target"))
            || !Integer.valueOf(0)
                .equals(annotationValue(annotation, "require"))
            || !Boolean.TRUE.equals(annotationValue(annotation, "cancellable"))) {
            failures.add("Quantum cable swap must be cancellable and hook the post-selection stack read");
        }
        if (access == null) return;
        ClassNode nativePlacement = type(owner);
        for (MethodNode swap : nativePlacement.methods) {
            if (!QUANTUM_SWAP_METHOD.equals(swap.name) || !QUANTUM_SWAP_DESC.equals(swap.desc)) continue;
            boolean selected = false;
            int stackReads = 0;
            for (AbstractInsnNode instruction = swap.instructions.getFirst(); instruction
                != null; instruction = instruction.getNext()) {
                if (!(instruction instanceof MethodInsnNode call)) continue;
                if (owner.equals(call.owner) && "selectPart".equals(call.name)) selected = true;
                if (!PART_CABLE.equals(call.owner) || !"getItemStack".equals(call.name)
                    || !PART_STACK_DESC.equals(call.desc)) continue;
                stackReads++;
                if (!selected || !(instruction.getPrevious() instanceof FieldInsnNode type)
                    || !"appeng/api/parts/PartItemStack".equals(type.owner)
                    || !"Wrench".equals(type.name)) {
                    failures.add("Native cable swap stack read no longer follows the aimed-part selection");
                }
            }
            if ((access & Opcodes.ACC_STATIC) != 0 || stackReads != 1) {
                failures.add("Native cable swap no longer has exactly one instance hook");
            }
        }
    }

    private static Object annotationValue(AnnotationNode annotation, String key) {
        for (int i = 0; i < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }
}
