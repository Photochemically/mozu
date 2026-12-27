package dev.expedition.exchange;

import com.google.gson.JsonObject;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.Maintenance.*;
import static org.junit.jupiter.api.Assertions.*;

class MaintenanceTest {
    static JsonObject input() throws Exception {
        return CatalogTest.read("industrial_service","service");
    }

    @Test void catalogIsOptionalAtomicAndReloadable() throws Exception {
        var docs=new java.util.HashMap<String,JsonObject>();
        docs.put("service",input());
        docs.put("careers",CatalogTest.trades());
        var first=Catalog.load(docs::get,docs::containsKey,(k,e)->fail(e));
        assertEquals(14,first.service().targets().size());
        assertThrows(UnsupportedOperationException.class,()->first.service().targets().clear());
        docs.get("service").getAsJsonArray("service").get(4).getAsJsonObject().addProperty("cap",257);
        var failed=Catalog.load(docs::get,docs::containsKey,(k,e)->assertEquals("service",k));
        assertEquals(EMPTY,failed.service());
        assertEquals(java.util.List.of("service"),failed.invalid());
        assertEquals(15,failed.catalog().orders().size());
        docs.remove("service");
        var off=Catalog.load(docs::get,docs::containsKey,(k,e)->fail(e));
        assertTrue(off.invalid().isEmpty());
        assertEquals(EMPTY,off.service());
        assertEquals(14,first.service().targets().size());
    }

    @Test void rejectOverlapUnknownPairsFreeAndUnboundedService() throws Exception {
        for(String key:java.util.List.of("levels","limit","cap","percent","extra")) {
            for(int value:new int[]{0,-1,999}) {
                var doc=input();
                doc.getAsJsonArray("service").get(0).getAsJsonObject().addProperty(key,value);
                assertThrows(IllegalArgumentException.class,()->read(doc));
            }
        }
        for(String id:java.util.List.of("minecraft:iron_helmet","silentgear:boots","create:copper_diving_helmet",
                "immersiveengineering:hammer")) {
            var doc=input();
            doc.getAsJsonArray("service").get(0).getAsJsonObject().getAsJsonArray("targets").add(id);
            assertThrows(IllegalArgumentException.class,()->read(doc));
        }
        var doc=input();
        doc.getAsJsonArray("service").get(4).getAsJsonObject().addProperty("material","minecraft:dirt");
        assertThrows(IllegalArgumentException.class,()->read(doc));
    }

    @Test void fiveFamiliesPriceMissingDurabilityAndRespectBatchAndStock() throws Exception {
        var table=read(input()).targets();
        var prices=Map.of("immersiveengineering:hammer",new Quote(3,192,3),
                "immersiveengineering:armor_steel_helmet",new Quote(2,384,4),
                "immersiveengineering:armor_faraday_boots",new Quote(3,144,3),
                "create:copper_diving_boots",new Quote(2,240,4),
                "create:netherite_diving_helmet",new Quote(2,320,8));
        prices.forEach((id,q)->assertEquals(q,table.get(id).quote(1000,999,64,0)));
        var rule=table.get("immersiveengineering:wirecutter");
        assertEquals(new Quote(1,1,1),rule.quote(100,1,64,0));
        assertEquals(new Quote(1,25,1),rule.quote(101,25,64,0));
        assertEquals(new Quote(2,26,9),rule.quote(101,26,64,7));
        assertEquals(new Quote(1,25,8),rule.quote(101,26,1,7));
        assertEquals(new Quote(1,1,2),rule.quote(1,1,1,1));
    }

    @Test void capPriorWorkAndRejectImpossibleStacks() throws Exception {
        var rule=read(input()).targets().get("create:netherite_diving_boots");
        assertEquals(new Quote(1,160,39),rule.quote(800,400,2,35));
        for(int prior:new int[]{-1,36,40,Integer.MAX_VALUE}) assertNull(rule.quote(800,400,64,prior));
        assertNull(rule.quote(200,201,2,0));
        assertNull(rule.quote(200,0,2,0));
        assertNull(rule.quote(200,1,0,0));
        assertEquals(new Quote(2,320,8),rule.quote(Integer.MAX_VALUE,Integer.MAX_VALUE,Integer.MAX_VALUE,0));
    }

    @Test void everyTargetChargesOnlyForUsableParts() throws Exception {
        for(var rule:read(input()).targets().values()) {
            for(int max:new int[]{13,64,191,300,1000}) {
                int per=Math.min(rule.cap(),Math.max(1,max*rule.percent()/100));
                for(int damage=1;damage<=max;damage++) {
                    var q=rule.quote(max,damage,3,7);
                    assertTrue(q.units()>=1 && q.units()<=Math.min(3,rule.limit()));
                    assertTrue(q.restored()<=damage && q.restored()>(q.units()-1)*per);
                    assertEquals(Math.min(damage,q.units()*per),q.restored());
                    assertEquals(7+q.units()*rule.levels(),q.cost());
                }
            }
        }
    }

    @Test void declineRenameAndProtectExistingAffixEnchantmentAndPriorCost() {
        assertTrue(ServiceAnvil.unchangedName(null,"刻印",true));
        assertTrue(ServiceAnvil.unchangedName("刻印","刻印",true));
        assertTrue(ServiceAnvil.unchangedName("","默认",false));
        assertFalse(ServiceAnvil.unchangedName("改名","刻印",true));
        assertFalse(ServiceAnvil.unchangedName("","刻印",true));
        var tag=new CompoundTag();
        tag.putInt("Damage",52);
        tag.putInt("RepairCost",7);
        var affix=new CompoundTag();
        affix.putString("rarity","apotheosis:epic");
        tag.put("affix_data",affix);
        tag.put("Enchantments",new net.minecraft.nbt.ListTag());
        tag.putString("unknown","retained");
        var out=tag.copy();
        out.putInt("Damage",0);
        assertTrue(ServiceAnvil.onlyDamageChanged(tag,out,0));
        assertEquals(52,tag.getInt("Damage"));
        for(String key:tag.getAllKeys()) {
            var broken=out.copy();
            broken.remove(key);
            assertFalse(ServiceAnvil.onlyDamageChanged(tag,broken,0));
        }
        out.getCompound("affix_data").putString("rarity","other");
        assertFalse(ServiceAnvil.onlyDamageChanged(tag,out,0));
    }
}
