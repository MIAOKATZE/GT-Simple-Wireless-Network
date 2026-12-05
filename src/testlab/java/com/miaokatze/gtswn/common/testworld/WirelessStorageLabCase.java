// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import cpw.mods.fml.common.Loader;

/** Catalog metadata is available before FML exists, and without resolving optional Ender IO tile classes. */
final class WirelessStorageLabCase implements TestScenario {

    enum Mode {

        NATIVE("storage.wireless_native"),
        PREPARE("storage.wireless_prepare"),
        REOPEN("storage.wireless_reopen"),
        CLIENT("storage.wireless_client");

        final String id;

        Mode(String id) {
            this.id = id;
        }
    }

    private final Mode mode;
    private TestScenario running;

    WirelessStorageLabCase(Mode mode) {
        this.mode = mode;
    }

    @Override
    public String id() {
        return mode.id;
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public boolean preserveFixturesBeforeRun() {
        return mode == Mode.REOPEN;
    }

    @Override
    public int timeoutTicks() {
        return mode == Mode.CLIENT ? 7200 : 850;
    }

    @Override
    public void start(TestContext ctx) throws Exception {
        if (!Loader.isModLoaded("EnderIO")) {
            ctx.skip("This four-device fixture requires Ender IO");
            return;
        }
        running = EnderIoCases.create(mode);
        running.start(ctx);
    }

    @Override
    public void tick(TestContext ctx) throws Exception {
        running.tick(ctx);
    }

    @Override
    public void cleanup(TestContext ctx) throws Exception {
        if (running == null) return;
        try {
            running.cleanup(ctx);
        } finally {
            running = null;
        }
    }

    private static final class EnderIoCases {

        static TestScenario create(Mode mode) {
            return switch (mode) {
                case NATIVE -> new WirelessStorageScenario();
                case PREPARE -> new WirelessStorageReload(false);
                case REOPEN -> new WirelessStorageReload(true);
                case CLIENT -> new WirelessStorageClientFixture();
            };
        }
    }
}
