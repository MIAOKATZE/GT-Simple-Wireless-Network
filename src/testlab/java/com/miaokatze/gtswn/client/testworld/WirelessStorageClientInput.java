// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.testworld;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;

import net.minecraft.client.Minecraft;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraftforge.common.MinecraftForge;

import org.lwjgl.input.Keyboard;

import com.miaokatze.gtswn.client.QuantumIncorporationClientHandler;
import com.miaokatze.gtswn.common.testworld.WirelessStorageClientRoute.Step;

import cpw.mods.fml.relauncher.ReflectionHelper;

/** Private client input. The original SDL buffer is restored before returning to the game loop. */
final class WirelessStorageClientInput {

    private WirelessStorageClientInput() {}

    static boolean aim(Minecraft mc, Step step) {
        Vec3 eye = mc.thePlayer.getPosition(1);
        double dx = step.x() + .5 + step.face().offsetX * .5 - eye.xCoord;
        double dy = step.y() + .5 + step.face().offsetY * .5 - eye.yCoord;
        double dz = step.z() + .5 + step.face().offsetZ * .5 - eye.zCoord;
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90);
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        mc.thePlayer.rotationYaw = mc.thePlayer.prevRotationYaw = yaw;
        mc.thePlayer.rotationPitch = mc.thePlayer.prevRotationPitch = pitch;
        MovingObjectPosition hit = mc.objectMouseOver;
        return hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
            && hit.blockX == step.x()
            && hit.blockY == step.y()
            && hit.blockZ == step.z()
            && hit.sideHit == step.face()
                .ordinal();
    }

    static void click(Minecraft mc, boolean alt, boolean rightAlt, boolean duplicate) throws Exception {
        Method click = ReflectionHelper
            .findMethod(Minecraft.class, mc, new String[] { "func_147121_ag", "rightClickMouse" });
        if (!alt) {
            click.invoke(mc);
            return;
        }
        Field pressed = Class.forName("org.lwjglx.input.Keyboard")
            .getField("sdlKeyPressedArray");
        Method scan = Class.forName("org.lwjglx.input.KeyCodes")
            .getMethod("lwjglToSdlScancode", int.class);
        int code = (Integer) scan.invoke(null, rightAlt ? Keyboard.KEY_RMENU : Keyboard.KEY_LMENU);
        ByteBuffer original = (ByteBuffer) pressed.get(null);
        if (original == null || code <= 0 || code >= original.limit())
            throw new IllegalStateException("SDL Alt mapping");
        ByteBuffer test = ByteBuffer.allocate(original.limit());
        ByteBuffer copy = original.duplicate();
        copy.position(0);
        test.put(copy)
            .position(0);
        test.put(code, (byte) 1);
        try {
            pressed.set(null, test);
            if (!QuantumIncorporationClientHandler.isAltDown()) throw new IllegalStateException("Alt not held");
            if (duplicate) {
                MouseEvent mouse = new MouseEvent();
                Field button = MouseEvent.class.getField("button");
                Field down = MouseEvent.class.getField("buttonstate");
                button.setAccessible(true);
                down.setAccessible(true);
                button.setInt(mouse, 1);
                down.setBoolean(mouse, true);
                if (!MinecraftForge.EVENT_BUS.post(mouse)) throw new IllegalStateException("Unclaimed Alt mouse press");
            }
            // Run the actual Minecraft use path (including RIGHT_CLICK_BLOCK); repeat the callback for the first face.
            click.invoke(mc);
        } finally {
            pressed.set(null, original);
        }
    }
}
