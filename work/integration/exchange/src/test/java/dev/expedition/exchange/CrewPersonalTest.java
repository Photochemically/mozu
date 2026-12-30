package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.CrewPersonal.*;
import static dev.expedition.exchange.CrewPlan.*;
import static dev.expedition.exchange.CrewPlan.Job.*;
import static dev.expedition.exchange.CrewPlan.Wish.*;
import static dev.expedition.exchange.FieldKits.Mode;

class CrewPersonalTest {
    final UUID a=UUID.randomUUID(),b=UUID.randomUUID();
    final Kit empty=new Kit(false,false,false,false);
    @Test void toolIntentCannotBorrowSomebodyElsesEquipment(){
        var plan=CrewPlan.fresh().edit(a,Edit.share(WATCH)).edit(b,Edit.duty(BOOK,true)).edit(b,Edit.duty(GLASS,true));
        assertEquals(List.of(GLASS,BOOK),empty.missing(plan,a,Mode.MINE));
        assertEquals(List.of(BOOK),new Kit(true,false,false,false).missing(plan,b,Mode.MINE));
        assertTrue(new Kit(true,true,false,false).missing(plan,a,Mode.MINE).isEmpty());
        assertEquals(List.of(GLASS,BOOK),empty.missing(plan,a,Mode.MINE));
        assertFalse(plan.takes(a,BOOK));
    }
    @Test void remindersDeduplicateAJobAndAnInterestAndNeverConfuseMealsWithTools(){
        var plan=CrewPlan.fresh().edit(a,Edit.share(PATTERNS)).edit(a,Edit.duty(BRUSH,true)).edit(a,Edit.duty(MEALS,true));
        assertEquals(List.of(BRUSH),empty.missing(plan,a,Mode.RUIN));
        assertTrue(empty.missing(plan,b,Mode.RUIN).isEmpty());
        assertThrows(IllegalArgumentException.class,()->empty.has(MEALS));
        var scout=CrewPlan.fresh().edit(b,Edit.share(SURVEY));
        assertEquals(List.of(GLASS,COMPASS),empty.missing(scout,b,Mode.PATH));
        assertEquals(List.of(GLASS),empty.missing(scout,b,Mode.MINE));
    }
    @Test void commonWishDoesNotTransferPersonalStudyOrRevealUnknownSpecies(){
        var plan=CrewPlan.fresh().edit(a,Edit.share(WATCH));
        var names=Set.of("minecraft:zombie","minecraft:skeleton");
        var first=new Bestiary.Journal(a,Map.of("minecraft:zombie",Bestiary.Rank.SEEN));
        var second=new Bestiary.Journal(b,Map.of("minecraft:zombie",Bestiary.Rank.STUDIED));
        var x=GoalRoster.EMPTY.study(Mode.MINE,first,names);
        var y=GoalRoster.EMPTY.study(Mode.MINE,second,names);
        var wish=plan.leading().get(0);
        assertTrue(clue(wish,Mode.MINE,null,x).contains("初见待辨 1"));
        assertTrue(clue(wish,Mode.MINE,null,y).contains("初见待辨 0"));
        assertFalse(clue(wish,Mode.MINE,null,x).contains("minecraft:"));
        assertTrue(clue(wish,Mode.DIVE,null,GoalRoster.EMPTY.study(Mode.DIVE,first,names)).contains("暂无已核实"));
        assertEquals(Map.of(a,WATCH),plan.wishes());
    }
    @Test void compareTwoPersonalPrintBooksWithoutPublishingEither()throws Exception{
        var data=Discovery.read(DiscoveryTest.data());
        var valid=EnumSet.allOf(Discovery.Site.class);
        var plan=CrewPlan.fresh().edit(b,Edit.share(PATTERNS));
        var tag=new CompoundTag();
        String id="minecraft:arms_up_pottery_sherd";
        var site=Discovery.Site.WELL;
        tag.put(Discovery.LEDGER,new Discovery.Journal(a,Set.of(site),Set.of(id)).write());
        var before=tag.copy();
        var one=GoalBook.read(data,tag,a,valid,Set.of(site),Set.of());
        var two=GoalBook.read(data,new CompoundTag(),b,valid,Set.of(),Set.of(id));
        assertTrue(clue(PATTERNS,Mode.RUIN,one,null).contains("缺 12 种"));
        assertTrue(clue(PATTERNS,Mode.RUIN,two,null).contains("缺 13 种"));
        assertTrue(clue(SITES,Mode.RUIN,one,null).contains("5 处"));
        assertTrue(clue(SITES,Mode.RUIN,two,null).contains("6 处"));
        assertFalse(clue(RELICS,Mode.RUIN,one,null).contains("井绳末端"));
        assertEquals(before,tag);
        assertFalse(plan.toString().contains("arms_up"));
        assertFalse(plan.has(a));
    }
    @Test void corruptOrAbsentJournalDoesNotFallBackToACompanionsGoals(){
        for(var wish:List.of(SITES,RELICS,WATCH,PATTERNS))assertEquals("记录待核",clue(wish,Mode.RUIN,null,null));
    }
}
