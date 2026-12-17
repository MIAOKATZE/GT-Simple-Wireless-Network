package miaotest.host;

import static miaotest.host.ClientAccess.call;
import static miaotest.host.ClientAccess.field;
import static miaotest.host.GtswnFactorySite.*;

import java.io.File;
import java.math.BigInteger;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import cpw.mods.fml.common.FMLCommonHandler;

/** The TESR, network sample clock, cover settlement and steam conversion are all native.
 * Only this run's marked, single-player integrated overworld can host the fixture. */
final class GtswnWallScene {
    static final int CX = X, CY = Y + 3, CZ = Z + 7;
    private static final int FIRST_X = X + 12, ROW_Z = Z - 5, COUNT = 8;
    private static final String GT = "gregtech.common.misc.";
    private static final String PANEL = BASE + "common.tile.TileEntityNetworkInfoPanel";
    private static final String NETWORK = BASE + "common.panel.NetworkInfoDataStore";
    private static final String ITEM = BASE + "common.api.enums.GTSWNItemList";
    private static final String TIME = "getTotalWorldTime|func_82737_E";
    private static final String TILE = "getTileEntity|func_147438_o";
    private static final String AIR = "isAirBlock|func_147437_c";

    private static final class Placed {
        final int x, y, z;
        final Object block, tile;
        Placed(Object world, int a, int b, int c) throws Exception {
            x=a; y=b; z=c;
            block=call(world,"getBlock|func_147439_a",x,y,z);
            tile=call(world,TILE,x,y,z);
        }
    }

    private final Object player, world;
    private final List<Placed> placed = new ArrayList<Placed>();
    private final List<Object> generators = new ArrayList<Object>();
    private final List<Object> covers = new ArrayList<Object>();
    private Object panel, tap, up, nodes;
    private UUID actor;
    private int ticks, interval, nextInstall;
    private long steam, start;
    private volatile boolean qualified;
    private volatile JsonObject evidence = new JsonObject();
    private boolean started, removed;

    GtswnWallScene(Object player, Object world) { this.player=player; this.world=world; }

    private void savedData(String name, String key) throws Exception {
        Class<?> cls=type(GT+name);
        Object data=field(cls,"INSTANCE");
        require(data!=null && data==call(field(world,"mapStorage|field_72988_C"),"loadData|func_75742_a",cls,key),
            "Wireless data is not owned by this overworld: "+key);
    }

    private void scope() throws Exception {
        require(Boolean.getBoolean("miaotest.host.environment") && "gtswn".equals(System.getProperty("miaotest.host.module"))
            && "factory-showcase".equals(System.getProperty("miaotest.host.profile")), "Wrong gallery scope");
        Object server=FMLCommonHandler.instance().getMinecraftServerInstance();
        require(server!=null && type("net.minecraft.server.integrated.IntegratedServer").isInstance(server)
            && call(server,"worldServerForDimension|func_71218_a",0)==world
            && !Boolean.TRUE.equals(field(world,"isRemote|field_72995_K"))
            && field(player,"worldObj|field_70170_p")==world
            && Boolean.TRUE.equals(call(type("com.miaokatze.miaokatzecore.testlab.LabWorldPolicy"),"owns",world)),
            "Wall requires the managed integrated overworld");
        List<?> online=(List<?>)field(call(server,"getConfigurationManager|func_71203_ab"),"playerEntityList|field_72404_b");
        require(online.size()==1 && online.get(0)==player
            && !Boolean.TRUE.equals(field(field(player,"capabilities|field_71075_bZ"),"isCreativeMode|field_75098_d")),
            "Wall requires the sole survival actor");
        File save=(File)call(call(world,"getSaveHandler|func_72860_G"),"getWorldDirectory|func_75765_b");
        OwnedClientScope.actor(Paths.get(System.getProperty("miaotest.host.worldPath")),save.toPath(),
            System.getProperty("miaotest.host.runId"),actor,(UUID)call(player,"getUniqueID|func_110124_au"),online.size());
        savedData("GlobalEnergyWorldSavedData","GregTech_WirelessEUWorldSavedData");
        savedData("spaceprojects.SpaceProjectWorldSavedData","GT_SpaceProjectData");
        require(actor.equals(call(type(NETWORK),"resolveAccountReadOnly",actor)), "Not a private actor account");
        Map<?,?> teams=(Map<?,?>)field(type(GT+"spaceprojects.SpaceProjectManager"),"spaceTeams");
        for (Map.Entry<?,?> e : teams.entrySet())
            require(!actor.equals(e.getValue()) || actor.equals(e.getKey()), "Actor account has another member");
    }

