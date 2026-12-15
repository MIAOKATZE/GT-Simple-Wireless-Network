// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.monitoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;
import net.minecraft.nbt.NBTTagCompound;

/**
 * Wave 7 Lane B2 property-based proofs for {@link MonitoringProfiles} ACL state machine invariants:
 * <ul>
 * <li>Owner always retains read and modify permissions</li>
 * <li>Revocation and ownership transfer immediately invalidate prior {@code canRead}/{@code canModify} access</li>
 * <li>Non-members are denied read, modify, and mutation access</li>
 * <li>Unknown/null profile IDs reject mutations and protected/corrupted IDs fail closed</li>
 * <li>Repeated share/revoke operations are idempotent with stable revision semantics</li>
 * <li>Native source permission loss fails closed for both owner and shared readers</li>
 * </ul>
 */
class Wave7MonitoringProfilePropertyTest {

    private static final UUID[] ACTORS = {
        new UUID(0x1000L, 1L),
        new UUID(0x1000L, 2L),
        new UUID(0x1000L, 3L),
        new UUID(0x1000L, 4L),
        new UUID(0x1000L, 5L),
        new UUID(0x1000L, 6L)
    };

    enum AclOp {
        SHARE,
        REVOKE,
        TRANSFER,
        NON_OWNER_MUTATION,
        RENAME
    }

    static final class AclStep {

        final AclOp op;
        final int targetIdx;
        final int suffix;

        AclStep(AclOp op, int targetIdx, int suffix) {
            this.op = op;
            this.targetIdx = targetIdx;
            this.suffix = suffix;
        }
    }

    @Provide
    Arbitrary<List<AclStep>> aclSteps() {
        return Arbitraries.integers()
            .between(1, 50)
            .flatMap(
                n -> Combinators.combine(
                    Arbitraries.of(AclOp.values()),
                    Arbitraries.integers()
                        .between(0, ACTORS.length - 1),
                    Arbitraries.integers()
                        .between(0, 999))
                    .as(AclStep::new)
                    .list()
                    .ofSize(n));
    }

    private static MonitoringProfiles newLiveStore() {
        MonitoringProfiles store = new MonitoringProfiles("wave7_acl_test");
        store.sourceAccessForTest((owner, locator, source, loaded) -> MonitorProfile.Status.LIVE);
        return store;
    }

    private static Map<String, SourceKey> singleDitSource(MonitoringProfiles store) {
        Map<String, SourceKey> sources = new LinkedHashMap<>();
        sources.put(
            "0:1:64:2",
            new SourceKey(
                SourceKey.Kind.DIT,
                store.epoch(),
                UUID.randomUUID()
                    .toString(),
                1));
        return sources;
    }

    @Property(tries = 200)
    void aclStateMachineMatchesReferenceOracleAcrossShareRevokeTransfer(@ForAll("aclSteps") List<AclStep> steps) {
        MonitoringProfiles store = newLiveStore();
        UUID owner = ACTORS[0];
        Set<UUID> readers = new LinkedHashSet<>();
        MonitorProfile profile = store.create(owner, null, singleDitSource(store));
        long lastRevision = profile.revision();

        for (AclStep step : steps) {
            UUID target = ACTORS[step.targetIdx];
            switch (step.op) {
                case SHARE:
                    store.share(owner, profile.id, target);
                    if (!owner.equals(target)) {
                        readers.add(target);
                    }
                    break;
                case REVOKE:
                    store.revoke(owner, profile.id, target);
                    readers.remove(target);
                    break;
                case TRANSFER:
                    store.transfer(owner, profile.id, target);
                    owner = target;
                    readers.clear();
                    break;
                case RENAME:
                    store.rename(owner, profile.id, "Net_" + step.suffix);
                    break;
                case NON_OWNER_MUTATION: {
                    UUID intruder = owner.equals(target) ? ACTORS[(step.targetIdx + 1) % ACTORS.length] : target;
                    long revBefore = profile.revision();
                    assertThrows(IllegalArgumentException.class, () -> store.share(intruder, profile.id, ACTORS[0]));
                    assertThrows(IllegalArgumentException.class, () -> store.revoke(intruder, profile.id, ACTORS[0]));
                    assertThrows(IllegalArgumentException.class, () -> store.rename(intruder, profile.id, "Hijack"));
                    assertThrows(IllegalArgumentException.class, () -> store.transfer(intruder, profile.id, intruder));
                    assertThrows(
                        IllegalArgumentException.class,
                        () -> store.setWebEnabled(intruder, profile.id, true));
                    assertThrows(
                        IllegalArgumentException.class,
                        () -> store.setOffline(intruder, profile.id, true, 100));
                    assertEquals(revBefore, profile.revision(), "Rejected non-owner mutations must not bump revision");
                    break;
                }
            }

            assertTrue(profile.revision() >= lastRevision, "Profile revision must be monotonically non-decreasing");
            lastRevision = profile.revision();

            assertEquals(owner, profile.owner());
            assertEquals(readers, profile.readers());

            // Verify every actor in the pool matches exact ACL invariants.
            for (UUID actor : ACTORS) {
                boolean isOwner = owner.equals(actor);
                boolean isReader = readers.contains(actor);
                boolean expectedRead = isOwner || isReader;
                assertEquals(expectedRead, store.canRead(actor, profile.id), "canRead mismatch for " + actor);
                assertEquals(isOwner, store.canModify(actor, profile.id), "canModify mismatch for " + actor);
                assertEquals(expectedRead, profile.mayRead(actor));
                assertEquals(isOwner, profile.mayModify(actor));
                assertEquals(
                    expectedRead,
                    store.visibleProfiles(actor)
                        .contains(profile),
                    "visibleProfiles mismatch for " + actor);
            }
        }
    }

