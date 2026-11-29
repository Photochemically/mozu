package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/** Decision tables for crash-window pocket reconciliation: only unjournaled residue may ever be released. */
class OrphanPocketLedgerTest {
    private static final PortalRecord.Site ENTRANCE=new PortalRecord.Site("minecraft:overworld",10,70,10);
    private static PortalRecord.Destination destination(int pocketId) {
        return new PortalRecord.Destination("dimdoors:dungeon",pocketId,
                new BlockBounds(100,0,100,300,250,300),new PortalRecord.Site("dimdoors:dungeon",110,10,110));
    }
    private PortalRecord journaled(UUID id,int pocketId) {
        return new PortalRecord(id,PortalKind.EXPLORATION,3,ENTRANCE,42,PortalRecord.Phase.RESERVED,
                destination(pocketId),"test:camp",new VisitLedger(),Set.of(),"");
    }
    private PortalRecord detached(UUID id) {
        return new PortalRecord(id,PortalKind.EXPLORATION,3,ENTRANCE,42,PortalRecord.Phase.FAILED,
                null,"",new VisitLedger(),Set.of(),"Generation interrupted; reservation retained.");
    }

    @Test void journaledIdentityPocketIsSilent() {
        var id=UUID.randomUUID();
        var result=OrphanPocketLedger.reconcile(List.of(new OrphanPocketLedger.PocketRef(7,id)),List.of(journaled(id,7)));
        assertTrue(result.findings().isEmpty());
        assertFalse(result.classifiedOrphan(7));
        assertFalse(OrphanPocketLedger.releasable(result,List.of(journaled(id,7)),7));
    }

    @Test void identityWithoutAnyRecordIsOrphanResidue() {
        var lost=UUID.randomUUID();
        var result=OrphanPocketLedger.reconcile(List.of(new OrphanPocketLedger.PocketRef(3,lost)),List.of());
        assertEquals(List.of(new OrphanPocketLedger.Finding(3,lost,OrphanPocketLedger.Kind.ORPHAN_NO_RECORD)),result.findings());
        assertTrue(result.classifiedOrphan(3));
        assertTrue(OrphanPocketLedger.releasable(result,List.of(),3));
    }

    @Test void crashWindowBetweenAllocationAndCheckpointIsDetachedResidue() {
        var id=UUID.randomUUID();
        var record=detached(id); // quarantined PREPARING: no destination, but the native pocket exists
        var result=OrphanPocketLedger.reconcile(List.of(new OrphanPocketLedger.PocketRef(5,id)),List.of(record));
        assertEquals(List.of(new OrphanPocketLedger.Finding(5,id,OrphanPocketLedger.Kind.ORPHAN_DETACHED)),result.findings());
        assertTrue(result.classifiedOrphan(5));
        assertTrue(OrphanPocketLedger.releasable(result,List.of(record),5),
                "the quarantined record has no destination, so the residue pocket is releasable");
    }

    @Test void oldSpaceAfterReassignKeepsStaleIdentityAndIsResidue() {
        var id=UUID.randomUUID();
        var record=journaled(id,9); // journal now points at pocket 9
        var result=OrphanPocketLedger.reconcile(List.of(
                new OrphanPocketLedger.PocketRef(4,id), // old space retained after adminReassign
                new OrphanPocketLedger.PocketRef(9,id)),List.of(record));
        assertEquals(List.of(new OrphanPocketLedger.Finding(4,id,OrphanPocketLedger.Kind.ORPHAN_STALE_IDENTITY)),result.findings());
        assertTrue(result.classifiedOrphan(4));
        assertFalse(result.classifiedOrphan(9));
        assertTrue(OrphanPocketLedger.releasable(result,List.of(record),4));
        assertFalse(OrphanPocketLedger.releasable(result,List.of(record),9));
    }

