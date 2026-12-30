package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.ForgeGuide.*;
import static dev.expedition.exchange.ForgePlan.*;

class ForgePlanTest {
    private static final Part HELM=PARTS.get(0), CHEST=PARTS.get(1), LEGS=PARTS.get(2), BOOTS=PARTS.get(3);
    private static final Maintenance.Rule BASE=new Maintenance.Rule(MECHANISM,10,192,4,2);
    private static final Route NONE=new Route(Map.of(),0);
    private static Repair worn(Part part,int damage){
        return repair(part.item(),BASE,1000,damage,0,true);
    }
    private static Plan protectedPlan(List<Part> pieces,Map<String,Integer> stock,Repair... repairs){
        return plan(pieces,stock,List.of(NONE),List.of(repairs),true,true);
    }
    @Test void freshSetAndFillUseDifferentScopes(){
        var have=Set.of(CHEST.item(),BOOTS.item(),"minecraft:iron_helmet");
        assertEquals(PARTS,select("all",have));
        assertEquals(List.of(HELM,LEGS),select("fill",have));
        assertEquals(List.of(BOOTS),select("boots",have));
        assertTrue(select("care",have).isEmpty());
        assertEquals(12,protectedPlan(select("fill",have),Map.of()).use().get(INGOT).required());
        var stock=Map.of(INGOT,24,MECHANISM,1,TYRIAN,1,CRIMSON,1,BOOTS.supply(),1);
        var safe=protectedPlan(PARTS,stock);
        assertEquals(1,safe.missing());
        assertEquals(24,safe.use().get(INGOT).required());
        assertEquals(0,plan(PARTS,stock,List.of(NONE),List.of(),false,true).missing());
        assertEquals(0,plan(PARTS,stock,List.of(NONE),List.of(),true,false).missing());
        assertEquals(4,PARTS.stream().map(Part::supply).distinct().count());
        assertEquals(4,PARTS.stream().map(Part::spare).distinct().count());
    }
    @Test void allSixteenCraftingChoicesPreserveFirstStoneAndUnrelatedStock(){
        for(int mask=0;mask<16;mask++){
            var stock=new HashMap<String,Integer>();
            stock.put(INGOT,24);
            for(int i=0;i<4;i++){
                var part=PARTS.get(i);
                boolean alt=(mask&(1<<i))!=0;
                stock.put(part.spare(),alt?2:1);
                stock.put(part.supply(),(alt?0:1)+(i==0?1:0));
            }
            var snapshot=Map.copyOf(stock);
            var row=protectedPlan(PARTS,stock);
            assertEquals(0,row.missing());
            assertEquals(Integer.bitCount(mask),row.stones());
            for(int i=0;i<4;i++){
                var part=PARTS.get(i);
                assertEquals((mask&(1<<i))==0?part.supply():part.spare(),row.choices().get(part));
            }
            assertEquals(snapshot,stock);
        }
    }
    @Test void aSingleStoneCanCompleteTheRecipeButIsNotOfferedForCare(){
        var bag=Map.of(INGOT,5,MECHANISM,1,HELM.spare(),1);
        var job=List.of(HELM);
        var repair=worn(HELM,500);
        var safe=protectedPlan(job,bag,repair);
        assertFalse(safe.major(0));
        assertEquals(5,safe.missing());
        assertEquals(0,safe.stones());
        assertEquals(0,plan(job,bag,List.of(NONE),List.of(repair),false,false).missing());
        assertEquals(0,plan(job,Map.of(INGOT,5,HELM.spare(),1),List.of(NONE),List.of(),false,false).missing());
    }
    @Test void reserveCountsAllRepairsAndDoesNotDoubleChargeTheMinimum(){
        var worn=protectedPlan(PARTS,Map.of(MECHANISM,4),worn(HELM,201),worn(LEGS,89));
        var line=worn.use().get(MECHANISM);
        assertEquals(new Use(1,0,4,0,4),line);
        assertEquals(1,line.shortfall());
        var costs=protectedPlan(List.of(),Map.of(),worn(BOOTS,500),worn(HELM,1),worn(LEGS,100),worn(CHEST,1000),worn(HELM,199));
        assertEquals(19,costs.missing());
        assertEquals(0,costs.stones());
    }
    @Test void restorationDebitsOnlyOnceAndQuotesRemainingDamageNotRoundedRestoredAmount(){
        var buffed=new Maintenance.Rule(MECHANISM,11,211,4,2);
        var r=repair(HELM.item(),buffed,1000,601,3,true);
        assertEquals(new WorkshopCare.Total(3,6,11,11),r.normal());
        assertEquals(500,r.major().restored());
        assertEquals(11,r.major().cost());
        assertEquals(new WorkshopCare.Total(1,1,7,7),r.rest());
        assertEquals(5,r.saved());
        var rounding=repair(CHEST.item(),buffed,1000,550,2,true);
        assertEquals(4,rounding.saved());
        assertEquals(1,rounding.units(true));
        assertNull(repair(HELM.item(),BASE,1000,299,0,true).major());
        assertNull(repair(HELM.item(),BASE,1000,600,32,true).major());
        assertNull(repair(HELM.item(),BASE,1000,600,36,true));
        assertNull(repair(HELM.item(),BASE,1000,600,0,false).major());
        assertNull(repair(HELM.item(),BASE,1000,0,0,true));
        assertNull(repair(HELM.item(),BASE,1000,1001,0,true));
        assertNotNull(repair(HELM.item(),BASE,4000,576,0,true).major());
    }
    @Test void oneSurplusStoneGoesToTheJobThatActuallySavesMore(){
        var a=worn(HELM,310);
        var b=worn(HELM,500);
        var stock=Map.of(INGOT,5,MECHANISM,5,HELM.spare(),2);
        var plan=protectedPlan(List.of(HELM),stock,a,b);
        assertEquals(0,plan.missing());
        assertFalse(plan.major(0));
        assertTrue(plan.major(1));
        assertEquals(MECHANISM,plan.choices().get(HELM));
        assertEquals(1,plan.use().get(HELM.spare()).spare());
        assertEquals(1,protectedPlan(List.of(HELM),stock,b,a).majorMask());
        assertEquals(0,protectedPlan(List.of(HELM),Map.of(INGOT,5,MECHANISM,10,HELM.spare(),4),a,b).stones());
    }
    @Test void deepDiveArmorUsesTheSameSteelAsChestplateAndSightUpgrade(){
        var rule=new Maintenance.Rule(TYRIAN,15,128,3,2);
        var gear=repair("create:netherite_diving_boots",rule,1000,150,0,true);
        assertNull(gear.major());
        var stock=Map.of(INGOT,8,TYRIAN,3,MECHANISM,1,CHEST.spare(),2);
        var ordinary=new Route(Map.of(),1);
        var high=new Route(Map.of(TYRIAN,2),0);
        var raw=plan(List.of(CHEST),stock,List.of(ordinary,high),List.of(gear),true,false);
        assertEquals(1,raw.route());
        assertEquals(0,raw.missing());
        var safe=plan(List.of(CHEST),stock,List.of(ordinary,high),List.of(gear),true,true);
        assertEquals(0,safe.route());
        assertEquals(1,safe.missing());
        assertEquals(0,safe.stones());
        assertEquals(new Use(1,0,2,0,3),safe.use().get(TYRIAN));
    }
    @Test void fullIndustrialCombinationAlsoReservesTheEyeAndNeverReusesOneIngredient(){
        var route=new Route(Map.of(MECHANISM,3,TYRIAN,2,CRIMSON,2),0);
        var stock=Map.of(INGOT,24,MECHANISM,4,TYRIAN,3,CRIMSON,3,BOOTS.supply(),1);
        var result=plan(PARTS,stock,List.of(route),List.of(),true,true);
        assertEquals(new Use(1,3,0,1,4),result.use().get(MECHANISM));
        assertEquals(1,result.missing());
        assertEquals(0,plan(PARTS,stock,List.of(route),List.of(),true,false).missing());
        var cells=new ArrayList<>(Collections.nCopies(22,"other"));
        cells.addAll(List.of("eye","eye"));
        var bill=BenchPlan.project(cells,List.of("other","eye"),s->s.equals("eye")?1:22,String::equals);
        assertEquals(List.of("eye"),bill.deficits());
        cells.add("other");
        assertThrows(IllegalArgumentException.class,()->BenchPlan.project(cells,List.of("eye"),s->1,String::equals));
    }
    @Test void compareAllSmallHoldingsWithIndependentExhaustiveSearch(){
        for(int m=0;m<=12;m++)for(int stones=0;stones<=4;stones++)for(int gold=0;gold<3;gold++){
            var repairs=List.of(worn(HELM,710),worn(HELM,300));
            var stock=Map.of(INGOT,5,MECHANISM,m,HELM.spare(),stones);
            var rows=List.of(new Route(Map.of(),2-gold),new Route(Map.of(MECHANISM,2),0));
            var result=plan(List.of(HELM),stock,rows,repairs,true,true);
            int best=999;
            for(int bits=0;bits<16;bits++){
                int spent=Integer.bitCount(bits&7);
                if(spent>Math.max(0,stones-1))continue;
                int care=((bits&1)==0?8:3)+((bits&2)==0?3:0);
                int need=Math.max(1,care)+((bits&4)==0?1:0)+((bits&8)==0?0:2);
                int deficit=Math.max(0,need-m)+((bits&8)==0?2-gold:0);
                best=Math.min(best,10*deficit+spent);
            }
            assertEquals(best,10*result.missing()+result.stones(),stock.toString());
        }
    }
    @Test void aPendingAwardIsTwoIndependentCounterfactualsNotExtraInventory(){
        var ordinary=Map.of(INGOT,24,BOOTS.supply(),1,CRIMSON,1);
        var safe=protectedPlan(PARTS,ordinary);
        assertEquals(3,safe.missing());
        var choices=prizes(safe,PARTS,ordinary,List.of(NONE),List.of(),true);
        assertEquals(List.of(MECHANISM,TYRIAN),choices.stream().map(x->x.reward().item()).toList());
        assertEquals(List.of(1,2),choices.stream().map(Preview::missing).toList());
        assertEquals(3,safe.missing());
        assertFalse(ordinary.containsKey(MECHANISM) || ordinary.containsKey(TYRIAN));
        var stone=Map.of(INGOT,5,MECHANISM,1,HELM.spare(),2);
        var job=List.of(HELM);
        var ready=protectedPlan(job,stone);
        assertEquals(0,ready.missing());
        assertEquals(1,ready.stones());
        assertEquals(List.of(0,1),prizes(ready,job,stone,List.of(NONE),List.of(),true).stream().map(Preview::stones).toList());
        assertTrue(prizes(protectedPlan(List.of(BOOTS),stone),List.of(BOOTS),stone,List.of(NONE),List.of(),true).isEmpty());
    }
    @Test void invalidPlansCannotOverflowTheBoundedSearch(){
        assertThrows(IllegalArgumentException.class,()->protectedPlan(List.of(HELM,HELM),Map.of()));
        assertThrows(IllegalArgumentException.class,()->plan(PARTS,Map.of(),List.of(),List.of(),true,true));
        assertNotNull(protectedPlan(PARTS,Map.of(),Collections.nCopies(6,worn(HELM,500)).toArray(Repair[]::new)));
        assertThrows(IllegalArgumentException.class,()->protectedPlan(PARTS,Map.of(),Collections.nCopies(7,worn(HELM,500)).toArray(Repair[]::new)));
    }
}
