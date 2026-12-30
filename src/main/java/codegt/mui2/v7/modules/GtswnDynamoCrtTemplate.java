// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package codegt.mui2.v7.modules;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Access to the original Core CRT font, phosphor, and lower instruments in Core 1.0.0 and 1.0.2. */
@SideOnly(Side.CLIENT)
public final class GtswnDynamoCrtTemplate {

    public static final int HEIGHT = 30;
    private static final int PHOSPHOR = 0xFF7BE3FF;
    private static final int DIM = PixelDigitRenderer.withAlpha(PHOSPHOR, 0x99);
    private static final MethodHandle SPAN = nativeMethod(
        CrtPanelText.class,
        "matrixWidth",
        String.class,
        int.class,
        int.class,
        int.class,
        boolean.class);
    private static final MethodHandle CHANNEL = nativeMethod(
        PixelMfdScreen.class,
        "drawSubChannel",
        int.class,
        int.class,
        int.class,
        int.class,
        int.class,
        String.class,
        String.class,
        double.class,
        int.class,
        int.class);

    private GtswnDynamoCrtTemplate() {}

    private static MethodHandle nativeMethod(Class<?> type, String name, Class<?>... parameters) {
        try {
            Method method = type.getDeclaredMethod(name, parameters);
            method.setAccessible(true);
            return MethodHandles.lookup()
                .unreflect(method);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    public static int span(String text) {
        try {
            return 4 + (int) SPAN.invokeExact(text, 3, 1, 4, false);
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

    public static void reading(String text, int x, int y, int width) {
        CrtPanelText.drawReading(
            text,
            "",
            x,
            y,
            width,
            HEIGHT,
            2,
            false,
            PHOSPHOR,
            PixelDigitRenderer.withAlpha(DIM, 0xD8),
            0f);
    }

    public static void channel(int x, int y, int w, String caption, String reading, double level) {
        try {
            CHANNEL.invokeExact(x, y, w, 28, 2, caption, reading, level, PHOSPHOR, DIM);
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }
}
