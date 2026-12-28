package dev.expedition.exchange;

import com.google.gson.*;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Weaves.Quality;

class GradedMarketTest {
    private static JsonObject requests() throws Exception { return CatalogTest.read("master_materials","materials"); }
    private static Catalog market() throws Exception { return GradedMarket.extend(DemandTest.all(),requests()); }
    private static Maintenance service() throws Exception {
        return Maintenance.read(CatalogTest.read("industrial_service","service"));
    }
    private static final String STEEL="immersiveengineering:armor_steel_chestplate";
    private static final String DUST="silentgear:crimson_steel_dust";

    @Test void allOrderBooksLoadTogetherAndNoRoseQuartzResale() throws Exception {
        var all=ArmorWorkshopTest.files();
        all.put("manuals",CatalogTest.read("master_books","manuals"));
        all.put("materials",requests());
        var live=Catalog.load(all::get,all::containsKey,(n,e)->fail(n,e)).catalog();
        assertEquals(30,live.orders().size());
        assertEquals(30,live.demand().size());
        assertTrue(live.orders().stream().anyMatch(o->o.result().item().equals("create:polished_rose_quartz")));
        assertTrue(GradedMarket.buyer(live,"create:polished_rose_quartz",Quality.S).isEmpty());
        assertTrue(GradedMarket.buyer(live,"create:sturdy_sheet",Quality.S).isPresent());
    }

    @Test void allFiveProfessionsBuySeparateMasterLots() throws Exception {
        var market=market();
        assertEquals(25,market.demand().size());
        int total=0;
        for(var job:Catalog.JOBS){
            var orders=market.demand().stream().filter(d->d.job().equals(job)&&d.goods().grade()!=Quality.NONE).toList();
            assertEquals(List.of(Quality.C,Quality.A,Quality.S),orders.stream().map(d->d.goods().grade()).toList());
            for(var d:orders){
                assertFalse(d.matches("immersiveengineering:"+job,4));
                assertTrue(d.matches("immersiveengineering:"+job,5));
                assertFalse(d.matches("minecraft:farmer",5));
                assertEquals(new Catalog.Bundle("minecraft:paper",4),d.support());
                assertEquals(1,d.uses());
                total+=d.emeralds();
                assertEquals(d,GradedMarket.buyer(market,d.goods().item(),d.goods().grade()).orElseThrow());
            }
        }
        assertEquals(97,total);
    }

    @Test void wrongGradeDoesNotHideOrResupplyDepletedStock() throws Exception {
        var m=market();
        var d=GradedMarket.buyer(m,DUST,Quality.A).orElseThrow();
        for(var grade:Quality.values()){
            assertEquals(grade==Quality.A,GradedMarket.present(d,"minecraft:paper",Quality.NONE,DUST,grade,Catalog.CURRENCY));
            assertEquals(grade==Quality.A,GradedMarket.present(d,DUST,grade,"minecraft:paper",Quality.NONE,Catalog.CURRENCY));
        }
        assertFalse(GradedMarket.present(d,"minecraft:paper",Quality.A,DUST,null,Catalog.CURRENCY));
        assertFalse(GradedMarket.present(d,"minecraft:paper",Quality.A,DUST,Quality.A,"minecraft:diamond"));
        assertEquals(0,TradeDesk.availableTrades(1,1,64,64,d.uses(),1));
        assertTrue(GradedMarket.buyer(m,DUST,Quality.MAX).isEmpty());
    }

    @Test void inventoryAndTradeReceiptsNeverPoolGrades() throws Exception {
        var rows=TradeDesk.rows(market(),"engineer");
        var plans=TradeDesk.select(rows,DUST,b->b.grade()==Quality.A || b.item().equals("minecraft:paper")?64:0);
        assertEquals(3,plans.size());
        assertEquals(6,plans.get(0).emeralds());
        assertEquals(1,plans.get(0).batches());
        var log=new TradeReceipt.Totals();
        for(var plan:plans){
            var r=plan.row();
            assertEquals(r.second().grade(),r.second().withCount(7).grade());
            if(r.second().grade()!=Quality.A)assertEquals(1,plan.right());
            log.record(new TradeReceipt.Line(r.first(),r.second(),new Catalog.Bundle(Catalog.CURRENCY,1),4));
        }
        assertEquals(3,log.lines.size());
        assertEquals(3,log.net);
    }

