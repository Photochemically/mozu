package dev.expedition.exchange;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GoalLimboTest {
    @Test void blanksAndDisabledFeaturesDoNotLeakNamesOrShowFakeCompletion(){
        var tag=new CompoundTag();
        var plan=GoalLimbo.read(tag,false,false,false);
        assertTrue(plan.valid());
        assertEquals(3,plan.missing());
        assertEquals(GoalLimbo.OFF,plan.missingTides());
        assertTrue(plan.found().isEmpty());
        assertTrue(plan.earned().isEmpty());
        assertEquals(GoalLimbo.OFF,plan.echoes());
        assertEquals(GoalLimbo.OFF,plan.ruins());
        assertEquals(GoalLimbo.OFF,plan.rare());
        assertEquals(Claims.Status.LOCKED,plan.book());
        assertTrue(tag.isEmpty());
    }
    @Test void allPersonalCombinationsHideUnrecordedEventsWithoutGuessingTheirPosition(){
        for(int folio=0;folio<=7;folio++)for(int tide=0;tide<=3;tide++)
            for(int pairs=0;pairs<=7;pairs++)for(int sites=0;sites<=31;sites++){
                var tag=new CompoundTag();
                tag.putInt(LimboSurvey.KEY,folio);
                tag.putInt(LimboShore.KEY,pairs);
                tag.putInt(LimboArchive.KEY,sites);
                tag.putInt(LimboTide.KEY,tide);
                var before=tag.copy();
                var plan=GoalLimbo.read(tag,true,true,true);
                assertTrue(plan.valid());
                assertEquals(3-Integer.bitCount(folio),plan.missing());
                assertEquals(2-Integer.bitCount(tide),plan.missingTides());
                assertEquals(Integer.bitCount(pairs),plan.echoes());
                assertEquals(Integer.bitCount(sites&7),plan.ruins());
                assertEquals(Integer.bitCount(sites>>3),plan.rare());
                for(var k:LimboSurvey.Kind.values())assertEquals((folio&k.bit)!=0,plan.found().contains(k));
                for(var k:LimboTide.Kind.values())assertEquals((tide&k.bit)!=0,plan.earned().contains(k));
                assertEquals(before,tag);
            }
    }
    @Test void reverseSealAndSpentCrystalsDoNotCountAsExtraOrMissingRelics(){
        var tag=new CompoundTag();
        tag.putInt(LimboSurvey.KEY,7);
        tag.putInt(LimboTide.KEY,3);
        var first=GoalLimbo.read(tag,true,true,true);
        assertEquals(Claims.Status.READY,first.book());
        assertTrue(LimboSurvey.imprint(tag));
        var charge=new CompoundTag();
        charge.putInt("stock",0);
        charge.putLong("last",12);
        tag.put(LimboReserve.KEY,charge);
        assertEquals(first,GoalLimbo.read(tag,true,true,true));
        var awards=new CompoundTag();
        tag.put(Claims.KEY,awards);
        awards.putString(LimboSurvey.BOOK.id(),"gear");
        assertEquals(Claims.Status.CLAIMED,GoalLimbo.read(tag,true,true,true).book());
        tag.putInt(LimboSurvey.KEY,1);
        assertEquals(Claims.Status.INVALID,GoalLimbo.read(tag,true,true,true).book());
    }
    @Test void oneBrokenRecordDoesNotEraseOtherFindings(){
        var tag=new CompoundTag();
        tag.putInt(LimboSurvey.KEY,8);
        tag.putInt(LimboTide.KEY,2);
        tag.putInt(LimboShore.KEY,3);
        tag.putInt(LimboArchive.KEY,1);
        var p=GoalLimbo.read(tag,true,true,true);
        assertFalse(p.valid());
        assertEquals(GoalLimbo.BAD,p.missing());
        assertEquals(1,p.missingTides());
        assertEquals(2,p.echoes());
        assertEquals(1,p.ruins());
        tag.putString(LimboTide.KEY,"1");
        tag.putInt(LimboArchive.KEY,32);
        tag.putInt(LimboShore.KEY,-1);
        var bad=GoalLimbo.read(tag,true,true,true);
        assertEquals(GoalLimbo.BAD,bad.missingTides());
        assertEquals(GoalLimbo.BAD,bad.ruins());
        assertEquals(GoalLimbo.BAD,bad.rare());
        assertEquals(GoalLimbo.BAD,bad.echoes());
    }
}
