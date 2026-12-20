package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.domain.TechSupplies.*;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static dev.expedition.bridge.content.wda.GemLedgerTest.*;
import static dev.expedition.bridge.content.wda.BuildingSettlementTest.SHARED;
import static dev.expedition.bridge.domain.BuildingBudget.*;
import static org.junit.jupiter.api.Assertions.*;

class TierCatalogTest {
    static final String W="dungeons_arise:", MON=W+"monastery", ASYLUM=W+"plague_asylum", MINES=W+"mushroom_mines";
    static final String POTIONS=W+"chests/plague_asylum/plague_asylum_potions";
    static final String BRIDGE=W+"chests/monastery/monastery_bridges";
    static final Site S=new Site(1,70,3,BRIDGE);
    static final Award BONUS=new Award(S,"create:brass_sheet",1);
    static PortalRecord portal(String target,int tier) {
        return build(ID,tier,18,PortalKind.EXPLORATION,target);
    }
    static Offer offer(int tier,String id){return quote(tier,id,0,false,null,true);}

    @Test void optInOnlyAndPreviousProfilesUnchanged() throws IOException {
        var json=JsonParser.parseString(Files.readString(Path.of(
                "../loot-budget/tiers/pilot-pack/data/expedition_bridge/expedition_tech/tiers.json")));
        assertEquals(SHARED,TechSupplyPilot.budget(null,null,json));
        assertEquals(SHARED,TechSupplyPilot.budget(json,json,json));
        assertFalse(new TechSupplyPilot.Profiles(null,null,SHARED).tracksGems(ASYLUM));
        var active=new TechSupplyPilot.Profiles(null,null,SHARED,true);
        for(String name:List.of(ASYLUM,MON,MINES,TOWERS,PALACE))assertTrue(active.enabled(name,2));
        for(String name:List.of(W+"coliseum",W+"wishing_well","other:monastery"))assertFalse(active.enabled(name,3));
        assertFalse(active.supplies(MON,3));
        assertThrows(IllegalArgumentException.class,()->new TechSupplyPilot.Profiles(null,null,RULES,true));
        var other=json.deepCopy();other.getAsJsonObject().addProperty("share_percent",20);
        assertThrows(IllegalArgumentException.class,()->TechSupplyPilot.budget(other,null,json));
        assertThrows(IllegalArgumentException.class,()->TechSupplyPilot.budget(null,other,json));
    }

    @Test void allSignedTablesResolveWithUniqueOwnershipAndNoPrefixGuessing() throws IOException {
        var seen=new HashSet<String>();
        try(var in=TierCatalog.class.getResourceAsStream("/b4/tiers-v1.json")) {
            var targets=JsonParser.parseReader(new InputStreamReader(Objects.requireNonNull(in))).getAsJsonObject().getAsJsonObject("targets");
            assertEquals(25,targets.size());
            for(String target:targets.keySet()) {
                var p=portal(target,3);var a=new GemLedger.Account(p,SHARED);
                for(var key:targets.getAsJsonObject(target).getAsJsonArray("roots")) {
                    String root=key.getAsString();
                    assertTrue(seen.add(root));
                    assertTrue(a.stamp(p,new Site(seen.size(),70,3,root),0,new CompoundTag()));
                    assertFalse(TierCatalog.eligible(target,root+"_copy"));
                }
                assertTrue(new GemLedger().register(a));
            }
        }
        assertEquals(75,seen.size());
        assertTrue(TierCatalog.eligible(MINES,W+"chests/mines_treasure_big"));
        assertFalse(TierCatalog.eligible(MON,POTIONS));
        assertFalse(TierCatalog.eligible(ASYLUM,ROOT));
        assertFalse(TierCatalog.eligible(W+"illager_fort",W+"chests/illager_fortress_small"));
        assertTrue(TierCatalog.eligible(W+"illager_fort",W+"chests/illager_fort/illager_fort_barrels"));
    }

    @Test void fixedAndObservedSizeBandsUseOnlySignedSources() {
        for(int count:new int[]{1,6,7,16,17,40,41,100}) {
            assertEquals(2*55*UNIT,TierCatalog.units(ASYLUM,2,count));
            var p=portal(MINES,2);var a=new GemLedger.Account(p,SHARED);
            for(int i=0;i<count;i++)assertTrue(a.stamp(p,new Site(i,70,3,W+"chests/mines_treasure_big"),0,new CompoundTag()));
            assertFalse(a.stamp(p,new Site(110,70,3,POTIONS),0,new CompoundTag()));
            assertTrue(new GemLedger().register(a));
            assertEquals((count<=6?2:count<=16?3:count<=40?4:6)*55*18,a.remainingUnits());
            assertEquals(a.remainingUnits()*15/3600,a.cap);
        }
        assertThrows(IllegalArgumentException.class,()->TierCatalog.units(MINES,2,0));
    }

