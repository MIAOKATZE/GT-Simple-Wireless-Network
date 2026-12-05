package miaotest.host;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import static miaotest.host.ClientAccess.call;
import static miaotest.host.ClientAccess.field;

/** Correlates the real client with the Linux console's run receipt. */
public final class GtswnNativePartsClient {
    private final HostClientQa host;
    private boolean requested;
    private boolean started;
    private long stopRequestedAt;

    public GtswnNativePartsClient(HostClientQa host) {
        this.host = host;
    }

    public boolean control(String phase) throws Exception {
        if (!"WAIT_START".equals(phase)) throw new IllegalStateException("Unexpected parts control phase " + phase);
        if (requested) return true;
        call(driver(), "prepare");
        JsonObject payload = new JsonObject();
        payload.addProperty("hostRunId", host.run);
        write("parts-start.json", payload);
        requested = true;
        return true;
    }

    public void tick() throws Exception {
        if (!started) {
            Path path = host.out.resolve("parts-server-run.json");
            if (!Files.isRegularFile(path)) return;
            JsonObject receipt = new JsonParser().parse(
                new String(Files.readAllBytes(path), StandardCharsets.UTF_8)).getAsJsonObject();
            String actor = String.valueOf(call(field(host.mc, "thePlayer|field_71439_g"), "getUniqueID|func_110124_au"));
            host.check("parts.host-native-correlation", host.run.equals(receipt.get("hostRunId").getAsString())
                && actor.equals(receipt.get("actorUuid").getAsString()), receipt.toString());
            host.businessRun = UUID.fromString(receipt.get("businessRunId").getAsString()).toString();
            call(driver(), "start", host.businessRun, host.out.toString());
            started = true;
        }
        Map<?, ?> receipt = (Map<?, ?>) call(driver(), "automationSnapshot");
        if ("RUNNING".equals(receipt.get("status"))) return;
        if (!"PASS".equals(receipt.get("status")) && !awaitStopWhileConnected(receipt)) return;
        host.result.add("nativeProfile", host.gson.toJsonTree(receipt));
        boolean checks = storage() ? Boolean.TRUE.equals(receipt.get("gesturesVerified"))
                && Boolean.TRUE.equals(receipt.get("particlesVerified"))
                && receipt.get("frames") instanceof Number && ((Number) receipt.get("frames")).intValue() >= 4
            : dynamo()
            ? receipt.get("frames") instanceof Number && ((Number) receipt.get("frames")).intValue() > 0
            : Integer.valueOf(7).equals(receipt.get("inputs"))
                && Integer.valueOf(7).equals(receipt.get("nativeBlockInputs"))
                && Integer.valueOf(8).equals(receipt.get("frames"));
        host.check(storage() ? "wireless-storage.natural-inputs-and-particles"
            : dynamo() ? "link-dynamo.natural-frames-and-inputs" : "parts.natural-frames-and-inputs", host.businessRun.equals(receipt.get("runId"))
            && "PASS".equals(receipt.get("status")) && Boolean.TRUE.equals(receipt.get("reportWritten"))
            && checks
            && Boolean.TRUE.equals(receipt.get("restoredFromServer")), receipt.toString());
        host.finish(null);
    }

    private boolean awaitStopWhileConnected(Map<?, ?> receipt) throws Exception {
        String actor = UUID.fromString(String.valueOf(receipt.get("actorUuid"))).toString();
        if (stopRequestedAt == 0) {
            JsonObject stop = new JsonObject();
            stop.addProperty("hostRunId", host.run);
            stop.addProperty("businessRunId", host.businessRun);
            stop.addProperty("actorUuid", actor);
            write("parts-stop.json", stop);
            stopRequestedAt = System.nanoTime();
        }
        Path path = host.out.resolve("parts-stop-ack.json");
        if (Files.isRegularFile(path)) {
            JsonObject ack = new JsonParser().parse(new String(Files.readAllBytes(path), StandardCharsets.UTF_8))
                .getAsJsonObject();
            host.check("parts.failure-restore-correlation", host.run.equals(ack.get("hostRunId").getAsString())
                && host.businessRun.equals(ack.get("businessRunId").getAsString())
                && actor.equals(ack.get("actorUuid").getAsString()), ack.toString());
            host.result.add("nativeFailureRecovery", ack);
            return true;
        }
        if (System.nanoTime() - stopRequestedAt < TimeUnit.SECONDS.toNanos(75)) return false;
        host.result.addProperty("nativeFailureRecovery", "No correlated server stop acknowledgement before timeout");
        return true;
    }

    private void write(String name, JsonObject payload) throws Exception {
        Path staged = host.out.resolve(name + ".tmp");
        Files.write(staged, host.gson.toJson(payload).getBytes(StandardCharsets.UTF_8));
        Files.move(staged, host.out.resolve(name), StandardCopyOption.ATOMIC_MOVE);
    }

    private Class<?> driver() throws ClassNotFoundException {
        return Class.forName("com.miaokatze.gtswn.client.testworld."
            + (storage() ? "WirelessStorageClientScenario" : dynamo() ? "WirelessLinkDynamoClientScenario" : "QuantumNativePartsClientCheck"));
    }

    private boolean storage() {
        return "storage.wireless_client".equals(host.profile);
    }

    private boolean dynamo() {
        return "eu.link_dynamo_client".equals(host.profile);
    }
}
