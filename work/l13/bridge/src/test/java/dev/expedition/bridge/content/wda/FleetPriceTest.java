package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BuildingBudget.Offer;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/** Check actual item IDs, including vanilla sub-tables and fish. No attempt to simulate mod injections. */
class FleetPriceTest {
    private static JsonObject read(ZipFile source,String path)throws IOException{
        try(var reader=new InputStreamReader(source.getInputStream(Objects.requireNonNull(source.getEntry(path),path)),
                java.nio.charset.StandardCharsets.UTF_8)){
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
    private static void visit(JsonObject table,Set<String> items,Set<String> references){
        for(var pool:table.getAsJsonArray("pools"))for(var entry:pool.getAsJsonObject().getAsJsonArray("entries")){
            var row=entry.getAsJsonObject();
            var name=row.get("name").getAsString();
            switch(row.get("type").getAsString()){
                case "minecraft:item" -> items.add(name);
                case "minecraft:tag" -> references.add("#"+name);
                case "minecraft:loot_table" -> references.add(name);
                default -> fail("Unreviewed drop in "+row);
            }
        }
    }
    @Test void allOriginalFleetItemsCostSomethingOrAreDeniedAtEveryTier()throws IOException{
        var client=Path.of(System.getenv().getOrDefault("MOZU_MC_JAR",
                "../gradle-cache/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar"));
        Assumptions.assumeTrue(Files.isRegularFile(client),"Requires local vanilla client.jar for two village tables");
        var items=new TreeSet<String>();
        var refs=new TreeSet<String>();
        try(var bic=BicTestSource.source();var wda=new ZipFile("libs/DungeonsArise-1.20.x-2.1.58-release.jar");
                var mc=new ZipFile(client.toFile())){
            for(var site:FleetSite.values())for(var root:site.roots.keySet()){
                var path="data/"+root.replace(":","/loot_tables/")+".json";
                visit(read(site==FleetSite.LOOKOUT?bic:wda,path),items,refs);
            }
            assertEquals(60,items.size());
            assertEquals(Set.of("#minecraft:fishes","minecraft:chests/village/village_fisher",
                    "minecraft:chests/village/village_butcher"),refs);
            var nested=new TreeSet<String>();
            for(var key:refs)if(key.startsWith("#")){
                for(var fish:read(mc,"data/minecraft/tags/items/fishes.json").getAsJsonArray("values"))
                    items.add(fish.getAsString());
            }else visit(read(mc,"data/"+key.replace(":","/loot_tables/")+".json"),items,nested);
            assertTrue(nested.isEmpty());
        }
        assertEquals(72,items.size());
        for(int tier=1;tier<=5;tier++)for(var id:items){
            var base=BuildingBudget.quote(tier,id,0,false,null,true);
            var offer=ExternalLoot.fleet(tier,id,null,base);
            assertTrue(offer==Offer.BLOCK || offer.price()>0,"Unpriced tier "+tier+" "+id);
            if(base==Offer.BLOCK)assertSame(Offer.BLOCK,offer);
            if(id.equals("born_in_chaos_v1:dark_upgrade"))assertEquals(tier<4,offer==Offer.BLOCK);
        }
    }
}
