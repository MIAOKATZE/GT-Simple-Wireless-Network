package testlab.input;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_CHAR_UNALIGNED;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;

/** Runs on the actual render thread, once before its first SDL OpenGL swap. Uses read-only Win32 calls. */
public final class RenderDesktopWitness {
    private static final ThreadLocal<Boolean> REPORTED = ThreadLocal.withInitial(() -> {
        report();
        return true;
    });

    public static void sample() {
        REPORTED.get();
    }

    private static void report() {
        try (Arena arena = Arena.ofConfined()) {
            Linker linker = Linker.nativeLinker();
            SymbolLookup user = SymbolLookup.libraryLookup("user32.dll", arena);
            SymbolLookup kernel = SymbolLookup.libraryLookup("kernel32.dll", arena);
            MethodHandle threadId = linker.downcallHandle(kernel.findOrThrow("GetCurrentThreadId"),
                FunctionDescriptor.of(JAVA_INT));
            MethodHandle threadDesktop = linker.downcallHandle(user.findOrThrow("GetThreadDesktop"),
                FunctionDescriptor.of(ADDRESS, JAVA_INT));
            MethodHandle desktopName = linker.downcallHandle(user.findOrThrow("GetUserObjectInformationW"),
                FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS));
            int tid = (int) threadId.invokeExact();
            MemorySegment desk = (MemorySegment) threadDesktop.invokeExact(tid);
            MemorySegment buffer = arena.allocate(1024, 2);
            MemorySegment size = arena.allocate(JAVA_INT);
            if (desk.equals(MemorySegment.NULL) || (int) desktopName.invokeExact(desk, 2, buffer, 1024, size) == 0) {
                throw new IllegalStateException("Unable to observe render thread desktop");
            }
            StringBuilder name = new StringBuilder();
            for (int offset = 0; offset < 1024; offset += 2) {
                char value = buffer.get(JAVA_CHAR_UNALIGNED, offset);
                if (value == 0) break;
                name.append(value);
            }
            System.err.println("[GTSWN-TESTLAB-RENDER-DESKTOP] " + ProcessHandle.current().pid() + " "
                + Integer.toUnsignedString(tid) + " " + name + " | " + Thread.currentThread().getName());
        } catch (Throwable observationFailure) {
            System.err.println("[GTSWN-TESTLAB-RENDER-DESKTOP-ERROR] " + observationFailure);
        }
    }
}
