package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Catalog.Bundle;
import static dev.expedition.exchange.Discovery.Site;
import static dev.expedition.exchange.Discovery.Site.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.FieldRation.Route;
import static dev.expedition.exchange.HaulPlan.*;
import static dev.expedition.exchange.HaulPlanTest.*;
import static dev.expedition.exchange.HaulMarket.Bid;

class PackingSplitTest {
    static final String BOOK="minecraft:book",BRICK="minecraft:brick",WRAP=FieldRation.WRAP;
    static final Set<Route> BOTH=Set.of(Route.HAND,Route.MIX);
    @Test void onePageServesSeveralPlacesAndOnlyOneOfTheAlternativesIsNeeded(){
        var map=Map.of(PAPER,List.of(WRECK,LIBRARY),BOOK,List.of(LIBRARY),"minecraft:compass",List.of(WRECK));
        var p=planner(Mode.MINE,Map.of(PAPER,4,BOOK,1,"minecraft:compass",1));
        assertEquals(Set.of(PAPER),SampleCover.select(map,k->p.sampleCost(k,"")));
        assertEquals(Set.of(),SampleCover.select(map,k->p.sampleCost(k,PAPER)));
        assertEquals(Set.of(BOOK),SampleCover.select(map,k->p.sampleCost(k,"minecraft:compass")));
        var only=Map.of(BRICK,List.of(WELL),BOOK,List.of(WELL));
        var brick=planner(Mode.RUIN,Map.of(BRICK,1,BOOK,1));
        assertEquals(Set.of(BOOK),SampleCover.select(only,k->brick.sampleCost(k,"")));
    }
    @Test void allTwentyPatternsStayProtectedEvenIfOnlyOneCanFinishAnOldRelic()throws Exception{
        var data=Discovery.read(DiscoveryTest.data());
        var items=new HashMap<String,Integer>();
        var matches=new HashMap<String,List<Site>>();
        data.pages().forEach((site,page)->{
            // Keep the real receipt within the main inventory. Include every pattern and
            // one ordinary alternative per site, even if a sherd already covers that site.
            var extra=page.items().stream().filter(id->!treasure(id)).findFirst().orElse("");
            for(String id:page.items()){
                if(!Discovery.sherd(id) && !id.equals(extra))continue;
                items.put(id,1);
            }
        });
        // Re-evaluate all eligible uses of each carried item, including the second
        // site for an item selected as the first ordinary alternative elsewhere.
        data.pages().forEach((site,page)->{
            for(String id:page.items())if(items.containsKey(id))
                matches.computeIfAbsent(id,k->new ArrayList<>()).add(site);
        });
        assertTrue(items.size()<=36);
        var stock=planner(Mode.RUIN,items);
        for(String id:SampleCover.select(matches,k->stock.sampleCost(k,"")))stock.sample(id);
        var plan=stock.finish();
        var saved=new HashSet<String>();
        for(String id:items.keySet())if(plan.total(id)==0)saved.add(id);
        assertEquals(20,saved.stream().filter(Discovery::sherd).count());
        var blank=new Discovery.Journal(UUID.randomUUID(),Set.of(),Set.of());
        var all=EnumSet.allOf(Site.class);
        assertEquals(data.copy(blank,all,items.keySet()),data.copy(blank,all,saved));
        for(var h:plan.holds()){
            var smaller=new HashSet<>(saved);
            smaller.remove(h.id());
            assertNotEquals(data.copy(blank,all,saved),data.copy(blank,all,smaller));
        }
    }
    @Test void overlappingChoicesMatchBruteForceAndDoNotDependOnOrder(){
        var random=new Random(6327);
        for(int round=0;round<140;round++){
            var input=new TreeMap<String,List<Site>>();
            var price=new HashMap<String,Integer>();
            var need=new HashSet<Site>();
            for(int i=0;i<7;i++){
                var sites=Arrays.stream(Site.values()).filter(s->random.nextInt(4)==0).toList();
                input.put("i"+i,sites);
                price.put("i"+i,random.nextInt(4));
                need.addAll(sites);
            }
            var chosen=SampleCover.select(input,price::get);
            assertEquals(chosen,SampleCover.select(input.descendingMap(),price::get));
            int best=Integer.MAX_VALUE;
            for(int mask=0;mask<128;mask++){
                var covered=new HashSet<Site>();
                int cost=0;
                for(int i=0;i<7;i++){
                    int c=price.get("i"+i);
                    if(c==0 || (mask & (1<<i))!=0){
                        covered.addAll(input.get("i"+i));
                        if(c>0)cost+=100+c;
                    }
                }
                if(covered.containsAll(need))best=Math.min(best,cost);
            }
            assertEquals(best,chosen.stream().mapToInt(k->100+price.get(k)).sum());
        }
    }
    @Test void oneWrapperPaysForJustOneRouteWithNextDestinationFirst(){
        var r=FieldRation.DIVE;
        var other=FieldRation.MINE;
        var bag=Map.of(WRAP,1,r.food,3,r.hand,2,r.basin,1,other.food,4,other.basin,2);
        var stock=planner(Mode.RUIN,bag).finish();
        for(var m:List.of(Mode.DIVE,Mode.MINE)){
            var b=PackingSplit.allocate(stock,m,List.of(),Map.of(Mode.MINE,BOTH,Mode.DIVE,BOTH),Map.of());
            assertEquals(1,b.batches().size());
            assertEquals(m,b.batches().get(0).mode());
            assertEquals(2,b.batches().get(0).yield());
            assertFalse(b.left().containsKey(unit(WRAP)));
            balance(stock,b);
        }
    }
    @Test void aSampleAndTargetComeBeforeTradeAndOnlyTheRemainderCanBeGround(){
        var p=planner(Mode.RUIN,Map.of(BRICK,10,PAPER,9));
        p.sample(BRICK);
        var mill=new FieldFind.Supply(FieldFind.RUIN.sources.get(0),9,true,0);
        assertEquals(2,p.powders(2,List.of(mill)));
        var quote=new Bid("all",1,new Bundle(BRICK,2),new Bundle(PAPER,3),1,8,2);
        var plan=p.finish();
        var b=PackingSplit.allocate(plan,Mode.RUIN,List.of(quote),Map.of(),Map.of(BRICK,mill));
        assertEquals(3,b.sale().total());
        assertEquals(1,b.batches().get(0).yield());
        assertTrue(b.left().isEmpty());
        balance(plan,b);
        assertEquals(7,plan.raw(BRICK));
        assertEquals(1,plan.held(BRICK,Reason.SAMPLE));
        assertEquals(2,plan.held(BRICK,Reason.POWDER));
    }
    @Test void badRecipesAndOldCoIngredientsNeverIncreaseOptionalBatchCount(){
        var r=FieldRation.MINE;
        var items=Map.of(WRAP,4,r.food,4,r.hand,4,BRICK,5);
        var counts=new HashMap<Bundle,Integer>();
        items.forEach((id,n)->counts.put(unit(id),n));
        var plan=new Planner(trip(Mode.MINE,Map.of(WRAP,4),items),counts,items).finish();
        var mill=new FieldFind.Supply(FieldFind.RUIN.sources.get(0),5,false,0);
        var other=new FieldFind.Supply(FieldFind.DIVE.sources.get(0),5,true,1);
        for(var route:List.of(mill,other)){
            var b=PackingSplit.allocate(plan,Mode.MINE,List.of(),Map.of(Mode.MINE,BOTH),Map.of(BRICK,route));
            assertTrue(b.batches().isEmpty());
            assertEquals(plan.returned(),b.left());
        }
    }
    @Test void randomizedInputsConserveEveryUnit(){
        var rng=new Random(6328);
        var r=FieldRation.MINE;
        var food=new Bid("all",1,new Bundle(r.food,3),null,2,4,3);
        var wrap=new Bid("all",1,new Bundle(WRAP,2),new Bundle(r.food,2),4,2,2);
        for(int i=0;i<400;i++){
            var inventory=new HashMap<String,Integer>();
            for(var k:List.of(WRAP,r.food,r.hand,r.basin,BRICK))inventory.put(k,1+rng.nextInt(18));
            var pl=planner(Mode.MINE,inventory);
            if(rng.nextBoolean())pl.sample(BRICK);
            pl.meals(r,rng.nextInt(6),true,true);
            var stock=pl.finish();
            var mill=new FieldFind.Supply(FieldFind.RUIN.sources.get(0),rng.nextInt(17),true,1);
            var b=PackingSplit.allocate(stock,Mode.MINE,List.of(food,wrap),Map.of(Mode.MINE,BOTH),Map.of(BRICK,mill));
            balance(stock,b);
        }
    }
    @Test void exactGradesRemainSeparateAndCannotBeGroundAsOrdinaryReturns(){
        var high=new Bundle(BRICK,1,Weaves.Quality.A);
        var raw=unit(BRICK);
        var items=Map.of(BRICK,9);
        var plan=new Planner(trip(Mode.RUIN,Map.of(),items),Map.of(high,3,raw,6),items).finish();
        var quote=new Bid("all",1,high.withCount(2),null,3,4,2);
        var mill=new FieldFind.Supply(FieldFind.RUIN.sources.get(0),9,true,0);
        var b=PackingSplit.allocate(plan,Mode.RUIN,List.of(quote),Map.of(),Map.of(BRICK,mill));
        assertEquals(Map.of(high,1),b.left());
        assertEquals(6,b.batches().get(0).yield());
        assertEquals(3,b.sale().total());
        balance(plan,b);
    }
    static void balance(HaulPlan p,PackingSplit b){
        var sum=new HashMap<>(b.left());
        for(var pick:b.sale().picks())for(var c:pick.bid().costs())sum.merge(c.withCount(1),c.count()*pick.batches(),Integer::sum);
        for(var batch:b.batches())for(var input:batch.inputs())sum.merge(input.withCount(1),input.count(),Integer::sum);
        assertEquals(p.returned(),sum);
        assertTrue(b.left().values().stream().allMatch(n->n>0));
    }
}
