// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.engineering;

import static org.junit.Assert.*;

import java.io.File;
import java.lang.reflect.Field;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.miaokatze.gtswn.client.engineering.FactoryDisplayPreferences.Key;
import com.miaokatze.miaokatzecore.api.camera.HeightSlice;

public class FactoryDisplayPreferencesTest {

    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();
    private Field home;
    private Object originalHome;

    @Before
    public void initializeConfigDirectory() throws Exception {
        home = cpw.mods.fml.relauncher.FMLInjectionData.class.getDeclaredField("minecraftHome");
        home.setAccessible(true);
        originalHome = home.get(null);
        home.set(null, temporary.getRoot());
    }

    @After
    public void restoreConfigDirectory() throws Exception {
        home.set(null, originalHome);
    }

    @Test
    public void dashboardRefreshDefaultsOnAndRespectsExplicitOptOut() {
        String key = "wall_" + FactoryDisplayPreferences.currentSliceProfile() + "_offline";
        String original = FactoryDisplayPreferences.text(key);
        try {
            FactoryDisplayPreferences.text(key, "");
            assertTrue(DashboardClient.offline());
            FactoryDisplayPreferences.text(key, "0");
            assertFalse(DashboardClient.offline());
            FactoryDisplayPreferences.text(key, "1");
            assertTrue(DashboardClient.offline());
        } finally {
            FactoryDisplayPreferences.text(key, original);
        }
    }

    @Test
    public void displayValuesAndProfileSlicesRoundTripWithoutWorldSamples() {
        File file = new File(temporary.getRoot(), "display.cfg");
        FactoryDisplayPreferences.Store first = new FactoryDisplayPreferences.Store(file);
        assertFalse(file.exists());
        assertEquals(1, first.number(Key.AUTOMATIC_TERRAIN), 0);
        first.put(Key.AUTOMATIC_TERRAIN, 0);
        first.put(Key.SELECTED_SLOT, 5);
        first.put(Key.PAGE, 3);
        first.put(Key.SETTINGS_PAGE, 2);
        first.put(Key.FACTORY_THEME, 3);
        first.put(Key.RAIL, 0);
        first.put(Key.GRID, 2);
        first.put(Key.NODE_5, 1);
        first.put(Key.MACHINE_FILTER, 6);
        first.put(Key.YAW, 71.5);
        first.put(Key.ZOOM, .025);
        first.put(Key.DASHBOARD_PRESET, 2);
        first.put(Key.DASHBOARD_CARDS, 11);
        first.put(Key.DASHBOARD_REVERSE, 1);
        String profile = FactoryDisplayPreferences.profile("local:world1", "player1", 0);
        HeightSlice slice = HeightSlice.between(23, 77, 1.5)
            .withFeatheredCaps(true)
            .withLightCompensation(true);
        first.text(profile, FactoryDisplayPreferences.encode(slice));
        first.save();
        assertFalse(first.dirty());
        FactoryDisplayPreferences.Store reloaded = new FactoryDisplayPreferences.Store(file);
        for (Key key : Key.values()) assertEquals(first.number(key), reloaded.number(key), 0);
        assertEquals(slice, FactoryDisplayPreferences.decode(reloaded.text(profile)));
        assertEquals("", reloaded.text(FactoryDisplayPreferences.profile("local:world2", "player1", 0)));
        assertEquals("", reloaded.text(FactoryDisplayPreferences.profile("local:world1", "player2", 0)));
        assertEquals("", reloaded.text(FactoryDisplayPreferences.profile("local:world1", "player1", 1)));
        assertEquals("", reloaded.text(FactoryDisplayPreferences.profile("server:world1", "player1", 0)));
        reloaded.put(Key.ZOOM, .025);
        reloaded.text(profile, reloaded.text(profile));
        assertFalse(reloaded.dirty());
    }

