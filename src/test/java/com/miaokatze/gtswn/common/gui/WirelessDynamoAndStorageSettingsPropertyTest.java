// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.lifecycle.AfterProperty;
import net.jqwik.api.lifecycle.BeforeProperty;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.miaokatze.gtswn.common.storage.WirelessStorageKind;
import com.miaokatze.gtswn.common.storage.WirelessStorageSettings;
import com.miaokatze.gtswn.recipe.WirelessStorageRecipes;

import appeng.api.config.AccessRestriction;
import appeng.api.implementations.items.IAEItemPowerStorage;
import cpw.mods.fml.relauncher.FMLInjectionData;
import gregtech.GTMod;
import gregtech.api.enums.VoltageIndex;
import gregtech.api.util.GTRecipe;
import gregtech.common.GTProxy;

/**
 * Wave 1 property-based invariants for {@link DynamoSettingsDraft}, {@link WirelessStorageSettings}, and
 * {@link WirelessStorageRecipes#bindInputs} (anchored to 2010837, a39d309, 9d2bdb5, 5925e78, c4d8b74).
 */
public class WirelessDynamoAndStorageSettingsPropertyTest {

    private static final Item ANCHOR_ITEM = new Item();
    private static final Item DECOY_ITEM = new Item();
    private static final Item OUTPUT_ITEM = new Item();
    private static final Item CAP_BANK_ITEM = new Item();
    private static final StubAeCellItem AE_CELL_ITEM = new StubAeCellItem();

    private sun.misc.Unsafe unsafe;
    private Field minecraftHomeField;
    private Object previousMinecraftHome;
    private File tempMinecraftHome;
    private Object featherBase;
    private long featherOffset;
    private Object previousFeather;
    private GTProxy previousGtProxy;
    private boolean gtProxySaved;

    @BeforeProperty
    void setUpHeadlessGtState() throws Exception {
        Field singleton = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        unsafe = (sun.misc.Unsafe) singleton.get(null);
        minecraftHomeField = FMLInjectionData.class.getDeclaredField("minecraftHome");
        minecraftHomeField.setAccessible(true);
        previousMinecraftHome = minecraftHomeField.get(null);
        if (previousMinecraftHome == null) {
            tempMinecraftHome = Files.createTempDirectory("gtswn-prop-mc-home")
                .toFile();
            minecraftHomeField.set(null, tempMinecraftHome);
        }
        Field feather = Items.class.getDeclaredField("feather");
        feather.setAccessible(true);
        featherBase = unsafe.staticFieldBase(feather);
        featherOffset = unsafe.staticFieldOffset(feather);
        previousFeather = feather.get(null);
        if (previousFeather == null) {
            unsafe.putObjectVolatile(featherBase, featherOffset, ANCHOR_ITEM);
        }
        ensureDecoyRegistered();
        previousGtProxy = GTMod.proxy;
        gtProxySaved = true;
        if (previousGtProxy == null) {
            GTMod.proxy = (GTProxy) unsafe.allocateInstance(GTProxy.class);
        }
    }

    @AfterProperty
    void tearDownHeadlessGtState() throws Exception {
        try {
            if (gtProxySaved) {
                GTMod.proxy = previousGtProxy;
                gtProxySaved = false;
            }
            if (unsafe != null && featherBase != null) {
                unsafe.putObjectVolatile(featherBase, featherOffset, previousFeather);
            }
            if (minecraftHomeField != null) {
                minecraftHomeField.set(null, previousMinecraftHome);
            }
        } finally {
            if (tempMinecraftHome != null) {
                deleteRecursively(tempMinecraftHome);
                tempMinecraftHome = null;
            }
        }
    }

    private static final class StubAeCellItem extends Item implements IAEItemPowerStorage {

        @Override
        public double injectAEPower(ItemStack is, double amt) {
            return amt;
        }

        @Override
        public double extractAEPower(ItemStack is, double amt) {
            return 0;
        }

        @Override
        public double getAEMaxPower(ItemStack is) {
            return is.hasTagCompound() ? is.getTagCompound()
                .getDouble("testMax") : 0;
        }

        @Override
        public double getAECurrentPower(ItemStack is) {
            return is.hasTagCompound() ? is.getTagCompound()
                .getDouble("testCurrent") : 0;
        }

        @Override
        public AccessRestriction getPowerFlow(ItemStack is) {
            return AccessRestriction.READ_WRITE;
        }
    }

    @Provide
    Arbitrary<Integer> edgeAndRandomInts() {
        return Arbitraries.oneOf(
            Arbitraries.of(
                Integer.MIN_VALUE,
                -100,
                -1,
                0,
                1,
                VoltageIndex.ULV,
                VoltageIndex.LV,
                VoltageIndex.MAX,
                VoltageIndex.MAX + 1,
                Integer.MAX_VALUE - 1,
                Integer.MAX_VALUE),
            Arbitraries.integers());
    }

