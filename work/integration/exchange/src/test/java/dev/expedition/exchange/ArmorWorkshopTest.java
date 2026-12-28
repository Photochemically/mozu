package dev.expedition.exchange;

import com.google.gson.*;
import java.io.*;
import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Tempering.*;

class ArmorWorkshopTest {
    private static JsonObject armor() throws IOException {
        return CatalogTest.read("arcane_tempering","tempering");
    }
    private static JsonObject outfitsData() throws IOException {
        return CatalogTest.read("master_outfits","outfits");
    }
    private static Map<String,JsonElement> files() throws Exception {
        var map=new HashMap<String,JsonElement>();
        map.put("tempering",armor());
        map.put("outfits",outfitsData());
        map.put("careers",CatalogTest.trades());
        map.put("choices",CatalogTest.choices());
        map.put("demand",DemandTest.input());
        map.put("service",MaintenanceTest.input());
        map.put("refit",CatalogTest.read("reclaimed_orders","refit"));
        map.put("barter",CatalogTest.read("field_barter","barter"));
        map.put("routes",CatalogTest.routes());
        return map;
    }
    private static Catalog.Load reload(Map<String,JsonElement> data) {
        return Catalog.load(data::get,data::containsKey,(name,e)->{});
    }

    @Test void supplementaryStockKeepsLegacyDataAndBothPackagesCanBeSwitchedOffSeparately() throws Exception {
        var docs=files();
        var full=reload(docs);
        assertEquals(List.of(),full.invalid());
        assertEquals(8,full.tempering().targets().size());
        assertEquals(25,full.catalog().orders().size());
        assertEquals(15,full.catalog().demand().size());
        assertEquals(14,full.service().targets().size());
        assertEquals(4,full.catalog().nodes().size());
        docs.remove("tempering");
        assertEquals(Tempering.EMPTY,reload(docs).tempering());
        assertEquals(full.catalog(),reload(docs).catalog());
        docs.put("tempering",armor());
        docs.remove("outfits");
        var old=reload(docs);
        assertEquals(full.tempering(),old.tempering());
        assertEquals(old.catalog().orders(),full.catalog().orders().subList(0,20));
        assertEquals(old.catalog().nodes(),full.catalog().nodes());
        assertEquals(old.catalog().demand(),full.catalog().demand());
        assertThrows(IllegalArgumentException.class,()->Tempering.outfits(full.catalog(),outfitsData()));
    }

    @Test void exactJobsRanksAndFullMaterialBillsEvenAtDeepDiscounts() throws Exception {
        var catalog=reload(files()).catalog();
        for(var job:Catalog.JOBS) {
            var stock=catalog.orders().stream().filter(o->o.mark()!=null && job.equals(o.job())).toList();
            assertEquals(1,stock.size());
            var o=stock.get(0);
            assertTrue(o.matches("immersiveengineering:"+job,5));
            assertFalse(o.matches("immersiveengineering:"+job,4));
            assertFalse(o.matches("minecraft:"+job,5));
            assertTrue(o.present(o.input().item(),Catalog.CURRENCY,o.result().item()));
            assertTrue(o.present(Catalog.CURRENCY,o.input().item(),o.result().item()));
            var bill=GearBill.forItem(o.result().item());
            assertEquals(o.input().item(),bill.ingot());
            assertEquals(9,bill.units(o.input().item()));
            assertEquals(3,o.mark().rank());
            assertEquals(1,o.uses());
            var row=TradeDesk.rows(catalog,job).stream().filter(r->r.mark()!=null).findFirst().orElseThrow();
            assertEquals(o.mark(),row.mark());
            for(int special=-100;special<=50;special++) {
                int price=o.emeralds()+discount(o.emeralds(),special);
                assertEquals(Math.max((o.emeralds()+1)/2,o.emeralds()+special),price);
                int b=o.input().count();
                assertEquals(0,TradeDesk.availableTrades(price,b,64,b-1,1,0));
                assertEquals(0,TradeDesk.availableTrades(price,b,64,b,1,1));
                assertEquals(1,TradeDesk.availableTrades(price,b,price,b,1,0));
            }
        }
    }

    @Test void badLastRowCannotLeavePartialStockOrOverrideCheaperBills() throws Exception {
        for(String field:List.of("job","level","emeralds","input","result","enchantment","rank","uses","xp")) {
            var docs=files();
            var last=docs.get("outfits").getAsJsonObject().getAsJsonArray("orders").get(4).getAsJsonObject();
            switch(field) {
                case "input","result" -> last.getAsJsonObject(field).addProperty("count",2);
                case "job" -> last.addProperty(field,"machinist");
                case "enchantment" -> last.addProperty(field,"minecraft:mending");
                case "emeralds" -> last.addProperty(field,1);
                case "uses" -> last.addProperty(field,2);
                default -> last.addProperty(field,12);
            }
            var result=reload(docs);
            assertEquals(List.of("outfits"),result.invalid(),field);
            assertEquals(20,result.catalog().orders().size());
            assertEquals(8,result.tempering().targets().size());
        }
    }

