package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BuildingBudget.Offer;
import java.util.*;
import java.io.*;
import net.minecraft.nbt.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DarkSiteTest {
    @Test void originalInventoriesAtAllTiers() throws Exception {
        try(var jar=BicTestSource.source()){
            byte[] bytes=BicTestSource.checked(jar,"born_in_chaos_v1/structures/dark_tower.nbt",BicResources.DARK_TOWER.templateSha());
            var blocks=NbtIo.readCompressed(new ByteArrayInputStream(bytes)).getList("blocks",Tag.TAG_COMPOUND);
            for(int tier=1;tier<=5;tier++){
                var tower=new DarkTowerLayout(BlockPos.ZERO,Rotation.NONE);
                assertEquals(tier==5,tower.crew(tier).contains(tower.boss()));
                int barrels=0,slots=0,special=0,brewers=0,cages=0;
                var roots=new HashMap<String,Integer>();
                for(var raw:blocks){
                    var n=((CompoundTag)raw).getCompound("nbt");
                    if(n.contains("LootTable"))roots.merge(n.getString("LootTable"),1,Integer::sum);
                    if(n.contains("SpawnData")){
                        cages++;
                        String id=n.getCompound("SpawnData").getCompound("entity").getString("id");
                        assertEquals(0,DarkSite.cap(1,id));
                        assertTrue(DarkSite.cap(5,id)>0);
                    }
                    if(n.getString("id").equals("minecraft:brewing_stand")){
                        TowerBarrels.verifyBrewer(n);brewers++;
                    }
                    if(!n.getString("id").equals("minecraft:barrel")||!n.contains("Items"))continue;
                    barrels++;
                    var kept=TowerBarrels.retained(n,tier);
                    assertFalse(kept.isEmpty());slots+=kept.size();
                    for(var item:n.getList("Items",Tag.TAG_COMPOUND)){
                        var line=(CompoundTag)item;
                        if(kept.contains(line.getInt("Slot"))&&line.getString("id").startsWith("born_in_chaos_v1:"))special++;
                    }
                }
                assertEquals(DarkSite.ROOTS,roots);
                assertEquals(8,cages);assertEquals(13,barrels);assertEquals(1,brewers);
                assertEquals(tier<3?0:4,special);assertEquals(DarkSite.retained(tier),slots);
            }
        }
    }
    @Test void pinnedDropsAllPricedOrBlockedIncludingAffixes() throws Exception {
        try(var jar=BicTestSource.source()){
            for(var root:BicResources.DARK_TOWER.loot().entrySet()){
                String path="minecraft/loot_tables/chests/"+root.getKey()+".json";
                var matcher=java.util.regex.Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"")
                        .matcher(new String(BicTestSource.checked(jar,path,root.getValue()),java.nio.charset.StandardCharsets.UTF_8));
                int count=0;
                while(matcher.find()){
                    String id=matcher.group(1);
                    var base=BuildingBudget.quote(5,id,0,false,null,true);
                    var quote=ExternalLoot.dark(5,id,null,base);
                    assertTrue(quote.price()>0||quote==Offer.BLOCK,id);
                    count++;
                }
                assertTrue(count>5);
            }
        }
        assertSame(Offer.BLOCK,ExternalLoot.dark(4,"born_in_chaos_v1:death_totem","apotheosis:rare",Offer.PASS));
        assertSame(Offer.BLOCK,ExternalLoot.dark(2,"born_in_chaos_v1:nightmare_claw","apotheosis:common",Offer.PASS));
        assertSame(Offer.BLOCK,ExternalLoot.dark(5,"minecraft:rotten_flesh",null,Offer.BLOCK));
    }
}
