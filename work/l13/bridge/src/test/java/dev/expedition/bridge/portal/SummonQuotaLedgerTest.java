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
    private final UUID portal=UUID.randomUUID();
    private final SummonQuotaLedger.Tracker<Object> ledger=new SummonQuotaLedger.Tracker<>();
    private long count(String field){return ledger.snapshot(portal).get(field).getAsLong();}
    private void complete(Vote vote,boolean cancelled) {
        var entity=new Object();
        ledger.begin(portal,entity,vote,()->cancelled);
        ledger.finish(entity,!cancelled);
    }

    @Test void downstreamVetoAndDuplicateUuidFailuresAreNotJoins() {
        var one=new String("same UUID");
        var two=new String("same UUID");
        var event=new net.minecraftforge.event.entity.EntityJoinLevelEvent(null,null) {
            @Override public boolean isCancelable(){return true;}
        };
        ledger.begin(portal,one,Vote.ALLOW,event::isCanceled);
        ledger.begin(portal,two,Vote.ALLOW,()->false);
        assertEquals(2,count("allowed"));
        assertEquals(2,count("unconfirmed"));
        assertEquals(0,count("joined"));
        event.setCanceled(true);
        ledger.finish(two,false);
        ledger.finish(one,false);
        ledger.finish(one,true);
        assertEquals(1,count("addFailed"));
        assertEquals(1,count("externalCancelled"));
        assertEquals(0,count("joined"));
        assertEquals(0,count("unconfirmed"));
    }

    @Test void unrelatedReturnsOtherInstancesAndTickBoundariesNeverStealCredit() {
        var other=UUID.randomUUID();
        var late=new Object();
        var now=new Object();
        ledger.begin(portal,late,Vote.ALLOW,()->false);
        ledger.begin(other,now,Vote.ALLOW,()->false);
        ledger.finish(new Object(),true);
        ledger.finish(now,true);
        ledger.endTick();
        ledger.finish(late,true);
        assertEquals(1,count("unconfirmed"));
        assertEquals(0,count("joined"));
        assertEquals(1,ledger.snapshot(other).get("joined").getAsLong());
        ledger.reset();
        assertEquals(0,count("attempts"));
        assertEquals(SummonQuotaLedger.empty(),ledger.snapshot(other));
    }

    @Test void priorCancellationAndAnOverriddenVetoAreExplicit() {
        complete(Vote.PRIOR_DENIAL,true);
        complete(Vote.SUMMON_CAP,false);
        assertEquals(1,count("priorDenial"));
        assertEquals(1,count("externalCancelled"));
        assertEquals(1,count("joinedAfterDenial"));
        assertEquals(1,count("joined"));
        assertEquals(0,count("allowed"));
        assertEquals(0,count("unconfirmed"));
    }

    private static final ResourceLocation MINION=ResourceLocation.parse("born_in_chaos_v1:bone_imp_minion");
    private static final ResourceLocation MAGGOT=ResourceLocation.parse("born_in_chaos_v1:maggot");

    @Test void realSummonsCountAttemptsAndFinalEntries() {
        complete(Vote.ALLOW,false);
        complete(Vote.ALLOW,false);
        complete(Vote.ALLOW,false);
        assertEquals(3,count("attempts"));
        assertEquals(3,count("joined"),"only successful world insertions count");
        var json=ledger.snapshot(portal);
        assertEquals(3,json.get("attempts").getAsLong());
        assertEquals(3,json.get("joined").getAsLong());
        assertEquals(3,json.get("allowed").getAsLong());
        assertEquals(0,json.get("rejectedSummonCap").getAsLong());
    }

    @Test void quotaRejectionsAreRecordedSeparatelyFromEntries() {
        complete(Vote.SUMMON_CAP,true);
        complete(Vote.TOTAL_CAP,true);
        complete(Vote.TYPE_CAP,true);
        complete(Vote.SUMMON_CAP,true);
        assertEquals(4,count("attempts"));
        assertEquals(4,count("quotaDenied"));
        assertEquals(0,count("joined"),"denied admissions never become final entries");
        var json=ledger.snapshot(portal);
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
        // Shared quota simulation: four admitted minions fill the quota, the fifth is refused.
        for(int i=0;i<4;i++) {
            var count=census.count(MINION);
            var vote=PocketPopulation.limit(count,quotaCaps(20,4),5,MINION,true);
            assertEquals(Vote.ALLOW,vote,"the first four children fit the shared quota");
            complete(vote,false);
            census.add(UUID.randomUUID(),MINION,true);
        }
        assertEquals(4,census.summons());
        var fifth=PocketPopulation.limit(census.count(MINION),quotaCaps(20,4),5,MINION,true);
        assertEquals(Vote.SUMMON_CAP,fifth,"the fifth child hits the shared quota");
        complete(fifth,true);
        assertEquals(4,census.summons(),"denied children never enter the census");
        assertEquals(5,count("attempts"));
        assertEquals(4,count("joined"));
        assertEquals(1,ledger.snapshot(portal).get("rejectedSummonCap").getAsLong());
    }

    @Test void totalAndTypeCapsStillPrecedeTheSharedQuota() {
        var census=new PocketPopulation();
        for(int i=0;i<19;i++)census.add(UUID.randomUUID(),MAGGOT,false);
        census.add(UUID.randomUUID(),MAGGOT,true); // one child already in
        var next=PocketPopulation.limit(census.count(MAGGOT),quotaCaps(20,4),5,MAGGOT,true);
        assertEquals(Vote.TOTAL_CAP,next,"the instance cap wins over the shared quota");
        complete(next,true);
        assertEquals(0,count("joined"));
        assertEquals(1,ledger.snapshot(portal).get("rejectedTotalCap").getAsLong());
    }

    private static dev.expedition.bridge.domain.InstanceRespawnRoster.Caps quotaCaps(int tierLimit,int maxSummons) {
        return new dev.expedition.bridge.domain.InstanceRespawnRoster.Caps(tierLimit,Map.of(),Map.of(),maxSummons);
    }
}
