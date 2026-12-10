// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import net.minecraft.world.chunk.IChunkProvider;

import com.miaokatze.miaokatzecore.testlab.base.TestLabWorldProviderBase;

/** Environment settings are local to this provider; shared WorldInfo gamerules are never changed. */
public final class WorldProviderTest extends TestLabWorldProviderBase {

    public WorldProviderTest() {
        setSpawnCoordinates(0, 65, 0);
    }

    @Override
    public IChunkProvider createChunkGenerator() {
        return new TestChunkProvider(worldObj);
    }

    @Override
    public String getDimensionName() {
        return "GTSWN-TEST";
    }

    @Override
    public String getSaveFolder() {
        return dimensionId == TestDimension.dimId() ? "GTSWN-TEST" : auxiliarySaveFolder(dimensionId);
    }

    static String auxiliarySaveFolder(int id) {
        return "GTSWN-TEST-reload-" + id;
    }
}
