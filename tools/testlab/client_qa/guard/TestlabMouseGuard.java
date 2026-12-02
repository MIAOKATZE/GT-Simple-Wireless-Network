import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.classfile.CodeModel;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.MessageDigest;
import java.security.ProtectionDomain;
import java.nio.file.Files;
import java.util.HexFormat;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.jar.JarFile;

/** Run-owned Windows Testlab safeguard. Replace only SDL input-capture and cursor-warp wrappers. */
public final class TestlabMouseGuard {
    private static final String DISPLAY = "org/lwjglx/opengl/Display";
    private static final ClassDesc RENDER_WITNESS = ClassDesc.of("testlab.input.RenderDesktopWitness");
    private static final String MOUSE = "org/lwjgl/sdl/SDLMouse";
    private static final String VIDEO = "org/lwjgl/sdl/SDLVideo";
    private static final Map<String, Map<String, String>> TARGETS = Map.of(
        MOUSE, Map.of("SDL_WarpMouseInWindow", "(JFF)V", "SDL_WarpMouseGlobal", "(FF)Z",
                     "SDL_SetWindowRelativeMouseMode", "(JZ)Z", "SDL_CaptureMouse", "(Z)Z"),
        VIDEO, Map.of("SDL_SetWindowMouseGrab", "(JZ)Z", "SDL_SetWindowKeyboardGrab", "(JZ)Z",
                     "SDL_SetWindowMouseRect", "(JLorg/lwjgl/sdl/SDL_Rect;)Z", "nSDL_SetWindowMouseRect", "(JJ)Z"));

    public static void premain(String arguments, Instrumentation instrumentation) throws Exception {
        if (!System.getProperty("os.name").startsWith("Windows")) {
            throw new IllegalStateException("Windows Testlab client only");
        }
        if (arguments == null) throw new IllegalArgumentException("Expected the run's render observer jar path");
        Path requested = Path.of(arguments);
        if (!requested.isAbsolute()) throw new IllegalArgumentException("Render observer jar must have an absolute path");
        Path reporter = requested.toRealPath();
        if (!reporter.getFileName().toString().equals("render-desktop-witness.jar")) {
            throw new IllegalArgumentException("Unexpected render observer archive filename");
        }
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(reporter)));
        if (!digest.equals("39c93e088df9ae92bcfcecbf39250b57214854ca34ba8bc6d1e3643aad5d5032")) {
            throw new IllegalArgumentException("Render observer archive digest mismatch");
        }
        instrumentation.appendToBootstrapClassLoaderSearch(new JarFile(reporter.toFile()));
        for (Class<?> loaded : instrumentation.getAllLoadedClasses()) {
            if (guarded(loaded.getName().replace('.', '/'))) {
                throw new IllegalStateException("SDL loaded before input guard");
            }
        }
        instrumentation.addTransformer(new ClassFileTransformer() {
            @Override
            public byte[] transform(ClassLoader loader, String name, Class<?> classBeingRedefined,
                                    ProtectionDomain protection, byte[] bytes) {
                if (name == null || !guarded(name)) return null;
                try {
                    byte[] transformed = name.equals(DISPLAY) ? observeRender(bytes) : suppressWrappers(name, bytes);
                    System.err.println("[GTSWN-TESTLAB-INPUT-GUARD] " + name + " " + (name.equals(DISPLAY)
                        ? "native swap observer" : TARGETS.get(name).keySet()));
                    return transformed;
                } catch (RuntimeException | LinkageError failure) {
                    failure.printStackTrace(System.err);
                    // Instrumentation treats thrown transformer exceptions as a no-op. Fail closed on this owned JVM.
                    Runtime.getRuntime().halt(112);
                    return null;
                }
            }
        });
        System.err.println("[GTSWN-TESTLAB-INPUT-GUARD] installed pid=" + ProcessHandle.current().pid());
    }

    private static boolean guarded(String name) {
        return TARGETS.containsKey(name) || DISPLAY.equals(name);
    }

    private static byte[] observeRender(byte[] bytes) {
        ClassFile file = ClassFile.of();
        ClassModel model = file.parse(bytes);
        int[] witnessedCalls = { 0 };
        byte[] result = file.transformClass(model, (out, element) -> {
            if (element instanceof MethodModel method && method.methodName().equalsString("swapBuffers")
                        && method.methodType().equalsString("()V")) {
                out.transformMethod(method, MethodTransform.transformingCode((builder, instruction) -> {
                    if (instruction instanceof InvokeInstruction call && call.owner().asInternalName().equals(VIDEO)
                            && call.name().equalsString("SDL_GL_SwapWindow")) {
                        witnessedCalls[0]++;
                        builder.invokestatic(RENDER_WITNESS, "sample", MethodTypeDesc.ofDescriptor("()V"));
                    }
                    builder.with(instruction);
                }));
            } else out.with(element);
        });
        if (witnessedCalls[0] != 1) throw new IllegalStateException("Unexpected exact native swap call count");
        return result;
    }

    private static byte[] suppressWrappers(String name, byte[] bytes) {
        Map<String, String> expected = TARGETS.get(name);
        ClassFile file = ClassFile.of();
        ClassModel model = file.parse(bytes);
        Map<String, String> found = new LinkedHashMap<>();
        model.methods().stream().filter(method -> expected.containsKey(method.methodName().stringValue())).forEach(method -> {
            String methodName = method.methodName().stringValue();
            String previous = found.put(methodName, method.methodType().stringValue());
            if (previous != null || method.code().isEmpty()) throw new IllegalArgumentException(methodName);
        });
        if (!found.equals(expected)) throw new IllegalArgumentException("Unexpected SDL method schema: " + found);
        return file.transformClass(model, (out, element) -> {
            if (element instanceof MethodModel method && expected.containsKey(method.methodName().stringValue())) {
                boolean isVoid = method.methodType().stringValue().endsWith("V");
                out.transformMethod(method, (builder, part) -> {
                    if (part instanceof CodeModel) {
                        builder.withCode(code -> {
                            if (isVoid) code.return_();
                            else code.iconst_1().ireturn();
                        });
                    } else builder.with(part);
                });
            } else out.with(element);
        });
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 1) {
            try (JarFile jar = new JarFile(args[1]); InputStream stream = jar.getInputStream(jar.getJarEntry(DISPLAY + ".class"))) {
                observeRender(stream.readAllBytes());
                System.out.println(DISPLAY + " exact native swap call verified");
            }
        }
        try (JarFile jar = new JarFile(args[0])) {
            for (String name : TARGETS.keySet()) {
                try (InputStream input = jar.getInputStream(jar.getJarEntry(name + ".class"))) {
                    byte[] patched = suppressWrappers(name, input.readAllBytes());
                    ClassModel model = ClassFile.of().parse(patched);
                    for (var method : model.methods()) {
                        if (!TARGETS.get(name).containsKey(method.methodName().stringValue())) continue;
                        var instructions = method.code().orElseThrow().elementStream().filter(java.lang.classfile.Instruction.class::isInstance).toList();
                        if (instructions.size() > 2) throw new IllegalStateException("Native code retained");
                    }
                    System.out.println(name + " verified " + TARGETS.get(name));
                }
            }
        }
    }
}
