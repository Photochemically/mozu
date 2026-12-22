package dev.expedition.bridge.city;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.city.CityDanger.*;
import static dev.expedition.bridge.city.CityPlan.Zone;
import static dev.expedition.bridge.city.CityRoom.State;

class CityDangerTest {
    static final Rules RULES=Rules.defaults();
    static Rules mode(Mode mode){return new Rules(mode,2,3,5,7,9,22,8,4,4,5,56);}
    static Verdict natural(Band band,int local){
        return decide(RULES,band,Source.NATURAL,false,new Count(local,local,0,0));
    }
    @Test void allSourceReasonsPreserveManualAndPersistentMobs(){
        assertEquals(Source.NATURAL,Source.of("NATURAL"));
        assertEquals(Source.CAGE,Source.of("SPAWNER"));
        assertEquals(Source.SUMMON,Source.of("MOB_SUMMONED"));
        assertEquals(Source.SUMMON,Source.of("REINFORCEMENT"));
        assertEquals(Source.EVENT,Source.of("EVENT"));
        assertEquals(Source.PATROL,Source.of("PATROL"));
        assertEquals(Source.UNVERIFIED,Source.of(null));
        for(String name:new String[]{"COMMAND","STRUCTURE","CHUNK_GENERATION","BREEDING","JOCKEY",
                "SPAWN_EGG","BUCKET","DISPENSER","TRIGGERED","CONVERSION","FUTURE_MOD_REASON",null}){
            var s=Source.of(name);
            assertFalse(s.managed());
            assertEquals(Reason.EXEMPT,decide(RULES,Band.SHELTER,s,false,Count.EMPTY).reason());
        }
    }
    @Test void everyBandHasAnInclusiveLiveCap(){
        for(var zone:Zone.values()){
            Band b=band(zone,State.DARK);
            int limit=switch(zone){
                case CITY_OPEN,PARK -> 3;
                case STREET,ROOF,HIGHWAY -> 5;
                case BUILDING -> 7;
                case CELLAR,RAIL,RUIN -> 9;
                default -> -1;
            };
            assertEquals(limit,RULES.local(b));
            if(limit<0){
                assertEquals(Band.OUTSIDE,band(zone,State.LIVING));
                assertFalse(natural(b,100).deny());continue;
            }
            assertFalse(natural(b,limit-1).deny());
            assertEquals(Reason.LOCAL,natural(b,limit).reason());
            assertEquals(Band.LIT,band(zone,State.LIT));
            assertEquals(b,band(zone,State.CONTESTED));
            assertEquals(b,band(zone,State.UNKNOWN));
        }
    }
    @Test void livingOverridesEveryControlledBandButNeverExemptEvents(){
        for(var s:Source.values())if(s.managed()){
            for(var z:Zone.values())if(z.urban()){
                var b=band(z,State.LIVING);
                assertEquals(Reason.PROTECTED,decide(RULES,b,s,false,Count.EMPTY).reason());
                assertFalse(decide(RULES,b,s,true,Count.EMPTY).deny());
            }
        }
    }
    @Test void clearingLightingFurnishingAndBreachAreReversible(){
        var room=new CityRecognitionTest.TestRoom();
        room.light=0;
        assertFalse(natural(band(Zone.CELLAR,room.run().state()),2).deny());
        room.light=9;room.work=false;
        assertTrue(natural(band(Zone.CELLAR,room.run().state()),2).deny());
        room.work=true;
        assertTrue(natural(band(Zone.CELLAR,room.run().state()),0).deny());
        room.enemy=true;
        assertFalse(natural(band(Zone.CELLAR,room.run().state()),1).deny());
        room.enemy=false;room.set(4,2,CityRoom.Kind.GAP);
        assertFalse(natural(band(Zone.CELLAR,room.run().state()),0).deny());
    }
    @Test void observeAndOffCannotBlock(){
        assertEquals(RULES,mode(Mode.ENFORCE));
        var v=decide(mode(Mode.OBSERVE),Band.SHELTER,Source.CAGE,false,Count.EMPTY);
        assertTrue(v.wouldDeny());assertFalse(v.deny());
        var off=decide(mode(Mode.OFF),Band.SHELTER,Source.NATURAL,false,Count.EMPTY);
        assertFalse(off.wouldDeny());assertFalse(off.deny());
        assertThrows(IllegalArgumentException.class,()->new Rules(Mode.ENFORCE,2,3,5,7,9,22,0,4,4,5,56));
    }
    @Test void districtSourceAndDimensionAreIndependentAndNeverOpenExtraSpawns(){
        for(var source:Source.values())if(source.managed()){
            int max=RULES.burst(source);
            assertEquals(Reason.DISTRICT,decide(RULES,Band.DEEP,source,false,new Count(0,22,0,0)).reason());
            assertEquals(Reason.SOURCE,decide(RULES,Band.DEEP,source,false,new Count(0,1,max,max)).reason());
            assertEquals(Reason.DIMENSION,decide(RULES,Band.DEEP,source,false,new Count(0,0,0,56)).reason());
            assertEquals(Reason.PASS,decide(RULES,Band.DEEP,source,false,new Count(8,21,max-1,55)).reason());
        }
    }
}
