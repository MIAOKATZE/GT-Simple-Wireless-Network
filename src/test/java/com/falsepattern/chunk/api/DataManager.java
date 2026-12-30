// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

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
