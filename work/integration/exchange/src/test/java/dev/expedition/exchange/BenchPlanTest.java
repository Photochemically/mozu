package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BenchPlanTest {
    private record Stock(String item,int count){}
    private static boolean accepts(String cell,Stock stock){
        return Arrays.asList(cell.split("/")).contains(stock.item());
    }
    private static BenchPlan.Bill<String> price(List<String> cells,List<Stock> bag){
        return BenchPlan.price(cells,bag,Stock::count,BenchPlanTest::accepts);
    }
    @Test void identicalStacksSplitAcrossSlotsPayOnlyForTheirOwnUnits(){
        var shelf=Collections.nCopies(4,"sea/hell/deep");
        var bag=List.of(new Stock("sea",1),new Stock("hell",2),new Stock("deep",0),new Stock("dormant",64));
        assertEquals(List.of("sea/hell/deep"),price(shelf,bag).deficits());
        var full=new ArrayList<>(bag);
        full.add(new Stock("deep",1));
        assertTrue(price(shelf,full).ready());
        assertEquals(2,full.get(1).count());
        assertTrue(price(shelf,List.of(new Stock("deep",64))).ready());
    }
    @Test void potionLengthAndMarkedVariantsRemainSeparate(){
        var cells=List.of("long_night","long_night","tyrian","filter");
        var bill=price(cells,List.of(new Stock("night",10),new Stock("long_night",1),
            new Stock("tyrian_S",4),new Stock("filter_configured",3)));
        assertEquals(List.of("long_night","tyrian","filter"),bill.deficits());
    }
    @Test void overlappingTagsCanRequireAnAugmentingPath(){
        var bag=List.of(new Stock("a",1),new Stock("b",1),new Stock("c",1));
        assertTrue(price(List.of("a/b","b/c","a/b"),bag).ready());
        assertEquals(List.of("a/b"),price(List.of("a/b","a","b"),bag).deficits());
    }
    private static int exhaustive(List<Integer> cells,int index,int[] stocks){
        if(index==cells.size())return 0;
        int best=1+exhaustive(cells,index+1,stocks);
        for(int i=0;i<stocks.length;i++){
            if(stocks[i]==0 || (cells.get(index)&(1<<i))==0)continue;
            stocks[i]--;
            best=Math.min(best,exhaustive(cells,index+1,stocks));
            stocks[i]++;
        }
        return best;
    }
    @Test void compareAllThreeCellTagMasksAndSmallStackCountsWithBruteForce(){
        for(int mask=0;mask<512;mask++){
            var cells=List.of(mask&7,(mask>>3)&7,(mask>>6)&7);
            for(int counts=0;counts<27;counts++){
                int[] stacks={counts%3,(counts/3)%3,counts/9};
                var bill=BenchPlan.price(cells,List.of(0,1,2),i->stacks[i],(m,i)->(m&(1<<i))!=0);
                assertEquals(exhaustive(cells,0,stacks),bill.missing().size());
            }
        }
    }
    private static List<String> grid(String first,String second,String center){
        return List.of("crystal",first,"crystal",second,center,second,"crystal",first,"crystal");
    }
    @Test void twoStepsConsumeEightCrystalsAndSelectAllFourRoutePairs(){
        for(boolean first:new boolean[]{false,true})for(boolean second:new boolean[]{false,true}){
            var bag=new ArrayList<>(List.of(new Stock("crystal",7),new Stock("honey",2),new Stock("gilded",2),
                new Stock("inner",1),new Stock(first?"tube":"honey",2),new Stock(second?"steel":"gilded",2)));
            for(int turn=0;turn<2;turn++){
                var plan=BenchPlan.chain(grid("honey","honey","inner"),grid("honey","tube","inner"),
                    grid("gilded","gilded","base"),grid("gilded","steel","base"),bag,Stock::count,BenchPlanTest::accepts);
                assertEquals(first,plan.start());
                assertEquals(second,plan.upgrade());
                assertEquals(17,plan.bill().inputs().size());
                assertFalse(plan.bill().inputs().contains("base"));
                assertEquals(turn==0?List.of("crystal"):List.of(),plan.bill().deficits());
                bag.add(new Stock("crystal",1));
            }
        }
    }
    @Test void libraryAndFilterReserveSpecificShelvesBeforeUsingMixedStock(){
        var library=grid("sea/hell/deep","sea/hell/deep","table");
        var filter=grid("sea","brick","slab");
        var bag=new ArrayList<>(List.of(new Stock("sea",2),new Stock("hell",2),new Stock("deep",1),
            new Stock("crystal",8),new Stock("table",1),new Stock("brick",2),new Stock("slab",1)));
        assertTrue(price(library,bag).ready() && price(filter,bag).ready());
        var both=BenchPlan.together(library,library,filter,filter,bag,Stock::count,BenchPlanTest::accepts);
        assertEquals(18,both.bill().inputs().size());
        assertEquals(List.of("sea/hell/deep"),both.bill().deficits());
        var seaOnly=new ArrayList<>(bag.subList(3,bag.size()));
        seaOnly.add(new Stock("sea",5));
        assertEquals(List.of("sea/hell/deep"),BenchPlan.together(library,library,filter,filter,
            seaOnly,Stock::count,BenchPlanTest::accepts).bill().deficits());
        bag.add(new Stock("hell",1));
        assertTrue(BenchPlan.together(library,library,filter,filter,bag,Stock::count,BenchPlanTest::accepts).bill().ready());
    }
    @Test void togetherMayUseDifferentRoutesButCannotShareASingleCenter(){
        var plain=grid("sea","chest","table");
        var alt=grid("sea","circuit","table");
        var bag=List.of(new Stock("sea",4),new Stock("crystal",8),new Stock("chest",2),
                        new Stock("circuit",2),new Stock("table",1));
        var best=BenchPlan.together(plain,alt,plain,alt,bag,Stock::count,BenchPlanTest::accepts);
        assertEquals(List.of("table"),best.bill().deficits());
        assertTrue(best.start());
        assertFalse(best.upgrade());
        assertThrows(IllegalArgumentException.class,()->BenchPlan.together(plain,List.of(),plain,alt,bag,
            Stock::count,BenchPlanTest::accepts));
    }
    @Test void tiesPreferOriginalAndSizesFailClosed(){
        var a=grid("a","a","first");var b=grid("b","b","second");
        var tie=BenchPlan.chain(a,b,a,b,List.<Stock>of(),Stock::count,BenchPlanTest::accepts);
        assertFalse(tie.start() || tie.upgrade());
        assertThrows(IllegalArgumentException.class,()->BenchPlan.expand(a,9,b));
        assertThrows(IllegalArgumentException.class,()->price(Collections.nCopies(19,"a"),List.of()));
        assertThrows(IllegalArgumentException.class,()->price(a,Collections.nCopies(37,new Stock("a",1))));
    }
}
