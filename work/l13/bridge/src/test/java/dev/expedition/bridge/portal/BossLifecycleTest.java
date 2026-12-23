package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class BossLifecycleTest {
    @Test void kayraUsesThePinnedGarrisonForTheKillEvenAfterTheDropPermitAndReload(){
        var f=dev.expedition.bridge.diagnostics.AcceptanceFixtures.withSiteCases().stream()
                .filter(g->g.id().equals("kayra_5")).findFirst().orElseThrow();
        var p=f.record(new PortalRecord.Site(SourceDimensions.OVERWORLD,0,64,0),f.defaultSeed());
        var dim=TechSupplies.DIMENSION;
        p.reserve(KayraSite.TARGET,new PortalRecord.Destination(dim,18,new BlockBounds(0,0,0,270,511,270),
                new PortalRecord.Site(dim,1,64,1)));
        p.generationStarted();p.resolveWdaStartRoomArrival(new PortalRecord.Site(dim,71,9,75));
        var root=BossEncounter.CALLER;var stage=BossEncounter.STAGE_TWO;
        assertTrue(BossEncounter.member(p,root,0,stage,80,90,80));
        assertFalse(BossDefeatEvents.settleKilled(p,root,0,stage,true));
        for(int i=0;i<4;i++)p.registerExit(new PortalRecord.Site(dim,80,64+30*i,80));
        p.generationComplete();
        assertFalse(BossDefeatEvents.settleKilled(p,root,0,root,true));
        assertFalse(BossDefeatEvents.settleKilled(p,root,0,stage,false));
        assertFalse(BossDefeatEvents.settleKilled(p,"minecraft:zombie",0,"minecraft:zombie",true));
        assertTrue(p.permitBossDrops(root,0,stage));
        assertTrue(p.defeatedBosses().isEmpty());
        assertTrue(BossDefeatEvents.settleKilled(p,root,0,stage,true));
        var data=new dev.expedition.bridge.storage.ExpeditionSavedData();data.add(p);
        var q=dev.expedition.bridge.storage.ExpeditionSavedData.load(data.save(new CompoundTag())).get(p.id());
        assertEquals(java.util.Set.of("budget_boss_0"),q.defeatedBosses());
        assertFalse(q.permitBossDrops(root,0,stage));
        assertFalse(BossDefeatEvents.settleKilled(q,root,0,stage,true));
        assertFalse(BossDefeatEvents.settleKilled(q,root,1,stage,true));
    }
    // Forge normally supplies isCancelable via its runtime transformer.
    private static LivingDeathEvent death() {
        return new LivingDeathEvent(null,null) {
            @Override public boolean isCancelable(){return true;}
        };
    }

    @Test void actualDeathEventCancellationKeepsOnlyAnOwnedFirstStageAlive() {
        var event=death();
        var health=new float[]{0};
        BossDefeatEvents.interceptDeath(event,false,h->fail("no owner"));
        assertFalse(event.isCanceled());
        BossDefeatEvents.interceptDeath(event,true,h->health[0]=h);
        assertTrue(event.isCanceled());
        assertEquals(1f,health[0]);
        BossDefeatEvents.interceptDeath(event,true,h->fail("already cancelled"));
        assertTrue(BossPhaseGate.transitionEligible(health[0]));
        assertFalse(BossPhaseGate.trackedCaller(true,BossEncounter.STAGE_TWO,BossEncounter.CALLER));
    }

    @Test void refusedInsertionPersistsCooldownAndRetriesOnceAgainstWorldIdentity() {
        var tag=new CompoundTag();
        var retired=new AtomicInteger();
        var child=new Object();
        var join=new net.minecraftforge.event.entity.EntityJoinLevelEvent(null,null) {
            @Override public boolean isCancelable(){return true;}
        };
        assertFalse(BossDefeatEvents.replace(tag,100,()->{
            join.setCanceled(true);
            return child;
        },x->join.isCanceled()?null:child,x->true,retired::incrementAndGet));
        assertTrue(join.isCanceled());
        assertEquals(0,retired.get());
        var reloaded=tag.copy();
        assertFalse(BossDefeatEvents.replace(reloaded,119,()->fail("retry too early"),x->x,x->true,retired::incrementAndGet));
        assertTrue(BossDefeatEvents.replace(reloaded,120,()->child,x->child,x->true,retired::incrementAndGet));
        assertFalse(BossDefeatEvents.replace(reloaded,120,()->fail("duplicate"),x->x,x->true,retired::incrementAndGet));
        assertEquals(1,retired.get());
    }

    @Test void missingDeadAndWrongSuccessorsNeverRetireOriginal() {
        var tag=new CompoundTag();
        Runnable retire=()->fail("original must stay alive");
        assertFalse(BossDefeatEvents.replace(tag,1,()->null,x->x,x->true,retire));
        assertFalse(BossDefeatEvents.replace(tag,21,Object::new,x->x,x->false,retire));
        assertFalse(BossDefeatEvents.replace(tag,41,Object::new,x->new Object(),x->true,retire));
    }
}