    private void put(int a, int b, Object block, int meta) throws Exception {
        require(Boolean.TRUE.equals(call(world,AIR,a,b,CZ)) &&
            Boolean.TRUE.equals(call(world,"setBlock|func_147465_d",a,b,CZ,block,meta,2)), "Wall placement failed");
        placed.add(new Placed(world,a,b,CZ));
    }

    private void build() throws Exception {
        Class<?> blocks=type(BASE+"register.BlockRegistrar");
        Object ext=field(blocks,"networkInfoPanelExtender"), core=field(blocks,"networkInfoPanel");
        Object registry=field(type("net.minecraft.block.Block"),"blockRegistry|field_149771_c");
        Object frame=call(registry,"getObject|func_82594_a","minecraft:stained_hardened_clay");
        require("minecraft:stained_hardened_clay".equals(call(registry,"getNameForObject|func_148750_c",frame)),
            "Missing frame material");
        for (int i=-5;i<=5;i++) for (int j=-3;j<=3;j++) {
            if (i==0 && j==0) continue;
            boolean border=Math.abs(i)==5 || Math.abs(j)==3;
            put(CX+i,CY+j,border?frame:ext,border?15:3);
        }
        put(CX,CY,core,3);
        panel=call(world,TILE,CX,CY,CZ);
        require(type(PANEL).isInstance(panel),"Wrong information block");
        call(panel,"bindOwner",actor,call(player,"getCommandSenderName|func_70005_c_"));
        call(panel,"rebuildScreen");
        Object screen=call(panel,"getScreen");
        require(screen!=null && n(call(screen,"getWidth"))==9 && n(call(screen,"getHeight"))==5
            && n(field(screen,"facing"))==3 && actor.equals(call(panel,"getOwnerUUID"))
            && n(call(panel,"getCurrentTab"))==0,"Wall must be a single 9x5 EU panel facing south");
        call(panel,"applyChartConfig","screenColor=E6EEF5\nchartBg=FAFCFF\nchartStyle=2\nline=4\nborder=3\nsmoothing=0");
        for (int i=0; i<4; i++) call(panel,"applyConfigAction",6);
        call(panel,"wakeScheduled");
        call(world,"markBlockForUpdate|func_147471_g",CX,CY,CZ);
    }

    private void generator(int x) throws Exception {
        Object stack=call(field(type("gregtech.api.enums.ItemList"),"Generator_Steam_Turbine_LV"),"get",1L,new Object[0]);
        Object item=call(stack,"getItem|func_77973_b");
        require(Boolean.TRUE.equals(call(world,AIR,x,Y,ROW_Z)) && Boolean.TRUE.equals(
            call(item,"placeBlockAt",stack,player,world,x,Y,ROW_Z,1,.5f,.5f,.5f,0)), "Extra generator placement");
        Placed block=new Placed(world,x,Y,ROW_Z);
        placed.add(block);
        Object tile=block.tile;
        require(tile!=null && actor.equals(call(tile,"getOwnerUuid"))
            && n(call(tile,"getMetaTileID"))==n(call(stack,"getItemDamage|func_77960_j")), "Wrong turbine/owner");
        Object south=field(type("net.minecraftforge.common.util.ForgeDirection"),"SOUTH");
        call(tile,"setFrontFacing",south);
        require(call(tile,"getFrontFacing")==south,"Extra turbine facing");
        generators.add(tile);
    }

