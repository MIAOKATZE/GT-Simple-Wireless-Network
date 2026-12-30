// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.engineering;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.lwjgl.input.Keyboard;

import com.miaokatze.miaokatzecore.client.camera.CameraControl;
import com.miaokatze.miaokatzecore.client.camera.CameraSettings;
import com.miaokatze.miaokatzecore.client.camera.WorldCameras;

public class EngineeringInputPolicyTest {

    @Test
    public void dashboardRemainsVisibleOnFocusLossButOnlyItsFocusedHostAcceptsInput() {
        boolean direct = EngineeringInputPolicy.dashboardHostVisible(true, false, true, false, true);
        assertTrue(direct);
        assertFalse(EngineeringInputPolicy.dashboardInputAllowed(direct, false, true, false));
        assertTrue(EngineeringInputPolicy.dashboardInputAllowed(direct, true, true, false));
        boolean factory = EngineeringInputPolicy.dashboardHostVisible(true, false, false, true, false);
        assertTrue(factory);
        assertFalse(EngineeringInputPolicy.dashboardInputAllowed(factory, false, false, true));
        assertFalse(EngineeringInputPolicy.dashboardInputAllowed(factory, true, false, false));
        assertTrue(EngineeringInputPolicy.dashboardInputAllowed(factory, true, false, true));
        assertFalse(EngineeringInputPolicy.dashboardHostVisible(true, true, true, false, true));
        assertFalse(EngineeringInputPolicy.dashboardHostVisible(false, false, true, false, true));
        assertFalse(EngineeringInputPolicy.dashboardHostVisible(true, false, false, true, true));
    }

    @Test
    public void dashboardEntryKeepsFactoryWheelAndReservedKeysUnambiguous() {
        assertTrue(
            EngineeringInputPolicy.dashboardBinding(Keyboard.KEY_G, Keyboard.KEY_G, Keyboard.KEY_F12, Keyboard.KEY_C));
        assertFalse(
            EngineeringInputPolicy
                .dashboardBinding(Keyboard.KEY_NONE, Keyboard.KEY_NONE, Keyboard.KEY_F12, Keyboard.KEY_C));
        assertFalse(
            EngineeringInputPolicy
                .dashboardBinding(Keyboard.KEY_F12, Keyboard.KEY_F12, Keyboard.KEY_F12, Keyboard.KEY_C));
        assertFalse(
            EngineeringInputPolicy.dashboardBinding(Keyboard.KEY_C, Keyboard.KEY_C, Keyboard.KEY_F12, Keyboard.KEY_C));
        assertFalse(
            EngineeringInputPolicy
                .dashboardBinding(Keyboard.KEY_ESCAPE, Keyboard.KEY_ESCAPE, Keyboard.KEY_F12, Keyboard.KEY_C));
        assertFalse(
            EngineeringInputPolicy
                .dashboardBinding(Keyboard.KEY_F1, Keyboard.KEY_F1, Keyboard.KEY_F12, Keyboard.KEY_C));
        assertFalse(EngineeringInputPolicy.dashboardBinding(-99, -99, Keyboard.KEY_F12, Keyboard.KEY_C));
    }

    @Test
    public void hiddenHudHasNoCameraWidgetsWhileWorldNavigationRemainsEnabled() {
        CameraSettings.Hud hidden = EngineeringInputPolicy.hud(true, 1, false, true);
        assertFalse(hidden.panelVisible());
        assertFalse(hidden.sliceBarVisible());
        assertTrue(EngineeringInputPolicy.worldNavigation(true, false, true, false));
        assertTrue(
            EngineeringInputPolicy.navigation(false, 1, 1, false)
                .pan());
        assertTrue(
            EngineeringInputPolicy.navigation(false, 1, 1, false)
                .yaw());
        assertTrue(
            EngineeringInputPolicy.hud(true, 1, false, false)
                .panelVisible());
        assertTrue(
            EngineeringInputPolicy.hud(true, 1, false, false)
                .sliceBarVisible());
    }

