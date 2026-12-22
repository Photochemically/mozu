package dev.expedition.bridge.domain;

import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.domain.BossEncounter.*;

class BossSettlementTest {
    static PortalRecord ready(){
        var gate=AcceptanceFixtures.all().stream().filter(f->f.id().equals("camp_boss")).findFirst().orElseThrow();
        var p=gate.record(new PortalRecord.Site("minecraft:overworld",2,67,3),20261104);
        var site=new PortalRecord.Site("dimdoors:dungeon_pockets",10,70,10);
        p.reserve(p.selection().content().target(),new PortalRecord.Destination(
                site.dimension(),2,new BlockBounds(0,0,0,64,128,64),site));
        p.generationStarted();p.registerExit(site);p.generationComplete();return p;
    }
    static PortalRecord reload(PortalRecord p){
        var data=new ExpeditionSavedData();data.add(p);
        return ExpeditionSavedData.load(data.save(new CompoundTag())).get(p.id());
    }
    @Test void oneNativeBatchIsNotAKillOrAReceipt(){
        var p=ready();
        assertFalse(p.permitBossDrops(CALLER,0,CALLER));
        assertNull(p.bossDropPermit());
        assertTrue(p.permitBossDrops(CALLER,0,STAGE_TWO));
        var reloaded=reload(p);
        assertEquals(encounterId(0),reloaded.bossDropPermit());
        assertFalse(alreadySettled(reloaded,CALLER,0));
        assertFalse(reloaded.permitBossDrops(CALLER,0,STAGE_TWO));
        assertFalse(reloaded.permitBossDrops(CALLER,1,STAGE_TWO));
        assertTrue(reloaded.recordBossDefeat(encounterId(0)));
        assertTrue(alreadySettled(reload(reloaded),CALLER,1));
        assertTrue(ready().permitBossDrops(CALLER,0,STAGE_TWO));
    }
    @Test void prePermitWorldWithCompletedFightCannotPayAgain(){
        var p=ready();p.recordBossDefeat(encounterId(2));
        var old=reload(p);assertNull(old.bossDropPermit());
        assertTrue(alreadySettled(old,CALLER,2));
        assertTrue(alreadySettled(old,CALLER,0));
        assertFalse(old.permitBossDrops(CALLER,2,STAGE_TWO));
        assertFalse(alreadySettled(null,CALLER,1));
        assertFalse(alreadySettled(old,TOWER_CALLER,0));
    }
    @Test void bothFormsMustBeInsideTheBoundPocket(){
        var p=ready();
        assertTrue(member(p,CALLER,0,CALLER,0,0,0));
        assertTrue(member(p,CALLER,0,STAGE_TWO,64,128,64));
        assertFalse(member(p,CALLER,0,STAGE_TWO,65,70,10));
        assertFalse(member(p,CALLER,0,CALLER,10,-1,10));
        assertFalse(member(p,CALLER,0,"minecraft:cow",10,70,10));
        assertFalse(member(p,TOWER_CALLER,0,STAGE_TWO,10,70,10));
        assertFalse(member(p,CALLER,-1,CALLER,10,70,10));
    }
    @Test void malformedAndRepeatedPermitsAreRejected(){
        var p=ready();
        for(var bad:new String[]{"","budget_boss_-1","budget_boss_01","other",null})
            assertThrows(IllegalArgumentException.class,()->p.restoreBossDropPermit(bad));
        p.restoreBossDropPermit(encounterId(1));
        assertThrows(IllegalArgumentException.class,()->p.restoreBossDropPermit(encounterId(1)));
    }
}
