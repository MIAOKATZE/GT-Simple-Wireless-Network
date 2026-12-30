// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.assembly;

import static org.junit.Assert.*;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.concurrent.atomic.AtomicLong;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.me.helpers.AENetworkProxy;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.CommonBaseMetaTileEntity;

public class MatrixProxyLifecycleTest {

    @Test
    public void electingAnAlreadyLoadedMasterRebuildsItsNodeWithItsNativeIdentity() throws Exception {
        Fixture fixture = new Fixture();
        fixture.proxy.onReady();
        Endpoint original = fixture.proxy.endpoint;
        original.identity.setInteger("p", 17);
        original.identity.setLong("k", 123456789L);
        original.identity.setLong("g", 73L);

        fixture.port.bind(group(fixture.member));

        assertTrue(fixture.proxy.isReady());
        assertEquals(1, original.destroyed);
        assertNotSame(original.node, fixture.port.node());
        assertEquals(original.identity, fixture.proxy.endpoint.identity);
        assertEquals(EnumSet.of(GridFlags.REQUIRE_CHANNEL), fixture.proxy.flagsAtCreation);
    }

    @Test
    public void changingBetweenMasterAndMemberRebuildsOnlyWhenTheRoleChanges() throws Exception {
        Fixture fixture = new Fixture();
        fixture.proxy.onReady();
        OrderedAssemblyGroup first = group(fixture.member);
        fixture.port.bind(first);
        Endpoint master = fixture.proxy.endpoint;
        assertTrue(fixture.proxy.isReady());

        fixture.port.bind(first);
        fixture.port.bind(group(fixture.member));
        assertSame(master.node, fixture.port.node());
        assertEquals(0, master.destroyed);

        fixture.port.bind(group(member()));
        assertTrue(fixture.proxy.isReady());
        assertEquals(1, master.destroyed);
        assertNotSame(master.node, fixture.port.node());
        assertEquals(EnumSet.noneOf(GridFlags.class), fixture.proxy.flagsAtCreation);
    }

    @Test
    public void bindingBeforeTheFirstTickPreservesDeferredIdentityWithoutStartingTheProxy() throws Exception {
        Fixture fixture = new Fixture();
        NBTTagCompound saved = new NBTTagCompound();
        NBTTagCompound identity = new NBTTagCompound();
        identity.setInteger("p", 29);
        identity.setLong("k", 789L);
        identity.setLong("g", 101L);
        saved.setTag("matrixProxy", identity);
        fixture.proxy.readFromNBT(saved);

        fixture.port.bind(group(fixture.member));

        assertFalse(fixture.proxy.isReady());
        assertNull(fixture.proxy.endpoint);
        assertNull(fixture.port.node());
        fixture.proxy.onReady();
        assertEquals(identity, fixture.proxy.endpoint.identity);
        assertEquals(EnumSet.of(GridFlags.REQUIRE_CHANNEL), fixture.proxy.flagsAtCreation);
    }

    @Test
    public void theGroupOwnsTheRestoredLedgerAfterBinding() throws Exception {
        Fixture fixture = new Fixture();
        NBTTagCompound ledger = new NBTTagCompound();
        ledger.setString("stage", "IDLE");
        field(MatrixAssemblyPort.class, "restoredLedger").set(fixture.port, ledger);

        fixture.port.bind(group(fixture.member));

        assertNull(fixture.port.restoredLedger());
    }

    @Test
    public void powerAndChannelTransitionsRefreshThePatternCatalogueOncePerChange() throws Exception {
        Fixture fixture = new Fixture();
        Field pending = field(MatrixAssemblyPort.class, "patternChange");
        pending.setBoolean(fixture.port, false);
        fixture.proxy.active = true;
        fixture.port.tick(1);
        assertTrue(pending.getBoolean(fixture.port));
        pending.setBoolean(fixture.port, false);
        fixture.port.tick(2);
        assertFalse(pending.getBoolean(fixture.port));
        fixture.proxy.active = false;
        fixture.port.tick(3);
        assertTrue(pending.getBoolean(fixture.port));
        pending.setBoolean(fixture.port, false);
        fixture.port.tick(4);
        assertFalse(pending.getBoolean(fixture.port));
    }

    @Test
    public void unloadingMemberDoesNotWakeSleepingMasterDuringWorldUnload() throws Exception {
        Field singleton = field(sun.misc.Unsafe.class, "theUnsafe");
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) singleton.get(null);
        FakeUnloadWorld world = (FakeUnloadWorld) unsafe.allocateInstance(FakeUnloadWorld.class);
        world.loadedTileEntityList = new ArrayList<>();

        Fixture master = new Fixture();
        Fixture follower = new Fixture();
        master.tile.setWorldObj(world);
        follower.tile.setWorldObj(world);
        world.masterTile = master.tile;

        OrderedAssemblyGroup group = group(master.member);
        field(OrderedAssemblyGroup.class, "items").set(group, Arrays.asList(master.member, follower.member));
        field(OrderedAssemblyGroup.class, "members").set(group, Arrays.asList(master.member, follower.member));
        field(OrderedAssemblyGroup.class, "verified").setBoolean(group, true);
        field(MatrixAssemblyPort.class, "group").set(master.port, group);
        field(MatrixAssemblyPort.class, "group").set(follower.port, group);

