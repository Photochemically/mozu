package dev.expedition.exchange;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.WorldChapter.Mark.*;
import static org.junit.jupiter.api.Assertions.*;

class WorldChapterTest {
    @Test void noLoginWritesAndLegacyRecordsAreLeftAlone(){
        assertFalse(AdventureDesk.opted(null));
        assertFalse(AdventureDesk.choose(null,true));
        var p=new CompoundTag();
        p.putLong("claim",77);p.putString("journey","open");
        var before=p.copy();
        assertFalse(AdventureDesk.opted(p));
        assertEquals(before,p);
        assertTrue(AdventureDesk.choose(p,true));
        assertTrue(AdventureDesk.opted(p));
        assertFalse(AdventureDesk.opted(before));
        assertTrue(AdventureDesk.choose(p,false));
        assertEquals(before,p);
    }
    @Test void unknownPreferenceIsNeverOverwritten(){
        var p=new CompoundTag();
        p.putInt("expedition_assist",1);
        assertFalse(AdventureDesk.opted(p));
        assertFalse(AdventureDesk.choose(p,false));
        p.putByte("expedition_assist",(byte)2);
        assertFalse(AdventureDesk.choose(p,true));
        assertEquals(2,p.getByte("expedition_assist"));
    }
    @Test void anyOrderAllSubsetsPersistAndRepeatWinsAreSilent(){
        for(int bits=0;bits<16;bits++){
            var state=new WorldChapter();
            assertFalse(state.isDirty());
            for(var mark:new WorldChapter.Mark[]{END,NAME,ASH,SEA})if((bits&mark.bit)!=0)assertTrue(state.win(mark));
            assertEquals(bits!=0,state.isDirty());
            var tag=state.save(new CompoundTag());
            assertEquals(bits,tag.getInt("victories"));
            var restored=WorldChapter.read(tag);
            assertTrue(restored.valid());
            for(var mark:WorldChapter.Mark.values()){
                assertEquals((bits&mark.bit)!=0,restored.has(mark));
                if(restored.has(mark))assertFalse(restored.win(mark));
            }
            assertFalse(restored.isDirty());
            assertEquals(tag,restored.save(new CompoundTag()));
            assertEquals((bits&3)==3,restored.resonance());
        }
    }
    @Test void twoWorldsCannotShareKillsOrBonuses(){
        var a=new WorldChapter();var b=new WorldChapter();
        a.win(END);
        assertNotEquals(a.next(),b.next());
        assertFalse(b.has(END));
        assertFalse(b.outer(3000,0,0));
        assertNull(WorldRules.bonus(FieldRation.PATH,b));
    }
    @Test void corruptOrNewerSaveRefusesWinsWithoutConvertingAnything(){
        for(int i=0;i<7;i++){
            var tag=new WorldChapter().save(new CompoundTag());
            switch(i){
                case 0 -> tag.remove("version");
                case 1 -> tag.putInt("version",2);
                case 2 -> tag.putLong("victories",7);
                case 3 -> tag.putInt("victories",-1);
                case 4 -> tag.putInt("victories",16);
                case 5 -> tag.putBoolean("other",true);
                default -> tag.remove("victories");
            }
            var frozen=WorldChapter.read(tag);
            assertFalse(frozen.valid());
            for(var mark:WorldChapter.Mark.values())assertFalse(frozen.win(mark));
            assertFalse(frozen.isDirty());
            assertEquals(tag,frozen.save(new CompoundTag()));
            frozen.save(new CompoundTag()).putInt("version",11);
            assertEquals(tag,frozen.save(new CompoundTag()));
        }
    }
    @Test void noPocketBossCreditOrUncreditedDeaths(){
        assertEquals(SEA,WorldRules.boss(true,true,false,true));
        assertEquals(ASH,WorldRules.boss(false,true,false,true));
        assertEquals(ASH,WorldRules.boss(false,false,true,true));
        assertNull(WorldRules.boss(true,false,true,true));
        for(boolean guardian:new boolean[]{true,false}){
            assertNull(WorldRules.boss(guardian,false,false,true));
            assertNull(WorldRules.boss(guardian,true,false,false));
            assertNull(WorldRules.boss(guardian,false,true,false));
        }
    }
    @Test void eachWinOnlyUpgradesItsOwnFood(){
        for(var mark:WorldChapter.Mark.values()){
            var s=new WorldChapter();s.win(mark);
            int matches=0;
            for(var meal:FieldRation.values()){
                var bonus=WorldRules.bonus(meal,s);
                if(bonus==null)continue;
                matches++;
                assertEquals(mark,bonus.mark());
                assertEquals(switch(mark){case SEA->FieldRation.DIVE;case END->FieldRation.PATH;
                    case NAME->FieldRation.MINE;case ASH->FieldRation.RUIN;},meal);
                assertEquals(switch(mark){case SEA->60;case END->30;case NAME->45;case ASH->20;},bonus.seconds());
            }
            assertEquals(1,matches);
        }
    }
    @Test void noOverwriteOfStrongerLongerOrPermanentEffect(){
        assertFalse(WorldRules.improves(0,-1,30));
        assertFalse(WorldRules.improves(0,600,30));
        assertFalse(WorldRules.improves(0,601,30));
        assertFalse(WorldRules.improves(1,10,30));
        assertTrue(WorldRules.improves(0,599,30));
    }
    @Test void dragonVictoryOuterRadiusAndOneRollInTwentyFour(){
        var state=new WorldChapter();
        assertFalse(state.outer(1024,0,0));
        state.win(END);
        assertFalse(state.outer(Double.NaN,0,0));
        assertFalse(state.outer(0,Double.POSITIVE_INFINITY,0));
        assertFalse(state.outer(0,1023.99,0));
        assertFalse(state.outer(700,-700,0));
        assertTrue(state.outer(-800,-800,0));
        assertTrue(state.outer(-1024,0,0));
        int hit=0;
        for(int i=0;i<24;i++)if(state.outer(0,1024,i))hit++;
        assertEquals(1,hit);
    }
    @Test void shadeCanFadeOnceAndCannotDropTwiceEvenAfterReload(){
        var entity=new CompoundTag();
        assertFalse(WorldRules.fade(entity,40,40,25));
        assertFalse(WorldRules.take(entity));
        assertTrue(WorldRules.mark(entity));
        assertFalse(WorldRules.mark(entity));
        assertFalse(WorldRules.fade(entity,40,40,19));
        assertFalse(WorldRules.fade(entity,40,40,40));
        assertFalse(WorldRules.fade(entity,40,40,Float.NaN));
        assertTrue(WorldRules.fade(entity,40,40,20));
        entity=entity.copy();
        assertFalse(WorldRules.fade(entity,20,40,1));
        assertTrue(WorldRules.take(entity));
        assertFalse(WorldRules.take(entity.copy()));
        assertFalse(WorldRules.mark(entity));
        assertFalse(WorldRules.shade(entity));
    }
    @Test void firstHitKillAndMalformedTags(){
        var tag=new CompoundTag();WorldRules.mark(tag);
        assertTrue(WorldRules.take(tag));
        tag.putInt(WorldRules.SHADE,1);
        assertFalse(WorldRules.take(tag));
        assertFalse(WorldRules.mark(tag));
        assertFalse(WorldRules.relic(null));
        assertFalse(WorldRules.relic(tag));
        tag.putInt(WorldRules.RELIC,1);
        assertFalse(WorldRules.relic(tag));
        tag.putBoolean(WorldRules.RELIC,true);
        assertTrue(WorldRules.relic(tag));
        tag.putByte(WorldRules.RELIC,(byte)2);
        assertFalse(WorldRules.relic(tag));
    }
    @Test void powersRequireTheRightVictoryAndContextWithoutATaskChain(){
        for(int i=0;i<16;i++){
            var s=new WorldChapter();
            for(var m:WorldChapter.Mark.values())if((m.bit&i)!=0)s.win(m);
            for(int j=0;j<8;j++){
                boolean crouch=(j&1)!=0, water=(j&2)!=0, fire=(j&4)!=0;
                assertEquals(crouch && water && s.has(SEA),WorldRules.Power.TIDE.available(s,crouch,water,fire));
                assertEquals(crouch && fire && s.has(ASH),WorldRules.Power.CINDER.available(s,crouch,water,fire));
                assertEquals(s.has(END),WorldRules.Power.DRIFT.available(s,crouch,water,fire));
            }
            assertEquals(30,WorldRules.Power.TIDE.delay(s));
            assertEquals(45,WorldRules.Power.CINDER.delay(s));
            assertEquals(s.resonance()?25:45,WorldRules.Power.DRIFT.delay(s));
        }
    }
    @Test void disabledFoodModuleNeverPromisesFoodAndPowersRemainVisible(){
        for(var m:WorldChapter.Mark.values()){
            assertFalse(m.gift(false).contains(m.benefit));
            assertTrue(m.gift(true).contains(m.benefit));
        }
        assertTrue(SEA.gift(false).contains("海洋之心"));
        assertTrue(ASH.gift(false).contains("下界之星"));
    }
    @Test void optionalResonanceDoesNotGateTheRelic(){
        var s=new WorldChapter();s.win(END);
        assertEquals(45,WorldRules.cooldown(s));
        s.win(NAME);s.win(ASH);
        assertEquals(45,WorldRules.cooldown(s));
        s.win(SEA);
        assertEquals(25,WorldRules.cooldown(WorldChapter.read(s.save(new CompoundTag()))));
    }
}
