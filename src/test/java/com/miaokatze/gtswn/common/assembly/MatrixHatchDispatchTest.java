// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.assembly;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.DataInputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

import appeng.api.util.AECableType;
import appeng.me.helpers.AENetworkProxy;
import gregtech.api.metatileentity.BaseMetaTileEntity;

/**
 * Verifies that concrete matrix hatches explicitly override every {@link MatrixAssemblyHatch} default method
 * that would otherwise be shadowed by a concrete superclass method on GT5U {@code MetaTileEntity}.
 */
public class MatrixHatchDispatchTest {

    @Test
    public void matrixItemInputBusOverridesAllShadowedInterfaceDefaults() throws Exception {
        assertNoShadowedDefaults(MatrixItemInputBus.class);
        assertExplicitlyDeclared(MatrixItemInputBus.class, "getProxy");
        assertExplicitlyDeclared(MatrixItemInputBus.class, "getCableConnectionType", ForgeDirection.class);
        assertExplicitlyDeclared(MatrixItemInputBus.class, "gridChanged");
    }

    @Test
    public void matrixFluidInputHatchOverridesAllShadowedInterfaceDefaults() throws Exception {
        assertNoShadowedDefaults(MatrixFluidInputHatch.class);
        assertExplicitlyDeclared(MatrixFluidInputHatch.class, "getProxy");
        assertExplicitlyDeclared(MatrixFluidInputHatch.class, "getCableConnectionType", ForgeDirection.class);
        assertExplicitlyDeclared(MatrixFluidInputHatch.class, "gridChanged");
    }

    @Test
    public void matrixItemInputBusDispatchesProxyCableTypeAndGridChangedToPort() throws Exception {
        MatrixItemInputBus bus = allocateHatch(MatrixItemInputBus.class);
        verifyConcreteDispatch(bus);
    }

    @Test
    public void matrixFluidInputHatchDispatchesProxyCableTypeAndGridChangedToPort() throws Exception {
        MatrixFluidInputHatch hatch = allocateHatch(MatrixFluidInputHatch.class);
        verifyConcreteDispatch(hatch);
    }

    private static void assertNoShadowedDefaults(Class<?> concreteClass) throws Exception {
        for (Method ifaceMethod : MatrixAssemblyHatch.class.getMethods()) {
            if (!ifaceMethod.isDefault()) continue;
            Class<?> shadowingSuper = findConcreteSuperclassMethodOwner(
                concreteClass.getSuperclass(),
                ifaceMethod.getName(),
                methodDescriptor(ifaceMethod));
            if (shadowingSuper != null) {
                Method resolved = concreteClass
                    .getDeclaredMethod(ifaceMethod.getName(), ifaceMethod.getParameterTypes());
                assertEquals(
                    concreteClass.getSimpleName() + " must explicitly override "
                        + ifaceMethod.getName()
                        + " so "
                        + shadowingSuper.getSimpleName()
                        + " does not shadow MatrixAssemblyHatch default",
                    concreteClass,
                    resolved.getDeclaringClass());
            }
        }
    }

    private static void assertExplicitlyDeclared(Class<?> clazz, String name, Class<?>... params) throws Exception {
        Method m = clazz.getDeclaredMethod(name, params);
        assertEquals(clazz, m.getDeclaringClass());
    }

    private static String methodDescriptor(Method method) {
        StringBuilder sb = new StringBuilder("(");
        for (Class<?> param : method.getParameterTypes()) {
            sb.append(typeDescriptor(param));
        }
        return sb.append(')')
            .append(typeDescriptor(method.getReturnType()))
            .toString();
    }

    private static String typeDescriptor(Class<?> type) {
        if (type == void.class) return "V";
        if (type == boolean.class) return "Z";
        if (type == byte.class) return "B";
        if (type == char.class) return "C";
        if (type == short.class) return "S";
        if (type == int.class) return "I";
        if (type == long.class) return "J";
        if (type == float.class) return "F";
        if (type == double.class) return "D";
        if (type.isArray()) return type.getName()
            .replace('.', '/');
        return "L" + type.getName()
            .replace('.', '/') + ";";
    }

    /**
     * Reads superclass method tables directly from `.class` bytecode instead of calling {@link Class#getDeclaredMethod}
     * so optional compile-only interfaces on GT5U {@code MetaTileEntity} (e.g. WAILA) never trigger
     * {@link NoClassDefFoundError}, and works across all JVM classfile versions without ASM version limits.
     */
    private static Class<?> findConcreteSuperclassMethodOwner(Class<?> superClass, String name, String descriptor)
        throws Exception {
        for (Class<?> c = superClass; c != null && c != Object.class; c = c.getSuperclass()) {
            String resource = c.getName()
                .replace('.', '/') + ".class";
            try (InputStream raw = c.getClassLoader()
                .getResourceAsStream(resource)) {
                if (raw == null) continue;
                if (classFileDeclaresConcreteMethod(new DataInputStream(raw), name, descriptor)) {
                    return c;
                }
            }
        }
        return null;
    }