    @Test void sameSeedFixturesPinAnActualLowAndHighTierRoute() {
        var pair=AcceptanceFixtures.all().stream().filter(f->Set.of("plague_ii","plague_iii").contains(f.id())).toList();
        assertEquals(2,pair.size());
        assertEquals(pair.get(0).defaultSeed(),pair.get(1).defaultSeed());
        assertEquals(List.of(2,3),pair.stream().map(f->f.choice().tier()).toList());
        for(var f:pair)assertEquals(ASYLUM,f.choice().content().target());
    }

    @Test void lowTierCheckPrecedesUnsupportedMetadataAndUnpricedApexVariants() {
        var box=new CompoundTag();box.put("BlockEntityTag",new CompoundTag());
        for(int tier:List.of(1,2))for(String id:List.of("silentgear:crimson_steel_ingot","silentgear:crimson_steel_dust",
                "minecraft:wither_skeleton_skull","minecraft:netherite_hoe","minecraft:netherite_block",
                "minecraft:netherite_scrap","minecraft:netherite_upgrade_smithing_template","kubejs:expedition_astral_fiber")) {
            assertSame(Offer.BLOCK,GoodsFill.quote(tier,id,box,true,k->false));
            assertSame(Offer.BLOCK,quote(tier,id,0,false,"other:any",true));
        }
        assertSame(Offer.PASS,GoodsFill.quote(2,"minecraft:map",box,true,k->false));
        assertSame(Offer.PASS,quote(2,"minecraft:netherite_hoe",0,false,null));
        assertEquals(Group.GROWTH,offer(3,"silentgear:crimson_steel_ingot").group());
        assertEquals(Group.APEX,offer(3,"minecraft:wither_skeleton_skull").group());
        assertEquals(Group.APEX,GoodsFill.quote(4,"minecraft:netherite_axe",box,true,k->false).group());
        assertEquals(360*UNIT,offer(5,"minecraft:netherite_block").price());
        assertEquals(Group.APEX,quote(3,"minecraft:ancient_debris",0,false,"other:any",true).group());
        assertEquals(7,offer(5,"minecraft:netherite_leggings").salvage());
    }

    @Test void compressedMaterialsAndDismantlingCannotEvadeDiamondOrValueLimits() {
        var block=offer(5,"minecraft:diamond_block");
        assertEquals(9,block.charge(1).loose());assertEquals(9,block.charge(1).potential());
        assertEquals(90*UNIT,block.price());
        var hoe=offer(5,"minecraft:netherite_hoe");
        assertEquals(2,hoe.salvage());assertEquals(60*UNIT+18,hoe.price());
        assertEquals(36*UNIT,offer(1,"minecraft:raw_iron_block").price());
        assertEquals(8*UNIT+18,offer(1,"minecraft:iron_hoe").price());
        for(int tier:List.of(3,4,5)) {
            var plan=plan(List.of(new Line(block,3)),limits(720*UNIT,tier,15),Usage.ZERO,0,1,0);
            assertEquals(tier==5?1:0,plan.kept()[0]);
        }
    }

    private static GemLedger.Account funded(GemLedger l,PortalRecord p) {
        var a=new GemLedger.Account(p,SHARED);
        assertFalse(a.fund(BONUS));
        assertTrue(a.stamp(p,S,0,new CompoundTag()));
        assertTrue(a.fund(BONUS));
        assertFalse(a.fund(BONUS));
        assertTrue(l.register(a));p.generationComplete();
        assertFalse(a.fund(BONUS));
        return a;
    }

