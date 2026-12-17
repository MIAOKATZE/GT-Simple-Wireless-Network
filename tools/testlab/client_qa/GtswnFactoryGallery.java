package miaotest.host;

import static miaotest.host.ClientAccess.call;
import static miaotest.host.ClientAccess.field;
import static miaotest.host.GtswnFactorySite.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraftforge.common.MinecraftForge;

/** Uses the actual active factory camera, terminal data subscription, heat renderer and power grid. */
public final class GtswnFactoryGallery {
    private static final String MODE = ENGINE+"EngineeringModeController";
    private static final String HUD = ENGINE+"EngineeringHud";
    private static final String ACTIONS = ENGINE+"terminal.EngineeringTerminalActions";
    private static final String CACHE = ENGINE+"EngineeringDashboardCache";
    private static final String PREF = CLIENT+"DeviceTerminalVisualConfig";
    private static final String[] SHOTS = {"factory","thermal","wall-en","wall-zh"};
    private final HostClientQa host;
    private final GtswnFactorySite site;
    private final JsonArray frames = new JsonArray();
    private Object oldHud, oldFov, oldLabels, oldHeat, oldOpacity, oldVisual, renderer;
    private boolean attached, readingGrid;
    private int index, settle;

    public GtswnFactoryGallery(HostClientQa qa) {
        host=qa;
        require("gtswn".equals(host.module) && "factory-showcase".equals(host.profile) && host.ownedIntegrated(),
            "Only the registered integrated factory gallery may enter this driver");
        site=new GtswnFactorySite(host);
    }

    @SuppressWarnings({"unchecked","rawtypes"})
    private void launch() throws Exception {
        Object mc=host.mc, menu=field(mc,"currentScreen|field_71462_r");
        if (menu==null || !(type("net.minecraft.client.gui.GuiMainMenu").isInstance(menu)
            || "lumien.custommainmenu.gui.GuiCustom".equals(menu.getClass().getName()))) return;
        host.check("gallery.empty-client",field(mc,"theWorld|field_71441_e")==null
            && call(mc,"getIntegratedServer|func_71401_C")==null,"Do not replace an existing world");
        Path save=Paths.get(System.getProperty("miaotest.host.worldPath"));
        OwnedClientScope.save(save,save,host.run);
        Class<?> mode=type("net.minecraft.world.WorldSettings$GameType"),terrain=type("net.minecraft.world.WorldType");
        Object settings=type("net.minecraft.world.WorldSettings").getConstructor(long.class,mode,boolean.class,boolean.class,terrain)
            .newInstance(61312139L,Enum.valueOf((Class)mode,"SURVIVAL"),false,false,field(terrain,"FLAT|field_77138_c"));
        host.launchedIntegrated=true;
        call(mc,"launchIntegratedServer|func_71371_a",host.world,"Owned GTSWN factory gallery",settings);
    }

    private void attach() throws Exception {
        Object mc=host.mc;
        host.check("gallery.play",call(mc,"getIntegratedServer|func_71401_C")==host.integratedServer
            && call(mc,"getNetHandler|func_147114_u")!=null,"Actual integrated connection");
        host.ownedSave(call(host.integratedServer,"worldServerForDimension|func_71218_a",0));
        for (Object listener : ((Map<?,?>)field(MinecraftForge.EVENT_BUS,"listeners")).keySet())
            if (type(CLIENT+"DeviceEnergyWorldRenderer").isInstance(listener)) renderer=listener;
        require(renderer!=null, "Registered heat renderer not found");
        Object settings=field(mc,"gameSettings|field_71474_y");
        oldHud=field(settings,"hideGUI|field_74319_N"); oldFov=field(settings,"fovSetting|field_74334_X");
        oldLabels=field(type(PREF),"showLabels"); oldHeat=field(type(PREF),"heatSize");
        oldOpacity=field(type(PREF),"opacity");
        oldVisual=call(type(ACTIONS),"deviceVisualizationEnabled");
        FMLCommonHandler.instance().bus().register(this);
        attached=true;
        set(settings,"hideGUI|field_74319_N",true);
        set(settings,"fovSetting|field_74334_X",46f);
        set(type(PREF),"showLabels",false);
        set(type(PREF),"heatSize",1);
        set(type(PREF),"opacity",.48D);
    }

