// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import static com.miaokatze.gtswn.common.testworld.MatrixResearchManufactureScenario.require;
import static com.miaokatze.gtswn.common.testworld.MatrixResearchManufactureScenario.sameItem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.ItemStack;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.miaokatzecore.api.recipe.RecipeRegistration;

import gregtech.api.util.AssemblyLineUtils;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTRecipe.RecipeAssemblyLine;

/** Opt-in cold-start check for the GT index used by existing research data. */
final class MatrixResearchStartupProbe {

    private static final boolean ENABLED = Boolean.getBoolean("gtswn.test.matrixResearchColdStart");
    private static final Map<GTSWNItemList, StartupEntry> entries = new LinkedHashMap<>();
    private static boolean beforeDeferredRegistration;
    private static boolean tstLoaded;
    private static String tstFailure;

    private static final class StartupEntry {

        private final ItemStack product;
        private final ItemStack research;
        private final List<RecipeAssemblyLine> nativeRecipes = new ArrayList<>();
        private int indexed, sameResearchInputs, tstRecipes;

        StartupEntry(GTSWNItemList product, GTSWNItemList research) {
            this.product = product.get(1);
            this.research = research.get(1);
        }
    }

    private MatrixResearchStartupProbe() {}

    static void capture() {
        if (!ENABLED) return;
        entries.clear();
        beforeDeferredRegistration = !RecipeRegistration.isComplete();
        add(GTSWNItemList.Matrix_Grouped_Item_Input_ME, GTSWNItemList.Quantum_Incorporation_Anchor);
        add(GTSWNItemList.Matrix_Grouped_Fluid_Input_ME, GTSWNItemList.Network_Teleport_Anchor);
        add(GTSWNItemList.Matrix_Grouped_Item_Input_Mirror_ME, GTSWNItemList.Matrix_Grouped_Item_Input_ME);
        add(GTSWNItemList.Matrix_Grouped_Fluid_Input_Mirror_ME, GTSWNItemList.Matrix_Grouped_Fluid_Input_ME);
        for (RecipeAssemblyLine recipe : RecipeAssemblyLine.sAssemblylineRecipes) {
            for (StartupEntry entry : entries.values()) {
                if (recipe.mOutput != null && sameItem(recipe.mOutput, entry.product)) entry.nativeRecipes.add(recipe);
                if (recipe.mResearchItem != null && sameItem(recipe.mResearchItem, entry.research))
                    entry.sameResearchInputs++;
            }
        }
        tstLoaded = MatrixResearchTstFixture.loaded();
        tstFailure = null;
        if (tstLoaded) captureTst();
    }

    private static void add(GTSWNItemList output, GTSWNItemList research) {
        StartupEntry entry = new StartupEntry(output, research);
        entry.indexed = AssemblyLineUtils.findALRecipeByOutput(entry.product)
            .size();
        entries.put(output, entry);
    }

    private static void captureTst() {
        try {
            for (GTRecipe recipe : MatrixResearchTstFixture.recipeMap()
                .getAllRecipes()) {
                if (recipe.mOutputs.length != 1 || recipe.mOutputs[0] == null) continue;
                for (StartupEntry entry : entries.values()) {
                    if (sameItem(recipe.mOutputs[0], entry.product) && recipe.mInputs.length > 0
                        && recipe.mFluidInputs.length == 2) entry.tstRecipes++;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException failure) {
            tstFailure = failure.toString();
        }
    }

    static void verifyRequired(TestContext ctx) {
        require(ctx, ENABLED, "Enable the startup probe with -Dgtswn.test.matrixResearchColdStart=true");
        verify(ctx);
    }

    static void verify(TestContext ctx) {
        if (!ENABLED) return;
        require(
            ctx,
            beforeDeferredRegistration && entries.size() == 4,
            "Native matrix research index was queried before the deferred Core recipe queue completed");
        require(ctx, tstFailure == null, "Optional TST startup map read completed: " + tstFailure);
        entries.forEach((output, entry) -> {
            require(
                ctx,
                entry.indexed == 1 && entry.nativeRecipes.size() == 1 && entry.sameResearchInputs == 1,
                "Exactly one native manufacturer and one scan input resolve before the first Core tick for "
                    + output.name()
                    + "; index="
                    + entry.indexed
                    + "; table="
                    + entry.nativeRecipes.size()
                    + "; scanInputs="
                    + entry.sameResearchInputs);
            RecipeAssemblyLine recipe = entry.nativeRecipes.get(0);
            require(
                ctx,
                recipe.mResearchItem != null && sameItem(recipe.mResearchItem, entry.research)
                    && recipe.mResearchTime > 0
                    && recipe.mResearchVoltage > 0
                    && recipe.getPersistentHash() != 0,
                "The ordinary scan and manufacturing identity are present for " + output.name());
            if (tstLoaded) require(
                ctx,
                entry.tstRecipes > 0,
                "TST's startup-derived manufacturing map contains this matrix output and its two fluids: "
                    + output.name()
                    + "; count="
                    + entry.tstRecipes);
            ctx.event(
                "startup_research",
                output.name() + " hash="
                    + recipe.getPersistentHash()
                    + " researchTicks="
                    + recipe.mResearchTime
                    + " researchEUt="
                    + recipe.mResearchVoltage
                    + " tst="
                    + (tstLoaded ? entry.tstRecipes : "absent"));
        });
    }
}