    @Test void rejectUnknownTagsAndUnmarkedMaterial() {
        var tag=new CompoundTag();
        assertEquals(Quality.NONE,GradedMarket.quality(null));
        assertEquals(Quality.NONE,GradedMarket.quality(tag));
        tag.putInt(GradedMarket.KEY,3);
        assertNull(GradedMarket.quality(tag));
        for(var invalid:List.of("","C ","NONE","s","SSSS")){
            tag.putString(GradedMarket.KEY,invalid);
            assertNull(GradedMarket.quality(tag));
        }
        for(var grade:Quality.values())if(grade!=Quality.NONE){
            tag.putString(GradedMarket.KEY,grade.name());
            assertEquals(grade,GradedMarket.quality(tag));
        }
        tag.putString("unrelated","extra");
        assertNull(GradedMarket.quality(tag));
    }

    @Test void badCatalogCannotLeakPartialOffersOrLeaveStaleMaintenance() throws Exception {
        var table=requests();
        var rows=table.getAsJsonArray("materials");
        var last=rows.get(4).getAsJsonObject();
        var docs=new HashMap<String,JsonElement>();
        docs.put("materials",table);
        docs.put("demand",DemandTest.input());
        docs.put("careers",CatalogTest.trades());
        assertEquals(25,Catalog.load(docs::get,docs::containsKey,(n,e)->fail(e)).catalog().demand().size());
        for(String key:List.of("A","S","quantity","job","material","extra")){
            var old=last.get(key);
            last.addProperty(key,key.equals("A")?3:64);
            var failed=Catalog.load(docs::get,docs::containsKey,(n,e)->assertEquals("materials",n));
            assertEquals(List.of("materials"),failed.invalid());
            assertEquals(10,failed.catalog().demand().size());
            assertNull(GradedCare.match(failed.catalog(),service().targets().get(STEEL),STEEL,DUST,Quality.C));
            if(old==null)last.remove(key); else last.add(key,old);
        }
        rows.add(rows.get(0).deepCopy());
        assertThrows(IllegalArgumentException.class,()->GradedMarket.extend(Catalog.EMPTY,table));
        docs.remove("materials");
        assertEquals(10,Catalog.load(docs::get,docs::containsKey,(n,e)->fail(e)).catalog().demand().size());
    }

    @Test void rejectSalesOfTheSameMaterialAndMalformedSaleCatalog() throws Exception {
        var item=new Catalog.Bundle(DUST,1);
        var loop=new Catalog.Order("engineer",3,1,new Catalog.Bundle("minecraft:iron_ingot",1),item,5,10);
        assertThrows(IllegalArgumentException.class,()->GradedMarket.extend(new Catalog(List.of(loop),List.of(),List.of()),requests()));
        var docs=Map.of("careers",JsonNull.INSTANCE,"materials",requests());
        assertEquals(List.of("careers","materials"),Catalog.load(docs::get,docs::containsKey,(n,e)->{}).invalid());
    }

