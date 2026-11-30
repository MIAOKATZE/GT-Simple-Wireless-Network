// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.util.LinkedHashMap;
import java.util.Map;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.miaokatzecore.api.recipe.RecipeRegistration;

import gregtech.api.util.AssemblyLineUtils;

/** Opt-in cold-start check for the GT index used by existing research data. */
final class MatrixResearchStartupProbe {

    private static final boolean ENABLED = Boolean.getBoolean("gtswn.test.matrixResearchColdStart");
    private static final Map<GTSWNItemList, Integer> indexedAtStartup = new LinkedHashMap<>();
    private static boolean beforeDeferredRegistration;

    private MatrixResearchStartupProbe() {}

    static void capture() {
        if (!ENABLED) return;
        indexedAtStartup.clear();
        beforeDeferredRegistration = !RecipeRegistration.isComplete();
        for (GTSWNItemList output : new GTSWNItemList[] { GTSWNItemList.Matrix_Grouped_Item_Input_ME,
            GTSWNItemList.Matrix_Grouped_Fluid_Input_ME, GTSWNItemList.Matrix_Grouped_Item_Input_Mirror_ME,
            GTSWNItemList.Matrix_Grouped_Fluid_Input_Mirror_ME }) {
            indexedAtStartup.put(
                output,
                AssemblyLineUtils.findALRecipeByOutput(output.get(1))
                    .size());
        }
    }

    static void verify(TestContext ctx) {
        if (!ENABLED) return;
        ctx.check(
            beforeDeferredRegistration && indexedAtStartup.size() == 4,
            "Native matrix research index was queried before the deferred Core recipe queue completed");
        indexedAtStartup.forEach(
            (output, count) -> ctx.check(
                count == 1,
                "Native startup index contains exactly one assembly-line recipe for " + output.name()
                    + "; count="
                    + count));
    }
}