    void setup() throws Exception {
        require(!started && !removed,"Wall setup repeated");
        actor=UUID.fromString(System.getProperty("miaotest.host.actorUuid"));
        scope();
        require(BigInteger.ZERO.equals(call(type(GT+"WirelessNetworkManager"),"getUserEU",actor)),
            "Refusing a funded account");
        for (int i=-5;i<=5;i++) for (int j=-3;j<=3;j++)
            require(Boolean.TRUE.equals(call(world,AIR,CX+i,CY+j,CZ)), "Occupied wall");
        for (int i=0;i<COUNT;i++)
            require(Boolean.TRUE.equals(call(world,AIR,FIRST_X+i,Y,ROW_Z)), "Occupied turbine row");
        interval=n(field(type(BASE+"config.Config"),"interactionRateTicks"));
        up=field(type("net.minecraftforge.common.util.ForgeDirection"),"UP");
        nodes=call(type(BASE+"common.covers.WirelessNodeRegistry"),"get",world);
        require(rowEmpty(),"Pre-existing uplink in wall bay");
        tap=call(field(type(ITEM),"Wireless_Energy_Tap"),"get",1);
        start=((Number)call(world,TIME)).longValue();
        started=true;
        build();
        for (int i=0;i<COUNT;i++) generator(FIRST_X+i);
        nextInstall=10;
        sample();
    }

    private boolean rowEmpty() throws Exception {
        return ((Map<?,?>)call(nodes,"readViewInXRange",FIRST_X,FIRST_X+COUNT-1)).isEmpty();
    }

    private void install() throws Exception {
        Object tile=generators.get(covers.size());
        Object result=call(call(tap,"getItem|func_77973_b"),"setLinkState",tap,player,world,tile,up,true,true);
        require("APPLIED".equals(String.valueOf(result)), "Uplink installation: "+result);
        Object cover=call(tile,"getCoverAtSide",up);
        require(type(BASE+"common.covers.GTswn_Cover_DynamoWireless").isInstance(cover)
            && Boolean.TRUE.equals(call(cover,"dashboardConfigured")), "No configured dynamo node");
        covers.add(cover);
        // Stagger real grid settlements; never alter a clock, buffer, rate, account or sample.
        nextInstall=ticks+Math.max(10,Math.min(100,interval/6));
    }

    void advance() throws Exception {
        if (!started || removed) return;
        ticks++;
        if (ticks%20==1 || ticks==nextInstall) {
            scope();
            require(call(world,TILE,CX,CY,CZ)==panel && actor.equals(call(panel,"getOwnerUUID")),
                "Wall ownership changed");
        }
        if (covers.size()<COUNT && ticks>=nextInstall) install();
        if (ticks%20!=1) return;
        for (int i=0; i<covers.size(); i++) {
            Object tile=generators.get(i);
            require(call(world,TILE,FIRST_X+i,Y,ROW_Z)==tile && actor.equals(call(tile,"getOwnerUuid"))
                && call(tile,"getCoverAtSide",up)==covers.get(i), "Uplink changed");
            Object stack=call(type("gregtech.api.util.GTModHandler"),"getSteam",24000L);
            steam+=n(call(call(tile,"getMetaTileEntity"),"fill",stack,true));
        }
        sample();
    }