    @Provide
    Arbitrary<Integer> positiveAmps() {
        return Arbitraries.oneOf(
            Arbitraries.of(1, 2, 3, 16, 64, 1024, 1243, 1244, 1_000_000, Integer.MAX_VALUE - 1, Integer.MAX_VALUE),
            Arbitraries.integers()
                .between(1, Integer.MAX_VALUE));
    }

    @Provide
    Arbitrary<Double> sliderPositions() {
        return Arbitraries.oneOf(
            Arbitraries.of(
                -1.0,
                -0.0,
                0.0,
                1e-9,
                0.25,
                0.5,
                0.75,
                1.0 - 1e-9,
                1.0,
                1.5,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY),
            Arbitraries.doubles()
                .between(-2.0, 2.0));
    }

    @Provide
    Arbitrary<Double> conversionRates() {
        return Arbitraries.oneOf(
            Arbitraries.of(
                Double.NaN,
                Double.NEGATIVE_INFINITY,
                Double.POSITIVE_INFINITY,
                -1.0,
                -0.001,
                0.0,
                0.5,
                2.0,
                4.0,
                1000.0),
            Arbitraries.doubles()
                .between(-100.0, 1000.0));
    }

    @Provide
    Arbitrary<Double> aePowerValues() {
        return Arbitraries.oneOf(
            Arbitraries.of(
                Double.NaN,
                Double.NEGATIVE_INFINITY,
                Double.POSITIVE_INFINITY,
                -10.0,
                0.0,
                1.0,
                500.5,
                200_000.0,
                1_600_000.0,
                10_000_000.0),
            Arbitraries.doubles()
                .between(-100.0, 2_000_000.0));
    }

    @Property(tries = 200)
    void dynamoSettingsDraftPackUnpackRoundTripsLosslessly(@ForAll("edgeAndRandomInts") int tier,
        @ForAll("edgeAndRandomInts") int amps) {
        long packed = DynamoSettingsDraft.pack(tier, amps);
        assertEquals(tier, DynamoSettingsDraft.tier(packed), "tier must round-trip losslessly");
        assertEquals(amps, DynamoSettingsDraft.amperage(packed), "amperage must round-trip losslessly");

        boolean expectedValid = tier >= VoltageIndex.ULV && tier <= VoltageIndex.MAX && amps >= 1;
        assertEquals(expectedValid, DynamoSettingsDraft.valid(packed), "valid() must match exact tier & amp bounds");
    }

    @Property(tries = 200)
    void dynamoSliderPositionAndAmperageAtAreMonotonicAndBounded(@ForAll("positiveAmps") int ampsA,
        @ForAll("positiveAmps") int ampsB, @ForAll("sliderPositions") double posA,
        @ForAll("sliderPositions") double posB) {
        int loAmp = Math.min(ampsA, ampsB);
        int hiAmp = Math.max(ampsA, ampsB);
        double sliderLo = DynamoSettingsDraft.sliderPosition(loAmp);
        double sliderHi = DynamoSettingsDraft.sliderPosition(hiAmp);
        assertTrue(Double.isFinite(sliderLo) && Double.isFinite(sliderHi), "sliderPosition must be finite");
        assertTrue(sliderLo >= 0.0 && sliderLo <= 1.0, "sliderPosition must lie in [0, 1]");
        assertTrue(sliderHi >= 0.0 && sliderHi <= 1.0, "sliderPosition must lie in [0, 1]");
        assertTrue(sliderLo <= sliderHi, "sliderPosition must be monotonic non-decreasing");

        double loPos = Math.min(posA, posB);
        double hiPos = Math.max(posA, posB);
        int mappedLo = DynamoSettingsDraft.amperageAt(loPos);
        int mappedHi = DynamoSettingsDraft.amperageAt(hiPos);
        assertTrue(mappedLo >= 1 && mappedLo <= Integer.MAX_VALUE, "amperageAt must stay in [1, MAX_VALUE]");
        assertTrue(mappedHi >= 1 && mappedHi <= Integer.MAX_VALUE, "amperageAt must stay in [1, MAX_VALUE]");
        assertTrue(mappedLo <= mappedHi, "amperageAt must be monotonic non-decreasing");

        assertEquals(1, DynamoSettingsDraft.amperageAt(Double.NaN), "NaN slider position must clamp to 1");
        assertEquals(1, DynamoSettingsDraft.amperageAt(0.0));
        assertEquals(Integer.MAX_VALUE, DynamoSettingsDraft.amperageAt(1.0));

        DynamoSettingsDraft draft = new DynamoSettingsDraft(DynamoSettingsDraft.pack(VoltageIndex.LV, loAmp));
        draft.nudgeAmperage(-1);
        assertEquals(loAmp > 1 ? loAmp - 1 : 1, draft.amperage());
        draft.chooseAmperage(hiAmp);
        draft.nudgeAmperage(1);
        assertEquals(hiAmp < Integer.MAX_VALUE ? hiAmp + 1 : Integer.MAX_VALUE, draft.amperage());
    }

