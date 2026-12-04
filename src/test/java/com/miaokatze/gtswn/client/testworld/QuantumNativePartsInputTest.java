// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.testworld;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.atomic.AtomicBoolean;

import net.minecraft.util.MovementInput;

import org.junit.Test;

import com.miaokatze.gtswn.client.testworld.QuantumNativePartsClientCheck.WrenchMovementInput;

public class QuantumNativePartsInputTest {

    @Test
    public void wrenchStageKeepsSneakingWhenPrivateDesktopClearsTheKey() {
        AtomicBoolean wrenchStage = new AtomicBoolean(true);
        MovementInput nativeInput = new MovementInput() {

            @Override
            public void updatePlayerMoveState() {
                sneak = false;
                moveStrafe = 0.25F;
                moveForward = -0.5F;
                jump = true;
            }
        };
        MovementInput fixture = new WrenchMovementInput(nativeInput, wrenchStage::get);

        fixture.updatePlayerMoveState();
        assertTrue(fixture.sneak);
        assertEquals(0.25F, fixture.moveStrafe, 0F);
        assertEquals(-0.5F, fixture.moveForward, 0F);
        assertTrue(fixture.jump);

        wrenchStage.set(false);
        fixture.updatePlayerMoveState();
        assertFalse(fixture.sneak);
    }
}
