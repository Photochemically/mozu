package dev.expedition.bridge.domain;

import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.diagnostics.StateAuditSnapshot;
import dev.expedition.bridge.storage.PortalNbt;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.domain.PumpkinTrigger.*;

class PumpkinSiteTest {
    static final String DIM="dimdoors:dungeon_pockets";
    static final PortalRecord.Site ALTAR=new PortalRecord.Site(DIM,0,64,0);
    static final PortalRecord.Site ENTRANCE=new PortalRecord.Site(SourceDimensions.OVERWORLD,3,65,2);
    static final PortalRecord.Destination DEST=new PortalRecord.Destination(DIM,5,
            new BlockBounds(-32,32,-32,31,96,31),new PortalRecord.Site(DIM,19,64,0));
    static PortalRecord ready(int tier,boolean unstable){
        var c=new DungeonCatalog.Choice(tier,ExternalSiteBatch.pumpkin()).pin(FieldEditionTest.MECHANICS);
        var p=new PortalRecord(UUID.randomUUID(),unstable?PortalKind.UNSTABLE:PortalKind.EXPLORATION,
                unstable?0:tier,ENTRANCE,11);
        p.selectContent(c);
        p.reserve(BicPilot.PUMPKIN.target,DEST);
        p.generationStarted();
        assertThrows(IllegalStateException.class,p::generationComplete);
        p.bindPumpkin(new PumpkinTrigger(ALTAR,5,State.ARMED,null));
        p.generationComplete();
        return p;
    }
    static PortalRecord load(PortalRecord p){return PortalNbt.read(PortalNbt.write(p));}
    private static Attempt activation(PortalRecord p,Result outcome){
        return new Attempt(){
            boolean original=true;
            public boolean checkpoint(){
                var saved=load(p).pumpkin();
                assertEquals(p.pumpkin().state(),saved.state());
                assertEquals(p.pumpkin().claim(),saved.claim());
                return true;
            }
            public boolean remove(){original=false;return true;}
            public boolean unchanged(){return original;}
            public boolean restore(){original=true;return true;}
            public Result insert(Claim claim){assertEquals(claim,p.pumpkin().claim());return outcome;}
        };
    }

