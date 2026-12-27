package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.GemBudget.Decision;
import dev.expedition.bridge.domain.TechSupplies.Site;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class GemLedgerTest {
    static final String TOWERS="dungeons_arise:bandit_towers", PALACE="dungeons_arise:shiraz_palace";
    static final String ROOT="dungeons_arise:chests/bandit_towers/bandit_towers_barrels";
    static final GemBudget.Rules RULES=new GemBudget.Rules(15);
    static final UUID ID=new UUID(29,70);
    static Site site(int i){return new Site(i,70,3,ROOT);}
    static PortalRecord build(UUID id,int tier,int pocket,PortalKind kind) {
        return build(id,tier,pocket,kind,TOWERS);
    }
    static PortalRecord build(UUID id,int tier,int pocket,PortalKind kind,String target) {
        return build(id,tier,pocket,kind,target,58);
    }
    static PortalRecord build(UUID id,int tier,int pocket,PortalKind kind,String target,long seed) {
        String dim=TechSupplies.DIMENSION;
        var p=new PortalRecord(id,kind,kind==PortalKind.EXPLORATION?tier:0,
                new PortalRecord.Site("minecraft:overworld",1,64,1),seed);
        if(kind!=PortalKind.GOLD) {
            var spec=new DungeonSpec("expedition_bridge:towers",DungeonSpec.Provider.WDA,target,Set.of(tier),
                    1,new DungeonSpec.Environment(96,8,6,24,IslandPlan.Surface.GRASS),2);
            p.selectContent(new DungeonCatalog.Choice(tier,spec));
        }
        p.reserve(target,new PortalRecord.Destination(dim,pocket,new BlockBounds(-10,0,-10,180,120,20),
                new PortalRecord.Site(dim,1,64,1)));
        p.generationStarted();
        return p;
    }
    static PortalRecord stage(int tier){return build(ID,tier,18,PortalKind.EXPLORATION);}
    static CompoundTag round(CompoundTag tag) throws IOException {
        var out=new ByteArrayOutputStream();
        NbtIo.writeCompressed(tag,out);
        return NbtIo.readCompressed(new ByteArrayInputStream(out.toByteArray()));
    }
    static GemLedger.Account issue(GemLedger ledger,PortalRecord p,int count) {
        var a=new GemLedger.Account(p,RULES);
        for(int i=0;i<count;i++)assertTrue(a.stamp(p,site(i),17,new CompoundTag()));
        assertTrue(ledger.register(a));
        p.generationComplete();
        return a;
    }

    @Test void accountByIdOrByPocketPreventsRecovery() throws Exception {
        var ledger=new GemLedger();
        assertFalse(ledger.conflictsWithRecovery(ID,18));
        issue(ledger,stage(3),1);
        var loaded=GemLedger.load(round(ledger.save(new CompoundTag())));
        assertTrue(loaded.conflictsWithRecovery(UUID.randomUUID(),18));
        assertTrue(loaded.conflictsWithRecovery(ID,20));
        assertFalse(loaded.conflictsWithRecovery(UUID.randomUUID(),20));
    }
    @Test void optInStrictConfigAndPriorPilotsStayDistinct() throws IOException {
        var json=JsonParser.parseString(Files.readString(Path.of("../loot-budget/first-open/pilot-pack/data/expedition_bridge/expedition_tech/gems.json"))).getAsJsonObject();
        assertEquals(RULES,GemBudget.read(json));
        var rules=new TechSupplyPilot.Profiles(null,null,RULES);
        assertTrue(rules.enabled(TOWERS,3));
        assertTrue(rules.enabled(PALACE,4));
        assertFalse(rules.enabled(MonasterySupplies.TARGET,3));
        assertFalse(new TechSupplyPilot.Profiles(null,null).enabled(PALACE,4));
        for(String invalid:List.of("9","26","12.5","true","\"15\"")) {
            json.add("share_percent",JsonParser.parseString(invalid));
            assertThrows(IllegalArgumentException.class,()->GemBudget.read(json));
        }
        json.addProperty("share_percent",15);json.addProperty("extra",true);
        assertThrows(IllegalArgumentException.class,()->GemBudget.read(json));
    }

    @Test void policyMatchesVerifiedGemFilesAndBuildingClasses() throws IOException {
        var g=JsonParser.parseString(Files.readString(Path.of("../loot-gem-review/results.json"))).getAsJsonObject();
        var bases=JsonParser.parseString(Files.readString(Path.of("../loot-budget/policy.json"))).getAsJsonObject();
        var rows=g.getAsJsonObject("valuation").getAsJsonArray("rows");
        for(var item:g.getAsJsonObject("pocketPool").getAsJsonArray("gems")) {
            String gem=item.getAsJsonObject().get("file").getAsString()
                    .replace("data/apotheosis/gems/","apotheosis:").replace(".json","");
            for(int i=0;i<rows.size();i++) {
                var r=rows.get(i).getAsJsonObject();
                int price=GemBudget.price(gem,"apotheosis:"+r.get("rarity").getAsString());
                assertEquals(r.get("proposedValue").getAsInt(),price);
                for(int tier=1;tier<=5;tier++)
                    assertEquals(i<tier?Decision.HOLD:Decision.OVER_TIER,GemBudget.decide(tier,200,price));
            }
        }
        for(int i=1;i<=5;i++)for(String target:List.of(TOWERS,PALACE)) {
            double units=bases.getAsJsonObject("sizeUnits").get(target.equals(TOWERS)?"M":"X").getAsDouble();
            double cap=bases.getAsJsonArray("mainChestUpper").get(i-1).getAsInt()*units;
            assertEquals((int)Math.floor(cap*0.15),RULES.cap(target,i));
        }
        assertEquals(0,GemBudget.price("example:core/lunar","apotheosis:rare"));
        assertEquals(0,GemBudget.price("apotheosis:core/lunar","example:rare"));
        assertEquals(Decision.UNVERIFIED,GemBudget.decide(1,6,-1));
    }

    @Test void appendedStackRequiresIdentityAndUniqueOccurrence() {
        String a=new String("gem"),b=new String("gem");
        assertEquals(1,GemFill.uniqueIndex(List.of(b,a),a));
        assertEquals(-1,GemFill.uniqueIndex(List.of(b),a));
        assertEquals(-1,GemFill.uniqueIndex(List.of(a,b,a),a));
    }

    @Test void noStampForForeignTablesDuplicatesWrongPhaseOrGold() throws IOException {
        var p=stage(3);
        var a=new GemLedger.Account(p,RULES);
        var data=new CompoundTag();
        assertFalse(a.stamp(p,new Site(1,70,3,"minecraft:chests/simple_dungeon"),5,data));
        assertFalse(a.stamp(p,site(181),5,data));
        assertTrue(a.stamp(p,site(1),5,data));
        assertEquals(ID,GemLedger.marker(round(data),site(1),p));
        assertNull(GemLedger.marker(round(data),site(2),p));
        assertNull(GemLedger.marker(round(data),site(1),build(ID,3,19,PortalKind.EXPLORATION)));
        assertFalse(a.stamp(p,site(2),5,data));
        assertFalse(a.stamp(p,site(1),5,new CompoundTag()));
        assertFalse(GemBudget.eligible(PALACE,ROOT));
        assertFalse(GemBudget.eligible(TOWERS,ROOT+"_x"));
        assertFalse(a.stamp(build(ID,3,18,PortalKind.GOLD),site(2),5,new CompoundTag()));
        p.generationComplete();
        assertFalse(a.stamp(p,site(2),5,new CompoundTag()));
    }

    @Test void validateOwnerStagePositionTableSeedAndPocketBeforeDebit() {
        var l=new GemLedger();var p=stage(3);
        var a=issue(l,p,3);
        assertNull(l.open(stage(3),site(0),17,ID,4));
        assertNull(l.open(null,site(0),17,ID,4));
        assertNull(l.open(p,site(0),17,new UUID(1,2),4));
        assertNull(l.open(p,site(3),17,ID,4));
        assertNull(l.open(p,site(0),16,ID,4));
        assertNull(l.open(p,new Site(0,70,3,ROOT.replace("barrels","supply")),17,ID,4));
        for(var other:List.of(stage(4),build(ID,3,19,PortalKind.EXPLORATION),build(new UUID(1,2),3,18,PortalKind.EXPLORATION))) {
            other.generationComplete();
            assertNull(l.open(other,site(0),17,ID,4));
        }
        assertEquals(a.cap,a.remaining());
        assertEquals(4,l.open(p,site(0),17,ID,4).finish(true));
    }

    @Test void overfullReturnReleasesOnlyOwnHoldWithoutReopeningSpentSite() {
        var l=new GemLedger();var p=stage(2);var a=issue(l,p,4);
        var first=l.open(p,site(0),17,ID,6);
        var second=l.open(p,site(1),17,ID,6);
        assertEquals(0,a.remaining());
        assertEquals(Decision.OVER_BUDGET,l.open(p,site(2),17,ID,4).decision);
        assertEquals(6,second.finish(true));
        assertEquals(0,second.finish(false));
        assertEquals(0,first.finish(false));
        assertEquals(0,first.finish(true));
        assertEquals(6,a.remaining());
        assertEquals(Decision.REPLAY,l.open(p,site(0),17,ID,4).decision);
        assertEquals(Decision.REPLAY,l.open(p,site(2),17,ID,4).decision);
        assertEquals(6,l.open(p,site(3),17,ID,6).finish(true));
    }

    @Test void pinnedShareConsumptionAndNoPlayerSurviveReload() throws IOException {
        var l=new GemLedger();var p=build(ID,3,18,PortalKind.UNSTABLE);
        var a=issue(l,p,5);
        assertEquals(20,a.cap);
        assertEquals(10,l.open(p,site(0),17,ID,10).finish(true));
        assertEquals(Decision.NONE,l.open(p,site(1),17,ID,0).decision);
        assertTrue(l.open(p,site(2),17,ID,16).reject());
        assertEquals(Decision.UNVERIFIED,l.open(p,site(3),17,ID,-1).decision);
        var restored=GemLedger.load(round(l.save(new CompoundTag())));
        assertFalse(restored.register(a));
        for(int i=0;i<4;i++)assertEquals(Decision.REPLAY,restored.open(p,site(i),17,ID,4).decision);
        var finalSite=restored.open(p,site(4),17,ID,10);
        assertEquals(0,finalSite.account.remaining());
        assertEquals(10,finalSite.finish(true));
    }

    @Test void partialReloadDoesNotForgivePendingDebitOrLeakAcrossInstances() throws IOException {
        var l=new GemLedger();var p=stage(1);
        var q=build(new UUID(55,66),1,76,PortalKind.EXPLORATION);
        issue(l,p,2);issue(l,q,2);
        assertEquals(Decision.HOLD,l.open(p,site(0),17,ID,4).decision);
        var restored=GemLedger.load(round(l.save(new CompoundTag())));
        assertEquals(Decision.OVER_BUDGET,restored.open(p,site(1),17,ID,4).decision);
        assertEquals(4,restored.open(q,site(0),17,q.id(),4).finish(true));
    }

    @Test void malformedSavedCostsAndDuplicateSitesAreRejected() {
        var l=new GemLedger();var p=stage(1);
        issue(l,p,2);
        var root=l.save(new CompoundTag());
        var sites=root.getList("Accounts",Tag.TAG_COMPOUND).getCompound(0).getList("Sites",Tag.TAG_COMPOUND);
        var first=sites.getCompound(0);
        first.putInt("Paid",4);
        assertThrows(IllegalArgumentException.class,()->GemLedger.load(root));
        first.putBoolean("Used",true);sites.getCompound(1).putInt("Paid",4);sites.getCompound(1).putBoolean("Used",true);
        assertThrows(IllegalArgumentException.class,()->GemLedger.load(root));
        sites.remove(1);sites.add(first.copy());
        assertThrows(IllegalArgumentException.class,()->GemLedger.load(root));
    }
}
