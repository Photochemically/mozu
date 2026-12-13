package dev.expedition.bridge.domain;

import com.google.gson.JsonParser;
import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.content.ExclusivePools;
import dev.expedition.bridge.domain.NaturalEntryPlan.Type;
import dev.expedition.bridge.storage.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static dev.expedition.bridge.domain.NaturalEntryPlan.Type.*;
import static org.junit.jupiter.api.Assertions.*;

class ExclusiveDoorTest {
    private static final Path DIR=Path.of("src/main/resources/data/expedition_bridge/expedition_dungeons");
    private static final PortalRecord.Site nether=new PortalRecord.Site(SourceDimensions.NETHER,-100,55,15);
    private static final PortalRecord.Site end=new PortalRecord.Site(SourceDimensions.END,1218,62,17);

    private static PortalRecord gate(Type type,int tier,PortalRecord.Site site,long seed) {
        return new PortalRecord(new UUID(tier,seed),type,tier,site,seed);
    }
    @Test void firstSlotPreservesPositionsAndUsesOnlyTheRightBlock() {
        for(var dimension:List.of(SourceDimensions.OVERWORLD,SourceDimensions.NETHER,SourceDimensions.END)) {
            var expected=switch(dimension){case SourceDimensions.NETHER->EMBER;case SourceDimensions.END->ECHO;default->CHERRY;};
            var plan=new NaturalEntryPlan(13,new NaturalEntryPlan.Policy(12,1,2,48,List.of(1,0,0,0,0,0,0)),dimension);
            var stock=new NaturalEntryPlan(13,NaturalEntryPlan.Policy.defaults(),dimension);
            for(int i=-32;i<=32;i++)for(var c:plan.region(i,2)){
                var original=stock.region(i,2).get(c.slot());
                assertEquals(original.id(),c.id());assertEquals(original.x(),c.x());assertEquals(original.z(),c.z());
                assertEquals(original.contentSeed(),c.contentSeed());assertEquals(expected,c.type());
                assertEquals(expected.name(),c.door().name());
            }
        }
    }
    @Test void cannotCrossWireExclusiveSourcesOrConfuseSameTier() {
        assertThrows(IllegalArgumentException.class,()->gate(EMBER,3,end,11));
        assertThrows(IllegalArgumentException.class,()->gate(ECHO,4,nether,11));
        assertThrows(IllegalArgumentException.class,()->gate(EMBER,5,nether,11));
        assertThrows(IllegalArgumentException.class,()->gate(ECHO,3,end,11));
        for(var gate:List.of(gate(EMBER,4,nether,12),gate(ECHO,4,end,12),gate(WARPED,4,end,12)))
            for(var type:List.of(EMBER,ECHO,WARPED))
                assertEquals(gate.door()==type,EntranceWritePolicy.allows(gate,gate.entrance(),"minecraft:air",type.block));
    }
    @Test void legacySaveUpgradesOnlyWithFirstExclusiveDoorAndKeepsAttemptJournal() {
        var old=new ExpeditionSavedData();
        var legacy=gate(WARPED,4,nether,94);old.add(legacy);
        old.initializeNaturalPolicy(SourceDimensions.NETHER,
                new NaturalEntryPlan.Policy(12,1,2,48,DimensionDoorProfile.NETHER.weights()));
        var consumed=UUID.randomUUID();old.recordNaturalAttempt(consumed);
        var v7=old.save(new CompoundTag());assertEquals(7,v7.getInt("Schema"));
        assertFalse(v7.getList("Portals",Tag.TAG_COMPOUND).getCompound(0).contains("DoorType"));
        var next=ExpeditionSavedData.load(v7);
        var echo=gate(ECHO,4,end,97);next.add(echo);
        var v8=next.save(new CompoundTag());assertEquals(8,v8.getInt("Schema"));
        var loaded=ExpeditionSavedData.load(v8);
        assertEquals(WARPED,loaded.get(legacy.id()).door());assertEquals(ECHO,loaded.get(echo.id()).door());
        assertNull(loaded.get(echo.id()).destination());assertNull(loaded.get(echo.id()).selection());
        assertTrue(loaded.naturalAttempted(consumed));
        assertEquals(v8,loaded.save(new CompoundTag()));
    }
    @Test void damagedIdentityFailsClosed() {
        var data=new ExpeditionSavedData();data.add(gate(EMBER,3,nether,10));
        var saved=data.save(new CompoundTag());
        for(String bad:List.of("ECHO","GOLD","UNKNOWN","")) {
            var corrupt=saved.copy();var row=corrupt.getList("Portals",Tag.TAG_COMPOUND).getCompound(0);
            if(bad.isEmpty())row.remove("DoorType");else row.putString("DoorType",bad);
            assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(corrupt));
        }
        saved.putInt("Schema",7);
        assertThrows(IllegalArgumentException.class,()->ExpeditionSavedData.load(saved));
    }
    @Test void formalPoolIsDisabledButBothSeededThemeSelectionsRoundTrip() throws Exception {
        var settings=JsonParser.parseString(Files.readString(DIR.resolve("settings.json"))).getAsJsonObject();
        assertFalse(settings.get("enabled").getAsBoolean());
        var themes=ExclusivePools.read(settings);
        var entries=new ArrayList<DungeonSpec>();
        try(var files=Files.list(DIR)){
            for(var path:files.toList()) {
                var name=path.getFileName().toString();
                if(!name.endsWith(".json")||name.equals("settings.json")||name.equals("mechanics.json"))continue;
                entries.add(DungeonSpecJson.read("expedition_bridge:"+name.substring(0,name.length()-5),
                        JsonParser.parseString(Files.readString(path)).getAsJsonObject()));
            }
        }
        var catalog=new DungeonCatalog(true,entries,List.of(15,25,30,20,10),InstanceRespawnRoster.defaults(),themes);
        assertTrue(catalog.hasExclusivePools());
        for(var type:List.of(EMBER,ECHO)){
            var seen=new HashSet<String>();var tiers=new HashSet<Integer>();
            for(long seed=0;seed<300;seed++){
                int tier=type.naturalTier(seed);
                var p=gate(type,tier,type==EMBER?nether:end,seed);
                var choice=catalog.select(p);
                assertEquals(tier,choice.tier());assertEquals(choice,catalog.select(p));
                assertTrue(themes.get(type).contains(choice.content().id()));
                seen.add(choice.content().id());tiers.add(tier);
                if(seed<4){
                    p.selectContent(choice);
                    var restored=PortalNbt.read(PortalNbt.write(p));
                    assertEquals(type,restored.door());assertEquals(choice,restored.selection());
                }
            }
            assertEquals(Set.copyOf(themes.get(type)),seen);
            assertEquals(type==EMBER?Set.of(3,4):Set.of(4,5),tiers);
        }
        var regular=gate(WARPED,4,nether,42);
        assertEquals(catalog.select(regular.kind(),4,42),catalog.select(regular));
        assertThrows(IllegalStateException.class,()->DungeonCatalog.disabled().select(gate(EMBER,3,nether,4)));
    }
    @Test void rejectMissingDuplicateAndUnknownThemeEntries() {
        var partial=JsonParser.parseString("{\"exclusive_pools\":{\"ember\":[]}}").getAsJsonObject();
        assertThrows(IllegalArgumentException.class,()->ExclusivePools.read(partial));
        for(var ids:List.of(List.<String>of(),List.of("a","a"),List.of("missing")))
            assertThrows(IllegalArgumentException.class,()->new DungeonCatalog(false,List.of(),List.of(),
                    InstanceRespawnRoster.defaults(),Map.of(EMBER,ids)));
    }
}
