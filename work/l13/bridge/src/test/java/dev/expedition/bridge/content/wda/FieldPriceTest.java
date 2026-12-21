package dev.expedition.bridge.content.wda;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.ExteriorBudget.*;
import dev.expedition.bridge.domain.ExteriorStructure.*;
import net.minecraft.nbt.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.domain.CityReward.*;

class FieldPriceTest {
    static final String SHIELD="minecraft:shield", HOUSE="minecraft:chests/village/village_plains_house";
    static CompoundTag tagged(String rarity){
        var tag=new CompoundTag();var data=new CompoundTag();
        data.putString("rarity","apotheosis:"+rarity);tag.put("affix_data",data);
        return tag;
    }
    static int cost(String id,CompoundTag tag){
        return ExteriorFill.equipmentOrItemCost(id,tag,k->false);
    }
    @Test void eachPinnedEquipmentEntryCanBeChargedInAllSixBands() throws Exception {
        var hosts=Set.of("minecraft:overworld","minecraft:the_nether","minecraft:the_end");
        var ids=new HashSet<String>();
        int matches=0;
        try(var jar=ApoTowerPilotTest.pinned()){
            for(var entry:Collections.list(jar.entries())){
                var name=entry.getName();
                if(!name.startsWith("data/apotheosis/affix_loot_entries/") || !name.endsWith(".json"))continue;
                try(var in=new InputStreamReader(jar.getInputStream(entry),StandardCharsets.UTF_8)){
                    var obj=JsonParser.parseReader(in).getAsJsonObject();
                    boolean active=false;
                    for(var dim:obj.getAsJsonArray("dimensions"))active|=hosts.contains(dim.getAsString());
                    if(!active)continue;
                    matches++;
                    var id=obj.getAsJsonObject("stack").get("item").getAsString();
                    ids.add(id);
                    int plain=cost(id,null);
                    assertTrue(plain>0,id);
                    int rank=0;
                    for(var band:List.of("common","uncommon","rare","epic","mythic","ancient")){
                        int full=cost(id,tagged(band)),delta=ExteriorStructure.premium36(rank);
                        assertEquals(plain+delta,full,id);
                        assertEquals(delta,ExteriorFill.dynamicCharge(Source.CONVERSION,rank,plain,full),id);
                        assertEquals(full,ExteriorFill.dynamicCharge(Source.EXTRA,rank,plain,full),id);
                        rank++;
                    }
                }
            }
        }
        assertEquals(65,matches);assertEquals(41,ids.size());
    }

    @Test void replayVillageFromFieldReceipt(){
        int gem=GemBudget.price("apotheosis:core/warlord","apotheosis:common")*36;
        var rows=new ArrayList<>(List.of(new Line("minecraft:bread",cost("minecraft:bread",null),7),
                new Line("minecraft:potato",cost("minecraft:potato",null),5),new Line("apotheosis:gem",gem,1)));
        var limit=ExteriorBudget.find("minecraft:overworld",HOUSE,false);
        assertEquals(486,ExteriorBudget.plan(limit,rows).raw36());
        rows.add(new Line(SHIELD,cost(SHIELD,tagged("common")),1));
        assertEquals(756,ExteriorBudget.plan(limit,rows).kept36());
        rows.add(new Line(EYE,cost(EYE,null),1));
        assertTrue(personal(HOUSE,true,EYE));
        var plan=ExteriorBudget.plan(limit,rows,null,Set.of(EYE));
        assertEquals(828,plan.raw36());assertEquals(828,plan.kept36());assertEquals(72,plan.exempt36());
        assertEquals(0,plan.unknown());assertEquals(0,plan.removed());
    }
    @Test void onlyFirstFindClaimsAreProtectedEvenWhenOverBudget(){
        for(String id:List.of(EYE,FRUIT,BOTTLE)){
            int unit=cost(id,null);assertTrue(unit>0);
            var rows=List.of(new Line(id,unit,1));
            var low=new Rule("test",1);
            assertTrue(personal("minecraft:chests/end_city_treasure",true,id));
            assertFalse(personal(HOUSE,false,id));
            assertEquals(unit,ExteriorBudget.plan(low,rows,null,Set.of(id)).exempt36());
            assertEquals(0,ExteriorBudget.plan(low,rows).kept36());
        }
        assertFalse(personal(HOUSE,true,FRUIT));
        assertEquals(864,cost(FRUIT,null));assertEquals(144,cost(BOTTLE,null));
    }
    @Test void allRanksUseOnePremiumAndKeepNbtUntouched(){
        int rank=0;
        for(String name:List.of("common","uncommon","rare","epic","mythic","ancient")){
            var tag=tagged(name);var before=tag.copy();
            int premium=ExteriorStructure.premium36(rank++);
            for(String id:List.of(SHIELD,"minecraft:turtle_helmet","minecraft:iron_chestplate")){
                assertTrue(cost(id,null)>0);
                assertEquals(cost(id,null)+premium,cost(id,tag),name+" "+id);
            }
            assertEquals(before,tag);
        }
    }
    @Test void splitConversionAndInjectedShieldDoNotBillThePremiumTwice(){
        int plain=cost(SHIELD,null),total=cost(SHIELD,tagged("common"));
        var converted=new Row(SHIELD,1,plain,Source.CONVERSION,0,ExteriorFill.dynamicCharge(Source.CONVERSION,0,plain,total));
        var injected=new Row(SHIELD,1,0,Source.EXTRA,0,ExteriorFill.dynamicCharge(Source.EXTRA,0,plain,total));
        var risk=new Risk("village",5,4000);
        var paid=ExteriorStructure.decide(risk,4000,1000,List.of(converted,injected));
        assertEquals(total*2,paid.plan().kept36());
        assertEquals(342,paid.granted36());assertEquals(0,paid.plan().unknown());
        var refused=ExteriorStructure.decide(risk,4000,0,List.of(converted,injected));
        assertEquals(plain,refused.plan().kept36());assertArrayEquals(new int[]{1,0},refused.plan().keep());
        assertEquals(1,refused.downgraded());assertEquals(1,refused.refused());
    }
    @Test void noInventedPremiumOrRecursiveValuation(){
        var tag=tagged("strange");
        assertEquals(198,cost(SHIELD,tag));
        assertEquals(0,cost("example:unpriced",tagged("common")));
        tag.put("BlockEntityTag",new CompoundTag());
        assertEquals(0,cost(SHIELD,tag));
    }
}