    private void sample() throws Exception {
        JsonObject w=new JsonObject();
        JsonArray history=new JsonArray(), sources=new JsonArray();
        BigInteger previous=null;
        int rises=0;
        long last=Long.MIN_VALUE;
        for (Object point : (List<?>)call(panel,"getCachedSamples")) {
            BigInteger eu=(BigInteger)field(point,"eu");
            long t=((Number)field(point,"tick")).longValue();
            require(t>=start && t>last,"Foreign or unordered EU sample");
            if (previous!=null && eu.compareTo(previous)>0) rises++;
            JsonObject v=new JsonObject();
            v.addProperty("tick",t);
            v.addProperty("eu",eu.toString());
            v.addProperty("eut",d(field(point,"eut")));
            history.add(v);
            last=t;
            previous=eu;
        }
        for (int i=0; i<covers.size(); i++) {
            JsonObject source=new JsonObject();
            source.addProperty("x",FIRST_X+i);
            source.addProperty("meta",n(call(generators.get(i),"getMetaTileID")));
            source.addProperty("bufferEU",(Number)call(covers.get(i),"dashboardStored"));
            sources.add(source);
        }
        BigInteger reading=(BigInteger)call(panel,"getCachedEu");
        boolean ok=history.size()>=10 && rises>=4 && steam>0 && covers.size()==COUNT
            && previous!=null && previous.equals(reading) && reading.signum()>0;
        w.addProperty("scope","marked integrated overworld / sole actor / native saved data");
        w.addProperty("source","GT5U LV steam turbines -> WirelessEnergyTap.setLinkState -> native account -> EU panel");
        w.addProperty("core",CX+","+CY+","+CZ);
        w.addProperty("facing",3);
        w.addProperty("width",9);
        w.addProperty("height",5);
        w.addProperty("style",String.valueOf(call(panel,"getChartStyle")));
        w.addProperty("briefRatio",n(call(panel,"getBriefRatio")));
        w.addProperty("rowYZ",Y+","+ROW_Z);
        w.addProperty("ticks",ticks);
        w.addProperty("uplinkInterval",interval);
        w.addProperty("steamLiters",steam);
        w.addProperty("wallEU",reading.toString());
        w.addProperty("increases",rises);
        w.addProperty("ready",ok);
        w.addProperty("restored",false);
        w.add("samples",history);
        w.add("nodes",sources);
        evidence=w;
        qualified=ok;
        if (ticks%100==1) System.out.println("GTSWN_WALL tick "+ticks+" nodes "+covers.size()+
            " samples "+history.size()+" rises "+rises+" EU "+reading);
    }

    boolean ready() { return qualified && !removed; }

    JsonObject witness() { return evidence; }

    void restore() throws Exception {
        if (!started || removed) return;
        scope();
        for (Placed b : placed) require(call(world,"getBlock|func_147439_a",b.x,b.y,b.z)==b.block
            && call(world,TILE,b.x,b.y,b.z)==b.tile,"Refusing to remove a changed wall fixture");
        if (panel!=null) require(actor.equals(call(panel,"getOwnerUUID")),"Changed panel owner");
        for (Object tile : generators) {
            require(actor.equals(call(tile,"getOwnerUuid")),"Changed generator owner");
            Object cover=call(tile,"getCoverAtSide",up);
            if (Boolean.TRUE.equals(call(tile,"hasCoverAtSide",up))) {
                require(type(BASE+"common.covers.GTswn_Cover_DynamoWireless").isInstance(cover),
                    "Unexpected cover in new wall bay");
                call(tile,"detachCover",up);
                require(!Boolean.TRUE.equals(call(tile,"hasCoverAtSide",up)),"Uplink did not detach");
            }
        }
        for (int i=placed.size()-1; i>=0; i--) {
            Placed b=placed.get(i);
            require(Boolean.TRUE.equals(call(world,"setBlockToAir|func_147468_f",b.x,b.y,b.z))
                && Boolean.TRUE.equals(call(world,AIR,b.x,b.y,b.z)) && call(world,TILE,b.x,b.y,b.z)==null,
                "Wall fixture did not clear");
        }
        require(rowEmpty(),"Residual wall node");
        // Removal may settle remaining energy to the disposable save; no balance setter or map mutation here.
        JsonObject result=new JsonObject();
        for (Map.Entry<String,com.google.gson.JsonElement> e : evidence.entrySet()) result.add(e.getKey(),e.getValue());
        result.addProperty("restored",true);
        result.addProperty("cleared",placed.size());
        result.addProperty("nodeIndexClear",true);
        result.addProperty("balanceScope","disposable host save; discarded by host; no direct balance writes");
        evidence=result;
        qualified=false;
        removed=true;
    }
}
