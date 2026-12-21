package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.content.wda.SideRewards.*;
import dev.expedition.bridge.content.wda.ExteriorLedger.Mode;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static dev.expedition.bridge.content.wda.BuildingDiscoveryTest.*;
import static dev.expedition.bridge.content.wda.SideRewards.Stage.*;
import static org.junit.jupiter.api.Assertions.*;

class SideRewardsTest {
    static final String BRUSH="minecraft:archaeology/desert_pyramid";
    static final String GIFT="immersiveengineering:gameplay/hero_of_the_village/engineer";
    static final String GOBLIN="apotheosis:entity/treasure_goblin";
    private final BuildingDiscovery d=run();
    private final UUID token=UUID.randomUUID();
    private final List<Line> diamond=List.of(new Line("minecraft:diamond",1,360,false));
    private final Sample chosen=new Sample(BRUSH,SELECTED,diamond,0,21931,token);
    private final Sample dropped=new Sample(BRUSH,SPAWNED,diamond,1,0,null);
    @Test void readAllVanillaPricesAndKeepModScopesSeparate(){
        assertEquals(432,SideRewards.base("minecraft:archaeology/ocean_ruin_warm","minecraft:sniffer_egg"));
        assertEquals(108,SideRewards.base(BRUSH,"minecraft:archer_pottery_sherd"));
        assertEquals(288,SideRewards.base("minecraft:archaeology/trail_ruins_rare","minecraft:music_disc_relic"));
        assertEquals(180,SideRewards.base(GIFT,"immersiveengineering:stick_steel"));
        assertEquals(0,SideRewards.base(GOBLIN,"minecraft:sniffer_egg"));
        assertTrue(SideRewards.accepts(d,GOBLIN,false));assertTrue(SideRewards.accepts(d,GIFT,false));
        assertFalse(SideRewards.accepts(d,HOUSE,false));assertFalse(SideRewards.accepts(d,GIFT,true));
        assertFalse(SideRewards.accepts(d,BRUSH,false));
        var limited=new BuildingDiscovery(OVER,Mode.SETTLE,"desert");
        assertTrue(SideRewards.accepts(limited,BRUSH,true));assertFalse(SideRewards.accepts(limited,GIFT,false));
        assertFalse(SideRewards.accepts(new BuildingDiscovery("minecraft:the_end",Mode.SURVEY),BRUSH,true));
    }
    @Test void partialBrushingKeepsLinkOnDiskAndExportsNoSecrets(){
        assertEquals(1,d.rewards.append(d,chosen));
        var resumed=BuildingDiscovery.restore(d.checkpoint());assertTrue(resumed.paused());
        resumed.resume();var rewards=resumed.rewards;
        assertNull(rewards.selected(0,21931,token));assertNull(rewards.selected(1,21932,token));
        assertNull(rewards.selected(1,21931,UUID.randomUUID()));
        assertEquals(chosen,rewards.selected(1,21931,token));
        assertEquals(2,rewards.append(resumed,dropped));
        var last=BuildingDiscovery.restore(resumed.checkpoint());
        assertNull(last.rewards.selected(1,21931,token));
        assertThrows(IllegalArgumentException.class,()->last.rewards.append(last,dropped));
        var text=last.rewards.report().toString();
        assertFalse(text.contains(token.toString()));assertFalse(text.contains("21931"));
        assertEquals(0,count(last,"registered"));assertEquals(0,count(last,"sites"));
    }
    @Test void rejectedSpawnDoesNotBecomePaymentAndMixedRewardsRetainUnknown(){
        d.rewards.append(d,chosen);
        d.rewards.append(d,new Sample(BRUSH,REJECTED,diamond,1,0,null));
        d.rewards.append(d,new Sample(GOBLIN,GENERATED,List.of(new Line("test:unvalued",3,0,false),
                new Line("apotheosis:gem",2,360,true)),0,0,null));
        var samples=d.rewards.report().getAsJsonArray("samples");
        assertEquals("REJECTED",samples.get(1).getAsJsonObject().get("stage").getAsString());
        var row=samples.get(2).getAsJsonObject();
        assertEquals(3,row.get("unknown").getAsInt());assertEquals(720,row.get("known36").getAsInt());
        assertFalse(row.getAsJsonArray("items").get(0).getAsJsonObject().has("unit36"));
        assertEquals(d.rewards.report(),BuildingDiscovery.restore(d.checkpoint()).rewards.report());
    }
    @Test void rejectCrossTableReplayImpossibleQuantitiesAndTamperedCheckpoint(){
        assertThrows(IllegalArgumentException.class,()->d.rewards.append(d,dropped));
        d.rewards.append(d,chosen);d.rewards.append(d,dropped);
        assertThrows(IllegalArgumentException.class,()->new Line("x:y",-1,0,false));
        assertThrows(IllegalArgumentException.class,()->d.rewards.append(d,new Sample(BRUSH,SELECTED,
                List.of(new Line("minecraft:diamond",1,1,false)),0,1,UUID.randomUUID())));
        for(String fault:List.of("Parent","Stage","Nonce","Root","Extra")){
            var n=d.checkpoint();var rows=n.getCompound("SideRewards").getList("Samples",10);
            switch(fault){
                case "Parent"->rows.getCompound(1).putInt("Parent",2);
                case "Stage"->rows.getCompound(0).putString("Stage","GENERATED");
                case "Nonce"->rows.getCompound(0).remove("Nonce");
                case "Root"->rows.getCompound(1).putString("Root","minecraft:archaeology/ocean_ruin_warm");
                case "Extra"->rows.getCompound(0).putInt("Coordinate",13);
            }
            assertThrows(IllegalArgumentException.class,()->BuildingDiscovery.restore(n));
        }
    }
    @Test void onlyTheNormalPackageUsesTheStarterRates(){
        var key="silentgear:starter_blueprints";var id="silentgear:pickaxe_blueprint";
        assertTrue(SideRewards.accepts(d,key,false));
        assertEquals(140,SideRewards.base(key,id));
        assertFalse(SideRewards.accepts(d,"silentgear:test",false));
        assertFalse(SideRewards.accepts(d,"silentgear:random_gear/boots",false));
        assertEquals(0,SideRewards.base(GIFT,id));
    }
    @Test void boundedSamplesAndStacksNeverEvictHistory(){
        var one=new Sample(GIFT,GENERATED,List.of(),0,0,null);
        for(int i=1;i<=256;i++)assertEquals(i,d.rewards.append(d,one));
        assertEquals(0,d.rewards.append(d,one));
        assertEquals(1,BuildingDiscovery.restore(d.checkpoint()).rewards.report().get("skipped").getAsInt());
        var other=run();
        var many=new Sample(GOBLIN,GENERATED,Collections.nCopies(64,new Line("test:drop",1,0,false)),0,0,null);
        for(int i=1;i<=32;i++)assertEquals(i,other.rewards.append(other,many));
        assertEquals(0,other.rewards.append(other,many));
        var old=run().checkpoint();assertFalse(old.contains("SideRewards"));
        assertEquals(old,BuildingDiscovery.restore(old).checkpoint());
    }
}