    @Property(tries = 200)
    void dynamoSettingsDraftReceivePreservesEditedFieldAndIgnoresInvalidSnapshots(
        @ForAll @IntRange(min = VoltageIndex.ULV, max = VoltageIndex.MAX) int initialTier,
        @ForAll("positiveAmps") int initialAmps,
        @ForAll @IntRange(min = VoltageIndex.ULV, max = VoltageIndex.MAX) int serverTier,
        @ForAll("positiveAmps") int serverAmps,
        @ForAll @IntRange(min = VoltageIndex.ULV, max = VoltageIndex.MAX) int editTierVal,
        @ForAll("positiveAmps") int editAmpsVal, @ForAll boolean editTierField,
        @ForAll @IntRange(min = -10, max = -1) int invalidTier, @ForAll @IntRange(min = -10, max = 0) int invalidAmps) {
        long initial = DynamoSettingsDraft.pack(initialTier, initialAmps);
        DynamoSettingsDraft draft = new DynamoSettingsDraft(initial);
        assertFalse(draft.ready());

        // Invalid server snapshot must be completely ignored.
        draft.receive(DynamoSettingsDraft.pack(invalidTier, initialAmps));
        draft.receive(DynamoSettingsDraft.pack(initialTier, invalidAmps));
        assertFalse(draft.ready());
        assertEquals(initial, draft.value());

        if (editTierField) {
            draft.chooseTier(editTierVal);
        } else {
            draft.chooseAmperage(editAmpsVal);
        }
        draft.receive(DynamoSettingsDraft.pack(serverTier, serverAmps));
        assertTrue(draft.ready());

        int expectedTier = editTierField && editTierVal != initialTier ? editTierVal : serverTier;
        int expectedAmps = !editTierField && editAmpsVal != initialAmps ? editAmpsVal : serverAmps;
        assertEquals(DynamoSettingsDraft.pack(expectedTier, expectedAmps), draft.value());
    }

    @Property(tries = 200)
    void wirelessStorageSettingsValidRejectsInvalidBoundsAndDispatchesIntervalTicks(
        @ForAll @IntRange(min = -5, max = 200) int dynamo, @ForAll @IntRange(min = -5, max = 200) int cell,
        @ForAll @IntRange(min = -5, max = 200) int bank, @ForAll @IntRange(min = -5, max = 200) int vibrant,
        @ForAll @IntRange(min = -5, max = 200) int denseCell, @ForAll @IntRange(min = -5, max = 200) int node,
        @ForAll("conversionRates") double aePerEu, @ForAll("conversionRates") double rfPerEu) {
        WirelessStorageSettings settings = new WirelessStorageSettings(
            dynamo,
            cell,
            bank,
            vibrant,
            denseCell,
            aePerEu,
            rfPerEu,
            node);

        boolean expectedValid = dynamo > 0 && cell > 0
            && bank > 0
            && vibrant > 0
            && denseCell > 0
            && node >= 0
            && Double.isFinite(aePerEu)
            && aePerEu >= 0
            && Double.isFinite(rfPerEu)
            && rfPerEu >= 0;
        assertEquals(expectedValid, settings.valid(), "valid() must reject any non-positive/NaN/infinite bound");
        assertEquals(cell, settings.intervalTicks(WirelessStorageKind.ENERGY_CELL));
        assertEquals(denseCell, settings.intervalTicks(WirelessStorageKind.DENSE_ENERGY_CELL));
        assertEquals(bank, settings.intervalTicks(WirelessStorageKind.CAPACITOR_BANK));
        assertEquals(vibrant, settings.intervalTicks(WirelessStorageKind.VIBRANT_CAPACITOR_BANK));
    }

