package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.domain.TechSupplies.Site;
import net.minecraft.nbt.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExternalLootTest {
    private static PortalRecord build(String name){
        var gate=AcceptanceFixtures.withSiteCases().stream().filter(f->f.id().equals(name)).findFirst().orElseThrow();
        var p=gate.record(new PortalRecord.Site(SourceDimensions.OVERWORLD,0,64,0),gate.defaultSeed());
        var dim=TechSupplies.DIMENSION;
        p.reserve(p.selection().content().target(),new PortalRecord.Destination(dim,18,new BlockBounds(-10,0,-10,180,120,20),
                new PortalRecord.Site(dim,1,64,1)));
        p.generationStarted();
        return p;
    }
    private static Site site(int i,String table){return new Site(i,70,3,table);}
    @Test void sharedBudgetBindsStockNativeChestAndFrameReceiptsAcrossReload() throws Exception {
        for(var gate:AcceptanceFixtures.withSiteCases())if(gate.id().startsWith("site_")) {
            var p=build(gate.id());
            if(BicPilot.HOUNDS.target.equals(p.structureId())){
                assertFalse(ExternalLoot.supports(p.structureId()));
                assertFalse(TierCatalog.supports(p.structureId()));
                continue; // No original boxes or displays to sign on this map.
            }
            int tier=p.effectiveTier();
            var fleet=FleetSite.selected(p.selection().content());
            if(fleet!=null||DarkSite.selected(p)){verifyFleet(p,fleet);continue;}
            boolean camp=ExternalLoot.caravan(p.structureId()),well=ExternalLoot.well(p.structureId());
            String table=well?ExternalLoot.WELL:camp?ExternalLoot.CAMP:ExternalLoot.TOWER;
            var a=new GemLedger.Account(p,new GemBudget.Rules(15,true));
            var ledger=new GemLedger();
            assertFalse(a.stamp(p,site(0,camp?ExternalLoot.TOWER:ExternalLoot.CAMP),17,new CompoundTag()));
            for(int i=0;i<(camp?2:1);i++)assertTrue(a.stamp(p,site(i,table),17,new CompoundTag()));
            var stock=well?new SiteEndowment(0,List.of()):camp?new SiteEndowment(SiteEndowment.stock(tier),List.of()):
                    SiteEndowment.tower(tier,TierCatalog.units(p.structureId(),tier,1)*15/3600,List.of(6,4,10,40));
            a.endow(stock);
            assertThrows(IllegalStateException.class,()->a.endow(stock));
            assertTrue(ledger.register(a));
            p.generationComplete();
            assertEquals((camp?List.of(1620,2970,4860,8100,12960):List.of(1080,1980,3240,5400,8640)).get(tier-1),a.totalUnits());
            assertEquals(a.totalUnits()-stock.stock36()-36*stock.gems(),a.remainingUnits());
            assertEquals(a.cap-stock.gems(),ledger.available(p.id()));
            int before=a.remainingUnits();
            var c=ledger.open(p,site(0,table),17,p.id(),4);
            assertNotNull(c);
            var held=c.hold(List.of(new Line(new Offer(Group.BULK,36,0,0,false),64))).held();
            assertTrue(held.units()<=before);
            c.finish(false,held);
            assertEquals(before-held.units(),a.remainingUnits());
            assertTrue(a.remainingUnits()>=0);
            var restored=GemLedger.load(GemLedgerTest.round(ledger.save(new CompoundTag())));
            assertEquals(ledger.snapshot(p),restored.snapshot(p));
            assertEquals(GemBudget.Decision.REPLAY,restored.open(p,site(0,table),17,p.id(),4).decision);
            if(camp)assertTrue(restored.pending(p,site(1,ExternalLoot.CAMP),17,p.id()));
            var saved=ledger.save(new CompoundTag());
            var n=saved.getList("Accounts",Tag.TAG_COMPOUND).getCompound(0);
            n.getCompound("InitialV1").putInt("Stock36",100);
            assertThrows(IllegalArgumentException.class,()->GemLedger.load(saved));
            n.remove("InitialV1");
            assertThrows(IllegalArgumentException.class,()->GemLedger.load(saved));
        }
    }
    private void verifyFleet(PortalRecord p,FleetSite fleet)throws Exception{
        var a=new GemLedger.Account(p,new GemBudget.Rules(15,true));
        var ledger=new GemLedger();
        var sites=new ArrayList<Site>();
        assertFalse(a.stamp(p,site(0,ExternalLoot.CAMP),17,new CompoundTag()));
        for(var root:new TreeMap<>(fleet==null?DarkSite.ROOTS:fleet.roots).entrySet())for(int i=0;i<root.getValue();i++){
            var next=site(sites.size(),root.getKey());
            assertTrue(a.stamp(p,next,17,new CompoundTag()));
            assertFalse(a.stamp(p,next,17,new CompoundTag()));
            sites.add(next);
        }
        new SiteStock(a).finish();
        assertTrue(ledger.register(a));
        p.generationComplete();
        int capacity=List.of(1620,2970,4860,8100,12960).get(p.effectiveTier()-1);
        int cost=fleet==null?List.of(675,1107,2547,4059,4059).get(p.effectiveTier()-1):switch(fleet){case LOOKOUT->600;case CORSAIR->477;case PIRATE->531;case GALLEY->0;};
        assertEquals(capacity-cost,a.remainingUnits());
        Collections.reverse(sites);
        for(var next:sites){
            var claim=ledger.open(p,next,17,p.id(),4);
            var held=claim.hold(List.of(new Line(new Offer(Group.BULK,36,0,0,false),64))).held();
            cost+=held.units();
            claim.finish(false,held);
            assertEquals(capacity-cost,a.remainingUnits());
            assertTrue(cost<=capacity);
        }
        var restored=GemLedger.load(GemLedgerTest.round(ledger.save(new CompoundTag())));
        assertEquals(ledger.snapshot(p),restored.snapshot(p));
        for(var next:sites)assertEquals(GemBudget.Decision.REPLAY,restored.open(p,next,17,p.id(),4).decision);
    }
    @Test void wrongDarkMixCannotDisguiseASecondTreasureOrBypassAnOldGate(){
        var p=build("site_dark_5");
        var a=new GemLedger.Account(p,new GemBudget.Rules(15,true));
        for(int i=0;i<9;i++)assertTrue(a.stamp(p,site(i,"minecraft:chests/chest_level_3"),17,new CompoundTag()));
        new SiteStock(a).finish();
        assertThrows(IllegalArgumentException.class,()->new GemLedger().register(a));
        assertFalse(ExternalSiteBatch.candidate(BicPilot.DARK_TOWER.spec()));
        assertFalse(DarkSite.selected(BicPilot.DARK_TOWER.spec()));
    }
    @Test void fleetRejectsWrongTablesEvenWhenPhysicalCountMatches(){
        for(var fleet:FleetSite.values()){
            var p=build(fleet.gate+"_3");
            var a=new GemLedger.Account(p,new GemBudget.Rules(15,true));
            for(int i=0;i<fleet.count();i++)
                assertTrue(a.stamp(p,site(i,fleet.roots.keySet().iterator().next()),17,new CompoundTag()));
            new SiteStock(a).finish();
            assertThrows(IllegalArgumentException.class,()->new GemLedger().register(a));
        }
    }
    @Test void wrongCountOrMissingReceiptCannotOpenTheBuilding(){
        var p=build("site_caravan_4");
        var a=new GemLedger.Account(p,new GemBudget.Rules(15,true));
        assertTrue(a.stamp(p,site(0,ExternalLoot.CAMP),17,new CompoundTag()));
        a.endow(new SiteEndowment(SiteEndowment.stock(4),List.of()));
        assertThrows(IllegalArgumentException.class,()->new GemLedger().register(a));
    }
    @Test void framesKeepOnlyOriginalEligibleRollsAndShareOneCap(){
        assertEquals(List.of(0,4,0,0),SiteEndowment.tower(1,4,List.of(10,4,4,-1)).frames());
        assertEquals(List.of(10,0,4,0),SiteEndowment.tower(3,14,List.of(10,6,4,40)).frames());
        assertThrows(IllegalArgumentException.class,()->SiteEndowment.tower(4,20,List.of(4)));
        assertThrows(IllegalArgumentException.class,()->new SiteEndowment(0,List.of(4,4,4,4))
                .validate(ApoTowerPilot.LEAF.target,2,1,8));
    }
    @Test void highRiskOffersAreLocalToTheCandidateAndOldPilotIsNeverStamped(){
        for(String id:List.of("dark_upgrade","pieceofdarkmetal","transmuting_elixir","shattered_skull"))
            assertSame(Offer.BLOCK,ExternalLoot.adjust(2,"born_in_chaos_v1:"+id,null,Offer.PASS));
        assertEquals(Group.APEX,ExternalLoot.adjust(4,"born_in_chaos_v1:dark_upgrade",null,Offer.PASS).group());
        assertSame(Offer.BLOCK,ExternalLoot.adjust(1,"minecraft:iron_helmet","apotheosis:common",Offer.PASS));
        assertSame(Offer.BLOCK,ExternalLoot.adjust(5,"other:helm","apotheosis:ancient",Offer.PASS));
        assertEquals(Group.GEAR,ExternalLoot.adjust(3,"other:helm","apotheosis:rare",Offer.PASS).group());
        for(var pilot:ApoTowerPilot.values()){
            var p=build(pilot.gate);
            assertFalse(TechClaim.matches(p,pilot.target,PortalRecord.Phase.GENERATING));
            assertFalse(ApoTowerLayout.soften(pilot,pilot.spec(),1));
            var candidate=ExternalSiteBatch.spec(TowerRoutes.valueOf(pilot.name()),true);
            for(int t=1;t<=5;t++)assertEquals(t<=2&&(pilot==ApoTowerPilot.MAIN||pilot==ApoTowerPilot.SAND),
                    ApoTowerLayout.soften(pilot,candidate,t));
        }
    }
}
