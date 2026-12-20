package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.HarvestBudget.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.domain.HarvestBudget.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class HarvestBudgetTest {
    static int kept(Plan p,Kind k){return p.shares().stream().filter(s->s.kind()==k).mapToInt(Share::kept).sum();}
    @Test void pricesArePinnedToAlternatePathsWithoutAddingThem() {
        for(var k:Kind.values()) {
            if(k.watch()) {
                assertEquals(-1,k.cost36);assertNull(k.product);assertNull(k.replacement);
                continue;
            }
            int points=switch(k) {
                case BOOKSHELF -> 3;
                case COAL_BLOCK -> 18;
                case DEEPSLATE_COAL_ORE, COAL_ORE -> 8;
                case RAW_COPPER_BLOCK -> 54;
                case COPPER_ORE, DEEPSLATE_COPPER_ORE -> 120;
                default -> 27;
            };
            assertEquals(points*36,k.cost36,k.id);
            assertTrue(Arrays.stream(Kind.values()).noneMatch(t->t.id.equals(k.replacement)));
        }
        assertEquals(15,Arrays.stream(Kind.values()).filter(k->!k.watch()).count());
        assertEquals(14,Arrays.stream(Kind.values()).filter(Kind::watch).count());
    }
    @Test void overlayCannotActivateAloneOrExceedItsParent() throws Exception {
        var file=Path.of("../loot-budget/harvest/harvest-pack/data/expedition_bridge/expedition_tech/material_harvest.json");
        var overlay=JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        var s=StructureMaterialTest.profile("survey");var a=StructureMaterialTest.profile("settle");
        assertNull(TechSupplyPilot.materialPolicy(null,null,overlay));
        assertEquals(0,TechSupplyPilot.materialPolicy(null,a,null).harvestPercent());
        assertEquals(new StructureMaterials.Rules(false,30,15),TechSupplyPilot.materialPolicy(s,null,overlay));
        assertEquals(new StructureMaterials.Rules(true,30,15),TechSupplyPilot.materialPolicy(null,a,overlay));
        assertThrows(IllegalArgumentException.class,()->TechSupplyPilot.materialPolicy(s,a,overlay));
        for(double n:new double[]{0,-1,4.5,31,51}) {
            overlay.addProperty("max_percent",n);
            assertThrows(IllegalArgumentException.class,()->TechSupplyPilot.materialPolicy(null,a,overlay));
        }
        overlay.addProperty("max_percent",15);
        overlay.addProperty("enabled",true);
        assertThrows(IllegalArgumentException.class,()->HarvestBudget.percent(overlay));
    }
    @Test void equalizeAcrossGroupsAndUseOnlyUnspentCredit() {
        var input=Map.of(BOOKSHELF,1449,COAL_BLOCK,24,DEEPSLATE_COAL_ORE,72,WAXED_COPPER_BLOCK,92);
        var p=HarvestBudget.plan(input,true,15,720*36,720*36);
        assertTrue(kept(p,BOOKSHELF)>0 && kept(p,COAL_BLOCK)>0 && kept(p,WAXED_COPPER_BLOCK)>0);
        var rest=HarvestBudget.plan(input,true,15,720*36,8*36);
        assertEquals(8*36,rest.debit().units());
        assertEquals(1,kept(rest,DEEPSLATE_COAL_ORE));
        assertEquals(0,HarvestBudget.plan(input,true,15,720*36,107).debit().units());
        assertEquals(0,HarvestBudget.plan(input,false,15,720*36,720*36).debit().units());
        assertEquals(0,HarvestBudget.plan(input,true,15,0,0).debit().units());
        assertThrows(IllegalArgumentException.class,()->HarvestBudget.plan(Map.of(BOOKSHELF,65536,COAL_ORE,1),true,15,500,400));
        assertThrows(IllegalArgumentException.class,()->HarvestBudget.plan(Map.of(BOOKSHELF,-1),false,15,500,400));
    }
    @Test void deterministicSelectionSpreadsKeptSlotsAndNeverRoundsUp() {
        for(int n:new int[]{1,2,3,45,1449,4347,65536}) for(int cap:new int[]{0,1,3,12,72,108,360}) {
            var p=HarvestBudget.plan(Map.of(BOOKSHELF,n),true,50,720*36,cap*36);
            Share s=p.shares().get(0);
            int count=0;
            for(int i=0;i<n;i++)if(s.keep(i))count++;
            assertEquals(Math.min(n,cap/3),count);assertEquals(s.kept(),count);
            assertEquals(n,s.kept()+s.replaced());
            assertEquals(count*108,p.debit().units());
        }
    }
    @Test void everyReviewedPieceAndFiveTiersFitAtEachPriorDebit() throws Exception {
        var data=JsonParser.parseString(Files.readString(Path.of("../loot-building-block-review/results.json"))).getAsJsonObject();
        var byId=new HashMap<String,Kind>();
        for(var k:Kind.values())byId.put(k.id,k);
        int positions=0,pieces=0;
        var report=new JsonArray();
        for(var raw:data.getAsJsonArray("pieces")) {
            var piece=raw.getAsJsonObject();
            var counts=new EnumMap<Kind,Integer>(Kind.class);
            for(var entry:piece.getAsJsonObject("blocks").entrySet()) {
                var k=byId.get(entry.getKey());
                if(k!=null)counts.put(k,entry.getValue().getAsInt());
            }
            if(counts.isEmpty())continue;
            pieces++;
            int n=counts.values().stream().mapToInt(Integer::intValue).sum();positions+=n;
            for(int sites:new int[]{1,7,17,41})for(int tier=1;tier<=5;tier++)for(int prior:new int[]{0,20,30}) {
                int total=TierCatalog.units("dungeons_arise:abandoned_temple",tier,sites);
                int available=total*30/100-total*prior/100;
                var p=HarvestBudget.plan(counts,true,15,total,available);
                assertEquals(n,p.count());
                assertEquals(Math.min(total*15/100,available),p.ceiling36());
                assertEquals(p.shares().stream().mapToInt(Share::debit36).sum(),p.debit().units());
                assertTrue(p.debit().units()<=p.ceiling36());
                for(var s:p.shares())if(s.replaced()>0)
                    assertTrue(p.debit().units()+s.kind().cost36>p.ceiling36());
            }
        }
        assertEquals(4081+367+258+115+2+8+625,positions);
        for(int sites:new int[]{1,7,17,41})for(int tier=1;tier<=5;tier++) {
            int total=TierCatalog.units("dungeons_arise:abandoned_temple",tier,sites);
            var row=new JsonObject();row.addProperty("sites",sites);row.addProperty("tier",tier);
            row.addProperty("total36",total);
            for(var k:List.of(WAXED_COPPER_BLOCK,BOOKSHELF,COAL_BLOCK,DEEPSLATE_COAL_ORE)) {
                var p=HarvestBudget.plan(Map.of(k,1500),true,15,total,total*30/100);
                row.addProperty(k.name(),kept(p,k));
            }
            report.add(row);
        }
        assertEquals(720*36,report.get(19).getAsJsonObject().get("total36").getAsInt());
        var out=new JsonObject();out.addProperty("pieces",pieces);out.addProperty("positions",positions);
        out.addProperty("cases",60*pieces);out.add("singleKindCeilings",report);
        var file=Path.of("build/reports/b4-harvest-pressure.json");
        Files.createDirectories(file.getParent());Files.writeString(file,out.toString());
    }
}
