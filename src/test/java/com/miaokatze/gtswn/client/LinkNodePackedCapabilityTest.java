// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import org.junit.Test;

import com.miaokatze.miaokatzecore.client.render.PackedVertexStream;

public class LinkNodePackedCapabilityTest {

    @Test
    public void handlerDirectlyUsesNativePackedVertexStreamWithoutReflectionBridge() throws Exception {
        Class<?> handler = LinkNodeVisualHandler.class;
        Field packedField = handler.getDeclaredField("packed");
        assertEquals(PackedVertexStream.class, packedField.getType());

        for (Field field : handler.getDeclaredFields()) {
            assertFalse(
                "Legacy reflection fallback field should be removed",
                "packedUnavailable".equals(field.getName()));
        }
        for (Method method : handler.getDeclaredMethods()) {
            assertFalse("Legacy reflection probe method should be removed", "preparePacked".equals(method.getName()));
        }
        for (Class<?> nested : handler.getDeclaredClasses()) {
            assertFalse("Legacy reflective Packed bridge should be removed", "Packed".equals(nested.getSimpleName()));
        }

        assertNotNull(handler.getDeclaredMethod("packedRelief"));
    }
}