    @Test void reservationSurvivesReloadAndFailedDeliveryReleasesExactlyOnce() throws IOException {
        for(boolean ok:List.of(true,false)) {
            var p=portal(MON,3);var l=new GemLedger();
            var a=funded(l,p);
            assertEquals((135-7)*UNIT,a.remainingUnits());
            var loaded=GemLedger.load(round(l.save(new CompoundTag())));
            var receipt=loaded.open(p,S,0,ID,4);
            var plan=receipt.hold(List.of(new Line(offer(3,"minecraft:iron_ingot"),64)));
            assertEquals(31,plan.kept()[0]);
            assertFalse(loaded.deliver(p,BONUS,()->fail("premature")));
            receipt.finish(true,plan.held());
            assertFalse(loaded.deliver(p,new Award(S,"create:brass_ingot",1),()->fail("swapped")));
            assertEquals(ok,loaded.deliver(p,BONUS,()->ok));
            var summary=loaded.snapshot(p);
            assertEquals(0,summary.get("pendingSites").getAsInt());
            assertEquals(ok?7*UNIT:0,summary.get("supplyPaid36").getAsInt());
            assertEquals(summary.get("cap36").getAsInt(),summary.get("goods36").getAsInt()
                    +summary.get("supply36").getAsInt()+summary.get("remaining36").getAsInt()
                    +summary.get("gemDebits").getAsInt()*UNIT);
            assertFalse(loaded.deliver(p,BONUS,()->fail("repeated")));
            var again=GemLedger.load(round(loaded.save(new CompoundTag())));
            assertEquals(summary,again.snapshot(p));
            assertFalse(again.deliver(p,BONUS,()->fail("stale")));
            var replay=again.open(p,S,0,ID,4);
            assertEquals(GemBudget.Decision.REPLAY,replay.decision);
            assertEquals(ok?0:7*UNIT,replay.account.remainingUnits());
        }
    }

    @Test void catalogAndPreviousTwoModesShareAFileButNotFunds() throws IOException {
        var l=new GemLedger();var p=portal(MON,3);funded(l,p);
        int no=0;
        for(var rules:List.of(RULES,SHARED)) {
            var old=build(new UUID(39,++no),2,30+no,PortalKind.EXPLORATION);
            var a=new GemLedger.Account(old,rules);
            assertTrue(a.stamp(old,site(1),0,new CompoundTag()));assertTrue(l.register(a));
            old.generationComplete();
        }
        var n=round(l.save(new CompoundTag()));
        assertEquals(3,n.getInt("Version"));assertEquals(3,n.getList("Accounts",10).size());
        assertEquals(n,GemLedger.load(n).save(new CompoundTag()));
        n.putInt("Version",2);assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
    }

    @Test void invalidCountsTablesCapsAndSupplyIdentitiesFailClosed() {
        var l=new GemLedger();funded(l,portal(MON,3));
        var n=l.save(new CompoundTag());var a=n.getList("Accounts",10).getCompound(0);
        var s=a.getList("Sites",10).getCompound(0);
        a.putInt("Total36",100);assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
        a.putInt("Total36",135*UNIT);
        s.putString("Table",POTIONS);assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
        s.putString("Table",BRIDGE);
        s.putInt("BonusCount",99);assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
        s.putInt("BonusCount",1);s.putString("Bonus","other:unknown");
        assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
        s.putString("Bonus",BONUS.item());
        s.putBoolean("Used",true);s.putIntArray("Goods",new Usage(129*UNIT,0,0,0,0,0,0,0,0).fields());
        assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
    }

    @Test void miningReliefOnlySpendsAvailableBalanceForACompletelyFilteredDraw() {
        var blocked=List.of(new Line(Offer.BLOCK,64));
        var limits=limits(30*UNIT,1,0);
        for(String name:List.of("scorched_mines","mechanical_nest")) {
            var target=W+name;
            for(int units:List.of(0,23,24,47,48,71,72,300)) {
                var paid=new Usage(limits.units()-units,0,0,0,0,0,0,0,0);
                var p=plan(blocked,limits,paid,0,3,0,target);
                assertEquals(Math.min(3,units/24),p.nuggets());
                assertEquals(p.nuggets()*24,p.held().units());
                assertEquals(0,p.kept()[0]);
            }
            assertEquals(0,plan(List.of(),limits,Usage.ZERO,0,1,0,target).nuggets());
            for(Offer other:List.of(Offer.PASS,offer(1,"minecraft:iron_nugget"))) {
                var p=plan(List.of(blocked.get(0),new Line(other,1)),limits,Usage.ZERO,0,1,0,target);
                assertEquals(0,p.nuggets());
                assertArrayEquals(new int[]{0,1},p.kept());
            }
        }
        assertEquals(0,plan(blocked,limits,Usage.ZERO,0,3,0,ASYLUM).nuggets());
        assertEquals(0,plan(blocked,limits,Usage.ZERO,0,3,0).nuggets());
    }