    public void tick() throws Exception {
        if (!host.launchedIntegrated) { launch(); return; }
        Object mc=host.mc, player=field(mc,"thePlayer|field_71439_g"), world=field(mc,"theWorld|field_71441_e");
        if (!attached) {
            if (world==null || player==null || host.integratedServer==null || field(mc,"currentScreen|field_71462_r")!=null) return;
            attach(); return;
        }
        if (site.restored) {
            Throwable error=site.failure;
            cleanup();
            host.result.add("machineLedger",site.ledger);
            if (site.wall!=null) host.result.add("wall",site.wall.witness());
            host.result.add("frames",frames);
            host.result.addProperty("bindings",site.bindings);
            host.result.addProperty("steamAccepted",site.steam);
            host.result.addProperty("factoryRestored",site.reverted);
            if (error==null) host.check("gallery.live-readings",frames.size()==SHOTS.length && site.reverted
                && site.steam>0 && site.bindings==48,"Registered GT machinery, production bindings and native client readings");
            host.finish(error); return;
        }
        if (!site.ready || site.stop || world==null || player==null) return;
        try {
            if (++settle>(site.requestWall?3200:1200)) throw new IllegalStateException(
                "No usable telemetry for "+(readingGrid && !site.requestWall ? "MC grid" : SHOTS[index]));
            if (field(mc,"currentScreen|field_71462_r")!=null) return;
            if (index==0) {
                if (settle<450 || site.operating==0) return;
                Object held=call(player,"getHeldItem|func_70694_bm");
                require(held!=null && site.id.equals(call(type(DEVICE),"readTerminalId",held)),"Wrong synced terminal");
                capture(new JsonObject());
                call(type(MODE),"open");
                require(Boolean.TRUE.equals(call(type(MODE),"isActive")),"Production factory camera did not activate");
                heat(true);
                call(type(HUD),"activateData",2);
                return;
            }
            if (site.requestWall) {
                if (site.wall!=null && settle%200==0)
                    System.out.println("GTSWN_SHOWCASE wall "+site.wall.witness());
                if (site.wall==null || !site.wall.ready() || settle<60) return;
                Object tile=call(world,"getTileEntity|func_147438_o",GtswnWallScene.CX,GtswnWallScene.CY,GtswnWallScene.CZ);
                if (tile==null) return;
                int samples=((List<?>)call(tile,"getCachedSamples")).size();
                if (samples<10) return;
                JsonObject receipt=new JsonObject();
                receipt.addProperty("samples",samples);
                receipt.addProperty("eu",String.valueOf(call(tile,"getCachedEu")));
                capture(receipt);
                if (index==SHOTS.length) site.stop=true;
                else locale("zh_CN");
                return;
            }
            if (settle<110) return;
            if (!readingGrid) {
                if (!power()) return;
                heat(false);
                // Hidden HUDs suspend production dashboard subscriptions. Turn it back on for the data check only.
                set(field(mc,"gameSettings|field_71474_y"),"hideGUI|field_74319_N",false);
                call(type(HUD),"activateTerminal",2);
                call(type(HUD),"toolAction",2,1);
                require(Boolean.TRUE.equals(call(type(HUD),"gridMcActive")),"Regional power grid not active");
                readingGrid=true;
            } else if (review()) {
                call(type(MODE),"close");
                set(field(mc,"gameSettings|field_71474_y"),"hideGUI|field_74319_N",true);
                set(field(mc,"gameSettings|field_71474_y"),"fovSetting|field_74334_X",50f);
                site.requestWall=true;
                settle=0;
            }
        } catch (Throwable t) { fail(t); }
    }

    private void heat(boolean enabled) throws Exception {
        if (enabled!=Boolean.TRUE.equals(call(type(ACTIONS),"deviceVisualizationEnabled")))
            call(type(ACTIONS),"toggleDeviceVisualization");
    }

    // No focus override: the hidden desktop cannot present Core's interactive orthographic camera.
    // The actual world-last heat renderer remains observable on the normal first-person image.
    private void locale(String desired) throws Exception {
        Object mc=host.mc, settings=field(mc,"gameSettings|field_71474_y");
        Object manager=call(mc,"getLanguageManager|func_135016_M");
        for (Object lang : (Iterable<?>)call(manager,"getLanguages|func_135040_d")) {
            if (!desired.equals(call(lang,"getLanguageCode|func_135034_a"))) continue;
            call(manager,"setCurrentLanguage|func_135045_a",lang);
            set(settings,"language|field_74363_ab",desired);
            call(mc,"refreshResources|func_110436_a");
            Object font=field(mc,"fontRenderer|fontRendererObj|field_71466_p");
            call(font,"setUnicodeFlag|func_78264_a",Boolean.TRUE.equals(call(manager,"isCurrentLocaleUnicode|func_135042_a"))
                || Boolean.TRUE.equals(field(settings,"forceUnicodeFont|field_151455_aw")));
            call(font,"setBidiFlag|func_78275_b",call(manager,"isCurrentLanguageBidirectional|func_135044_b"));
            return;
        }
        throw new IllegalStateException("Missing locale "+desired);
    }