    @Test void ordinaryRepairsRemainAvailableAndOnlyTwelvePairsAcceptGrades() throws Exception {
        var m=market();
        int targets=0;
        for(var row:service().targets().entrySet()){
            var id=row.getKey();
            var base=row.getValue();
            var special=GradedCare.finish(id);
            assertSame(base,GradedCare.match(Catalog.EMPTY,base,id,base.material(),Quality.NONE));
            assertNull(GradedCare.match(m,base,id,special,Quality.NONE));
            assertNull(GradedCare.match(m,base,id,base.material(),Quality.C));
            assertNull(GradedCare.match(m,base,id,special,null));
            assertNull(GradedCare.match(Catalog.EMPTY,base,id,special,Quality.S));
            if(special.isEmpty())continue;
            targets++;
            assertNull(GradedCare.match(m,base,id,"silentgear:blaze_gold_ingot",Quality.S));
            for(var grade:Quality.values())if(grade!=Quality.NONE){
                var better=GradedCare.match(m,base,id,special,grade);
                assertEquals(base.levels(),better.levels());
                assertEquals(base.limit(),better.limit());
                assertTrue(better.percent()<=60 && better.percent()>base.percent());
                assertTrue(better.cap()>base.cap());
                assertNull(better.quote(500,400,2,39));
                assertNull(better.quote(500,0,2,0));
                assertNull(better.quote(500,400,0,0));
            }
        }
        assertEquals(12,targets);
    }

    @Test void lifetimeComparisonUsesWholeDebitsAndNeverDiscountsProtection() throws Exception {
        var m=market();
        var base=service().targets().get(STEEL);
        var refined=GradedCare.match(m,base,STEEL,DUST,Quality.S);
        assertEquals(new Maintenance.Quote(1,250,9),refined.quote(500,480,1,7));
        var before=WorkshopCare.restore(base,500,480,7);
        var after=WorkshopCare.restore(refined,500,480,7);
        assertEquals(new WorkshopCare.Total(2,3,11,9),before);
        assertEquals(new WorkshopCare.Total(1,2,11,11),after);
        assertTrue(GradedCare.difference(before,after).contains("少用 1"));
        var one=WorkshopCare.restore(base,500,1,7);
        assertEquals(one,WorkshopCare.restore(refined,500,1,7));
        assertTrue(GradedCare.difference(one,one).contains("保留"));
    }

    @Test void nonlinearExperienceIsChargedPerVisitIncludingTheLastPartialLoad() {
        var full=new WorkshopCare.Total(4,7,11,9);
        var shorter=new WorkshopCare.Total(2,4,11,11);
        java.util.function.IntUnaryOperator nonlinear=n->n*n;
        assertEquals(444L,GradedCare.points(full,nonlinear));
        assertEquals(242L,GradedCare.points(shorter,nonlinear));
        assertEquals(81L,GradedCare.points(new WorkshopCare.Total(1,1,0,9),nonlinear));
        assertTrue(GradedCare.fees(full,shorter,false,true,nonlinear).contains("444 → 分级 242 点经验"));
        assertTrue(GradedCare.fees(full,shorter,false,false,nonlinear).contains("42 → 分级 22 级"));
        assertEquals("",GradedCare.fees(full,shorter,true,true,nonlinear));
        assertEquals(-1L,GradedCare.points(full,n->0));
        assertEquals(-1L,GradedCare.points(full,n->{throw new LinkageError();}));
        assertTrue(GradedCare.fees(full,shorter,false,true,n->-1).contains("暂不可"));
        assertEquals(3_000_000_000L,GradedCare.points(new WorkshopCare.Total(3,5,11,9),n->1_000_000_000));
    }

    @Test void noQualityRaisesVisitCountOrMaterialCostAtRoundingAndCapEdges() throws Exception {
        var m=market();
        for(var entry:service().targets().entrySet()){
            var target=entry.getKey();
            if(GradedCare.finish(target).isEmpty())continue;
            for(int max:new int[]{19,67,210,511,987,4000})for(int damage:new int[]{1,max/2,max})
                for(int prior:new int[]{0,8,34}){
                    var prev=WorkshopCare.restore(entry.getValue(),max,damage,prior);
                    for(var grade:Quality.values())if(grade!=Quality.NONE){
                        var rule=GradedCare.match(m,entry.getValue(),target,GradedCare.finish(target),grade);
                        var cost=WorkshopCare.restore(rule,max,damage,prior);
                        assertTrue(cost.units()<=prev.units() && cost.visits()<=prev.visits() && cost.levels()<=prev.levels());
                        prev=cost;
                    }
                }
        }
    }
}
