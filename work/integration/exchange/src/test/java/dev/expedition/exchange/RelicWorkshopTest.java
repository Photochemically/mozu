package dev.expedition.exchange;

import com.google.gson.*;
import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.WorkshopCare.*;

class RelicWorkshopTest {
    private static Map<String,JsonElement> files() throws Exception {
        var docs=ArmorWorkshopTest.files();
        docs.put("relics",CatalogTest.read("relic_workshop","relics"));
        docs.put("manuals",CatalogTest.read("master_books","manuals"));
        return docs;
    }
    private static Catalog.Load load(Map<String,JsonElement> docs) {
        return Catalog.load(docs::get,docs::containsKey,(name,ex)->{});
    }
    private static JsonObject last(Map<String,JsonElement> docs,String name,String key) {
        var list=docs.get(name).getAsJsonObject().getAsJsonArray(key);
        return list.get(list.size()-1).getAsJsonObject();
    }

    @Test void bothOptionsAreIndependentAndOldEntriesRemainInOrder() throws Exception {
        var files=files();
        var all=load(files);
        var old=load(ArmorWorkshopTest.files());
        assertEquals(List.of(),all.invalid());
        assertEquals(26,all.service().targets().size());
        assertTrue(all.service().preservation());
        assertFalse(old.service().preservation());
        assertEquals(20,all.tempering().targets().size());
        assertEquals(39,all.tempering().targets().values().stream().mapToInt(List::size).sum());
        assertEquals(30,all.catalog().orders().size());
        assertEquals(old.catalog().orders(),all.catalog().orders().subList(0,25));
        assertEquals(old.catalog().nodes(),all.catalog().nodes());
        assertEquals(old.catalog().demand(),all.catalog().demand());
        files.remove("manuals");
        assertEquals(old.catalog(),load(files).catalog());
        assertEquals(all.tempering(),load(files).tempering());
        files=files();
        files.remove("relics");
        assertEquals(old.service(),load(files).service());
        assertEquals(all.catalog(),load(files).catalog());
        files.remove("outfits");
        assertEquals(25,load(files).catalog().orders().size());
        assertTrue(load(files).invalid().isEmpty());
        var solo=load(Map.of("relics",files().get("relics")));
        assertEquals(12,solo.service().targets().size());
        assertEquals(12,solo.tempering().targets().size());
    }

    @Test void exactRelicSlotsCanBeComparedWithoutAffixDataAndHaveDistinctCharges() throws Exception {
        var config=load(files());
        for(String prefix:List.of("dimdoors:world_thread","dimdoors:garment_of_reality","enigmaticlegacy:etherium"))
            for(String slot:RelicWorkshop.SLOTS) {
                var id=prefix+"_"+slot;
                assertTrue(RelicWorkshop.accepts(id));
                assertNotNull(GearCheck.Sample.read(id,4,200,null));
                var service=config.service().targets().get(id);
                var paths=config.tempering().targets().get(id);
                assertEquals(2,paths.size());
                var materials=new HashSet<>(Set.of(service.material()));
                for(var rule:paths) {
                    assertTrue(materials.add(rule.material()));
                    assertEquals(3,rule.cap());
                    for(int i=0;i<rule.cap();i++){
                        var q=rule.quote(i,3,0);
                        assertEquals(i+1,q.mark().rank());
                        assertEquals(rule.units()*(i+1),q.units());
                        assertEquals(3+(i+1)*rule.levels(),q.cost());
                    }
                    assertNull(rule.quote(3,0,0));
                }
                assertEquals("minecraft:unbreaking",paths.get(0).enchantment());
                assertEquals(switch(slot){
                    case "helmet" -> "minecraft:respiration";
                    case "boots" -> "minecraft:depth_strider";
                    default -> "minecraft:blast_protection";
                },paths.get(1).enchantment());
            }
        for(String id:List.of("dimdoors:world_thread","enigmaticlegacy:etherium_pickaxe",
                "enigmaticlegacy:etherium_leggings_extra","dimdoors:garment_of_reality_cape","other:etherium_helmet")){
            assertFalse(RelicWorkshop.accepts(id));
            assertNull(GearCheck.Sample.read(id,1,20,null));
        }
    }

