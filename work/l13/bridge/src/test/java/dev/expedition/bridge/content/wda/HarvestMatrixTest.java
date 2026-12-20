package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.TechSupplies.Site;
import dev.expedition.bridge.domain.BuildingBudget.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static dev.expedition.bridge.content.wda.BuildingSettlementTest.SHARED;
import static dev.expedition.bridge.content.wda.GemLedgerTest.*;
import static dev.expedition.bridge.content.wda.HarvestReceiptTest.*;
import static dev.expedition.bridge.content.wda.StructureMaterialTest.*;
import static dev.expedition.bridge.content.wda.DisplayRewardsTest.*;
import static dev.expedition.bridge.domain.HarvestBudget.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

/** Stress the real accounts with intentionally impossible, identical inventories. No loot rolls or levels. */
class HarvestMatrixTest {
    private static Map<String,List<String>> targets() throws IOException {
        var out=new TreeMap<String,List<String>>();
        try(var in=TierCatalog.class.getResourceAsStream("/b4/tiers-v1.json")) {
            var targets=JsonParser.parseReader(new InputStreamReader(Objects.requireNonNull(in)))
                    .getAsJsonObject().getAsJsonObject("targets");
            for(String key:targets.keySet()) {
                var roots=new ArrayList<String>();
                for(var t:targets.getAsJsonObject(key).getAsJsonArray("roots"))roots.add(t.getAsString());
                out.put(key,roots);
            }
        }
        out.put(TOWERS,List.of(ROOT));
        out.put(PALACE,List.of("dungeons_arise:chests/shiraz_palace/shiraz_palace_normal"));
        assertEquals(27,out.size());
        return out;
    }
    private static GemLedger reload(GemLedger l) throws IOException {
        return GemLedger.load(round(l.save(new CompoundTag())));
    }
    private static void check(JsonObject s) {
        assertEquals("registered",s.get("status").getAsString());
        int cap=num(s,"cap36"),structure=num(s,"structure36");
        assertTrue(num(s,"remaining36")>=0);
        assertEquals(cap,num(s,"remaining36")+num(s,"goods36")+num(s,"supply36")+structure+36*num(s,"gemDebits"));
        var m=s.getAsJsonObject("structureMaterials");var h=m.getAsJsonObject("harvest");
        assertTrue(structure<=cap*30/100);
        assertTrue(num(h,"debit36")<=cap*15/100);
        assertEquals(num(m,"display36")+num(m,"block36"),structure);
    }
    private static JsonObject run(String target,List<String> roots,int tier,int sites,
                                  StructureMaterials.Rules policy,boolean reverse) throws IOException {
        var portal=TierCatalogTest.portal(target,tier);
        var a=new GemLedger.Account(portal,SHARED);
        var route=new ArrayList<Site>();
        for(int i=0;i<sites;i++) {
            var s=new Site(i,66,2,roots.get(i%roots.size()));
            assertTrue(a.stamp(portal,s,i+57,new CompoundTag()),s.table());
            route.add(s);
        }
        var sources=Map.of(BOOKSHELF,shelves(120),COAL_ORE,new long[]{pos(-1),pos(-2),pos(-3)},
                WAXED_COPPER_BLOCK,new long[]{pos(5),pos(6),pos(7)},SEA_LANTERN,new long[]{pos(10)});
        a.prepare(portal,policy,List.of(block(8,StructureMaterials.Kind.IRON_BLOCK)),
                List.of(HOPPER,frame(1,"book")),sources);
        var l=new GemLedger();
        assertTrue(l.register(a));portal.generationComplete();
        var first=l.snapshot(portal);check(first);
        l=reload(l);assertEquals(first,l.snapshot(portal));
        if(reverse)Collections.reverse(route);
        var lines=List.of(new Line(BuildingBudget.quote(tier,"minecraft:iron_ingot",0,false,null),64));
        int done=0;
        for(var site:route) {
            var receipt=l.open(portal,site,site.x()+57,ID,4);
            assertNotNull(receipt);
            var goods=receipt.hold(lines);
            receipt.finish(true,goods.held());
            if(++done==1)l=reload(l);
            assertEquals(GemBudget.Decision.REPLAY,l.open(portal,site,site.x()+57,ID,4).decision);
        }
        var last=l.snapshot(portal);
        check(last);
        assertEquals(first.get("structureMaterials"),last.get("structureMaterials"));
        assertEquals(sites,num(last,"usedSites"));
        assertEquals(last,reload(l).snapshot(portal));
        if(!policy.settle())assertEquals(0,num(last,"structure36"));
        return last;
    }
    @Test void everyScopeBalancesAtFourCapacitiesInEitherOrderAndAfterReentry() throws Exception {
        var summary=new JsonArray();
        var sample=new JsonArray();
        for(var entry:targets().entrySet())for(int tier=1;tier<=5;tier++)for(int n:new int[]{1,7,17,41}) {
            var target=entry.getKey();var roots=entry.getValue();
            var a=run(target,roots,tier,n,LIVE,false);
            var b=run(target,roots,tier,n,LIVE,true);
            var survey=run(target,roots,tier,n,OBSERVE,false);
            assertEquals(a.get("structureMaterials"),b.get("structureMaterials"));
            var row=new JsonObject();row.addProperty("target",target);row.addProperty("tier",tier);
            row.addProperty("sites",n);row.addProperty("cap36",num(a,"cap36"));
            row.addProperty("structure36",num(a,"structure36"));
            row.addProperty("harvest36",num(a.getAsJsonObject("structureMaterials").getAsJsonObject("harvest"),"debit36"));
            row.addProperty("forward36",num(a,"remaining36"));row.addProperty("reverse36",num(b,"remaining36"));
            if(!a.get("remaining36").equals(b.get("remaining36"))) {
                assertTrue(BuildingBudget.metal(target));
                for(String k:List.of("deliveredGoldNuggets","goods36","gemDebits")) {
                    row.addProperty("first_"+k,num(a,k));row.addProperty("last_"+k,num(b,k));
                }
            }
            row.addProperty("survey36",num(survey,"remaining36"));summary.add(row);
            if(n==1)sample.add(a);
        }
        assertEquals(540,summary.size());assertEquals(135,sample.size());
        Files.createDirectories(Path.of("build/reports"));
        Files.writeString(Path.of("build/reports/b4-harvest-matrix.json"),summary.toString());
        Files.writeString(Path.of("build/reports/b4-harvest-accounts.json"),sample.toString());
    }
    @Test void mixedGenerationLoadsTheOldAccountWithoutOptingItIntoRecovery() throws IOException {
        var old=build(new UUID(15,90),4,20,PortalKind.EXPLORATION,NEST);
        var a=new GemLedger.Account(old,SHARED);
        a.prepare(old,ACTIVE,List.of(block(8,StructureMaterials.Kind.IRON_BLOCK)),List.of(frame(1,"book")));
        var l=new GemLedger();assertTrue(l.register(a));old.generationComplete();
        var before=l.snapshot(old);
        assertFalse(before.getAsJsonObject("structureMaterials").has("harvest"));
        var other=TierCatalogTest.portal(NEST,5);
        var newer=ledger(other,LIVE);
        var saved=l.save(new CompoundTag());
        assertEquals(5,saved.getInt("Version"));
        newer.getList("Accounts",10).add(saved.getList("Accounts",10).getCompound(0));
        var combined=reload(GemLedger.load(round(newer)));
        assertEquals(before,combined.snapshot(old));
        check(combined.snapshot(other));
        assertEquals(7,combined.save(new CompoundTag()).getInt("Version"));
    }
}
