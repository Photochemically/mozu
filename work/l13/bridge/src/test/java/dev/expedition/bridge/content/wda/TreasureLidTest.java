package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.TechSupplies.Site;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;

class TreasureLidTest {
    @Test void ceilingIsBoundAtIndexTimeAndSurvivesOpening(){
        for(var cover:List.of("spawner","obsidian","stone","acacia_wood","spruce_planks",
                "stripped_warped_hyphae","ice","packed_ice","snow_block")){
            String id="minecraft:"+cover,table=TreasureLid.tableFor(id);
            assertTrue(TreasureLid.eligible(table));
            var data=new CompoundTag();var mark=new CompoundTag();mark.putUUID("Portal",UUID.randomUUID());
            data.put(GemLedger.MARK,mark);
            assertEquals(cover.equals("spawner")||cover.equals("obsidian"),TreasureLid.matches(mark,table,id));
            TreasureLid.record(data,table,"minecraft:air");
            assertFalse(TreasureLid.matches(mark,table,id));
            TreasureLid.remember(data,table);assertFalse(data.contains(TreasureLid.OPENED));
            TreasureLid.record(data,table,id);assertTrue(TreasureLid.matches(mark,table,id));
            assertFalse(TreasureLid.matches(mark,table,"minecraft:dirt"));
            assertFalse(TreasureLid.matches(mark,table,id.equals("minecraft:ice")?"minecraft:snow_block":"minecraft:ice"));
            TreasureLid.remember(data,table);data.remove(GemLedger.MARK);
            assertTrue(TreasureLid.matches(data.getCompound(TreasureLid.OPENED),table,id));
        }
    }
    @Test void onlyOriginalTreasureCanBypassItsSpecificCeilingBeforeAndAfterSettlement() throws Exception {
        for(String gate:List.of("mining_5","foundry_5")){
            var fixture=AcceptanceFixtures.withSiteCases().stream().filter(f->f.id().equals(gate)).findFirst().orElseThrow();
            var p=fixture.record(new PortalRecord.Site(SourceDimensions.OVERWORLD,0,64,0),fixture.defaultSeed());
            var dim=TechSupplies.DIMENSION;
            p.reserve(p.selection().content().target(),new PortalRecord.Destination(dim,18,new BlockBounds(-10,0,-10,180,120,20),
                    new PortalRecord.Site(dim,1,64,1)));
            p.generationStarted();p.resolveWdaStartRoomArrival(new PortalRecord.Site(dim,3,65,3));
            var a=new GemLedger.Account(p,new GemBudget.Rules(15,true));
            var mine=new MiningReceipt(1,1,0,1,3);
            boolean mining=MiningSite.target(p.structureId());
            String expected=mining?MiningSite.TREASURE:FoundryBudget.ROOT+"treasure";
            var tables=mining?mine.tables():Map.of(expected,2,FoundryBudget.ROOT+"normal",3);
            Map<Site,CompoundTag> sites=new LinkedHashMap<>();
            for(var row:tables.entrySet())for(int i=0;i<row.getValue();i++){
                var site=new Site(sites.size(),70,3,row.getKey());
                var data=new CompoundTag();
                assertTrue(a.stamp(p,site,17,data));sites.put(site,data);
            }
            a.endow(mining?mine.endow(5):new FoundryReceipt(new FoundryBudget.Stock(0,4,12),tables,6).endow(5));
            var ledger=new GemLedger();assertTrue(ledger.register(a));p.generationComplete();
            for(var row:sites.entrySet()){
                var site=row.getKey();var data=row.getValue();
                var saved=new CompoundTag();saved.putString("LootTable",site.table());saved.putLong("LootTableSeed",17);
                boolean treasure=site.table().equals(expected);
                assertEquals(treasure,ledger.lid(p,site,data,saved));
                assertFalse(ledger.lid(p,site,new CompoundTag(),saved));
                assertFalse(ledger.lid(p,new Site(site.x()+1,70,3,site.table()),data,saved));
                saved.putLong("LootTableSeed",18);
                assertFalse(ledger.lid(p,site,data,saved));
                saved.putLong("LootTableSeed",17);
                var forged=data.copy();forged.getCompound(GemLedger.MARK).putInt("Pocket",19);
                assertFalse(ledger.lid(p,site,forged,saved));
                var claim=ledger.open(p,site,17,p.id(),0);
                assertFalse(ledger.lid(p,site,data,saved));
                TreasureLid.remember(data,site.table());data.remove(GemLedger.MARK);
                claim.finish(false);
                ledger=GemLedger.load(GemLedgerTest.round(ledger.save(new CompoundTag())));
                var before=ledger.snapshot(p);
                assertEquals(treasure,ledger.lid(p,site,GemLedgerTest.round(data),null));
                assertFalse(ledger.lid(p,site,data,saved));
                assertEquals(before,ledger.snapshot(p));
                assertEquals(GemBudget.Decision.REPLAY,ledger.open(p,site,17,p.id(),0).decision);
            }
        }
    }
}
