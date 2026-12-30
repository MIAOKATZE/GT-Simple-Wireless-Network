// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins;

import static org.junit.Assert.*;

import java.io.InputStream;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.lib.Type;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.LocalVariableNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;
import org.spongepowered.asm.lib.tree.VarInsnNode;

/** Reads each selected release's real dependency bytes; this does not claim live Mixin application. */
public class GtnhDependencyBytecodeContractTest {

    @Test
    public void coverLegacyGuiBridgeAndModernFactoryContractsStillExist() throws Exception {
        ClassNode cover = read("gregtech/common/covers/Cover");
        method(cover, "<init>", "(Lgregtech/api/covers/CoverContext;Lgregtech/api/interfaces/ITexture;)V");
        method(
            cover,
            "createWindow",
            "(Lgregtech/api/gui/modularui/CoverUIBuildContext;)Lcom/gtnewhorizons/modularui/api/screen/ModularWindow;");
        method(
            cover,
            "createCoverContainer",
            "(Lnet/minecraft/entity/player/EntityPlayer;)Lcom/gtnewhorizons/modularui/common/internal/wrapper/ModularUIContainer;");
        method(
            cover,
            "createCoverWindow",
            "(Lnet/minecraft/entity/player/EntityPlayer;)Lcom/gtnewhorizons/modularui/api/screen/ModularWindow;");
        method(
            cover,
            "buildUI",
            "(Lgregtech/api/modularui2/CoverGuiData;Lcom/cleanroommc/modularui/value/sync/PanelSyncManager;Lcom/cleanroommc/modularui/screen/UISettings;)Lcom/cleanroommc/modularui/screen/ModularPanel;");
    }

    @Test
    public void coverClipboardRedirectsHaveExactlyOneActualInvocation() throws Exception {
        ClassNode tool = read("gregtech/common/items/behaviors/BehaviourCoverTool");
        assertEquals(
            1,
            calls(
                tool,
                "saveCoverToNBT",
                "gregtech/common/covers/Cover",
                "writeToNBT",
                "(Lnet/minecraft/nbt/NBTTagCompound;)Lnet/minecraft/nbt/NBTTagCompound;"));
        assertEquals(
            1,
            calls(
                tool,
                "onItemUseFirst",
                "gregtech/api/interfaces/tileentity/ICoverable",
                "updateAttachedCover",
                "(ILnet/minecraftforge/common/util/ForgeDirection;Lnet/minecraft/nbt/NBTTagCompound;)V"));
    }

    @Test
    public void monitoringTickGroupHasOneDispatchAndEnergyHooksExist() throws Exception {
        ClassNode base = read("gregtech/api/metatileentity/BaseMetaTileEntity");
        String descriptor = "(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;J)V";
        assertEquals(
            1,
            calls(
                base,
                "doPostTick",
                "gregtech/api/interfaces/metatileentity/IMetaTileEntity",
                "onPostTick",
                descriptor)
                + calls(base, "doPostTick", "gregtech/api/metatileentity/MetaTileEntity", "onPostTick", descriptor));
        method(read("gregtech/api/metatileentity/MetaTileEntity"), "setEUVar", "(J)V");
        method(
            read("gregtech/common/misc/WirelessNetworkManager"),
            "addEUToGlobalEnergyMap",
            "(Ljava/util/UUID;Ljava/math/BigInteger;)Z");
    }

    @Test
    public void dynamoCapacityAndBothDeliveryHooksAreSeparatedByTheNativeOverloadGate() throws Exception {
        String path = "gregtech/api/metatileentity/implementations/";
        ClassNode controller = read(path + "MTEMultiBlockBase");
        assertEquals(1, calls(controller, "addDynamoToMachineList", path + "MTEHatchDynamo", "maxAmperesOut", "()J"));
        MethodNode output = method(controller, "addEnergyOutputMultipleDynamos", "(JZ)Z");
        int totalSlot = -1;
        for (LocalVariableNode local : output.localVariables) {
            if ("totalOutput".equals(local.name) && "J".equals(local.desc)) totalSlot = local.index;
        }
        assertTrue(totalSlot >= 0);

        int capacityReads = 0, nativeTotals = 0, deliveries = 0, packetCounts = 0, nativeWrites = 0;
        boolean passedGate = false;
        for (AbstractInsnNode instruction : output.instructions.toArray()) {
            if (instruction instanceof VarInsnNode var && var.getOpcode() == Opcodes.LLOAD && var.var == totalSlot) {
                assertFalse(passedGate);
                nativeTotals++;
            }
            if (!(instruction instanceof MethodInsnNode call)) continue;
            if (call.owner.equals(controller.name) && call.name.equals("explodeMultiblock")) {
                assertFalse(passedGate);
                passedGate = true;
            } else if (!passedGate && call.name.equals("maxAmperesOut")) {
                assertTrue(inScope(output, call, "aVoltage", "J"));
                assertTrue(inScope(output, call, "aDynamo", "L" + call.owner + ";"));
                capacityReads++;
            } else if (passedGate && call.owner.equals(path + "MTEHatch") && call.name.equals("maxEUOutput")) {
                assertTrue(inScope(output, call, "leftToInject", "J"));
                assertTrue(inScope(output, call, "aDynamo", "L" + call.owner + ";"));
                deliveries++;
            } else if (passedGate && call.owner.equals("java/lang/Math") && call.name.equals("min")) {
                assertTrue(inScope(output, call, "aVoltage", "J"));
                packetCounts++;
            } else if (passedGate && call.name.equals("increaseStoredEnergyUnits")) {
                assertEquals("gregtech/api/interfaces/tileentity/IGregTechTileEntity", call.owner);
                assertEquals("(JZ)Z", call.desc);
                nativeWrites++;
            }
        }
        assertTrue(passedGate);
        assertEquals(3, nativeTotals);
        assertEquals(2, capacityReads);
        assertEquals(2, deliveries);
        assertEquals(2, packetCounts);
        assertEquals(4, nativeWrites);
    }