    @Test void lateBadRowsDoNotPublishPartialServiceOrUpgradeRules() throws Exception {
        for(String field:List.of("family","material","cap","slot","collision","unknown")){
            var docs=files();
            var set=last(docs,"relics","sets");
            var up=last(docs,"relics","upgrades");
            switch(field){
                case "family" -> set.addProperty(field,"other:etherium");
                case "material" -> set.addProperty(field,"minecraft:dirt");
                case "slot" -> up.getAsJsonArray("slots").add("helmet");
                case "collision" -> up.getAsJsonArray("slots").add("boots");
                case "cap" -> up.addProperty(field,4);
                default -> up.addProperty(field,1);
            }
            var old=load(ArmorWorkshopTest.files());
            var rejected=load(docs);
            assertEquals(List.of("relics"),rejected.invalid(),field);
            assertEquals(old.service(),rejected.service());
            assertEquals(old.tempering(),rejected.tempering());
            assertEquals(30,rejected.catalog().orders().size());
        }
    }

    @Test void enhancementFloorCountsEachCategoryOnceAndNeverDoublesPriorWork() {
        var data=ArmorTags.apply(null,new Tempering.Mark("minecraft:unbreaking",3),null);
        assertEquals(1,assess(data,0,0,true).prior());
        data=ArmorTags.apply(data,new Tempering.Mark("minecraft:respiration",1),1);
        var affix=new CompoundTag();
        var traits=new CompoundTag();
        traits.putFloat("example:quality",.5f);
        affix.put("affixes",traits);
        var list=new ListTag();
        affix.put("gems",list);
        data.put("affix_data",affix);
        assertEquals(2,assess(data,1,0,true).floor());
        var gem=new CompoundTag();
        gem.putString("id","apotheosis:gem");gem.putByte("Count",(byte)1);
        list.add(gem);
        var original=data.copy();
        for(int prior=0;prior<=39;prior++)for(int initial=0;initial<=39;initial++){
            var q=assess(data,prior,initial,true);
            assertEquals(2,q.enchantments());
            assertEquals(3,q.floor());
            assertEquals(Math.max(3,Math.max(prior,initial)),q.prior());
            assertEquals(q.prior()-Math.max(prior,initial),q.extra());
            assertEquals(Math.max(prior,initial),assess(data,prior,initial,false).prior());
        }
        assertEquals(original,data);
        gem.putByte("Count",(byte)2);
        assertNull(assess(data,0,0,true));
        list.clear();affix.putString("affixes","bad");
        assertNull(assess(data,0,0,true));
        assertNull(assess(null,-1,1,true));
        assertNull(assess(null,0,-1,true));
        assertEquals(0,assess(new CompoundTag(),0,0,true).prior());
    }

    @Test void fullRepairQuoteMatchesRepeatedVisitsIncludingPartialFinalStack() throws Exception {
        for(var rule:new HashSet<>(load(files()).service().targets().values()))
            for(int max:new int[]{1,64,165,240,1452,2112,9999})
                for(int prior:new int[]{0,1,3,15,31,35,36,37,38,39})
                    for(int damage:new int[]{0,1,Math.max(1,max/3),max-1,max,max+1}){
                        var total=restore(rule,max,damage,prior);
                        var one=rule.quote(max,damage,64,prior);
                        if(one==null){assertNull(total);continue;}
                        int remaining=damage,visits=0,units=0,levels=0;
                        while(remaining>0){
                            var step=rule.quote(max,remaining,64,prior);
                            assertTrue(step.restored()>0 && step.cost()<=39);
                            visits++;units+=step.units();levels+=step.cost();remaining-=step.restored();
                            if(remaining==0)assertEquals(step.cost(),total.lastCost());
                        }
                        assertEquals(one.cost(),total.firstCost());
                        assertEquals(visits,total.visits());
                        assertEquals(units,total.units());
                        assertEquals(levels,total.levels());
                    }
    }