    @Test void noFaradayNoSecondBuiltinDivingEffectAndNoImplicitTargets() throws Exception {
        var plan=Tempering.read(armor());
        assertEquals(15,plan.targets().values().stream().mapToInt(List::size).sum());
        var service=Maintenance.read(MaintenanceTest.input());
        for(var entry:plan.targets().entrySet()) {
            assertFalse(entry.getKey().contains("faraday"));
            for(var rule:entry.getValue()) {
                assertNotEquals(service.targets().get(entry.getKey()).material(),rule.material());
                assertFalse(rule.valid("minecraft:iron_helmet"));
                assertFalse(rule.valid("immersiveengineering:armor_faraday_helmet"));
                if(entry.getKey().startsWith("create:"))assertNotEquals("minecraft:aqua_affinity",rule.enchantment());
            }
        }
        for(String bad:List.of("immersiveengineering:armor_faraday_boots","create:copper_diving_helmet",STEEL+"helmet")) {
            var docs=files();
            docs.get("tempering").getAsJsonObject().getAsJsonArray("rules").get(2).getAsJsonObject()
                    .getAsJsonArray("targets").add(bad);
            var result=reload(docs);
            assertEquals(List.of("tempering"),result.invalid());
            assertEquals(Tempering.EMPTY,result.tempering());
            assertEquals(25,result.catalog().orders().size());
        }
    }

    @Test void rejectsUnknownAndIncompatibleEffectsButAllowsAdvancingStoredLevels() {
        java.util.function.BiPredicate<String,String> allowed=(wanted,other)->other.equals("unbreaking");
        assertTrue(compatible("protection",List.of("protection","unbreaking"),allowed));
        assertFalse(compatible("protection",Arrays.asList("unbreaking",null),allowed));
        assertFalse(compatible("protection",List.of("unbreaking","projectile_protection"),allowed));
        assertFalse(compatible("protection",List.of("projectile_protection","protection"),allowed));
    }

    @Test void allRanksAdvanceOnlyOnceWithPriorWorkAndBoundedCosts() throws Exception {
        for(var rules:Tempering.read(armor()).targets().values())for(var r:rules) {
            int prior=0;
            for(int current=0;current<r.cap();current++) {
                var quote=r.quote(current,prior,0);
                assertEquals((current+1)*r.units(),quote.units());
                assertEquals(prior+r.levels()*(current+1),quote.cost());
                assertEquals(current+1,quote.mark().rank());
                assertEquals(2*prior+1,quote.newPrior());
                prior=quote.newPrior();
            }
            assertNull(r.quote(r.cap(),0,0));
            assertNull(r.quote(-1,0,0));
            assertNull(r.quote(0,Integer.MAX_VALUE,0));
            assertNull(r.quote(0,0,-1));
            assertNull(r.quote(0,1,40-r.levels()));
            assertEquals(39,r.quote(0,1,39-r.levels()).cost());
        }
    }

    private static CompoundTag saved(CompoundTag tag) throws IOException {
        var bytes=new ByteArrayOutputStream();
        NbtIo.writeCompressed(tag,bytes);
        return NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()));
    }
    @Test void nativeMarksAndPriorWorkSurviveSaveWithoutCopyingVirtualEffects() throws Exception {
        var tag=new CompoundTag();
        tag.putInt("Damage",18);
        tag.putInt("RepairCost",1);
        var display=new CompoundTag();display.putString("Name","custom");
        tag.put("display",display);
        var gems=new ListTag();
        var gem=new CompoundTag();gem.putString("id","apotheosis:gem");gem.putByte("Count",(byte)1);
        gems.add(gem);
        var affix=new CompoundTag();affix.put("gems",gems);affix.putInt("sockets",1);
        tag.put("affix_data",affix);
        String durability="minecraft:unbreaking";
        var upgraded=ArmorTags.apply(tag,new Mark(durability,1),3);
        var enchant=upgraded.getList("Enchantments",Tag.TAG_COMPOUND).getCompound(0);
        enchant.putString("extra","keep");
        var second=ArmorTags.apply(upgraded,new Mark("minecraft:feather_falling",1),7);
        var result=saved(ArmorTags.apply(second,new Mark(durability,2),15));
        assertEquals(Map.of(durability,2,"minecraft:feather_falling",1),ArmorTags.read(result));
        assertEquals("keep",result.getList("Enchantments",Tag.TAG_COMPOUND).getCompound(0).getString("extra"));
        assertEquals(15,result.getInt("RepairCost"));
        assertEquals(1,ArmorTags.read(second).get(durability));
        assertFalse(tag.contains("Enchantments"));
        result.remove("Enchantments");result.putInt("RepairCost",1);
        assertEquals(tag,result);
        assertTrue(EnhancementSafety.gems(result.get("affix_data"))==EnhancementSafety.State.INLAID);
    }

    @Test void malformedAndDuplicateEnchantmentsNeverCollapseIntoAValidResult() {
        var mark=new Mark("minecraft:unbreaking",3);
        var clean=ArmorTags.apply(null,mark,null);
        assertFalse(clean.contains("RepairCost"));
        assertNull(ArmorTags.apply(clean,mark,null));
        assertNull(ArmorTags.apply(null,mark,1));
        var list=clean.getList("Enchantments",Tag.TAG_COMPOUND);
        list.add(list.get(0).copy());
        assertNull(ArmorTags.read(clean));
        list.remove(1);
        list.getCompound(0).putInt("lvl",65537);
        assertNull(ArmorTags.read(clean));
        for(String key:List.of("Damage","RepairCost","StoredEnchantments","Enchantments","affix_data")){
            var bad=new CompoundTag();bad.putString(key,"?");
            assertNull(ArmorTags.apply(bad,mark,null));
        }
    }
}
