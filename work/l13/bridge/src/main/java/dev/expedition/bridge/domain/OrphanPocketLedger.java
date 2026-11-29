package dev.expedition.bridge.domain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/**
 * Crash-window reconciliation between DD's native pocket directory and the bridge journal.
 *
 * <p>The DD pocket registry and the bridge journal are different save files. A crash in the
 * window after {@code PocketDirectory.newPocket} and before the journal checkpoint can leave a
 * native pocket that carries a {@link dev.expedition.bridge.content.PocketIdentity} but is not
 * journaled by any {@link PortalRecord}. Such pockets are unreachable residue: no entrance leads
 * to them, no record owns them, and no future allocation can reuse their id while they stay
 * registered. The same holds for old spaces retained after {@link PortalRecord#adminReassign()}:
 * the old pocket keeps its identity addon while the record journals a newer pocket.</p>
 *
 * <p>This class only classifies; it never mutates the DD registry or the journal. A pocket that
 * any record journals can never be an orphan, even when its identity addon is stale. Release
 * stays an explicit, double-confirmed admin action (see the admin commands), and
 * {@link #releasable(Result, Collection, int)} is the only gate that can ever permit it.
 * Journaled instances — including quarantined ones with a destination — are never orphans.</p>
 *
 * <p>All functions are pure so they can be verified with decision-table tests without
 * bootstrapping a Minecraft world.</p>
 */
public final class OrphanPocketLedger {
    private OrphanPocketLedger() {}

    /** One DD pocket entry relevant to reconciliation: its native id and the bridge identity it carries (or none). */
    public record PocketRef(int pocketId, UUID identityPortal) {
        public PocketRef {
            if (pocketId < 0) throw new IllegalArgumentException("Negative pocket id");
        }
        public boolean hasIdentity() { return identityPortal != null; }
    }

    /**
     * Why a pocket needs attention. Only {@code ORPHAN_*} kinds may ever be released;
     * {@code WARN_*} kinds are informational and block release.
     */
    public enum Kind {
        /** Identity addon present, no journal record for that portal exists at all. */
        ORPHAN_NO_RECORD,
        /** Record exists but has no destination: crash window residue or a retained old space. */
        ORPHAN_DETACHED,
        /** Record exists and journals a different pocket; this pocket keeps the stale identity. */
        ORPHAN_STALE_IDENTITY,
        /** A record journals this pocket, but the pocket carries no bridge identity. */
        WARN_UNIDENTIFIED,
        /** A record journals this pocket, but the identity addon names a different portal. */
        WARN_IDENTITY_MISMATCH,
        /** A record journals a pocket id that is not registered in the pocket directory at all. */
        WARN_MISSING_POCKET
    }

    public record Finding(int pocketId, UUID portal, Kind kind) {}

    public record Result(List<Finding> findings, List<Integer> orphanPocketIds) {
        public Result {
            findings = List.copyOf(findings);
            orphanPocketIds = List.copyOf(orphanPocketIds);
        }
        public boolean classifiedOrphan(int pocketId) { return orphanPocketIds.contains(pocketId); }
    }

    /**
     * Classifies every pocket that carries a bridge identity and cross-checks every journaled
     * pocket against the directory. Total function: inconsistent input is reported as warnings,
     * never thrown, so the audit command keeps working on a damaged journal.
     */
    public static Result reconcile(Collection<PocketRef> pockets, Collection<PortalRecord> records) {
        var findings = new ArrayList<Finding>();
        var orphanIds = new ArrayList<Integer>();
        var recordById = new HashMap<UUID, PortalRecord>();
        var journaledPockets = new HashMap<Integer, UUID>(); // pocket id -> portal id that journals it
        for (var record : records) {
            var previous = recordById.putIfAbsent(record.id(), record);
            if (previous != null) continue; // duplicate journal entries surface through the cross-check warnings
            var destination = record.destination();
            if (destination != null) journaledPockets.putIfAbsent(destination.nativePocketId(), record.id());
        }
        var identityByPocket = new HashMap<Integer, UUID>();
        for (var pocket : pockets) identityByPocket.putIfAbsent(pocket.pocketId(), pocket.identityPortal());

        // 1) Classify identity-carrying pockets that NO record journals. A journaled pocket is
        // never an orphan, whatever its addon says; inconsistencies there are warnings below.
        var classified = new HashSet<Integer>();
        for (var pocket : pockets) {
            if (!pocket.hasIdentity() || !classified.add(pocket.pocketId())) continue;
            if (journaledPockets.containsKey(pocket.pocketId())) continue;
            var record = recordById.get(pocket.identityPortal());
            Kind kind;
            if (record == null) kind = Kind.ORPHAN_NO_RECORD;
            else if (record.destination() == null) kind = Kind.ORPHAN_DETACHED;
            else kind = Kind.ORPHAN_STALE_IDENTITY; // the record journals some other pocket
            findings.add(new Finding(pocket.pocketId(), pocket.identityPortal(), kind));
            orphanIds.add(pocket.pocketId());
        }
        // 2) Cross-check every journaled pocket against the directory.
        for (var entry : journaledPockets.entrySet()) {
            int pocketId = entry.getKey();
            var portalId = entry.getValue();
            if (!identityByPocket.containsKey(pocketId)) {
                findings.add(new Finding(pocketId, portalId, Kind.WARN_MISSING_POCKET));
            } else if (identityByPocket.get(pocketId) == null) {
                findings.add(new Finding(pocketId, portalId, Kind.WARN_UNIDENTIFIED));
            } else if (!identityByPocket.get(pocketId).equals(portalId)) {
                findings.add(new Finding(pocketId, portalId, Kind.WARN_IDENTITY_MISMATCH));
            }
        }
        findings.sort(Comparator.comparingInt(Finding::pocketId));
        orphanIds.sort(Integer::compareTo);
        return new Result(findings, orphanIds);
    }

    /**
     * The single gate for the release command: the pocket must be classified orphan by a fresh
     * reconcile AND no journal may reference its id. The second check is deliberately repeated
     * against the live records so a stale result can never permit removal.
     */
    public static boolean releasable(Result result, Collection<PortalRecord> records, int pocketId) {
        if (!result.classifiedOrphan(pocketId)) return false;
        for (var record : records) {
            var destination = record.destination();
            if (destination != null && destination.nativePocketId() == pocketId) return false;
        }
        return true;
    }
}