    private boolean power() throws Exception {
        Object snapshot=call(type(ENGINE+"terminal.EngineeringTerminalHudSnapshot"),"visualizationSnapshot",site.id);
        int input=0,output=0,entries=0;
        if (snapshot!=null) for (Object item : (List<?>)field(snapshot,"entries")) {
            entries++;
            if (n(field(item,"evidenceKind"))>=2 || n(field(item,"state"))==3) continue;
            if (d(field(item,"instIn"))>0 || d(field(item,"avgIn"))>0) input++;
            if (d(field(item,"instOut"))>0 || d(field(item,"avgOut"))>0) output++;
        }
        int layers=n(field(renderer,"lastRenderedLayers")), fills=n(field(renderer,"lastFilledBatches"));
        if (settle%100==10) System.out.println("GTSWN_SHOWCASE heat "+entries+" in "+input+" out "+output
            +" visible "+field(renderer,"lastVisibleLayers")+" layers "+layers+" gate "+field(renderer,"lastRenderSkipReason"));
        if (entries!=site.bindings || input==0 || output==0 || layers==0 || fills==0) return false;
        require(site.id.equals(call(type(ACTIONS),"visualizationTerminalId")),"Wrong heat source");
        JsonObject row=new JsonObject();
        row.addProperty("monitored",entries);
        row.addProperty("consuming",input); row.addProperty("generating",output);
        row.addProperty("layers",layers); row.addProperty("filledBatches",fills);
        row.addProperty("vertices",n(field(renderer,"lastRenderedVertices")));
        capture(row);
        return true;
    }

    private boolean review() throws Exception {
        Object snapshot=call(type(CACHE),"snapshot");
        if (snapshot==null) {
            if (settle%100==10) System.out.println("GTSWN_SHOWCASE grid waiting: "+call(type(CACHE),"displayStatus"));
            return false;
        }
        Object details=field(snapshot,"review");
        int monitored=n(field(snapshot,"monitored")), unknown=n(field(snapshot,"unknown"));
        int pos=0,neg=0;
        JsonArray cells=new JsonArray();
        for (Object cell : (List<?>)field(snapshot,"cells")) {
            if (n(field(cell,"monitored"))==0) continue;
            Object power=field(cell,"power");
            double net=d(field(power,"instOut"))-d(field(power,"instIn"));
            if (net>0) pos++;
            if (net<0) neg++;
            JsonObject item=new JsonObject();
            item.addProperty("x",n(field(cell,"x"))); item.addProperty("z",n(field(cell,"z")));
            item.addProperty("net",net); cells.add(item);
        }
        if (settle%100==10) System.out.println("GTSWN_SHOWCASE grid "+field(snapshot,"status")+" counted "+monitored
            +" unknown "+unknown+" positive "+pos+" negative "+neg+" "+cells);
        if (!Boolean.TRUE.equals(call(type(CACHE),"fresh")) || !"ok".equals(field(snapshot,"status"))
            || monitored<site.bindings || unknown!=0 || pos==0 || neg==0) return false;
        if (details!=null && (Boolean.TRUE.equals(field(details,"discovering"))
            || n(field(details,"loadedChunks"))<n(field(details,"totalChunks")))) return false;
        JsonObject row=new JsonObject();
        row.addProperty("monitored",monitored); row.addProperty("unknown",unknown); row.add("cells",cells);
        Object frame=call(type("com.miaokatze.miaokatzecore.client.camera.WorldCameraHooks"),"frame");
        row.addProperty("interactiveFrameAvailable",frame!=null);
        row.addProperty("scope","Real grid telemetry only; no presentation or camera claim");
        host.result.add("regionalProbe",row);
        return true;
    }

    private void capture(JsonObject row) throws Exception {
        String id=SHOTS[index], file=id+".png";
        row.addProperty("id",id); row.addProperty("operating",site.operating);
        Object manager=call(host.mc,"getLanguageManager|func_135016_M");
        String lang=(String)call(call(manager,"getCurrentLanguage|func_135041_c"),"getLanguageCode|func_135034_a");
        require(lang.equals(index<3 ? "en_US" : "zh_CN"),"Unexpected language "+lang);
        row.addProperty("locale",lang);
        host.captureFramebuffer(file);
        require(Files.isRegularFile(host.out.resolve("screenshots").resolve(file)),"Missing "+file);
        frames.add(row);
        System.out.println("GTSWN_SHOWCASE_FRAME "+row);
        index++;
        settle=0;
    }

    @SubscribeEvent public void server(TickEvent.ServerTickEvent event) {
        if (event.phase!=TickEvent.Phase.END || site.restored) return;
        try { site.advance(); }
        catch (Throwable t) {
            boolean cleaning=site.stop;
            fail(t);
            if (cleaning) site.restored=true;
        }
    }

    private void fail(Throwable error) {
        if (site.failure==null) site.failure=error; else site.failure.addSuppressed(error);
        error.printStackTrace();
        site.stop=true;
    }

    public void cleanup() throws Exception {
        if (!attached) return;
        FMLCommonHandler.instance().bus().unregister(this);
        attached=false;
        if (Boolean.TRUE.equals(call(type(MODE),"isActive"))) call(type(MODE),"close");
        heat(Boolean.TRUE.equals(oldVisual));
        Object settings=field(host.mc,"gameSettings|field_71474_y");
        set(settings,"hideGUI|field_74319_N",oldHud); set(settings,"fovSetting|field_74334_X",oldFov);
        set(type(PREF),"showLabels",oldLabels); set(type(PREF),"heatSize",oldHeat);
        set(type(PREF),"opacity",oldOpacity);
    }
}