    private static boolean inScope(MethodNode method, AbstractInsnNode site, String name, String descriptor) {
        int index = method.instructions.indexOf(site);
        for (LocalVariableNode local : method.localVariables) {
            if (name.equals(local.name) && descriptor.equals(local.desc)
                && method.instructions.indexOf(local.start) <= index
                && index < method.instructions.indexOf(local.end)) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void dynamoIdentityComesFromTheInvokedReceiverInEachLoop() throws Exception {
        ClassNode hooks = read("com/miaokatze/gtswn/mixins/gregtech/WirelessDynamoControllerMixin");
        String hatch = "gregtech/api/metatileentity/implementations/MTEHatch";
        int checked = 0;
        for (MethodNode handler : hooks.methods) {
            String receiver;
            switch (handler.name) {
                case "gtswn$ordinaryCapacity" -> receiver = hatch + "Dynamo";
                case "gtswn$exoticCapacity", "gtswn$distribute" -> receiver = hatch;
                default -> {
                    continue;
                }
            }
            // Forge can move the second loop's aDynamo into a different frame slot despite the identical LVT name.
            Type[] args = Type.getArgumentTypes(handler.desc);
            assertEquals("L" + receiver + ";", args[0].getDescriptor());
            assertEquals("Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;", args[1].getDescriptor());
            checked++;
        }
        assertEquals(3, checked);
    }

    @Test
    public void quantumSecurityHooksKeepNativeMembershipAndSecurityCalls() throws Exception {
        ClassNode grid = read("appeng/me/Grid");
        method(grid, "add", "(Lappeng/me/GridNode;)V");
        method(grid, "remove", "(Lappeng/me/GridNode;)V");
        method(
            grid,
            "postEvent",
            "(Lappeng/api/networking/events/MENetworkEvent;)Lappeng/api/networking/events/MENetworkEvent;");
        assertEquals(
            1,
            calls(
                read("appeng/me/GridConnection"),
                "<init>",
                "appeng/util/Platform",
                "securityCheck",
                "(Lappeng/me/GridNode;Lappeng/me/GridNode;)Z"));
    }

    @Test
    public void quantumDiscoveryHooksBothNativeConstructionPassesAndWrenchUsesTheSameServerEntry() throws Exception {
        ClassNode node = read("appeng/me/GridNode");
        method(node, "canConnect", "(Lappeng/me/GridNode;Lnet/minecraftforge/common/util/ForgeDirection;)Z");
        assertEquals(
            2,
            calls(
                node,
                "FindConnections",
                "appeng/me/GridConnection",
                "<init>",
                "(Lappeng/api/networking/IGridNode;Lappeng/api/networking/IGridNode;Lnet/minecraftforge/common/util/ForgeDirection;)V"));
        String wrench = "(Lnet/minecraft/entity/player/EntityPlayer;Lnet/minecraft/world/World;IIILappeng/api/parts/IPartHost;Lappeng/api/parts/SelectedPart;)Z";
        method(read("appeng/parts/PartPlacement"), "wrenchLogic", wrench);
        assertEquals(
            1,
            calls(
                read("appeng/core/sync/packets/PacketPartInteraction"),
                "process",
                "appeng/parts/PartPlacement",
                "wrenchLogic",
                wrench));
    }

    private static ClassNode read(String name) throws Exception {
        ClassNode type = new ClassNode();
        try (InputStream input = GtnhDependencyBytecodeContractTest.class.getClassLoader()
            .getResourceAsStream(name + ".class")) {
            assertNotNull("Actual dependency class: " + name, input);
            new ClassReader(input).accept(type, ClassReader.SKIP_FRAMES);
        }
        return type;
    }

    private static MethodNode method(ClassNode type, String name, String descriptor) {
        MethodNode match = null;
        for (MethodNode method : type.methods) {
            if (method.name.equals(name) && method.desc.equals(descriptor)) {
                assertNull(type.name + "." + name + descriptor, match);
                match = method;
            }
        }
        assertNotNull(type.name + "." + name + descriptor, match);
        return match;
    }

    private static int calls(ClassNode type, String method, String owner, String name, String descriptor) {
        int matches = 0;
        for (MethodNode candidate : type.methods) {
            if (!candidate.name.equals(method)) continue;
            for (AbstractInsnNode instruction : candidate.instructions.toArray()) {
                if (instruction instanceof MethodInsnNode call && call.owner.equals(owner)
                    && call.name.equals(name)
                    && call.desc.equals(descriptor)) matches++;
            }
        }
        return matches;
    }
}