    @Property(tries = 200)
    void repeatedShareAndRevokeAreIdempotentWithStableRevision(@ForAll @IntRange(min = 1, max = 6) int shareRepeats,
        @ForAll @IntRange(min = 1, max = 6) int revokeRepeats,
        @ForAll @IntRange(min = 1, max = 5) int readerIdx) {
        MonitoringProfiles store = newLiveStore();
        UUID owner = ACTORS[0];
        UUID reader = ACTORS[readerIdx];
        MonitorProfile profile = store.create(owner, null, singleDitSource(store));

        long initialRev = profile.revision();
        for (int i = 0; i < shareRepeats; i++) {
            store.share(owner, profile.id, reader);
        }
        assertEquals(initialRev + 1, profile.revision(), "Repeated share must bump revision exactly once");
        assertEquals(1, profile.readers().size());
        assertTrue(store.canRead(reader, profile.id));
        assertFalse(store.canModify(reader, profile.id));

        // Sharing with owner itself must be a no-op.
        long afterShareRev = profile.revision();
        for (int i = 0; i < shareRepeats; i++) {
            store.share(owner, profile.id, owner);
        }
        assertEquals(afterShareRev, profile.revision(), "Sharing with owner must not bump revision");
        assertTrue(store.canRead(owner, profile.id));
        assertTrue(store.canModify(owner, profile.id));

        // Repeated revoke must immediately remove access and bump revision exactly once.
        for (int i = 0; i < revokeRepeats; i++) {
            store.revoke(owner, profile.id, reader);
        }
        assertEquals(afterShareRev + 1, profile.revision(), "Repeated revoke must bump revision exactly once");
        assertTrue(profile.readers().isEmpty());
        assertFalse(store.canRead(reader, profile.id));
        assertFalse(store.canModify(reader, profile.id));

        // Revoking owner itself must never remove owner privileges.
        long afterRevokeRev = profile.revision();
        for (int i = 0; i < revokeRepeats; i++) {
            store.revoke(owner, profile.id, owner);
        }
        assertEquals(afterRevokeRev, profile.revision());
        assertTrue(store.canRead(owner, profile.id));
        assertTrue(store.canModify(owner, profile.id));
    }

