// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.falsepattern.chunk.api;

/**
 * Minimal pure-Java test stub for GT5u's optional chunkapi transitive reference in {@code gregtech.GTMod} bytecode
 * verification when constructing {@link gregtech.api.util.GTRecipe} in headless JUnit/jqwik tests.
 */
public interface DataManager {

    interface PacketDataManager extends DataManager {
    }

    interface BlockPacketDataManager extends DataManager {
    }
}
