package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.HaulMarket.*;
import static dev.expedition.exchange.HaulPlan.unit;
import static dev.expedition.exchange.Catalog.*;
import static org.junit.jupiter.api.Assertions.*;

class HaulMarketTest {
    static final String COAL="minecraft:coal",IRON="immersiveengineering:plate_iron";
    static final String W="create:whisk",PAPER="minecraft:paper",TYRIAN="silentgear:tyrian_steel_dust";
    static Bid bid(String a,int n,String b,int m,int emeralds,int stock){
        return new Bid("job",2,new Bundle(a,n),b==null?null:new Bundle(b,m),emeralds,stock,n);
    }
    static int brute(List<Bid> offers,Map<Bundle,Integer> pool,int i){
        if(i>=offers.size())return 0;
        var row=offers.get(i);
        int best=0;
        for(int n=0;n<=row.stock();n++){
            var copy=new HashMap<>(pool);
            boolean valid=true;
            for(var cost:row.costs()){
                var key=cost.withCount(1);
                int remain=copy.getOrDefault(key,0)-n*cost.count();
                if(remain<0){valid=false;break;}
                copy.put(key,remain);
            }
            if(valid)best=Math.max(best,n*row.pay()+brute(offers,copy,i+1));
        }
        return best;
    }
    static void check(Basket basket,Map<Bundle,Integer> pool){
        var copy=new HashMap<>(pool);
        int total=0;
        for(var p:basket.picks()){
            assertTrue(p.batches()>0 && p.batches()<=p.bid().stock());
            p.bid().take(copy,p.batches());
            total+=p.batches()*p.bid().pay();
        }
        assertEquals(total,basket.total());
        assertTrue(copy.values().stream().allMatch(n->n>=0));
    }
    @Test void oneShipmentBeatsAddingTheValueOfCompetingBuyers(){
        var orders=List.of(bid(COAL,4,IRON,4,1,4),bid(COAL,4,W,1,2,2));
        var pool=Map.of(unit(COAL),12,unit(IRON),16,unit(W),2);
        var result=plan(orders,pool);
        assertEquals(5,result.total());
        assertEquals(2,result.picks().size());
        check(result,pool);
    }
    @Test void expensiveSingleOrderCanLoseToTwoSmallOrders(){
        var rows=List.of(bid(PAPER,7,W,1,5,1),bid(PAPER,4,IRON,2,3,2));
        var pool=Map.of(unit(PAPER),8,unit(IRON),4,unit(W),1);
        var result=plan(rows,pool);
        assertEquals(6,result.total());
        assertEquals(1,result.picks().size());
        assertEquals(rows.get(1),result.picks().get(0).bid());
        check(result,pool);
    }
    @Test void actualPriceAndRemainingStockReplaceNominalPrice(){
        var pool=Map.of(unit(COAL),12,unit(IRON),16);
        var base=bid(COAL,4,IRON,4,1,4);
        var sale=new Bid("gunsmith",2,new Bundle(COAL,3),base.second(),1,4,4);
        var scarce=new Bid("gunsmith",2,sale.first(),base.second(),1,1,4);
        var sold=new Bid("gunsmith",2,sale.first(),base.second(),1,0,4);
        var dear=new Bid("gunsmith",2,new Bundle(COAL,6),base.second(),1,4,4);
        assertEquals(3,base.batches(pool));
        assertEquals(4,sale.batches(pool));
        assertEquals(1,scarce.batches(pool));
        assertEquals(0,sold.batches(pool));
        assertEquals(2,dear.batches(pool));
    }
    @Test void singleSlotAndReversedTradeShareTheSameInputs(){
        var pool=Map.of(unit(COAL),10,unit(IRON),4);
        var single=bid(COAL,3,null,0,1,5);
        var reversed=bid(IRON,4,COAL,4,3,1);
        var result=plan(List.of(single,reversed),pool);
        assertEquals(5,result.total());
        check(result,pool);
        assertThrows(IllegalArgumentException.class,()->single.take(new HashMap<>(pool),4));
    }
    @Test void gradedDustRequiresAnExactGradeAndSharesThePaperLimit(){
        var offers=new ArrayList<Bid>();
        int pay=1;
        for(var q:List.of(Weaves.Quality.C,Weaves.Quality.A,Weaves.Quality.S))
            offers.add(new Bid("machinist",5,new Bundle(PAPER,4),new Bundle(TYRIAN,1,q),pay++,1,4));
        var stock=Map.of(unit(PAPER),4,unit(TYRIAN),3,offers.get(0).second(),1,offers.get(1).second(),1);
        assertEquals(2,plan(offers,stock).total());
        assertEquals(0,plan(offers,Map.of(unit(PAPER),4,unit(TYRIAN),30)).total());
        assertEquals(0,plan(offers,Map.of(unit(PAPER),3,offers.get(2).second(),1)).total());
    }
    @Test void oldMaterialsMayOnlySupplementOneWholeFreshSide(){
        var a=bid(COAL,4,IRON,4,1,4);
        var j=HaulPlanTest.trip(FieldKits.Mode.MINE,Map.of(COAL,10,IRON,4),Map.of(COAL,12,IRON,8));
        var p=new HaulPlan.Planner(j,Map.of(unit(COAL),12,unit(IRON),8),j.end().items());
        var h=p.finish();
        assertTrue(a.relevant(h));
        assertEquals(0,a.batches(h.returned()));
        assertEquals(1,a.withStores(h));
        assertEquals(2,a.missing(h.returned(),a.first()));
        p.hold(COAL,10,HaulPlan.Reason.LIGHT);
        assertEquals(0,a.withStores(p.finish()));
    }
    @Test void shopCanQuoteOneMixedAlternativeWithoutSpendingTheSamePaperTwice(){
        var grade=Weaves.Quality.A;
        var j=HaulPlanTest.trip(FieldKits.Mode.MINE,Map.of(PAPER,4),Map.of(PAPER,4,TYRIAN,1,IRON,4));
        var dust=new Bundle(TYRIAN,1,grade);
        var p=new HaulPlan.Planner(j,Map.of(unit(PAPER),4,dust,1,unit(IRON),4),j.end().items());
        var master=new Bid("machinist",5,new Bundle(PAPER,4),dust,8,1,4);
        var out=new Bid("machinist",5,new Bundle(PAPER,4),dust,8,0,4);
        var wrong=new Bid("machinist",5,new Bundle(PAPER,4),new Bundle(TYRIAN,1,Weaves.Quality.S),12,1,4);
        var small=bid(PAPER,4,IRON,4,2,1);
        var closed=p.finish();
        assertEquals(0,plan(List.of(master,small),closed.returned()).total());
        assertEquals(8,alternative(List.of(small,wrong,master),closed).orElseThrow().paid());
        assertEquals(2,alternative(List.of(small,wrong,out),closed).orElseThrow().paid());
        p.sample(PAPER);
        assertTrue(alternative(List.of(small,wrong,master),p.finish()).isEmpty());
    }
    @Test void mixedBillsMatchIndependentExhaustiveSearch(){
        var rng=new Random(580);
        var names=List.of(COAL,W,IRON,PAPER);
        for(int t=0;t<350;t++){
            var rows=new ArrayList<Bid>();
            var pool=new HashMap<Bundle,Integer>();
            for(var id:names)pool.put(unit(id),rng.nextInt(14));
            for(int i=0;i<5;i++){
                int a=rng.nextInt(names.size()),b=(a+1+rng.nextInt(3))%4;
                rows.add(bid(names.get(a),1+rng.nextInt(5),rng.nextBoolean()?null:names.get(b),1+rng.nextInt(5),
                    1+rng.nextInt(6),rng.nextInt(4)));
            }
            var result=plan(rows,pool);
            assertEquals(brute(rows,pool,0),result.total());
            check(result,pool);
        }
    }
    @Test void extremelyLargeMenusStayBoundedAndFeasible(){
        for(int count:new int[]{40,120}){
            var list=new ArrayList<Bid>();
            for(int i=0;i<count;i++)list.add(bid(COAL,1+i%4,IRON,2+i%3,1+i%8,64));
            var pool=Map.of(unit(COAL),1200,unit(IRON),900);
            var result=plan(list,pool);
            check(result,pool);
            assertEquals(result,plan(list,pool));
        }
    }
    @Test void malformedTradesCannotCreateAnUnlimitedPlan(){
        assertThrows(IllegalArgumentException.class,()->bid(COAL,1,COAL,1,1,1));
        assertThrows(IllegalArgumentException.class,()->bid(COAL,1,W,0,1,1));
        assertThrows(IllegalArgumentException.class,()->bid(COAL,1,W,1,0,1));
        assertThrows(IllegalArgumentException.class,()->bid(COAL,1,W,1,1,-1));
    }
}