    @Property(tries = 200)
    void wirelessStorageRecipesBindInputsConsumesExactAnchorsAndPreservesCharge(
        @ForAll @IntRange(min = 1, max = 64) int anchorCount, @ForAll boolean renameAnchor,
        @ForAll WirelessStorageKind kind, @ForAll("aePowerValues") double aeStored,
        @ForAll @IntRange(min = 1, max = 2_000_000) int aeMax,
        @ForAll @IntRange(min = -1000, max = 30_000_000) int bankRf, @ForAll boolean occupiedBankSlots) {
        int bankMeta = kind == WirelessStorageKind.VIBRANT_CAPACITOR_BANK ? 3 : 2;
        ItemStack templateAnchor = new ItemStack(ANCHOR_ITEM, anchorCount, 0);
        ItemStack templateSource = kind.isAe() ? new ItemStack(AE_CELL_ITEM, 1, 0)
            : new ItemStack(CAP_BANK_ITEM, 1, bankMeta);
        ItemStack templateOutput = new ItemStack(OUTPUT_ITEM, 1, kind.isAe() ? 0 : bankMeta);
        GTRecipe template = new GTRecipe(
            false,
            new ItemStack[] { templateAnchor, templateSource },
            new ItemStack[] { templateOutput },
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            600,
            30,
            0);

        ItemStack suppliedAnchor = new ItemStack(ANCHOR_ITEM, anchorCount, 0);
        if (renameAnchor) {
            suppliedAnchor.setStackDisplayName("Renamed Anchor");
        }
        ItemStack suppliedSource = kind.isAe() ? aeSource(aeStored, aeMax)
            : bankSource(bankMeta, bankRf, occupiedBankSlots);

        // Missing anchor or missing source must return null.
        assertNull(WirelessStorageRecipes.bindInputs(template, new ItemStack[] { suppliedSource }, kind));
        assertNull(WirelessStorageRecipes.bindInputs(template, new ItemStack[] { suppliedAnchor }, kind));

        if (!kind.isAe() && !occupiedBankSlots && !enderIoPresent()) {
            // EnderIO is an optional compileOnly dependency absent from pure-Java JUnit classpath.
            return;
        }
        ItemStack[] inputs = new ItemStack[] { new ItemStack(DECOY_ITEM, 3), suppliedAnchor, suppliedSource };
        GTRecipe bound = WirelessStorageRecipes.bindInputs(template, inputs, kind);

        if (!kind.isAe() && occupiedBankSlots) {
            assertNull(bound, "capacitor bank with occupied charge slots must be rejected");
            return;
        }
        assertNotNull(bound, "valid anchor + source must bind recipe");
        assertFalse(bound.mCanBeBuffered, "bound storage recipe must never be buffered");
        assertTrue(bound.isNBTSensitive, "bound storage recipe must be NBT-sensitive");
        assertEquals(anchorCount, bound.mInputs[0].stackSize, "bound recipe must consume exact anchor count");
        assertEquals(1, bound.mInputs[1].stackSize, "bound recipe must consume exactly 1 source storage");

        ItemStack out = bound.mOutputs[0];
        if (kind.isAe()) {
            double clamped = Math.min(aeMax, aeStored);
            if (Double.isFinite(clamped) && clamped > 0) {
                assertNotNull(out.getTagCompound(), "positive finite AE charge must be preserved in output NBT");
                assertEquals(
                    clamped,
                    out.getTagCompound()
                        .getDouble("internalCurrentPower"));
                assertEquals(
                    (double) aeMax,
                    out.getTagCompound()
                        .getDouble("internalMaxPower"));
            } else {
                assertNull(out.getTagCompound(), "non-positive or non-finite AE charge must not write charge NBT");
            }
        }
    }

    private static void deleteRecursively(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteRecursively(child);
        }
        file.delete();
    }

    private static synchronized void ensureDecoyRegistered() throws Exception {
        if (Item.getIdFromItem(DECOY_ITEM) >= 0) return;
        Method addObjectRaw = Item.itemRegistry.getClass()
            .getDeclaredMethod("addObjectRaw", int.class, String.class, Object.class);
        addObjectRaw.setAccessible(true);
        addObjectRaw.invoke(Item.itemRegistry, 31240, "gtswn_storage_prop_test:decoy", DECOY_ITEM);
    }

    private static boolean enderIoPresent() {
        try {
            Class.forName("crazypants.enderio.machine.capbank.CapBankType");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static ItemStack aeSource(double stored, double max) {
        ItemStack stack = new ItemStack(AE_CELL_ITEM, 1, 0);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setDouble("testCurrent", stored);
        tag.setDouble("testMax", max);
        stack.setTagCompound(tag);
        return stack;
    }

    private static ItemStack bankSource(int meta, int storedRf, boolean occupiedSlots) {
        ItemStack stack = new ItemStack(CAP_BANK_ITEM, 1, meta);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("storedEnergyRF", storedRf);
        if (occupiedSlots) {
            NBTTagList items = new NBTTagList();
            NBTTagCompound slot = new NBTTagCompound();
            new ItemStack(DECOY_ITEM, 1).writeToNBT(slot);
            items.appendTag(slot);
            tag.setTag("Items", items);
        }
        stack.setTagCompound(tag);
        return stack;
    }
}
