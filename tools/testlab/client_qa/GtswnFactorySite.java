package miaotest.host;

import static miaotest.host.ClientAccess.call;
import static miaotest.host.ClientAccess.field;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import cpw.mods.fml.common.FMLCommonHandler;

/** Server-thread half of one disposable integrated client gallery. No server process or existing save. */
final class GtswnFactorySite {
    static final String BASE = "com.miaokatze.gtswn.";
    static final String DEVICE = BASE + "common.items.ItemDeviceInfoTerminal";
    static final String CLIENT = BASE + "client.";
    static final String ENGINE = CLIENT + "engineering.";
    static final int X = 160, Y = 9, Z = 176;
    private static final int[] LANES = {-9,-8,-7,-5,-4,-3,2,3,4,6,7,8};

    private final HostClientQa host;
    private final List<int[]> background = new ArrayList<int[]>();
    private final List<Object> generators = new ArrayList<Object>();
    private final List<Object> processors = new ArrayList<Object>();
    private final List<int[]> locations = new ArrayList<int[]>();
    private final List<String> keys = new ArrayList<String>();
    private Object player, world, inventory, terminal, registry, data, records;
    private int originalSlot, slot = -1;
    private double ox, oy, oz;
    private float yaw, pitch;
    private boolean moved;
    private int ticks;
    final JsonArray ledger = new JsonArray();
    volatile UUID id;
    volatile int bindings, operating;
    volatile long steam;
    volatile boolean ready, stop, restored, reverted, requestWall;
    volatile GtswnWallScene wall;
    volatile Throwable failure;

    GtswnFactorySite(HostClientQa qa) { host = qa; }

    static Class<?> type(String name) throws Exception { return Class.forName(name); }
    static int n(Object value) { return ((Number)value).intValue(); }
    static double d(Object value) { return ((Number)value).doubleValue(); }
    static void require(boolean ok, String reason) { if (!ok) throw new IllegalStateException(reason); }

