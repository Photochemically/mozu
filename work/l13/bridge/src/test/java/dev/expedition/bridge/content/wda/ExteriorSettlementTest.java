package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import dev.expedition.bridge.domain.ExteriorBudget;
import dev.expedition.bridge.domain.ExteriorBudget.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;

class ExteriorSettlementTest {
    static final String OVER="minecraft:overworld",END="minecraft:the_end",HELL="minecraft:the_nether";
    static final String ROOT="minecraft:chests/",MINE=ROOT+"abandoned_mineshaft",CITY="expedition:city_wrappers/minecraft/chests/";
    static final Site BOX=new Site(OVER,"b:37","chest",CITY+"end_city_treasure",28);
    static final Site CART=new Site(OVER,"c:123","cart",MINE,7);
    static Line item(String id,int n){return new Line(id,ExteriorBudget.price(id),n);}
    static Plan plan(){return ExteriorBudget.plan(BOX.rule(),List.of(item("minecraft:diamond",7),item("minecraft:gold_ingot",24)));}
    static ExteriorLedger restart(ExteriorLedger l){return ExteriorLedger.load(l.save(new CompoundTag()));}

    @Test void exteriorRulesUseHostAndRootNotChildOrDimensionAlone() {
        String end=ROOT+"end_city_treasure";
        assertNull(ExteriorBudget.find(OVER,end,false));assertEquals("end",ExteriorBudget.find(END,end,false).profile());
        assertEquals("city",BOX.rule().profile());assertNull(ExteriorBudget.find(END,BOX.table(),false));
        assertNull(ExteriorBudget.find("dimdoors:dungeon_pockets",BOX.table(),false));
        assertNull(ExteriorBudget.find(OVER,"expedition:city_bonus",false));
        assertNull(ExteriorBudget.find(OVER,"expedition:city_wrappers/minecraft/chests/fake",false));
        assertNull(ExteriorBudget.find(OVER,ROOT+"spawn_bonus_chest",false));
        assertNull(ExteriorBudget.find(OVER,ROOT+"jungle_temple_dispenser",false));
        assertNotNull(ExteriorBudget.find(HELL,ROOT+"ruined_portal",false));
        assertNotNull(ExteriorBudget.find(OVER,ROOT+"ruined_portal",false));
        assertNull(ExteriorBudget.find(HELL,ROOT+"simple_dungeon",false));
    }
    @Test void minecartUsesItsOwnIdentityAndTableOnEitherSideOfReload() {
        assertNull(ExteriorBudget.find(OVER,MINE,false));assertNull(ExteriorBudget.find(OVER,BOX.table(),true));
        var l=new ExteriorLedger();var e=l.arm(CART,Mode.SETTLE);var later=restart(l);
        assertTrue(later.get(CART.key()).ready(CART,e.ticket));
        assertFalse(later.hold(new Site(OVER,"c:other","cart",MINE,7),e.ticket,plan(),false));
        assertFalse(later.hold(new Site(OVER,CART.key(),"cart",MINE,8),e.ticket,plan(),false));
        var p=ExteriorBudget.plan(CART.rule(),List.of(item("minecraft:torch",17)));
        assertTrue(later.hold(CART,e.ticket,p,false));
        assertTrue(later.get(CART.key()).summary().contains("no_player"));
    }
    @Test void watchlistCountsActualStacksAndOnlyOneRootReceivesABudget() {
        String id="enigmaticlegacy:astral_dust";
        assertEquals(720,ExteriorBudget.price(id));
        var p=ExteriorBudget.plan(BOX.rule(),List.of(item(id,4),item("minecraft:diamond",5)));
        assertEquals(4,p.watch());assertEquals(130*36,p.raw36());
        assertEquals(100*36,p.kept36());assertEquals(3,p.removed());
        assertArrayEquals(new int[]{4,2},p.keep());
    }
    @Test void templatesAndUnknownModLootSurviveEvenIfProtectedOnlyExceedsCap() {
        var rows=List.of(item("minecraft:netherite_upgrade_smithing_template",1),
            item("minecraft:heart_of_the_sea",1),item("minecraft:filled_map",1),
            item("other:unrecognized",3),item("minecraft:diamond",1));
        var p=ExteriorBudget.plan(new Rule("test",2*36),rows);
        assertArrayEquals(new int[]{1,1,1,3,0},p.keep());assertEquals(3,p.unknown());
        assertEquals(33*36,p.exempt36());assertEquals(p.exempt36(),p.kept36());
    }
    @Test void fragmentedStacksDoNotReceiveMultipleFirstCopies() {
        var p=ExteriorBudget.plan(new Rule("test",16*36),List.of(item("minecraft:diamond",2),
            item("minecraft:diamond",5),item("minecraft:gold_ingot",8)));
        assertArrayEquals(new int[]{1,0,1},p.keep());assertEquals(13,p.removed());
    }
    @Test void surveyKeepsTheRollAndChargesOnlyNewlyFilledSlots() {
        var l=new ExteriorLedger();var e=l.arm(BOX,Mode.SURVEY);var p=plan();
        assertTrue(p.removed()>0);assertTrue(l.hold(BOX,e.ticket,p,true));
        assertEquals(p.raw36(),e.held());l.finish(e,3*36);
        var text=restart(l).get(BOX.key()).summary();
        for(String s:List.of("FINAL","paid36=108","removed=0","context=player"))assertTrue(text.contains(s));
    }
    @Test void heldIsNeverRearmedAfterInterruptedPlacementOrCancellation() {
        var l=new ExteriorLedger();var e=l.arm(BOX,Mode.SETTLE);var p=plan();
        assertTrue(l.hold(BOX,e.ticket,p,false));
        assertEquals(p.kept36(),e.held());assertThrows(IllegalStateException.class,()->l.finish(e,p.raw36()));
        var later=restart(l);
        assertFalse(later.hold(BOX,e.ticket,p,true));assertThrows(IllegalStateException.class,()->later.cancel(BOX,e.ticket));
        assertThrows(IllegalArgumentException.class,()->later.arm(BOX,Mode.SURVEY));
        assertTrue(later.get(BOX.key()).summary().contains("paid36=?"));
        l.finish(e,0);assertThrows(IllegalStateException.class,()->l.finish(e,1));
        assertFalse(restart(l).hold(BOX,e.ticket,p,true));
    }
    @Test void cancelBeforeOpeningInvalidatesOldTokensAndRequiresOriginalSignature() {
        var l=new ExteriorLedger();var e=l.arm(BOX,Mode.SETTLE);
        assertThrows(IllegalStateException.class,()->l.cancel(BOX,UUID.randomUUID()));
        assertFalse(l.hold(new Site(OVER,BOX.key(),"barrel",BOX.table(),28),e.ticket,plan(),false));
        assertFalse(l.hold(new Site(OVER,BOX.key(),"chest",ROOT+"simple_dungeon",28),e.ticket,plan(),false));
        l.cancel(BOX,e.ticket);
        var second=l.arm(BOX,Mode.SURVEY);assertNotEquals(e.ticket,second.ticket);
        assertFalse(l.hold(BOX,e.ticket,plan(),false));
    }
    @Test void snapshotIsAnonymousReadOnlyAndDoesNotInventResultsForStoppedFills() {
        var l=new ExteriorLedger();var e=l.arm(BOX,Mode.SETTLE);
        var pending=e.report();
        assertFalse(pending.has("paid36") || pending.has("access") || pending.has("seed") || pending.has("key"));
        l.hold(BOX,e.ticket,plan(),false);
        var a=new com.google.gson.JsonArray();restart(l).append(a);
        var stopped=e.report();
        assertFalse(stopped.has("interrupted"));
        stopped.addProperty("interrupted",true);
        assertEquals(stopped,a.get(0));assertFalse(stopped.has("paid36"));
        l.finish(e,e.held()-36);
        var r=restart(l).get(BOX.key()).report();
        assertEquals(pending.get("sample"),r.get("sample"));
        assertEquals("FINAL",r.get("state").getAsString());assertEquals(e.held()-36,r.get("paid36").getAsInt());
        assertEquals(plan().removed(),r.get("removed").getAsInt());
    }
    @Test void corruptedAndDuplicateRowsFailClosed() {
        var l=new ExteriorLedger();var e=l.arm(BOX,Mode.SETTLE);l.hold(BOX,e.ticket,plan(),true);
        var root=l.save(new CompoundTag());var list=root.getList("Entries",Tag.TAG_COMPOUND);
        list.add(list.getCompound(0).copy());assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(root));
        list.remove(1);list.getCompound(0).putIntArray("Costs",new int[]{0,2,0,0,0,0,0});
        assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(root));
    }
    @Test void ceilingsAreExactForMixedCounts() {
        var rnd=new Random(226);
        for(int sample=0;sample<2000;sample++) {
            var lines=new ArrayList<Line>();
            for(int i=0;i<24;i++)lines.add(new Line(i%9==0?"minecraft:echo_shard":"test:"+i%7,rnd.nextInt(135),1+rnd.nextInt(64)));
            var rule=new Rule("test",rnd.nextInt(6000));var p=ExteriorBudget.plan(rule,lines);
            int kept=0,removed=0;
            for(int i=0;i<lines.size();i++) {
                var row=lines.get(i);int n=p.keep()[i];assertTrue(n>=0 && n<=row.count());
                if(row.cost36()==0 || ExteriorBudget.preserve(row.id()))assertEquals(row.count(),n);
                kept+=n*row.cost36();removed+=row.count()-n;
            }
            assertEquals(removed,p.removed());assertEquals(kept,p.kept36());
            assertTrue(kept<=Math.max(rule.cap36(),p.exempt36()));
        }
    }
}