    private static boolean classFileDeclaresConcreteMethod(DataInputStream in, String name, String descriptor)
        throws Exception {
        if (in.readInt() != 0xCAFEBABE) return false;
        in.readUnsignedShort(); // minor
        in.readUnsignedShort(); // major
        int cpCount = in.readUnsignedShort();
        String[] utf8 = new String[cpCount];
        for (int i = 1; i < cpCount; i++) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1:
                    utf8[i] = in.readUTF();
                    break;
                case 3:
                case 4:
                case 9:
                case 10:
                case 11:
                case 12:
                case 17:
                case 18:
                    skipBytesFully(in, 4);
                    break;
                case 5:
                case 6:
                    skipBytesFully(in, 8);
                    i++;
                    break;
                case 7:
                case 8:
                case 16:
                case 19:
                case 20:
                    skipBytesFully(in, 2);
                    break;
                case 15:
                    skipBytesFully(in, 3);
                    break;
                default:
                    throw new IllegalStateException("Unsupported constant pool tag: " + tag);
            }
        }
        skipBytesFully(in, 6); // access_flags, this_class, super_class
        int interfacesCount = in.readUnsignedShort();
        skipBytesFully(in, interfacesCount * 2);
        int fieldsCount = in.readUnsignedShort();
        for (int i = 0; i < fieldsCount; i++) {
            skipBytesFully(in, 6);
            skipAttributes(in);
        }
        int methodsCount = in.readUnsignedShort();
        for (int i = 0; i < methodsCount; i++) {
            int access = in.readUnsignedShort();
            int nameIdx = in.readUnsignedShort();
            int descIdx = in.readUnsignedShort();
            skipAttributes(in);
            // ACC_STATIC = 0x0008, ACC_ABSTRACT = 0x0400
            if ((access & (0x0008 | 0x0400)) == 0 && name.equals(utf8[nameIdx]) && descriptor.equals(utf8[descIdx])) {
                return true;
            }
        }
        return false;
    }

    private static void skipAttributes(DataInputStream in) throws Exception {
        int attrCount = in.readUnsignedShort();
        for (int i = 0; i < attrCount; i++) {
            skipBytesFully(in, 2); // attribute_name_index
            int len = in.readInt();
            skipBytesFully(in, len);
        }
    }

    private static void skipBytesFully(DataInputStream in, int n) throws Exception {
        int remaining = n;
        while (remaining > 0) {
            int skipped = in.skipBytes(remaining);
            if (skipped <= 0) {
                in.readByte();
                remaining--;
            } else {
                remaining -= skipped;
            }
        }
    }

    private static <T extends MatrixAssemblyHatch> T allocateHatch(Class<T> clazz) throws Exception {
        sun.misc.Unsafe unsafe = unsafe();
        @SuppressWarnings("unchecked")
        T instance = (T) unsafe.allocateInstance(clazz);
        BaseMetaTileEntity tile = (BaseMetaTileEntity) unsafe.allocateInstance(BaseMetaTileEntity.class);
        findField(BaseMetaTileEntity.class, "mFacing").set(tile, ForgeDirection.SOUTH);
        findField(clazz, "mBaseMetaTileEntity").set(instance, tile);

        MatrixAssemblyPort port = new MatrixAssemblyPort(instance);
        AENetworkProxy stubProxy = new AENetworkProxy(null, "matrixProxy", null, true);
        findField(MatrixAssemblyPort.class, "proxy").set(port, stubProxy);
        findField(MatrixAssemblyPort.class, "connectionMask").setInt(port, 0x3F);
        findField(clazz, "matrix").set(instance, port);
        return instance;
    }

    private static void verifyConcreteDispatch(MatrixAssemblyHatch hatch) throws Exception {
        MatrixAssemblyPort port = hatch.matrixPort();
        assertNotNull(port);

        // 1. getProxy() must return the port's AENetworkProxy, not MetaTileEntity's null
        AENetworkProxy expectedProxy = port.getProxy();
        assertNotNull(expectedProxy);
        assertSame(expectedProxy, hatch.getProxy());

        // 2. getCableConnectionType(side) must delegate to port.cableType(side), returning SMART on connectable sides
        boolean sawSmart = false;
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            AECableType expected = port.cableType(side);
            assertEquals(expected, hatch.getCableConnectionType(side));
            if (expected == AECableType.SMART) {
                sawSmart = true;
            }
        }
        assertTrue("Expected at least one connectable side with AECableType.SMART", sawSmart);

        // 3. gridChanged() must delegate to port.networkChanged(), setting patternChange=true (not MetaTileEntity
        // no-op)
        Field patternChangeField = findField(MatrixAssemblyPort.class, "patternChange");
        patternChangeField.setBoolean(port, false);
        hatch.gridChanged();
        assertTrue(
            "gridChanged() must propagate through MatrixAssemblyPort.networkChanged()",
            patternChangeField.getBoolean(port));
    }

    private static Field findField(Class<?> owner, String name) throws Exception {
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                // Keep walking
            }
        }
        throw new NoSuchFieldException(owner.getName() + "." + name);
    }

    private static sun.misc.Unsafe unsafe() throws Exception {
        Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        return (sun.misc.Unsafe) f.get(null);
    }
}
