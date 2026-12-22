package dev.expedition.bridge.city;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.city.CityDanger.*;
import static dev.expedition.bridge.city.CityFormation.*;
import static dev.expedition.bridge.city.CityPressure.*;
import static dev.expedition.bridge.city.CityTrace.Mark;

class CityFormationTest {
    static final Policy P=Policy.defaults();
    static final Point O=new Point(1,72,1);
    static final Unit ARCHER=new Unit(Role.RANGED,true);
    static final Unit SPIDER=new Unit(Role.FLANK,false);
    static Verdict at(Mode mode,Band b,Stock stock,Unit unit){
        return check(mode,decide(CityDangerTest.mode(mode),b,Source.NATURAL,false,Count.EMPTY),P,stock,unit,false);
    }
    @Test void apothTwoStepConversionAndBossTakeOneEliteSlot(){
        var n=new CompoundTag();
        assertEquals(Mark.NONE,CitySpawnGuard.marker(n));
        n.putString("apoth.miniboss","apotheosis:honeyed_archer");
        assertEquals(Mark.APOTH_MINIBOSS,CitySpawnGuard.marker(n));
        n.putBoolean("apoth.miniboss",true);
        assertEquals(Mark.APOTH_MINIBOSS,CitySpawnGuard.marker(n));
        n.putBoolean("apoth.boss",true);
        assertEquals(Mark.APOTH_BOSS,CitySpawnGuard.marker(n));
        n.putBoolean("apoth.miniboss",false);n.putBoolean("apoth.boss",false);
        assertEquals(Mark.NONE,CitySpawnGuard.marker(n));
    }
    @Test void unarmedBeforeDelayedTransformationIsNotAlwaysFrontLine(){
        var marker=Mark.APOTH_MINIBOSS;
        for(var template:List.of("apotheosis:overworld/honeyed_archer","apotheosis:overworld/undead_knight")){
            assertEquals(ARCHER,CitySpawnGuard.classify("minecraft:stray",false,marker,template));
            assertEquals(ARCHER,CitySpawnGuard.classify("minecraft:skeleton",false,marker,template));
            assertEquals(Unit.BASIC,CitySpawnGuard.classify("minecraft:skeleton",false,Mark.NONE,template));
        }
        assertEquals(Role.FRONT,CitySpawnGuard.classify("minecraft:skeleton",false,marker,"another:template").role());
        assertEquals(ARCHER,CitySpawnGuard.classify("minecraft:skeleton",true,marker,""));
    }
    @Test void roleClassificationUsesEquipmentButPreservesDistinctThreats(){
        assertEquals(Role.FRONT,role("minecraft:zombie",false));
        assertEquals(Role.RANGED,role("minecraft:stray",true));
        assertEquals(Role.CONTROL,role("minecraft:witch",true));
        assertEquals(Role.BLAST,role("mutantmonsters:creeper_minion",false));
        assertEquals(Role.FLANK,role("minecraft:phantom",false));
        assertEquals(Role.CONTROL,role("born_in_chaos_v1:supreme_bonescaller",false));
    }
    @Test void bandBoundariesAndDeepRoomsPermitMoreElitesWithoutEscalation(){
        Stock one=Stock.EMPTY.include(ARCHER,true);
        assertEquals(Reason.PROTECTED,at(Mode.ENFORCE,Band.SHELTER,Stock.EMPTY,Unit.BASIC).reason());
        assertEquals(Reason.ELITE,at(Mode.ENFORCE,Band.LIT,Stock.EMPTY,ARCHER).reason());
        for(var b:List.of(Band.QUIET,Band.STREET,Band.BUILDING)){
            assertEquals(Reason.PASS,at(Mode.ENFORCE,b,Stock.EMPTY,ARCHER).reason());
            assertEquals(Reason.ELITE,at(Mode.ENFORCE,b,one,ARCHER).reason());
        }
        assertEquals(Reason.PASS,at(Mode.ENFORCE,Band.DEEP,one,ARCHER).reason());
        assertEquals(Reason.ELITE,at(Mode.ENFORCE,Band.DEEP,one.include(ARCHER,true),ARCHER).reason());
    }
    @Test void districtEliteCountsOnlyEliteOutsideLocalRadius(){
        var live=new Live<Object>(O);
        for(int i=0;i<3;i++)live.add(new Object(),new Point(33,82,1),ARCHER);
        live.add(new Object(),new Point(33,83,1),ARCHER);
        live.add(new Object(),new Point(34,72,1),ARCHER);
        assertEquals(new Stock(0,3,0,0,0,0),live.stock());
        assertEquals(Reason.DISTRICT_ELITE,at(Mode.ENFORCE,Band.DEEP,live.stock(),ARCHER).reason());
        assertFalse(at(Mode.ENFORCE,Band.DEEP,live.stock(),SPIDER).deny());
    }
    @Test void hardCountersAndSpecialistTotalsLeaveRoomForOrdinaryFrontLine(){
        Unit blast=new Unit(Role.BLAST,false),control=new Unit(Role.CONTROL,false);
        assertEquals(Reason.ROLE,at(Mode.ENFORCE,Band.LIT,Stock.EMPTY,blast).reason());
        assertEquals(Reason.ROLE,at(Mode.ENFORCE,Band.QUIET,Stock.EMPTY,control).reason());
        Stock trio=Stock.EMPTY.include(blast,true).include(SPIDER,true).include(ARCHER,true);
        assertEquals(Reason.ROLE,at(Mode.ENFORCE,Band.STREET,trio,blast).reason());
        assertEquals(Reason.SPECIALISTS,at(Mode.ENFORCE,Band.STREET,trio,control).reason());
        assertEquals(Reason.PASS,at(Mode.ENFORCE,Band.BUILDING,trio,control).reason());
        assertEquals(Reason.PASS,at(Mode.ENFORCE,Band.STREET,trio,Unit.BASIC).reason());
    }
    @Test void mountedBossNeedsTwoPlacesAndCannotSpendLastOneTwice(){
        var r=Rules.defaults();
        for(var n:List.of(new Count(4,4,0,0),new Count(1,21,1,1),new Count(0,0,7,7),new Count(0,0,0,55))){
            assertFalse(decide(r,Band.STREET,Source.NATURAL,false,n).deny());
            assertTrue(decide(r,Band.STREET,Source.NATURAL,false,afterCompanion(n)).deny());
        }
        var pair=Stock.EMPTY.include(SPIDER,true);
        assertEquals(Reason.SPECIALISTS,at(Mode.ENFORCE,Band.QUIET,pair,ARCHER).reason());
        assertFalse(at(Mode.ENFORCE,Band.STREET,pair,ARCHER).deny());
        assertEquals(new Stock(1,1,1,0,0,1),pair.include(ARCHER,true));
    }
    @Test void pendingEliteAndVehicleAreNotDoubleCountedAndCancelledSlotsAreReleased(){
        var p=new CityPressure<Object>();var rider=new Object();var mount=new Object();
        p.reserve(12,rider,O,Source.NATURAL,ARCHER);
        p.reserve(12,mount,O,Source.NATURAL,SPIDER);
        var live=new Live<Object>(O);live.add(mount,O,SPIDER);
        assertEquals(new Count(2,2,2,2),p.count(12,Source.NATURAL,live));
        assertEquals(new Stock(1,1,1,0,0,1),live.stock());
        p.settle(12,e->e==mount);
        assertEquals(new Count(0,0,1,1),p.count(13,Source.NATURAL,new Live<>(O)));
        assertEquals(Count.EMPTY,p.count(212,Source.NATURAL,new Live<>(O)));
    }
    @Test void directChildrenShareSummonBurstWithoutClaimingTransfers(){
        var p=new CityPressure<Object>();var origins=new CityOrigins<Object>();
        for(String s:List.of("MOB_SUMMONED","APOTH_SUPPORT","MUTANT_MINION","SLIME_SPLIT")){
            assertEquals(Source.SUMMON,Source.of(s));var mob=new Object();
            origins.mark(10,mob,s,false);assertEquals(s,origins.take(10,mob,false));
            assertNull(origins.take(10,mob,false));
            p.reserve(10,mob,O,Source.of(s));
        }
        var n=p.count(10,Source.of("REINFORCEMENT"),new Live<>(O));
        assertEquals(Reason.SOURCE,decide(Rules.defaults(),Band.DEEP,Source.SUMMON,false,n).reason());
        assertEquals(0,p.count(10,Source.of("APOTH_MOUNT"),new Live<>(O)).source());
        assertEquals(Source.NATURAL,Source.of("APOTH_NATURAL"));
    }
    @Test void blockReleaseSharesSummonSlotsButNotUnrelatedSilverfish(){
        assertEquals(Source.SUMMON,Source.of("INFESTED_BLOCK"));
        assertEquals(Role.FLANK,role("minecraft:silverfish",false));
        assertEquals(Source.CAGE,Source.of("SPAWNER"));
        assertFalse(Source.of("SPAWN_EGG").managed());
        assertFalse(Source.of(null).managed());
    }
    @Test void observationsAndUnmanagedEventsRemainNonDestructive(){
        var v=at(Mode.OBSERVE,Band.LIT,Stock.EMPTY,ARCHER);
        assertFalse(v.deny());assertTrue(v.wouldDeny());
        for(var b:Band.values())for(var s:Source.values()){
            var base=decide(Rules.defaults(),b,s,true,Count.EMPTY);
            assertSame(base,check(Mode.ENFORCE,base,P,Stock.EMPTY,ARCHER,true));
        }
        var pass=decide(Rules.defaults(),Band.DEEP,Source.NATURAL,false,Count.EMPTY);
        assertEquals(Reason.MOD_NATURAL,check(Mode.ENFORCE,pass,P,Stock.EMPTY,ARCHER,true).reason());
        assertEquals(Reason.OFF,at(Mode.OFF,Band.LIT,Stock.EMPTY,ARCHER).reason());
    }
    @Test void operatorSeesConfiguredThresholdsAndNoInventedShelterAllowance(){
        var lit=CityTraceTest.preview(CityRoom.State.LIT,Rules.defaults());
        var label=CityCommands.composition(lit,P);
        assertTrue(label.contains("街区精英 0/3"));
        assertTrue(label.contains("爆破 0/0"));
        assertTrue(label.contains("机动 0/1"));
        assertEquals("",CityCommands.composition(CityTraceTest.preview(CityRoom.State.LIVING,Rules.defaults()),P));
    }
    @Test void policyRejectsIncompleteAndInvalidConfigButAllowsZero(){
        assertThrows(IllegalArgumentException.class,()->new Policy(1,Map.of()));
        assertThrows(IllegalArgumentException.class,()->new Policy(-1,P.bands()));
        assertThrows(IllegalArgumentException.class,()->new Limits(0,0,0,0,0,513));
        var none=new Policy(0,P.bands());
        var v=decide(Rules.defaults(),Band.DEEP,Source.NATURAL,false,Count.EMPTY);
        assertEquals(Reason.DISTRICT_ELITE,check(Mode.ENFORCE,v,none,Stock.EMPTY,ARCHER,false).reason());
    }
}
