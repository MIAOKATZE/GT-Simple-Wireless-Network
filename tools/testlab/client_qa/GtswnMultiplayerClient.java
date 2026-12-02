package miaotest.host;

import static miaotest.host.ClientAccess.call;
import static miaotest.host.ClientAccess.field;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Connects the existing real Forge TCP helper to one actor's native AE terminal check. */
public final class GtswnMultiplayerClient {

    private final HostClientQa host;
    private String actor;
    private boolean prepared;

    public GtswnMultiplayerClient(HostClientQa host) {
        this.host = host;
    }

    public boolean control(String phase) throws Exception {
        if (!"WAIT_START".equals(phase)) throw new IllegalStateException("Unexpected multiplayer host phase " + phase);
        if (!prepared) {
            actor = String.valueOf(call(field(host.mc, "thePlayer|field_71439_g"), "getUniqueID|func_110124_au"));
            host.check("multiplayer.exact-test-identity", actor.equals(System.getProperty("miaotest.host.actorUuid")), actor);
            call(driver(), "prepare", host.out.toString(), host.run, actor);
            prepared = true;
        }
        return true;
    }

    public void tick() throws Exception {
        if (host.businessRun == null) {
            JsonObject start = read("multiplayer-server-run.json");
            if (start == null) return;
            host.check("multiplayer.console-business-binding", host.run.equals(start.get("hostRunId").getAsString())
                && actor.equals(start.get("actorUuid").getAsString()), start.toString());
            host.businessRun = UUID.fromString(start.get("businessRunId").getAsString()).toString();
            call(driver(), "bind", host.businessRun);
        }
        Map<?, ?> facts = (Map<?, ?>) call(driver(), "automationSnapshot");
        if ("RUNNING".equals(facts.get("status"))) {
            JsonObject stop = read("multiplayer-stop-ack.json");
            if (stop != null) host.finish(new IllegalStateException("Owned multiplayer run stopped: " + stop));
            return;
        }
        if (!"PASS".equals(facts.get("status")) && read("multiplayer-stop-ack.json") == null) {
            return; // Keep both real actors connected until the Linux host can complete native recovery.
        }
        host.result.add("nativeProfile", host.gson.toJsonTree(facts));
        host.check("multiplayer.native-terminal-and-inventory", host.businessRun.equals(facts.get("businessRunId"))
            && actor.equals(facts.get("actorUuid")) && "PASS".equals(facts.get("status"))
            && Boolean.TRUE.equals(facts.get("originalInventoryRestored")), facts.toString());
        host.finish(null);
    }

    private JsonObject read(String name) throws Exception {
        Path path = host.out.resolve(name);
        if (!Files.isRegularFile(path)) return null;
        return new JsonParser().parse(new String(Files.readAllBytes(path), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static Class<?> driver() throws Exception {
        return Class.forName("com.miaokatze.gtswn.client.testworld.QuantumMultiplayerClientCheck");
    }
}