    @Test void salvageDoesNotPromiseOrRollAnExtraReward() {
        var damaged=Range.from(new int[]{1,1});
        var intact=Range.from(new int[]{1,2});
        assertEquals("1",damaged.display());
        assertEquals("1～2",intact.display());
        assertTrue(damaged.comparedTo(intact).contains("最低不变"));
        assertTrue(damaged.comparedTo(damaged).contains("范围不变"));
        assertNull(Range.from(null));
        for(var bad:List.of(new int[]{1},new int[]{-1,2},new int[]{2,1},new int[]{0,65}))assertNull(Range.from(bad));
    }

    @Test void allFiveBooksUseSeparatePaymentAndNeverAdoptAnArmorDiscount() throws Exception {
        var stock=load(files()).catalog();
        var effects=new HashSet<String>();
        for(var job:Catalog.JOBS){
            var rows=stock.orders().stream().filter(o->o.job().equals(job) && o.level()==5).toList();
            assertEquals(3,rows.size());
            assertEquals(3,rows.stream().map(o->o.input().item()).distinct().count());
            var book=rows.get(2);
            assertEquals(new Catalog.Bundle(MasterBooks.BOOK,1),book.result());
            assertTrue(effects.add(book.mark().enchantment()));
            assertTrue(book.matches("immersiveengineering:"+job,5));
            assertFalse(book.matches("immersiveengineering:"+job,4));
            assertFalse(book.matches("minecraft:librarian",5));
            assertEquals(1,book.uses());
            assertTrue(book.present(Catalog.CURRENCY,book.input().item(),MasterBooks.BOOK));
            assertTrue(book.present(book.input().item(),Catalog.CURRENCY,MasterBooks.BOOK));
            assertFalse(book.present(Catalog.CURRENCY,rows.get(1).input().item(),MasterBooks.BOOK));
            var row=TradeDesk.rows(stock,job).stream().filter(r->r.result().equals(book.result())).findFirst().orElseThrow();
            assertEquals(book.mark(),row.mark());
            assertEquals(1,row.plan(b->64).batches());
            for(int special=-100;special<=50;special++){
                int base=book.emeralds(),change=MasterBooks.discount(base,special);
                assertTrue(4*(base+change)>=3*base);
                assertTrue(change>=Tempering.discount(base,special));
                if(special>=0)assertEquals(special,change);
            }
        }
    }
    @Test void heldBookFilterExcludesVirtualEffectsMaxedRanksAndDowngrades(){
        assertTrue(MasterBooks.improves(0,0,3,3));
        assertTrue(MasterBooks.improves(2,2,3,3));
        assertTrue(MasterBooks.improves(4,4,4,5));
        assertFalse(MasterBooks.improves(4,4,4,4));
        assertFalse(MasterBooks.improves(4,4,3,5));
        assertFalse(MasterBooks.improves(0,1,3,3));
        assertFalse(MasterBooks.improves(1,0,3,3));
        assertFalse(MasterBooks.improves(0,0,4,3));
        assertFalse(MasterBooks.improves(0,0,0,3));
    }
    @Test void badSpecialtyCannotCorruptOtherOrders() throws Exception {
        for(String field:List.of("rank","job","input","enchantment","emeralds","uses")){
            var docs=files();
            var book=last(docs,"manuals","books");
            switch(field){
                case "rank" -> book.addProperty(field,5);
                case "job" -> book.addProperty(field,"engineer");
                case "input" -> book.getAsJsonObject("input").addProperty("count",1);
                case "enchantment" -> book.addProperty(field,"minecraft:mending");
                default -> book.addProperty(field,1);
            }
            var result=load(docs);
            assertEquals(List.of("manuals"),result.invalid(),field);
            assertEquals(25,result.catalog().orders().size());
            assertEquals(26,result.service().targets().size());
        }
    }
}