    @Test void fiveDoorsMatchPinnedDrawsAndGuardCosts(){
        var spec=ExternalSiteBatch.pumpkin();
        assertEquals(spec,DungeonSpecJson.read(spec.id(),DungeonSpecJson.write(spec)));
        for(int tier=1;tier<=5;tier++){
            String name="pumpkin_"+tier;
            var fixtures=AcceptanceFixtures.withSiteCases().stream().filter(f->f.id().equals(name)).toList();
            assertEquals(1,fixtures.size());
            var p=load(ready(tier,false));
            assertEquals(fixtures.get(0).choice(),p.selection());
            assertTrue(PumpkinTrigger.pilot(p));
            assertEquals(tier==5,PumpkinSite.active(p));
            if(tier==1){assertNull(p.encounterConfig());continue;}
            var c=p.encounterConfig();
            assertEquals(List.of(3,7,15,14).get(tier-2),c.battlePoints());
            assertEquals(tier==4?1:0,p.reinforcementLimit());
            for(int seed=0;seed<512;seed++){
                var plan=EncounterBudget.select(c,seed,0,8,"default",p.selection().snapshot());
                assertFalse(plan.squadRoles().contains("boss"));
                assertEquals(c.leadRole(),plan.squadRoles().get(0));
                assertEquals(plan.mechanicPoints()+plan.squadRoles().stream().mapToInt(r->c.role(r).cost()).sum(),plan.usedBudget());
                assertTrue(plan.usedBudget()+c.reservePoints()<=c.battlePoints());
                assertTrue(plan.squadMechanics().stream().allMatch(m->m.size()<=2));
            }
        }
    }
    @Test void sealedTiersCannotReserveEitherBranchOrLoadForgedClaim(){
        for(int tier=1;tier<=4;tier++){
            var p=load(ready(tier,true));
            for(var branch:Branch.values()){
                assertEquals(Use.DENY,p.pumpkin().use(ALTAR,branch,false,false));
                assertEquals(Result.DENIED,p.pumpkin().attempt(ALTAR,branch,null));
                var tag=PortalNbt.write(p);
                var a=tag.getCompound("PumpkinTrigger");
                a.putString("State","CLAIMED");a.putString("Branch",branch.name());a.putUUID("Entity",UUID.randomUUID());
                assertThrows(IllegalArgumentException.class,()->PortalNbt.read(tag));
            }
            var empty=PortalNbt.write(p);empty.remove("PumpkinTrigger");
            assertThrows(IllegalArgumentException.class,()->PortalNbt.read(empty));
            assertTrue(PumpkinSite.protectedCell(p,ALTAR));
            assertFalse(PumpkinSite.participant(p,UUID.randomUUID()));
        }
    }
    @Test void participationAndTheFourCellLockAreScopedToOneActualVisit(){
        var p=ready(5,false);
        UUID player=UUID.randomUUID();
        p.visits().entryIntent(player);
        assertFalse(PumpkinSite.participant(p,player));
        p.entered(player);
        assertTrue(PumpkinSite.participant(p,player));
        assertFalse(PumpkinSite.participant(p,UUID.randomUUID()));
        p.visits().disconnected(player);
        assertFalse(PumpkinSite.participant(p,player));
        p.entered(player);
        for(int y=-2;y<=3;y++)
            assertEquals(y>=-1 && y<=2,PumpkinSite.protectedCell(p,new PortalRecord.Site(DIM,0,64+y,0)));
        assertFalse(PumpkinSite.protectedCell(p,new PortalRecord.Site(DIM,1,64,0)));
        assertFalse(PumpkinSite.protectedCell(p,new PortalRecord.Site(SourceDimensions.OVERWORLD,0,64,0)));
        assertTrue(PumpkinSite.reserveSpawn(p,5,-5));
        assertTrue(PumpkinSite.reserveSpawn(p,19,0));
        assertFalse(PumpkinSite.reserveSpawn(p,12,-5));
        assertFalse(PumpkinSite.reserveSpawn(p,-10,-8));
        assertTrue(PumpkinSite.reserveSpawn(ready(1,true),-10,-8));
        var a=activation(p,Result.UNCERTAIN);
        assertEquals(Result.UNCERTAIN,p.pumpkin().attempt(ALTAR,Branch.SIR,a));
        var locked=load(p);
        assertTrue(PumpkinSite.reserveSpawn(locked,-10,-8));
        assertTrue(PumpkinSite.protectedCell(locked,ALTAR));
        assertFalse(PumpkinSite.participant(locked,player));
        assertTrue(locked.pumpkin().confirm(locked.pumpkin().claim().entity(),Branch.SIR.root));
        assertFalse(PumpkinSite.protectedCell(locked,ALTAR));
        assertFalse(PumpkinSite.participant(locked,player));
    }