    @Test
    public void factoryThemesSurviveRestartAndOlderPreferencesDefaultToStandard() {
        File file = new File(temporary.getRoot(), "theme.cfg");
        FactoryDisplayPreferences.Store store = new FactoryDisplayPreferences.Store(file);
        assertEquals(0, store.number(Key.FACTORY_THEME), 0);
        for (com.miaokatze.gtswn.client.engineering.desktop.DashboardTheme theme : com.miaokatze.gtswn.client.engineering.desktop.DashboardTheme
            .values()) {
            store.put(Key.FACTORY_THEME, theme.ordinal());
            store.put(Key.SIDEBAR, 1);
            store.save();
            store = new FactoryDisplayPreferences.Store(file);
            assertEquals(theme.ordinal(), store.number(Key.FACTORY_THEME), 0);
            assertEquals(1, store.number(Key.SIDEBAR), 0);
        }
    }

    @Test
    public void wheelModeDefaultsToToggleAndSurvivesRestart() {
        File file = new File(temporary.getRoot(), "wheel.cfg");
        FactoryDisplayPreferences.Store store = new FactoryDisplayPreferences.Store(file);
        assertEquals(0, store.number(Key.WHEEL_MAINTAIN), 0);
        store.put(Key.WHEEL_MAINTAIN, 1);
        store.save();
        store = new FactoryDisplayPreferences.Store(file);
        assertEquals(1, store.number(Key.WHEEL_MAINTAIN), 0);
        store.put(Key.WHEEL_MAINTAIN, 0);
        store.save();
        assertEquals(0, new FactoryDisplayPreferences.Store(file).number(Key.WHEEL_MAINTAIN), 0);
    }

    @Test
    public void continuousCameraChangesCoalesceAndExplicitCloseCanFlushImmediately() {
        File file = new File(temporary.getRoot(), "display.cfg");
        FactoryDisplayPreferences.Store store = new FactoryDisplayPreferences.Store(file);
        store.put(Key.YAW, 50);
        store.saveIfDue(0);
        store.put(Key.YAW, 80);
        store.saveIfDue(500_000_000L);
        assertTrue(store.dirty());
        assertEquals(50, new FactoryDisplayPreferences.Store(file).number(Key.YAW), 0);
        store.saveIfDue(1_000_000_000L);
        assertFalse(store.dirty());
        assertEquals(80, new FactoryDisplayPreferences.Store(file).number(Key.YAW), 0);
        store.put(Key.YAW, 95);
        store.save();
        assertEquals(95, new FactoryDisplayPreferences.Store(file).number(Key.YAW), 0);
    }

    @Test
    public void corruptValuesCannotProduceInvalidCameraOrUiState() {
        assertEquals(45, Key.YAW.sanitize(Double.NaN), 0);
        assertEquals(8, Key.ZOOM.sanitize(1000), 0);
        assertEquals(.025, Key.ZOOM.sanitize(0), 0);
        assertEquals(0, Key.GRID.sanitize(-10), 0);
        assertEquals(3, Key.PAGE.sanitize(99), 0);
        assertEquals(0, Key.FACTORY_THEME.sanitize(Double.NaN), 0);
        assertEquals(3, Key.FACTORY_THEME.sanitize(99), 0);
        assertFalse(
            FactoryDisplayPreferences.decode("1,1,90,20,.25,true,true")
                .enabled());
        assertFalse(
            FactoryDisplayPreferences.decode("1,0,20,0,NaN,true,true")
                .enabled());
        assertFalse(
            FactoryDisplayPreferences.decode("bad data")
                .enabled());
    }

    @Test
    public void disabledXrayRemembersTheWholePolicyAcrossPersistence() {
        FactoryXrayState state = new FactoryXrayState();
        HeightSlice slice = HeightSlice.above(42, .75)
            .withLightCompensation(true);
        state.request(slice);
        state.toggle(80);
        FactoryXrayState restored = new FactoryXrayState();
        restored.restore(
            FactoryDisplayPreferences.decode(FactoryDisplayPreferences.encode(state.requested())),
            FactoryDisplayPreferences.decode(FactoryDisplayPreferences.encode(state.remembered())));
        assertFalse(
            restored.requested()
                .enabled());
        restored.toggle(100);
        assertEquals(slice, restored.requested());
    }
}