    @Test void fullMiningChestRefundsTheHoldButNeverRetriesIt() throws IOException {
        var p=portal(W+"scorched_mines",2);
        var a=new GemLedger.Account(p,SHARED);
        var s=new Site(3,70,3,W+"chests/scorched_mines/scorched_mines_treasure");
        var l=new GemLedger();
        assertTrue(a.stamp(p,s,17,new CompoundTag()));assertTrue(l.register(a));
        p.generationComplete();
        int before=a.remainingUnits();
        var r=l.open(p,s,17,ID,0);
        var lines=List.of(new Line(offer(2,"minecraft:netherite_scrap"),1));
        var plan=r.hold(lines);
        assertEquals(3,plan.nuggets());assertEquals(before-72,a.remainingUnits());
        r.finish(false,Usage.ZERO);assertEquals(before,a.remainingUnits());
        var copy=GemLedger.load(round(l.save(new CompoundTag())));
        assertEquals(0,copy.open(p,s,17,ID,0).hold(lines).nuggets());
    }

    @Test void technologyOnlyAndDualPilotMarkersHaveIndependentLifetimes() {
        var p=portal(MON,3);
        var a=new GemLedger.Account(p,SHARED);
        var n=new CompoundTag();
        assertTrue(a.stamp(p,S,0,n));
        var quote=new MonasterySupplies.Reservation(BONUS,40*UNIT);
        assertTrue(TechClaim.reserve(n,p,quote));
        assertTrue(a.fund(BONUS));assertEquals(quote.cost(),a.bonusPoints()*UNIT);
        TechClaim.source(n).putBoolean("SharedBudget",true);
        assertTrue(new GemLedger().register(a));p.generationComplete();
        assertEquals(ID,GemLedger.marker(n,S,p));
        n.remove(GemLedger.MARK);
        assertTrue(TechClaim.source(n).getBoolean("SharedBudget"));
        assertEquals(quote,TechClaim.redeem(n,p,S));
        assertFalse(TechClaim.marked(n));
        assertNull(TechClaim.redeem(n,p,S));
    }

    @Test void snapshotTracksPartialDeliveryAndInterruptionsButDoesNotOpenOrMutate() throws IOException {
        var p=portal(W+"scorched_mines",1);
        var a=new GemLedger.Account(p,SHARED);
        var l=new GemLedger();
        assertEquals("unregistered",l.snapshot(p).get("status").getAsString());
        String table=W+"chests/scorched_mines/scorched_mines_treasure";
        var sites=List.of(new Site(1,70,3,table),new Site(2,70,3,table),new Site(3,70,3,table));
        for(var site:sites)assertTrue(a.stamp(p,site,123,new CompoundTag()));
        assertTrue(l.register(a));
        assertEquals("mismatch",l.snapshot(p).get("status").getAsString());
        p.generationComplete();
        var lines=List.of(new Line(Offer.BLOCK,2));
        var one=l.open(p,sites.get(0),123,ID,0);
        assertEquals(3,one.hold(lines,2).nuggets());
        one.finish(false,offer(1,"minecraft:gold_nugget").charge(1));
        l.open(p,sites.get(1),123,ID,0).hold(lines,2);
        var n=l.save(new CompoundTag());
        var restored=GemLedger.load(round(n));
        var s=restored.snapshot(p);
        assertEquals(3,s.get("signedSites").getAsInt());
        assertEquals(2,s.get("usedSites").getAsInt());
        assertEquals(1,s.get("pendingSites").getAsInt());
        assertEquals(4,s.get("blockedLow").getAsInt());
        assertEquals(1,s.get("deliveredGoldNuggets").getAsInt());
        assertEquals(96,s.get("goods36").getAsInt());
        assertEquals(2,s.getAsJsonArray("used").size());
        assertEquals(n,restored.save(new CompoundTag()));
        assertFalse(restored.isDirty());
        assertNotNull(restored.open(p,sites.get(2),123,ID,0));
    }

    @Test void aggregateIsNotTruncatedWithSiteDetails() {
        var p=portal(ASYLUM,2);var a=new GemLedger.Account(p,SHARED);
        var l=new GemLedger();
        var sites=new ArrayList<Site>();
        for(int i=0;i<257;i++) {
            var site=new Site(i%100,70,i/100,POTIONS);
            assertTrue(a.stamp(p,site,i,new CompoundTag()));
            sites.add(site);
        }
        assertTrue(l.register(a));p.generationComplete();
        for(int i=0;i<sites.size();i++) {
            var receipt=l.open(p,sites.get(i),i,ID,0);
            receipt.hold(List.of(new Line(Offer.BLOCK,1)),1);
            receipt.finish(false);
        }
        var view=l.snapshot(p);
        assertEquals(257,view.get("blockedLow").getAsInt());
        assertEquals(257,view.get("usedSites").getAsInt());
        assertTrue(view.get("truncated").getAsBoolean());
        assertEquals(256,view.getAsJsonArray("used").size());
    }
}
