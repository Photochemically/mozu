package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.ForgeGuide.*;
import static dev.expedition.exchange.ForgePlan.*;
import static dev.expedition.exchange.ForgeSupply.*;

class ForgeSupplyTest {
    private static final Machine ARC=new Machine("电弧炉",200,153600);
    private static final Machine MIX=new Machine("超级加热",0,0);
    private static final Route EXTRA=new Route(Map.of(MECHANISM,3,CRIMSON,2,TYRIAN,2),0);
    private static Plan combine(Map<String,Integer> bag){
        return plan(PARTS,bag,List.of(EXTRA),List.of(),true,true);
    }
    @Test void consumeExistingSteelOnceBeforeExpandingTheAlloyBatch(){
        var bag=Map.of(CRIMSON,3,TYRIAN,1,INGOT,22,ORE,1,MECHANISM,4);
        var order=combine(bag);
        assertEquals(0,order.use().get(CRIMSON).shortfall());
        var quote=expand(order,bag,s->List.of(ARC,MIX));
        assertEquals(List.of(SHELL,AZURE,CRIMSON,TYRIAN,INGOT),
            quote.batches().stream().map(b->b.step().product()).toList());
        var alloy=quote.batches().get(3);
        assertEquals(1,alloy.runs());
        assertEquals(2,alloy.surplus());
        assertEquals(new Request(2,1),quote.raw().get(ORE));
        assertEquals(1,quote.raw().get(ORE).missing());
        assertEquals(1,quote.raw().get(MECHANISM).missing());
        assertEquals(4,quote.raw().get("silentgear:crimson_iron_ingot").missing());
        assertEquals(4,quote.raw().get("silentgear:azure_silver_ingot").missing());
        assertEquals(1,quote.raw().get("minecraft:netherite_scrap").missing());
        assertEquals(1,quote.raw().get("minecraft:obsidian").missing());
        assertEquals(1,quote.raw().get("minecraft:shulker_shell").missing());
        assertEquals(2,quote.raw().get("minecraft:gold_ingot").missing());
        assertEquals(2,quote.raw().get("minecraft:blaze_rod").missing());
        assertEquals(1,quote.raw().get("minecraft:magma_cream").missing());
        assertEquals(1,quote.raw().get("minecraft:ender_pearl").missing());
        assertEquals(2,alloy.machines().size());
        assertEquals(quote.raw(),expand(order,bag,s->List.of(ARC)).raw());
    }
    @Test void skipCoveredInputsAndKeepUnverifiedIntermediateAsDebt(){
        var bag=Map.of(INGOT,25,CRIMSON,3,TYRIAN,2,AZURE,1,SHELL,1);
        var seen=new ArrayList<String>();
        var quote=expand(combine(bag),bag,s->{
            seen.add(s.product());
            return s.product().equals(TYRIAN)?List.of(MIX):List.of();
        });
        assertEquals(List.of(TYRIAN,CRIMSON),seen);
        assertEquals(new Request(4,3),quote.raw().get(CRIMSON));
        assertEquals(new Request(1,1),quote.raw().get(SHELL));
        assertEquals(1,quote.batches().size());
        var none=expand(combine(bag),bag,s->List.of());
        assertTrue(none.batches().isEmpty());
        assertEquals(1,none.raw().get(TYRIAN).missing());
        assertFalse(none.raw().containsKey("minecraft:netherite_scrap"));
    }
    @Test void fiveArmorRepairsAlsoIncreaseTheBatchAndScrapBill(){
        var rule=new Maintenance.Rule(TYRIAN,10,192,4,2);
        var repairs=Collections.nCopies(5,repair("create:netherite_diving_helmet",rule,1000,101,0,true));
        var order=plan(PARTS,Map.of(),List.of(EXTRA),repairs,true,true);
        var quote=expand(order,Map.of(),s->List.of(ARC));
        var alloy=quote.batches().stream().filter(b->b.step().product().equals(TYRIAN)).findFirst().orElseThrow();
        assertEquals(13,order.use().get(TYRIAN).required());
        assertEquals(4,alloy.runs());
        assertEquals(3,alloy.surplus());
        assertEquals(4,quote.raw().get("minecraft:netherite_scrap").required());
        assertEquals(28,quote.raw().get("silentgear:crimson_iron_ingot").required());
        assertEquals("电弧炉 800 刻 / 614400 FE",ARC.describe(4));
    }
    @Test void everyAlternativeSpendsOnlyTheSpecificUnitsReservedByTheMatcher(){
        var bill=BenchPlan.project(List.of("ore/gold","ore","gold","missing"),List.of("ore","gold","other"),
            s->s.equals("gold")?64:1,(target,actual)->List.of(target.split("/")).contains(actual));
        assertEquals(List.of(1,2,0),bill.used());
        assertEquals(List.of("missing"),bill.deficits());
        assertThrows(UnsupportedOperationException.class,()->bill.used().set(0,1));
    }
    @Test void orderIsAcyclicAndBatchCountsConserveMaterial(){
        var expanded=new HashSet<String>();
        for(var step:STEPS){
            assertTrue(expanded.add(step.product()));
            for(var feed:step.feeds())assertFalse(expanded.contains(feed.id()));
        }
        for(int c=0;c<6;c++)for(int y=0;y<6;y++)for(int a=0;a<3;a++){
            var bag=Map.of(CRIMSON,c,TYRIAN,y,AZURE,a);
            var result=expand(combine(bag),bag,s->List.of(MIX));
            int alloy=y<3?1:0;
            assertEquals(Math.max(0,3+alloy-c)*4,result.raw().getOrDefault("silentgear:crimson_iron_ingot",new Request(0,0)).missing());
            assertEquals(Math.max(0,alloy-a)*4,result.raw().getOrDefault("silentgear:azure_silver_ingot",new Request(0,0)).missing());
        }
    }
}