    @Test
    public void f1TemporarilyReleasesAnOpenDashboardWithoutClosingIt() {
        boolean dashboardOpen = true;
        boolean visible = EngineeringInputPolicy.overlayVisible(dashboardOpen, false);
        assertTrue(visible);
        assertFalse(EngineeringInputPolicy.worldNavigation(true, false, true, visible));
        visible = EngineeringInputPolicy.overlayVisible(dashboardOpen, true);
        assertFalse(visible);
        assertTrue(EngineeringInputPolicy.worldNavigation(true, false, true, visible));
        assertTrue(EngineeringInputPolicy.playerMovement(true, visible));
        CameraSettings.Navigation navigation = EngineeringInputPolicy.navigation(false, 1, 1, visible);
        assertTrue(navigation.pan());
        assertTrue(navigation.yaw());
        assertTrue(navigation.pitch());
        assertTrue(navigation.zoom());
        assertTrue(navigation.reset());
        assertTrue(EngineeringInputPolicy.pointerControl(CameraControl.ZOOM, false, false, false, visible));
        visible = EngineeringInputPolicy.overlayVisible(dashboardOpen, false);
        assertTrue(visible);
        assertFalse(EngineeringInputPolicy.worldNavigation(true, false, true, visible));
        assertFalse(
            EngineeringInputPolicy.navigation(false, 1, 1, visible)
                .pan());
    }

    @Test
    public void desktopOwnsMovementAndCameraInputRegardlessOfPointerOrFollowing() {
        assertFalse(EngineeringInputPolicy.worldNavigation(true, false, true, true));
        assertTrue(EngineeringInputPolicy.worldNavigation(true, false, true, false));
        for (boolean following : new boolean[] { false, true }) {
            assertFalse(EngineeringInputPolicy.playerMovement(following, true));
            assertEquals(WorldCameras.MovementPolicy.ALL, EngineeringInputPolicy.movement(following, true));
            for (boolean captured : new boolean[] { false, true }) for (boolean overHud : new boolean[] { false, true })
                for (CameraControl control : CameraControl.values())
                    assertFalse(EngineeringInputPolicy.pointerControl(control, following, captured, overHud, true));
        }
        assertTrue(EngineeringInputPolicy.playerMovement(true, false));
        assertEquals(WorldCameras.MovementPolicy.NONE, EngineeringInputPolicy.movement(true, false));
        assertEquals(WorldCameras.MovementPolicy.ALL, EngineeringInputPolicy.movement(false, false));
    }

    @Test
    public void pageSpecificSettingsDisableDesktopWorldControlsAndRestoreWorldSettings() {
        CameraSettings.Navigation desktop = EngineeringInputPolicy.navigation(false, 2, .5, true);
        assertFalse(desktop.pan());
        assertFalse(desktop.yaw());
        assertFalse(desktop.pitch());
        assertFalse(desktop.zoom());
        assertFalse(desktop.reset());
        CameraSettings.Hud hud = EngineeringInputPolicy.hud(true, 1, true);
        assertFalse(hud.panelVisible());
        assertFalse(hud.sliceBarVisible());
        CameraSettings.Navigation world = EngineeringInputPolicy.navigation(false, 2, .5, false);
        assertTrue(world.pan());
        assertTrue(world.yaw());
        assertTrue(world.pitch());
        assertTrue(world.zoom());
        assertTrue(world.reset());
        assertTrue(
            EngineeringInputPolicy.hud(true, 1, false)
                .panelVisible());
        assertTrue(
            EngineeringInputPolicy.hud(false, 1, false)
                .sliceBarVisible());
    }

    @Test
    public void normalWheelUsesCoreDirectZoomAndExistingDragButtons() {
        CameraSettings.Navigation navigation = EngineeringInputPolicy.navigation(false);
        assertEquals(CameraSettings.Navigation.WheelZoom.DIRECT, navigation.wheelZoom());
        assertEquals(CameraSettings.Navigation.WheelDeltaUnit.AUTO, navigation.wheelDeltaUnit());
        assertTrue(navigation.zoom());
        assertEquals(.4, navigation.minScale(), 1e-12);
        assertEquals(128, navigation.maxScale(), 1e-12);
        assertEquals(1, navigation.rotateButton());
        assertEquals(0, navigation.rotateKey());
        assertEquals(2, navigation.panButton());
        assertTrue(navigation.pan());
        assertFalse(
            EngineeringInputPolicy.navigation(true)
                .pan());
    }