    @Test void closingAndClosedBambooGatesRetainASealedOrActivatedAltar(){
        for(int tier=1;tier<=5;tier++){
            var p=ready(tier,true);var player=UUID.randomUUID();
            p.entered(player);
            if(tier==5)assertEquals(Result.JOINED,p.pumpkin().attempt(ALTAR,Branch.LORD,activation(p,Result.JOINED)));
            p.visits().confirmedSafeExit(player);
            assertTrue(p.beginClosingIfEmpty());
            var restored=load(p);
            assertEquals(PortalRecord.Phase.CLOSING,restored.phase());
            restored.entranceRemoved();
            var closed=load(restored);
            assertEquals(PortalRecord.Phase.CLOSED,closed.phase());
            assertEquals(p.pumpkin().claim(),closed.pumpkin().claim());
            assertFalse(PumpkinSite.protectedCell(closed,ALTAR));
        }
    }
    @Test void paidFollowersDoNotGetNewPointsOnDeathOrReload(){
        for(var b:Branch.values()){
            var p=ready(5,false);
            assertEquals(Result.JOINED,p.pumpkin().attempt(ALTAR,b,activation(p,Result.JOINED)));
            var root=p.pumpkin().claim().entity();
            var k=b==Branch.SIR?PumpkinMinions.Kind.MR:PumpkinMinions.Kind.MRS;
            var m=p.pumpkin().chain().minions();
            var allow=new PumpkinMinions.Admission(){
                public boolean allowed(){return PumpkinSite.affordable(p,k);}
                public boolean checkpoint(){return true;}
                public PumpkinMinions.Result insert(PumpkinMinions.Entry e){return PumpkinMinions.Result.JOINED;}
            };
            int n=PumpkinSite.limit(b)/PumpkinSite.cost(k);
            for(int i=0;i<n;i++){
                assertEquals(PumpkinMinions.Result.JOINED,m.admit(root,b.root,k,false,allow));
                assertTrue(m.finish(m.entries().get(i).entity(),root,k.type,true));
            }
            assertEquals(0,m.occupied());
            assertEquals(PumpkinMinions.Result.BLOCKED,m.admit(root,b.root,k,false,allow));
            var restored=load(p);
            assertEquals(PumpkinSite.limit(b),PumpkinSite.spent(restored.pumpkin().chain().minions()));
            assertFalse(PumpkinSite.affordable(restored,PumpkinMinions.Kind.DUNCE));
            var snapshot=StateAuditSnapshot.capture(List.of(restored),List.of());
            var row=snapshot.getAsJsonArray("portals").get(0).getAsJsonObject();
            var summary=row.getAsJsonObject("pumpkinTrigger").getAsJsonObject("ecologyV1");
            assertEquals(PumpkinSite.limit(b),summary.get("followerSpent").getAsInt());
            assertEquals(12,summary.get("bossReserve").getAsInt());
        }
    }

    @Test void guardPoolsCannotBeSubstitutedInSavedSelections(){
        var s=ExternalSiteBatch.pumpkin();
        var budgets=new HashMap<>(s.encounterBudget());
        budgets.put(5,budgets.get(4));
        assertThrows(IllegalArgumentException.class,()->new DungeonSpec(s.id(),s.provider(),s.target(),s.tiers(),
                s.weight(),s.environment(),s.exits(),s.tierWeights(),s.encounters(),Map.of(),budgets));
    }

    @Test void onlyTheAcceptedHeadCanSettleAndTheReceiptSurvivesClosure(){
        for(var branch:Branch.values()){
            var p=ready(5,true);
            var player=UUID.randomUUID();p.entered(player);
            String id=PumpkinFinale.encounter(branch);
            String other=PumpkinFinale.encounter(branch==Branch.SIR?Branch.LORD:Branch.SIR);
            assertFalse(p.recordBossDefeat(id));
            var n=PortalNbt.write(p);
            var forged=new net.minecraft.nbt.ListTag();
            forged.add(net.minecraft.nbt.StringTag.valueOf(id));n.put("DefeatedBosses",forged);
            assertThrows(IllegalArgumentException.class,()->PortalNbt.read(n));
            assertEquals(Result.JOINED,p.pumpkin().attempt(ALTAR,branch,activation(p,Result.JOINED)));
            var world=new PumpkinChainTest.World(branch);
            world.p=p;
            assertTrue(world.split(0));assertTrue(world.next());
            var chain=p.pumpkin().chain();
            var head=chain.get(PumpkinChain.Role.HEAD).entity();
            var type=chain.type(PumpkinChain.Role.HEAD);
            assertFalse(p.recordBossDefeat(id));
            assertTrue(PumpkinFinale.accept(p,head,type,true,true));
            assertFalse(p.recordBossDefeat(other));
            assertTrue(PumpkinFinale.finish(p,head,type,true,true,20));
            assertTrue(PumpkinFinale.completed(load(p)));
            assertFalse(PumpkinSite.reserveSpawn(p,-10,0));
            assertFalse(PumpkinSite.affordable(p,PumpkinMinions.Kind.MR));
            p.visits().confirmedSafeExit(player);assertTrue(p.beginClosingIfEmpty());
            p.entranceRemoved();
            var closed=load(p);assertEquals(Set.of(id),closed.defeatedBosses());
            assertTrue(PumpkinFinale.completed(closed));
            assertFalse(PumpkinFinale.finish(closed,head,type,true,true,20));
            var missing=PortalNbt.write(closed);missing.remove("PumpkinTrigger");
            assertThrows(IllegalArgumentException.class,()->PortalNbt.read(missing));
        }
    }
}
