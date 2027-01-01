// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.crossmod.mm;

import static org.junit.Assert.*;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import org.junit.Test;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.mixins.mm.PendingBlockMixin;
import com.recursive_pineapple.matter_manipulator.common.building.BlockAnalyzer.IBlockApplyContext;

public class QuantumCopyBindingTest {

    private static NBTTagCompound copyData(int dim, int x, int y, int z, String generation) {
        NBTTagCompound binding = new NBTTagCompound();
        binding.setInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_DIM, dim);
        binding.setInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_X, x);
        binding.setInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Y, y);
        binding.setInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Z, z);
        binding.setString(ItemNetworkQuantumTerminal.NBT_ANCHOR_GENERATION, generation);
        return QuantumCopy.incorporationData(binding);
    }

    @Property(tries = 64)
    void snapshotPreservesTypedCoordinatesAndOmitsEmptyGeneration(@ForAll int dim, @ForAll int x, @ForAll int y,
        @ForAll int z, @ForAll boolean legacy) {
        String generation = legacy ? "" : "origin";
        NBTTagCompound data = copyData(dim, x, y, z, generation);
        assertTrue(QuantumCopy.hasIncorporationBinding(data));
        NBTTagCompound binding = data.getCompoundTag("incorporation");
        assertEquals(dim, binding.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_DIM));
        assertEquals(x, binding.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_X));
        assertEquals(y, binding.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Y));
        assertEquals(z, binding.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Z));
        assertEquals(!legacy, binding.hasKey(ItemNetworkQuantumTerminal.NBT_ANCHOR_GENERATION));
        assertEquals(generation, binding.getString(ItemNetworkQuantumTerminal.NBT_ANCHOR_GENERATION));
    }

    @Test
    public void skippedIncorporationDoesNotCancelConfigurationOrHideTheInventoryFromMM() throws Exception {
        PendingBlockMixin block = new PendingBlockMixin() {};
        block.gtswn$setCopyData(copyData(0, -1, 64, 12, "origin"));
        TileEntity machine = new TileEntity();
        AtomicInteger reads = new AtomicInteger();
        IBlockApplyContext context = (IBlockApplyContext) Proxy.newProxyInstance(
            IBlockApplyContext.class.getClassLoader(),
            new Class<?>[] { IBlockApplyContext.class },
            (proxy, method, args) -> switch (method.getName()) {
            case "getTileEntity" -> {
            reads.incrementAndGet();
            yield machine;
            }
            case "getRealPlayer" -> null;
            default -> throw new AssertionError(method);
            });
        Method preflight = PendingBlockMixin.class.getDeclaredMethod(
            "gtswn$preflightMaterials",
            IBlockApplyContext.class,
            World.class,
            CallbackInfoReturnable.class);
        preflight.setAccessible(true);
        CallbackInfoReturnable<Boolean> callback = new CallbackInfoReturnable<>("apply", true);
        preflight.invoke(block, context, null, callback);
        assertFalse(callback.isCancelled());
        assertEquals("An anchor must not gate the machine's own configuration", 0, reads.get());

        Method restore = PendingBlockMixin.class.getDeclaredMethod("gtswn$restore", IBlockApplyContext.class);
        restore.setAccessible(true);
        assertSame(
            "MM must still receive the machine when incorporation fails",
            machine,
            restore.invoke(block, context));
        assertEquals(1, reads.get());
    }

    @Test
    public void existingPlayerRestoreEntryPointRetainsItsVoidBinarySignature() throws Exception {
        assertSame(
            Void.TYPE,
            QuantumCopy.class.getMethod("restore", TileEntity.class, NBTTagCompound.class, EntityPlayer.class)
                .getReturnType());
    }

    @Test
    public void incorporationRequiresAllFourTypedCoordinatesBeforeItCanBeBilled() {
        assertFalse(QuantumCopy.hasIncorporationBinding(null));
        NBTTagCompound data = new NBTTagCompound(), binding = new NBTTagCompound();
        data.setTag("incorporation", binding);
        String[] coordinates = { ItemNetworkQuantumTerminal.NBT_ANCHOR_DIM, ItemNetworkQuantumTerminal.NBT_ANCHOR_X,
            ItemNetworkQuantumTerminal.NBT_ANCHOR_Y, ItemNetworkQuantumTerminal.NBT_ANCHOR_Z };
        for (String coordinate : coordinates) {
            assertFalse(QuantumCopy.hasIncorporationBinding(data));
            binding.setInteger(coordinate, -13);
        }
        assertTrue(QuantumCopy.hasIncorporationBinding(data));
        binding.setString(ItemNetworkQuantumTerminal.NBT_ANCHOR_DIM, "0");
        assertFalse(QuantumCopy.hasIncorporationBinding(data));
    }

    @Test
    public void nodeBindingDoesNotRequestAnIncorporationAnchor() {
        NBTTagCompound node = new NBTTagCompound();
        node.setBoolean("node", true);
        node.setInteger("dim", 0);
        node.setInteger("x", 0);
        node.setInteger("y", 64);
        node.setInteger("z", 0);
        assertFalse(QuantumCopy.hasIncorporationBinding(node));
        assertFalse(QuantumCopy.needsIncorporation(null, node));
    }
}