    @Test
    public void xrayBarRemainsAvailableWhenTheCombinedCameraPanelCloses() {
        CameraSettings.Hud compact = EngineeringInputPolicy.hud(false, 1);
        assertFalse(compact.panelVisible());
        assertTrue(compact.sliceBarVisible());
        CameraSettings.Hud combined = EngineeringInputPolicy.hud(true, 1);
        assertTrue(combined.panelVisible());
        assertTrue(combined.sliceBarVisible());
        WorkbenchLayout layout = new WorkbenchLayout(640, 400, true, true, true, false);
        assertTrue(compact.panelX() >= layout.sidebar.x + layout.sidebar.w);
        assertTrue(compact.panelX() + 72 <= layout.rail.x);
        assertTrue(compact.panelY() + 220 <= 400);
    }

    @Test
    public void sensitivityUsesCoreNavigationWithSafeFallbacks() {
        CameraSettings.Navigation navigation = EngineeringInputPolicy.navigation(false, 2, .5);
        assertEquals(.7, navigation.rotationDegreesPerPixel(), 1e-12);
        assertEquals(.5, navigation.wheelSensitivity(), 1e-12);
        CameraSettings.Navigation invalid = EngineeringInputPolicy.navigation(false, Double.NaN, -1);
        assertEquals(.35, invalid.rotationDegreesPerPixel(), 1e-12);
        assertEquals(1, invalid.wheelSensitivity(), 1e-12);
    }

    @Test
    public void realGuiAndLostFocusOwnInputUntilWorldContextReturns() {
        assertTrue(EngineeringInputPolicy.worldInput(true, false, true));
        assertFalse(EngineeringInputPolicy.worldInput(true, true, true));
        assertFalse(EngineeringInputPolicy.worldInput(true, false, false));
        assertFalse(EngineeringInputPolicy.worldInput(false, false, true));
    }

    @Test
    public void hudBlocksNewMouseNavigationButCannotInterruptCapturedDrag() {
        for (CameraControl control : new CameraControl[] { CameraControl.PAN, CameraControl.YAW, CameraControl.PITCH,
            CameraControl.ZOOM }) {
            assertFalse(EngineeringInputPolicy.pointerControl(control, false, false, true));
            assertTrue(EngineeringInputPolicy.pointerControl(control, false, true, true));
            assertTrue(EngineeringInputPolicy.pointerControl(control, false, false, false));
        }
        assertTrue(EngineeringInputPolicy.pointerControl(CameraControl.SLICE, false, false, true));
        assertFalse(EngineeringInputPolicy.pointerControl(CameraControl.PAN, true, true, false));
    }

    @Test
    public void keyboardPanIsIndependentOfPointerHoverAndUsesActualZoom() {
        // A HUD consumes its mouse wheel; it does not change the keyboard world-input predicate.
        assertFalse(EngineeringInputPolicy.pointerControl(CameraControl.PAN, false, false, true));
        assertTrue(EngineeringInputPolicy.worldInput(true, false, true));
        double[] close = EngineeringMotion.delta(45, 2, 1, 1, 0);
        double[] far = EngineeringMotion.delta(45, .5, 1, 1, 0);
        for (int i = 0; i < close.length; i++) assertEquals(close[i] * 4, far[i], 1e-12);
        double[] previousLimit = EngineeringMotion.delta(45, .125, 1, 1, 0);
        double[] expandedLimit = EngineeringMotion.delta(45, .025, 1, 1, 0);
        for (int i = 0; i < previousLimit.length; i++) assertEquals(previousLimit[i] * 5, expandedLimit[i], 1e-12);
    }
}
