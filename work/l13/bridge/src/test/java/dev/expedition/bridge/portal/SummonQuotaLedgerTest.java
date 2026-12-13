package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.PocketPopulation;
import dev.expedition.bridge.domain.PocketPopulation.Vote;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Shared summon quota ledger: real summons, quota rejections and final entries stay
 * distinguishable without a server. The census side of the pipeline is exercised with the
 * same {@link PocketPopulation} primitives the guard uses in production.
 */
class SummonQuotaLedgerTest {
    private static final ResourceLocation MINION=ResourceLocation.parse("born_in_chaos_v1:bone_imp_minion");
    private static final ResourceLocation MAGGOT=ResourceLocation.parse("born_in_chaos_v1:maggot");

    @Test void realSummonsCountAttemptsAndFinalEntries() {
        var ledger=new SummonQuotaLedger();
        ledger.record(Vote.ALLOW,false);
        ledger.record(Vote.ALLOW,false);
        ledger.record(Vote.ALLOW,false);
        assertEquals(3,ledger.attempts());
        assertEquals(3,ledger.joined(),"ALLOW decisions that are not cancelled are final entries");
        var json=ledger.snapshot();
        assertEquals(3,json.get("attempts").getAsLong());
        assertEquals(3,json.get("joined").getAsLong());
        assertEquals(3,json.get("allowed").getAsLong());
        assertEquals(0,json.get("rejectedSummonCap").getAsLong());
    }

    @Test void quotaRejectionsAreRecordedSeparatelyFromEntries() {
        var ledger=new SummonQuotaLedger();
        ledger.record(Vote.SUMMON_CAP,true);
        ledger.record(Vote.TOTAL_CAP,true);
        ledger.record(Vote.TYPE_CAP,true);
        ledger.record(Vote.SUMMON_CAP,true);
        assertEquals(4,ledger.attempts());
        assertEquals(0,ledger.joined(),"denied admissions never become final entries");
        var json=ledger.snapshot();
        assertEquals(2,json.get("rejectedSummonCap").getAsLong());
        assertEquals(1,json.get("rejectedTotalCap").getAsLong());
        assertEquals(1,json.get("rejectedTypeCap").getAsLong());
        assertEquals(0,json.get("allowed").getAsLong());
    }

    @Test void anUntouchedInstanceExportsAnEmptyLedger() {
        var json=SummonQuotaLedger.empty();
        assertEquals(0,json.get("attempts").getAsLong());
        assertEquals(0,json.get("joined").getAsLong());
        assertEquals(0,json.get("rejectedSummonCap").getAsLong());
    }

    @Test void censusPipelineSeparatesAdmittedChildrenFromDeniedOnes() {
        var census=new PocketPopulation();
        var ledger=new SummonQuotaLedger();
        // Shared quota simulation: four admitted minions fill the quota, the fifth is refused.
        for(int i=0;i<4;i++) {
            var count=census.count(MINION);
            var vote=PocketPopulation.limit(count,quotaCaps(20,4),5,MINION,true);
            assertEquals(Vote.ALLOW,vote,"the first four children fit the shared quota");
            ledger.record(vote,false);
            census.add(UUID.randomUUID(),MINION,true);
        }
        assertEquals(4,census.summons());
        var fifth=PocketPopulation.limit(census.count(MINION),quotaCaps(20,4),5,MINION,true);
        assertEquals(Vote.SUMMON_CAP,fifth,"the fifth child hits the shared quota");
        ledger.record(fifth,true);
        assertEquals(4,census.summons(),"denied children never enter the census");
        assertEquals(5,ledger.attempts());
        assertEquals(4,ledger.joined());
        assertEquals(1,ledger.snapshot().get("rejectedSummonCap").getAsLong());
    }

    @Test void totalAndTypeCapsStillPrecedeTheSharedQuota() {
        var census=new PocketPopulation();
        for(int i=0;i<19;i++)census.add(UUID.randomUUID(),MAGGOT,false);
        census.add(UUID.randomUUID(),MAGGOT,true); // one child already in
        var next=PocketPopulation.limit(census.count(MAGGOT),quotaCaps(20,4),5,MAGGOT,true);
        assertEquals(Vote.TOTAL_CAP,next,"the instance cap wins over the shared quota");
        var ledger=new SummonQuotaLedger();
        ledger.record(next,true);
        assertEquals(0,ledger.joined());
        assertEquals(1,ledger.snapshot().get("rejectedTotalCap").getAsLong());
    }

    private static dev.expedition.bridge.domain.InstanceRespawnRoster.Caps quotaCaps(int tierLimit,int maxSummons) {
        return new dev.expedition.bridge.domain.InstanceRespawnRoster.Caps(tierLimit,Map.of(),Map.of(),maxSummons);
    }
}