    @Property(tries = 200)
    void unknownNullAndProtectedCorruptProfileIdsRejectAccess(@ForAll long msb, @ForAll long lsb) {
        MonitoringProfiles store = newLiveStore();
        UUID owner = ACTORS[0];
        UUID stranger = ACTORS[1];
        UUID unknownId = new UUID(msb, lsb);

        // Unknown profile ID rejects lookup/publish/mutations.
        assertNull(store.profileForTerminal(unknownId));
        assertFalse(store.canPublish(unknownId));
        assertEquals(-1, store.sourceCount(unknownId));
        assertThrows(IllegalArgumentException.class, () -> store.share(owner, unknownId, stranger));
        assertThrows(IllegalArgumentException.class, () -> store.revoke(owner, unknownId, stranger));
        assertThrows(IllegalArgumentException.class, () -> store.rename(owner, unknownId, "Renamed"));
        assertThrows(IllegalArgumentException.class, () -> store.transfer(owner, unknownId, stranger));
        assertThrows(IllegalArgumentException.class, () -> store.setWebEnabled(owner, unknownId, true));
        assertThrows(IllegalArgumentException.class, () -> store.setOffline(owner, unknownId, true, 100));

        // Null actor or null profileId always denied.
        MonitorProfile profile = store.create(owner, null, singleDitSource(store));
        assertFalse(store.canRead(null, profile.id));
        assertFalse(store.canRead(owner, null));
        assertFalse(store.canModify(null, profile.id));
        assertFalse(store.canModify(owner, null));
        assertFalse(store.canRead(null, unknownId));
        assertFalse(store.canModify(null, unknownId));

        // Protected/corrupted persisted profile ID must fail closed (never downgrade to legacy bearer).
        NBTTagCompound saved = new NBTTagCompound();
        store.writeToNBT(saved);
        saved.getTagList("profiles", 10)
            .getCompoundTagAt(0)
            .setString("owner", "corrupted-uuid");
        MonitoringProfiles reloaded = newLiveStore();
        reloaded.readFromNBT(saved);
        assertNull(reloaded.profileForTerminal(profile.id));
        assertFalse(reloaded.canRead(owner, profile.id));
        assertFalse(reloaded.canModify(owner, profile.id));
        assertFalse(reloaded.canRead(stranger, profile.id));
        assertFalse(reloaded.canModify(stranger, profile.id));
    }

    @Property(tries = 200)
    void nativeSourcePermissionLossFailsClosedForOwnerAndReaders(
        @ForAll @Size(min = 1, max = 5) List<@IntRange(min = 1, max = 5) Integer> readerIndices,
        @ForAll boolean replacedInsteadOfDenied) {
        MonitoringProfiles store = newLiveStore();
        UUID owner = ACTORS[0];
        MonitorProfile profile = store.create(owner, null, singleDitSource(store));
        Set<UUID> readers = new LinkedHashSet<>();
        for (int idx : readerIndices) {
            UUID r = ACTORS[idx];
            store.share(owner, profile.id, r);
            readers.add(r);
        }
        store.setWebEnabled(owner, profile.id, true);

        assertTrue(store.canRead(owner, profile.id));
        assertTrue(store.canPublish(profile.id));
        for (UUID r : readers) {
            assertTrue(store.canRead(r, profile.id));
        }

        MonitorProfile.Status failureStatus = replacedInsteadOfDenied ? MonitorProfile.Status.SOURCE_REPLACED
            : MonitorProfile.Status.NO_PERMISSION;
        store.sourceAccessForTest((a, b, c, d) -> failureStatus);

        assertFalse(store.canRead(owner, profile.id), "Owner read must fail closed on native permission loss");
        assertFalse(store.canPublish(profile.id), "Web publish must fail closed on native permission loss");
        for (UUID r : readers) {
            assertFalse(store.canRead(r, profile.id), "Reader access must fail closed on native permission loss");
        }
    }

    @Property(tries = 200)
    void nbtRoundtripPreservesOwnerReaderAndStrangerAclInvariants(@ForAll @IntRange(min = 0, max = 4) int readerCount,
        @ForAll boolean webEnabled) {
        MonitoringProfiles original = newLiveStore();
        UUID owner = ACTORS[0];
        UUID stranger = ACTORS[5];
        MonitorProfile profile = original.create(owner, null, singleDitSource(original));
        Set<UUID> expectedReaders = new LinkedHashSet<>();
        for (int i = 1; i <= readerCount; i++) {
            original.share(owner, profile.id, ACTORS[i]);
            expectedReaders.add(ACTORS[i]);
        }
        original.setWebEnabled(owner, profile.id, webEnabled);

        NBTTagCompound tag = new NBTTagCompound();
        original.writeToNBT(tag);

        MonitoringProfiles restored = newLiveStore();
        restored.readFromNBT(tag);
        MonitorProfile copy = restored.profileForTerminal(profile.id);
        assertNotNull(copy);
        assertEquals(owner, copy.owner());
        assertEquals(expectedReaders, copy.readers());
        assertTrue(restored.canRead(owner, copy.id));
        assertTrue(restored.canModify(owner, copy.id));
        for (UUID r : expectedReaders) {
            assertTrue(restored.canRead(r, copy.id));
            assertFalse(restored.canModify(r, copy.id));
        }
        assertFalse(restored.canRead(stranger, copy.id));
        assertFalse(restored.canModify(stranger, copy.id));
        assertEquals(webEnabled, restored.canPublish(copy.id));
    }
}