    @Test void journaledPocketWithoutIdentityIsAWarningAndNeverReleasable() {
        var id=UUID.randomUUID();
        var record=journaled(id,8);
        var result=OrphanPocketLedger.reconcile(List.of(new OrphanPocketLedger.PocketRef(8,null)),List.of(record));
        assertEquals(List.of(new OrphanPocketLedger.Finding(8,id,OrphanPocketLedger.Kind.WARN_UNIDENTIFIED)),result.findings());
        assertFalse(result.classifiedOrphan(8));
        assertFalse(OrphanPocketLedger.releasable(result,List.of(record),8));
    }

    @Test void journaledPocketMissingFromDirectoryIsAWarning() {
        var id=UUID.randomUUID();
        var record=journaled(id,11);
        var result=OrphanPocketLedger.reconcile(List.of(),List.of(record));
        assertEquals(List.of(new OrphanPocketLedger.Finding(11,id,OrphanPocketLedger.Kind.WARN_MISSING_POCKET)),result.findings());
        assertFalse(result.classifiedOrphan(11));
        assertFalse(OrphanPocketLedger.releasable(result,List.of(record),11));
    }

    @Test void journaledPocketWithForeignIdentityIsAWarningNotAnOrphan() {
        var owner=UUID.randomUUID();var foreign=UUID.randomUUID();
        var record=journaled(owner,6);
        var result=OrphanPocketLedger.reconcile(List.of(new OrphanPocketLedger.PocketRef(6,foreign)),List.of(record));
        assertEquals(List.of(new OrphanPocketLedger.Finding(6,owner,OrphanPocketLedger.Kind.WARN_IDENTITY_MISMATCH)),result.findings());
        assertFalse(result.classifiedOrphan(6));
        assertFalse(OrphanPocketLedger.releasable(result,List.of(record),6),
                "a journaled pocket can never be released, whatever its addon says");
    }

    @Test void anotherRecordsDestinationBlocksReleaseEvenForStaleResults() {
        var staleOwner=UUID.randomUUID();var otherOwner=UUID.randomUUID();
        var stale=detached(staleOwner);
        var other=journaled(otherOwner,3); // a different portal journals pocket 3
        // A result computed before the other journal existed classifies pocket 3 as orphan residue.
        var staleResult=OrphanPocketLedger.reconcile(List.of(new OrphanPocketLedger.PocketRef(3,staleOwner)),List.of(stale));
        assertTrue(staleResult.classifiedOrphan(3));
        assertFalse(OrphanPocketLedger.releasable(staleResult,List.of(stale,other),3),
                "a live journal reference always vetoes release even against a stale classification");
        // A fresh reconcile never classifies the journaled pocket as orphan at all.
        var fresh=OrphanPocketLedger.reconcile(List.of(new OrphanPocketLedger.PocketRef(3,staleOwner)),List.of(stale,other));
        assertFalse(fresh.classifiedOrphan(3));
        assertEquals(OrphanPocketLedger.Kind.WARN_IDENTITY_MISMATCH,fresh.findings().get(0).kind());
    }

    @Test void reconciliationIsTotalOnDuplicateInputs() {
        var id=UUID.randomUUID();
        var record=journaled(id,7);
        var result=OrphanPocketLedger.reconcile(List.of(
                new OrphanPocketLedger.PocketRef(7,id),new OrphanPocketLedger.PocketRef(7,id)),List.of(record,record));
        assertTrue(result.findings().isEmpty());
        var residue=UUID.randomUUID();
        var duplicate=OrphanPocketLedger.reconcile(List.of(
                new OrphanPocketLedger.PocketRef(2,residue),new OrphanPocketLedger.PocketRef(2,residue)),List.of());
        assertEquals(1,duplicate.findings().size());
        assertEquals(OrphanPocketLedger.Kind.ORPHAN_NO_RECORD,duplicate.findings().get(0).kind());
    }

    @Test void pocketsWithoutBridgeIdentityAreNotOurBusiness() {
        var result=OrphanPocketLedger.reconcile(List.of(
                new OrphanPocketLedger.PocketRef(1,null),new OrphanPocketLedger.PocketRef(2,null)),List.of());
        assertTrue(result.findings().isEmpty(),
                "DD living-space and other non-bridge pockets must never be flagged");
    }
}
