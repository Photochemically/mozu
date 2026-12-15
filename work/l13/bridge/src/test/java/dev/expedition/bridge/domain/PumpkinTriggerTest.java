package dev.expedition.bridge.domain;

import dev.expedition.bridge.diagnostics.StateAuditSnapshot;
import dev.expedition.bridge.storage.*;
import dev.expedition.bridge.domain.PumpkinTrigger.*;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.domain.PumpkinTrigger.Branch.*;
import static dev.expedition.bridge.domain.PumpkinTrigger.Result.*;
import static org.junit.jupiter.api.Assertions.*;

class PumpkinTriggerTest {
    private static final String DIM="dimdoors:dungeon_pockets";
    private static final PortalRecord.Site SITE=new PortalRecord.Site(DIM,12,64,-13);
    private static final PortalRecord.Site OTHER=new PortalRecord.Site(DIM,13,64,-13);

    private static PortalRecord portal(BicPilot pilot) {
        var p=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,pilot.tier,
                new PortalRecord.Site("minecraft:overworld",4,68,7),14);
        p.selectContent(new DungeonCatalog.Choice(pilot.tier,pilot.spec()));
        p.reserve(pilot.target,new PortalRecord.Destination(DIM,7,new BlockBounds(-32,32,-64,63,96,31),
                new PortalRecord.Site(DIM,31,64,-13)));
        p.generationStarted();
        return p;
    }

    private static PumpkinTrigger fresh(){return new PumpkinTrigger(SITE,7,State.ARMED,null);}
    private static PortalRecord ready() {
        var p=portal(BicPilot.PUMPKIN);
        p.bindPumpkin(fresh());
        p.generationComplete();
        return p;
    }
    private static class World implements Attempt {
        final PortalRecord portal=ready();
        final List<CompoundTag> writes=new ArrayList<>();
        int removals,inserts;
        boolean remove=true,original=true,restore=true,save=true;
        Result addition=JOINED;
        @Override public boolean checkpoint(){writes.add(PortalNbt.write(portal));return save;}
        @Override public boolean remove(){removals++; if(remove)original=false;return remove;}
        @Override public boolean unchanged(){return original;}
        @Override public boolean restore(){original=restore;return restore;}
        @Override public Result insert(Claim claim){inserts++;return addition;}
        Result run(Branch b){return portal.pumpkin().attempt(SITE,b,this);}
    }

    @Test void bothWaysShareOneSlotAcrossReentryAndSave() {
        for(var selected:Branch.values()) {
            var world=new World();
            assertEquals(JOINED,world.run(selected));
            assertEquals(2,world.writes.size());
            assertEquals(State.CLAIMED,PortalNbt.read(world.writes.get(0)).pumpkin().state());
            var book=new ExpeditionSavedData();
            book.add(world.portal);
            var saved=ExpeditionSavedData.load(book.save(new CompoundTag())).get(world.portal.id());
            assertEquals(State.JOINED,saved.pumpkin().state());
            assertEquals(world.portal.pumpkin().claim(),saved.pumpkin().claim());
            assertEquals(selected,saved.pumpkin().claim().branch());
            assertTrue(saved.defeatedBosses().isEmpty());
            for(var next:Branch.values()) {
                assertEquals(DENIED,world.run(next));
                assertEquals(DENIED,saved.pumpkin().attempt(SITE,next,world));
            }
            assertEquals(1,world.inserts);
            assertEquals(1,world.removals);
            assertEquals(2,world.writes.size());
        }
    }

    @Test void mechanicalHandAndPotionReentryDuringCallbacksCannotMakeASecondRoot() {
        var nested=new World() {
            @Override public boolean remove(){assertEquals(DENIED,run(LORD));return super.remove();}
            @Override public Result insert(Claim claim){assertEquals(DENIED,run(SIR));return super.insert(claim);}
        };
        assertEquals(JOINED,nested.run(SIR));
        assertEquals(1,nested.inserts);
        assertEquals(1,nested.removals);
        assertEquals(JOINED,new World().run(LORD));
    }

    @Test void preflightAndFailedRemovalNeverReachEntityAddition() {
        var w=new World();
        assertEquals(DENIED,w.portal.pumpkin().attempt(OTHER,LORD,w));
        assertTrue(w.writes.isEmpty());
        w.save=false;
        assertEquals(RETRY,w.run(LORD));
        assertEquals(0,w.removals);
        w.save=true;w.remove=false;
        assertEquals(RETRY,w.run(SIR));
        assertEquals(State.ARMED,w.portal.pumpkin().state());
        w.original=false;
        assertEquals(UNCERTAIN,w.run(SIR));
        assertEquals(DENIED,w.run(LORD));
        assertEquals(0,w.inserts);
    }

    @Test void onlyCleanRejectionAndConfirmedRestorationRearm() {
        var w=new World();
        w.addition=RETRY;
        assertEquals(RETRY,w.run(LORD));
        assertTrue(w.original);
        var old=PortalNbt.read(w.writes.get(0)).pumpkin().claim();
        assertNull(PortalNbt.read(w.writes.get(1)).pumpkin().claim());
        w.restore=false;
        assertEquals(UNCERTAIN,w.run(SIR));
        assertNotEquals(old.entity(),w.portal.pumpkin().claim().entity());
        assertEquals(DENIED,w.run(LORD));
    }

    @Test void interruptedOrAmbiguousJoinNeverBlindlyRespawns() {
        var w=new World();
        w.addition=UNCERTAIN;
        assertEquals(UNCERTAIN,w.run(SIR));
        assertFalse(w.original);
        assertEquals(1,w.writes.size());
        var locked=PortalNbt.read(w.writes.get(0)).pumpkin();
        assertEquals(DENIED,locked.attempt(SITE,LORD,w));
        var id=locked.claim().entity();
        assertFalse(locked.confirm(UUID.randomUUID(),SIR.root));
        assertFalse(locked.confirm(id,LORD.root));
        assertTrue(locked.confirm(id,SIR.root));
        assertFalse(locked.confirm(id,SIR.root));
        assertEquals(State.JOINED,locked.state());
        assertEquals(1,w.inserts);
    }

    @Test void thrownEventOrMissingFinalSaveLeavesDurableIntent() {
        var w=new World() {
            @Override public Result insert(Claim claim){throw new IllegalStateException("listener failed");}
        };
        assertThrows(IllegalStateException.class,()->w.run(LORD));
        assertEquals(DENIED,w.run(SIR));
        var w2=new World() {
            @Override public Result insert(Claim claim){save=false;return super.insert(claim);}
        };
        assertEquals(JOINED,w2.run(SIR));
        assertEquals(DENIED,w2.run(LORD));
        assertEquals(DENIED,PortalNbt.read(w2.writes.get(0)).pumpkin().attempt(SITE,LORD,w2));
    }

    @Test void oldPortalsAndForeignBindingsCannotAcquireAnAltar() {
        var tower=portal(BicPilot.DARK_TOWER);
        tower.generationComplete();
        assertNull(PortalNbt.read(PortalNbt.write(tower)).pumpkin());
        assertThrows(IllegalArgumentException.class,()->tower.bindPumpkin(fresh()));
        var p=ready();
        assertThrows(IllegalArgumentException.class,()->p.bindPumpkin(fresh()));
        for(String field:List.of("X","Y","Z","Pocket","Dimension","State")) {
            var tag=PortalNbt.write(p);
            tag.getCompound("PumpkinTrigger").remove(field);
            assertThrows(IllegalArgumentException.class,()->PortalNbt.read(tag));
        }
        var shifted=PortalNbt.write(p);
        shifted.getCompound("PumpkinTrigger").putInt("X",SITE.x()+1);
        assertThrows(IllegalArgumentException.class,()->PortalNbt.read(shifted));
        for(String field:List.of("X","Pocket")) {
            var tag=PortalNbt.write(p);
            tag.getCompound("PumpkinTrigger").putInt(field,9999);
            assertThrows(IllegalArgumentException.class,()->PortalNbt.read(tag));
        }
        var tag=PortalNbt.write(p);
        tag.getCompound("PumpkinTrigger").putString("State","JOINED");
        assertThrows(IllegalArgumentException.class,()->PortalNbt.read(tag));
    }

    @Test void generationRecoveryCannotEraseAnEncounter() {
        var p=ready();
        p.quarantine("before first summon");
        p.adminReassign();
        assertNull(p.pumpkin());
        var w=new World();
        w.run(LORD);
        w.portal.quarantine("after first summon");
        assertThrows(IllegalStateException.class,w.portal::adminReassign);
        assertNotNull(w.portal.destination());
        assertEquals(State.JOINED,w.portal.pumpkin().state());
    }

    @Test void ordinaryCopiesCanBeMinedButCannotConsumeAnElixirOrSpawn() {
        var w=new World();
        var t=w.portal.pumpkin();
        assertEquals(Use.MINE_ONLY,t.use(OTHER,SIR,false,false));
        assertEquals(Use.DENY,t.use(OTHER,LORD,false,false));
        assertEquals(Use.DENY,t.use(SITE,SIR,true,false));
        assertEquals(Use.DENY,t.use(SITE,LORD,false,true));
        for(var branch:Branch.values())assertEquals(Use.SUMMON,t.use(SITE,branch,false,false));
        assertEquals(JOINED,w.run(LORD));
        assertEquals(Use.MINE_ONLY,t.use(SITE,SIR,false,false));
        assertEquals(Use.DENY,t.use(SITE,LORD,false,false));
        var uncertain=PortalNbt.read(w.writes.get(0)).pumpkin();
        for(var branch:Branch.values())assertEquals(Use.DENY,uncertain.use(SITE,branch,false,false));
    }

    @Test void diagnosticShowsWhatJoinedWithoutInferringAReward() {
        var w=new World();
        w.run(LORD);
        var snapshot=StateAuditSnapshot.capture(List.of(w.portal),List.of());
        var row=snapshot.getAsJsonArray("portals").get(0).getAsJsonObject();
        var trigger=row.getAsJsonObject("pumpkinTrigger");
        assertEquals("JOINED",trigger.get("state").getAsString());
        assertEquals("born_in_chaos_v1:lord_pumpkinhead",trigger.get("rootType").getAsString());
        assertEquals(w.portal.pumpkin().claim().entity().toString(),trigger.get("rootUuid").getAsString());
        assertTrue(row.getAsJsonArray("recordedDefeatedBossIds").isEmpty());
        assertFalse(snapshot.get("runtimeAcceptancePassed").getAsBoolean());
    }
}
