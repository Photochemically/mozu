package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Catalog.Stage.*;

class GrowthTest {
    private static Catalog.Node node(String id){
        return new Catalog.Node(id,id,List.of(List.of("one")),null,null);
    }
    private static Trail.Route route(String name,int pending){
        return new Trail.Route(FieldPath.BASE+name,2,Collections.nCopies(pending,List.of("item")));
    }
    private static Growth.Milestone ordinary(Catalog.Stage stage){
        Growth.Milestone best=null;
        for(var key:List.of("works","field","craft","master"))
            best=Growth.consider(best,stage,node(key),List.of(List.of(route(key,2))));
        return best;
    }
    @Test void firstNightHasOnePracticalGoalThenGivesWayToProgress(){
        var hearth=route("hearth",2);
        var paths=List.of(hearth,route("survey",2));
        assertSame(hearth,Growth.task(START,paths,ordinary(START)));
        assertNull(Growth.task(START,paths,Growth.consider(null,START,node("craft"),List.of(List.of(route("handwork",1))))));
        assertNull(Growth.task(EARLY,paths,ordinary(EARLY)));
        assertNull(Growth.task(LATE,List.of(route("fair",1)),null));
    }
    @Test void eachStageHasAUsefulFallbackEvenAfterOutOfOrderClaims(){
        assertEquals("craft",ordinary(START).node().id());
        assertEquals("field",ordinary(EARLY).node().id());
        assertEquals("works",ordinary(MID).node().id());
        assertEquals("master",ordinary(LATE).node().id());
    }
    @Test void requiredProgressCountsEvenWhenCompanionBranchHasNotStarted(){
        var groups=List.of(List.of(route("mid_processing",0)),List.of(route("assembly",2),route("arcana",2)));
        var first=Growth.consider(ordinary(EARLY),EARLY,node("works"),groups);
        assertEquals("works",first.node().id());
        assertEquals(FieldPath.BASE+"assembly",first.route().id());
        assertEquals("还差 1 组",Growth.remaining(groups));
        assertEquals("任选一条",Growth.remaining(List.of(groups.get(1))));
    }
    @Test void doNotRepeatSatisfiedAlternativesOrSuggestMissingDefinitions(){
        var groups=List.of(List.of(route("mid_processing",1)),List.of(route("assembly",0),route("arcana",1)));
        var active=Growth.consider(null,MID,node("works"),groups);
        assertEquals(FieldPath.BASE+"mid_processing",active.route().id());
        assertSame(active,Growth.consider(active,MID,node("field"),List.of(List.of(new Trail.Route("absent",0,List.of())))));
        assertNull(Growth.consider(null,LATE,node("master"),List.of(groups.get(1))));
    }
    @Test void progressCommandsNeverSkipConfirmationOrStartAWatch(){
        for(int i=0;i<8;i++)for(String key:Catalog.KEYS){
            var command=Growth.continuation(key,(i&1)!=0,(i&2)!=0,(i&4)!=0);
            assertEquals(switch(key){
                case "works" -> (i&1)!=0?"path mid":"rewards works";
                case "master" -> (i&2)!=0?"path master":"rewards master";
                case "field" -> (i&4)!=0?"trip":"rewards field";
                default -> "rewards craft";
            },command);
        }
    }
    @Test void completingAnotherBranchDoesNotPayOrAdvertiseAnAlreadyClaimedReward(){
        var n=new Catalog.Node("master","研习",List.of(List.of("first","second")),null,null);
        var data=new net.minecraft.nbt.CompoundTag();
        assertEquals("查条件",Growth.label(Claims.status(data,n,k->false)));
        assertEquals("选补给",Growth.label(Claims.status(data,n,"first"::equals)));
        var ledger=new net.minecraft.nbt.CompoundTag();
        data.put(Claims.KEY,ledger);
        for(String value:List.of("materials","gear","pending_gear","other")){
            ledger.putString("master",value);
            var label=Growth.label(Claims.status(data,n,k->true));
            assertEquals(value.equals("materials") || value.equals("gear")?"补给已领":"记录异常，已暂停",label);
        }
    }
}