        Field tickDisabled = field(CommonBaseMetaTileEntity.class, "mTickDisabled");
        tickDisabled.setBoolean(master.tile, true);

        TileEntity sentinel = new TileEntity();
        world.loadedTileEntityList.add(follower.tile);
        world.loadedTileEntityList.add(sentinel);

        // Mirror GTProxy.onWorldUnload iterating World.loadedTileEntityList with processingLoadedTiles == false.
        Iterator<?> it = world.loadedTileEntityList.iterator();
        assertSame(follower.tile, it.next());
        follower.port.unloaded();
        assertSame(sentinel, it.next());

        assertFalse(group.isVerified());
        assertFalse(group.isWakeSuppressed());
        assertTrue(
            "Unload must not wake sleeping master into loadedTileEntityList",
            tickDisabled.getBoolean(master.tile));
        assertFalse(world.loadedTileEntityList.contains(master.tile));
    }

    private static final class FakeUnloadWorld extends WorldServer {

        TileEntity masterTile;

        private FakeUnloadWorld() {
            super(null, null, null, 0, null, null);
        }

        @Override
        public boolean blockExists(int x, int y, int z) {
            return true;
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            return masterTile;
        }

        @Override
        public void markTileEntityChunkModified(int x, int y, int z, TileEntity tile) {}
    }

    private static MatrixAssemblyMember member() {
        return (MatrixAssemblyMember) Proxy.newProxyInstance(
            MatrixAssemblyMember.class.getClassLoader(),
            new Class<?>[] { MatrixAssemblyMember.class },
            (proxy, method, args) -> {
                if (method.getName()
                    .equals("matrixMirror")) return false;
                if (method.getName()
                    .equals("matrixPort")) return null;
                throw new AssertionError(method);
            });
    }

    private static OrderedAssemblyGroup group(MatrixAssemblyMember master) throws Exception {
        Field singleton = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        OrderedAssemblyGroup group = (OrderedAssemblyGroup) ((sun.misc.Unsafe) singleton.get(null))
            .allocateInstance(OrderedAssemblyGroup.class);
        field(OrderedAssemblyGroup.class, "topologyRevision").set(group, new AtomicLong());
        field(OrderedAssemblyGroup.class, "items").set(group, Collections.singletonList(master));
        field(OrderedAssemblyGroup.class, "members").set(group, Collections.singletonList(master));
        field(OrderedAssemblyGroup.class, "sharedRuns").set(group, new HashMap<>());
        field(OrderedAssemblyGroup.class, "sharedFailure").set(group, "");
        field(OrderedAssemblyGroup.class, "master").set(group, master);
        return group;
    }

    private static Field field(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static final class Fixture {

        final BaseMetaTileEntity tile;
        final MatrixAssemblyMember member;
        final MatrixAssemblyPort port;
        final RecordingProxy proxy = new RecordingProxy();

        Fixture() throws Exception {
            MatrixAssemblyPort[] holder = new MatrixAssemblyPort[1];
            Field singleton = field(sun.misc.Unsafe.class, "theUnsafe");
            tile = (BaseMetaTileEntity) ((sun.misc.Unsafe) singleton.get(null))
                .allocateInstance(BaseMetaTileEntity.class);
            field(BaseMetaTileEntity.class, "mFacing").set(tile, ForgeDirection.NORTH);
            member = (MatrixAssemblyMember) Proxy.newProxyInstance(
                MatrixAssemblyMember.class.getClassLoader(),
                new Class<?>[] { MatrixAssemblyMember.class },
                (proxy, method, args) -> {
                    if (method.getName()
                        .equals("matrixPort")) return holder[0];
                    if (method.getName()
                        .equals("matrixMirror")) return false;
                    if (method.getName()
                        .equals("getBaseMetaTileEntity")) return tile;
                    throw new AssertionError(method);
                });
            port = new MatrixAssemblyPort(member);
            holder[0] = port;
            field(MatrixAssemblyPort.class, "proxy").set(port, proxy);
        }
    }

    /** Keep AE's real ready/save/load/destroy lifecycle; replace only native node allocation. */
    private static final class RecordingProxy extends AENetworkProxy {

        Endpoint endpoint;
        EnumSet<GridFlags> flagsAtCreation;
        boolean active;

        RecordingProxy() {
            super(null, "matrixProxy", null, true);
        }

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public IGridNode getNode() {
            if (!isReady()) return null;
            try {
                Field node = field(AENetworkProxy.class, "node");
                if (node.get(this) == null) {
                    endpoint = new Endpoint();
                    flagsAtCreation = getFlags().clone();
                    node.set(this, endpoint.node);
                    readFromNBT((NBTTagCompound) field(AENetworkProxy.class, "data").get(this));
                }
                return endpoint.node;
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }
    }

    private static final class Endpoint {

        NBTTagCompound identity = new NBTTagCompound();
        int destroyed;
        final IGridNode node = (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (proxy, method, args) -> {
                switch (method.getName()) {
                    case "saveToNBT":
                        ((NBTTagCompound) args[1]).setTag((String) args[0], identity.copy());
                        return null;
                    case "loadFromNBT":
                        identity = (NBTTagCompound) ((NBTTagCompound) args[1]).getCompoundTag((String) args[0])
                            .copy();
                        return null;
                    case "destroy":
                        destroyed++;
                        return null;
                    case "updateState":
                        return null;
                    default:
                        throw new AssertionError(method);
                }
            });
    }
}