    static void set(Object owner, String aliases, Object value) throws Exception {
        Class<?> root = owner instanceof Class ? (Class<?>)owner : owner.getClass();
        for (String name : aliases.split("\\|")) for (Class<?> c=root; c!=null; c=c.getSuperclass())
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.set(owner instanceof Class ? null : owner, value);
                return;
            } catch (NoSuchFieldException ignored) {}
        throw new NoSuchFieldException(aliases);
    }

    private static Object ctor(String name, Object... pair) throws Exception {
        Class<?>[] types = new Class<?>[pair.length / 2];
        Object[] args = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            types[i] = (Class<?>)pair[2*i];
            args[i] = pair[2*i+1];
        }
        Constructor<?> c = type(name).getDeclaredConstructor(types);
        c.setAccessible(true);
        return c.newInstance(args);
    }

    private Object block(String name) throws Exception {
        Object b = call(registry, "getObject|func_82594_a", "minecraft:" + name);
        require(("minecraft:" + name).equals(call(registry, "getNameForObject|func_148750_c", b)), name);
        return b;
    }

    private void decor(int x, int y, int z, String name, int meta) throws Exception {
        int a=X+x, b=Y+y, c=Z+z;
        require(Boolean.TRUE.equals(call(world, "isAirBlock|func_147437_c", a,b,c)), "Occupied yard");
        require(Boolean.TRUE.equals(call(world, "setBlock|func_147465_d",a,b,c,block(name),meta,2)), "Yard block");
        background.add(new int[] {a,b,c});
    }

    private void yard() throws Exception {
        for (int x=-36; x<=36; x++) for (int z=-32; z<=33; z++) {
            boolean lane = (z == 2 || z == -3 || z == -8) && x >= -11 && x <= 10;
            boolean stripe = (x == -11 || x == 10) && z >= -8 && z <= 2;
            if (lane || stripe) decor(x,-1,z,"stained_hardened_clay", (x+z&3)==0 ? 15 : 4);
            else if (x == -1 || x == 0 || x == -6 || x == 5)
                decor(x,-1,z,"stained_hardened_clay", z%6==0 ? 3 : 9);
            else decor(x,-1,z,(z%5==0 || x%6==0) ? "stonebrick" : "stone",0);
        }
        for (int x : new int[]{-11,10}) for (int z : new int[]{-8,2}) {
            decor(x,0,z,"stonebrick",0);
            for (int y=1; y<=3; y++) decor(x,y,z,"iron_bars",0);
            decor(x,4,z,"glowstone",0);
            decor(x,5,z,"stone_slab",0);
        }
        for (int x=-10; x<10; x++) {
            decor(x,0,-9,"stonebrick",0);
            decor(x,1,-9,"stained_glass",3);
        }
        decor(6,11,14,"stone",0);
    }

    private void place(int x, int z, String machine, boolean supply) throws Exception {
        int a=X+x, b=Y, c=Z+z;
        Object stack = call(field(type("gregtech.api.enums.ItemList"),machine), "get",1L,new Object[0]);
        Object item = call(stack,"getItem|func_77973_b");
        require(Boolean.TRUE.equals(call(world,"isAirBlock|func_147437_c",a,b,c)), "Occupied machine bay");
        require(Boolean.TRUE.equals(call(item,"placeBlockAt",stack,player,world,a,b,c,1,.5f,.5f,.5f,0)),machine);
        locations.add(new int[]{a,b,c});
        Object tile = call(world,"getTileEntity|func_147438_o",a,b,c);
        Object mte = call(tile,"getMetaTileEntity");
        int meta = n(call(tile,"getMetaTileID"));
        require(meta > 0 && meta == n(call(stack,"getItemDamage|func_77960_j")), "Unexpected machine identity");
        Object south=field(type("net.minecraftforge.common.util.ForgeDirection"),"SOUTH");
        if (supply) {
            call(tile,"setFrontFacing",south);
            require(call(tile,"getFrontFacing")==south,"Turbine output must face the furnace");
            generators.add(mte);
        } else {
            // In a basic machine, GT5U 'front' is the output port, distinct from its main face.
            if (field(mte,"mMainFacing")!=south) call(mte,"setMainFacing",south);
            require(field(mte,"mMainFacing")==south,"Furnace must face the aisle");
            Object ore = ctor("net.minecraft.item.ItemStack",type("net.minecraft.block.Block"),block("iron_ore"),
                int.class,64,int.class,0);
            call(tile,"setInventorySlotContents|func_70299_a",n(call(mte,"getInputSlot")),ore);
            processors.add(tile);
        }
        require(Boolean.TRUE.equals(call(call(terminal,"getItem|func_77973_b"),"onItemUseFirst",
            terminal,player,world,a,b,c,3,.5f,.5f,1f)), "Terminal did not consume use");
        id=(UUID)call(type(DEVICE),"readTerminalId",terminal);
        require(id!=null, "No initialized device terminal");
        String key=(String)call(type(BASE+"common.device.DeviceRegistryData"),"makeKey",0,a,b,c);
        require(((Set<?>)field(call(data,"getTerminal",id),"boundKeys")).contains(key),"Binding not registered: "+key);
        keys.add(key);
        JsonObject row = new JsonObject();
        row.addProperty("key", key);
        row.addProperty("type", machine);
        row.addProperty("meta", meta);
        ledger.add(row);
    }

    private void checkActor() throws Exception {
        require(FMLCommonHandler.instance().getMinecraftServerInstance()==host.integratedServer
            && call(host.integratedServer,"worldServerForDimension|func_71218_a",0)==world
            && field(player,"worldObj|field_70170_p")==world
            && UUID.fromString(System.getProperty("miaotest.host.actorUuid")).equals(call(player,"getUniqueID|func_110124_au"))
            && !Boolean.TRUE.equals(field(field(player,"capabilities|field_71075_bZ"),"isCreativeMode|field_75098_d"))
            && Boolean.TRUE.equals(call(type("com.miaokatze.miaokatzecore.testlab.LabWorldPolicy"),"owns",world)),
            "Only the host-owned integrated survival actor is allowed");
    }

    private void setup() throws Exception {
        Object server=host.integratedServer;
        List<?> list=(List<?>)field(call(server,"getConfigurationManager|func_71203_ab"),"playerEntityList|field_72404_b");
        if (list.size()!=1 || n(field(list.get(0),"ticksExisted|field_70173_aa"))<90) return;
        player=list.get(0);
        world=call(server,"worldServerForDimension|func_71218_a",0);
        host.ownedSave(world);
        checkActor();
        registry=field(type("net.minecraft.block.Block"),"blockRegistry|field_149771_c");
        ox=d(field(player,"posX|field_70165_t")); oy=d(field(player,"posY|field_70163_u"));
        oz=d(field(player,"posZ|field_70161_v")); yaw=(float)d(field(player,"rotationYaw|field_70177_z"));
        pitch=(float)d(field(player,"rotationPitch|field_70125_A"));
        inventory=field(player,"inventory|field_71071_by");
        originalSlot=n(field(inventory,"currentItem|field_70461_c"));
        terminal=call(field(type(BASE+"common.api.enums.GTSWNItemList"),"Device_Info_Terminal"),"get",1);
        for (int i=0; i<9; i++) if (call(inventory,"getStackInSlot|func_70301_a",i)==null) { slot=i;break; }
        require(slot>=0,"No free terminal slot");
        call(inventory,"setInventorySlotContents|func_70299_a",slot,terminal);
        set(inventory,"currentItem|field_70461_c",slot);
        call(field(player,"playerNetServerHandler|field_71135_a"),"sendPacket|func_147359_a",
            ctor("net.minecraft.network.play.server.S09PacketHeldItemChange",int.class,slot));
        call(world,"setWorldTime|func_72877_b",3600L);
        Object chunks=call(world,"getChunkProvider|func_72863_F");
        for (int i=(X-37)>>4; i<=((X+37)>>4);i++) for (int j=(Z-33)>>4; j<=((Z+34)>>4);j++)
            call(chunks,"loadChunk|func_73158_c",i,j);
        yard();
        call(field(player,"playerNetServerHandler|field_71135_a"),"setPlayerLocation|func_147364_a",
            X+6.5,Y+12.0,Z+14.5,158.7f,37.4f);
        moved=true;
        data=call(type(BASE+"common.device.DeviceTerminalDataStore"),"get",world);
        records=call(type(BASE+"common.device.DeviceRegistryData"),"get",world);
        for (int z : new int[]{-5,0}) for (int x : LANES) {
            place(x,z-1,"Generator_Steam_Turbine_LV",true);
            place(x,z,"Machine_LV_E_Furnace",false);
        }
        call(type(DEVICE),"syncHeldTerminalSlot",player);
        call(inventory,"markDirty|func_70296_d");
        bindings=((Set<?>)field(call(data,"getTerminal",id),"boundKeys")).size();
        require(bindings==LANES.length*4,"Missing terminal bindings");
        System.out.println("GTSWN_SHOWCASE "+bindings+" native terminal bindings");
        ready=true;
    }

    void advance() throws Exception {
        if (restored) return;
        if (stop) { restore(); return; }
        if (world==null) { setup(); return; }
        if (requestWall && wall==null) {
            checkActor();
            decor(0,1,16,"stone",0);
            call(field(player,"playerNetServerHandler|field_71135_a"),"setPlayerLocation|func_147364_a",
                X+.5,Y+2.0,Z+16.25,180f,0f);
            wall=new GtswnWallScene(player,world);
            wall.setup();
        }
        if (wall!=null) wall.advance();
        if (++ticks%20!=1) return;
        checkActor();
        for (Object generator : generators) {
            Object stack=call(type("gregtech.api.util.GTModHandler"),"getSteam",24000L);
            steam+=n(call(generator,"fill",stack,true));
        }
        int active=0;
        for (Object tile : processors) if (Boolean.TRUE.equals(call(tile,"isActive"))) active++;
        operating=active;
        if (ticks%100==1) System.out.println("GTSWN_SHOWCASE tick "+ticks+", furnaces "+active+", steam "+steam);
    }

    private void restore() throws Exception {
        if (world!=null && slot>=0) {
            checkActor();
            require(call(inventory,"getStackInSlot|func_70301_a",slot)==terminal,"Changed borrowed slot");
            if (wall!=null) wall.restore();
            if (moved) call(field(player,"playerNetServerHandler|field_71135_a"),"setPlayerLocation|func_147364_a",
                ox,oy,oz,yaw,pitch);
            for (String key : keys) {
                call(data,"removeBinding",id,key);
                call(records,"unregister",key);
            }
            if (id!=null) {
                Object record=call(data,"getTerminal",id);
                require(record==null || ((Set<?>)field(record,"boundKeys")).isEmpty(),"Binding residue");
            }
            for (int[] c : locations) call(world,"setBlockToAir|func_147468_f",c[0],c[1],c[2]);
            for (int i=background.size()-1; i>=0; i--) {
                int[] c=background.get(i);
                call(world,"setBlock|func_147465_d",c[0],c[1],c[2],block("air"),0,2);
            }
            call(inventory,"setInventorySlotContents|func_70299_a",slot,null);
            set(inventory,"currentItem|field_70461_c",originalSlot);
            call(inventory,"markDirty|func_70296_d");
        }
        reverted=true;
        restored=true;
    }
}
