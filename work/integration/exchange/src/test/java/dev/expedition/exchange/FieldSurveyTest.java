package dev.expedition.exchange;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FieldKits.*;
import static dev.expedition.exchange.FieldKits.Mode.*;
import static dev.expedition.exchange.FieldLens.*;

class FieldSurveyTest {
    static final Vec3 EYE=new Vec3(.5,.5,.5),FORWARD=new Vec3(0,0,1);
    static final Surface ORE=Surface.block(Set.of(MINE),"fixture:ore",true,false);
    static final FieldKits ALL=new FieldKits(EnumSet.allOf(Mode.class));
    static JsonObject config()throws Exception{
        return JsonParser.parseString(Files.readString(Path.of(System.getProperty("modulesDir"),"field_survey.json")))
            .getAsJsonObject().getAsJsonObject("resources").getAsJsonObject("kubejs/data/expedition/expedition_exchange/surveys.json");
    }
    @Test void deployedRulesMatchEveryApprovedPair()throws Exception{
        var kits=FieldKits.read(config());
        assertEquals(ALL,kits);
        for(var m:Mode.values())for(var head:m.heads){
            var worn=new Worn();
            worn.equip("helmet",head,true);
            assertTrue(kits.equipped(worn).isEmpty());
            worn.equip(m.slot,m.item,true);
            assertEquals(Set.of(m),kits.equipped(worn));
            assertTrue(FieldKits.EMPTY.equipped(worn).isEmpty());
        }
    }
    @Test void absentAndBrokenFilesDoNotEnableFallbackRules()throws Exception{
        var missing=Catalog.load(k->null,k->false,(name,error)->fail(name));
        assertEquals(FieldKits.EMPTY,missing.field());
        var data=config();
        var good=Catalog.load(k->k.equals("surveys")?data:null,k->false,(name,error)->fail(name));
        assertEquals(ALL,good.field());
        data.getAsJsonArray("surveys").get(3).getAsJsonObject().addProperty("slot","head");
        var bad=Catalog.load(k->k.equals("surveys")?data:null,k->false,(name,error)->assertEquals("surveys",name));
        assertEquals(List.of("surveys"),bad.invalid());
        assertEquals(FieldKits.EMPTY,bad.field());
        assertEquals(missing.catalog(),bad.catalog());
    }
    @Test void packCannotInventCheaperPairOrExpandTargets()throws Exception{
        var data=config();
        var rows=data.getAsJsonArray("surveys");
        rows.add(rows.get(0));
        assertThrows(IllegalArgumentException.class,()->FieldKits.read(data));
        rows.remove(4);
        var mine=rows.get(0).getAsJsonObject();
        mine.addProperty("targets","minecraft:chest");
        assertThrows(IllegalArgumentException.class,()->FieldKits.read(data));
        mine.remove("targets");
        mine.getAsJsonArray("heads").set(0,new JsonPrimitive("minecraft:iron_helmet"));
        assertThrows(IllegalArgumentException.class,()->FieldKits.read(data));
    }
    @Test void functionalGogglesCanCoexistWithHelmetButCosmeticsCannot(){
        var worn=new Worn();
        worn.equip("head","create:goggles",true);
        worn.equip("cosmetic",MINE.item,true);
        worn.equip("charm",MINE.item,false);
        worn.equip("charm",RUIN.item,true);
        worn.equip("head","silentgear:helmet",true);
        worn.equip("helmet","silentgear:helmet",false);
        assertTrue(ALL.equipped(worn).isEmpty());
        worn.equip("charm",MINE.item,true);
        worn.equip("helmet","silentgear:helmet",true);
        assertEquals(Set.of(MINE,RUIN),ALL.equipped(worn));
        assertEquals(Set.of(RUIN),new FieldKits(Set.of(RUIN)).equipped(worn));
    }
    @Test void surfacesRespectWaterAndTargetFamilies(){
        assertTrue(MINE.sees("other:copper_ore",true,false));
        assertFalse(MINE.sees("other:fake_ore",false,false));
        for(String id:List.of("minecraft:chest","minecraft:suspicious_gravel","immersiveengineering:crate","immersiveengineering:reinforced_crate")){
            assertFalse(DIVE.sees(id,false,false));
            assertTrue(DIVE.sees(id,false,true));
            assertFalse(RUIN.sees(id,false,true));
        }
        assertTrue(RUIN.sees("minecraft:tripwire",false,false));
        assertTrue(RUIN.sees("minecraft:sculk_sensor",false,false));
        for(String id:List.of("dimdoors:block_ag_dim_minecraft_cherry_door","dimdoors:dungeon_door",
                "expedition_bridge:echo_door","expedition_bridge:ember_door","minecraft:ladder"))
            assertTrue(PATH.sees(id,false,false));
        assertFalse(PATH.sees("minecraft:cherry_door",false,false));
        assertFalse(PATH.sees("other:echo_door",false,false));
    }
    @Test void noReadingBehindWallOrUnloadedBorder(){
        for(var obstacle:List.of(Surface.WALL,Surface.UNKNOWN)){
            var result=scan(EYE,FORWARD,pos->{
                assertTrue(pos.getZ()<=5);
                return pos.getZ()==5?obstacle:Surface.AIR;
            });
            assertNull(result.hit());
            assertEquals(obstacle==Surface.UNKNOWN,result.incomplete());
            assertEquals(13,result.rays());
        }
    }
    @Test void firstVisibleContactWinsAndCueIsOnNearSide(){
        var result=scan(EYE,FORWARD,p->p.getZ()==8||p.getZ()==12?ORE:Surface.AIR);
        assertEquals(1,result.rays());
        assertEquals(new BlockPos(0,0,8),result.hit().pos());
        assertEquals(8,result.hit().distance());
        assertEquals(7.5,cue(EYE,result.hit()).z,1e-6);
    }
    @Test void peripheralRaysRespectEachIndividualLineOfSight(){
        var pos=new BlockPos(1,0,25);
        var result=scan(EYE,FORWARD,p->p.equals(pos)?ORE:Surface.AIR);
        assertEquals(pos,result.hit().pos());
        assertTrue(result.rays()>1);
        assertNull(scan(EYE,FORWARD,p->p.getZ()==19?Surface.WALL:p.equals(pos)?ORE:Surface.AIR).hit());
    }
    @Test void polarAimAndEndpointsStayBounded(){
        assertNull(scan(EYE,Vec3.ZERO,p->fail()).hit());
        assertTrue(scan(EYE,new Vec3(Double.NaN,0,0),p->fail()).incomplete());
        for(int dy:List.of(-1,1)){
            var up=new Vec3(0,dy,0);
            assertEquals(32,scan(EYE,up,p->p.getY()==dy*32?ORE:Surface.AIR).hit().distance());
            assertNull(scan(EYE,up,p->p.getY()==dy*33?ORE:Surface.AIR).hit());
        }
        var count=new AtomicInteger();
        scan(EYE,new Vec3(-1,1,1),p->{count.incrementAndGet();return Surface.AIR;});
        assertTrue(count.get()>13 && count.get()<13*60);
    }
    @Test void eachOwnerGetsOneImmutableMarkAndChangingDimensionClearsOnlyTheirs(){
        var marks=new FieldMarks();
        var alice=UUID.randomUUID();var bob=UUID.randomUUID();
        var cursor=new BlockPos.MutableBlockPos(1,2,3);
        marks.remember(alice,"a",cursor,1);
        marks.remember(bob,"b",cursor,1);
        marks.remember(alice,"a",cursor.set(4,5,6),2);
        assertEquals(new BlockPos(4,5,6),marks.current(alice,"a",2).pos());
        assertNull(marks.current(alice,"b",3));
        assertNull(marks.current(alice,"a",4));
        assertEquals(new BlockPos(1,2,3),marks.current(bob,"b",5).pos());
        assertTrue(marks.clear(bob));
        assertTrue(marks.empty());
    }
    @Test void expiryHandlesServerClockWrapAndRestart(){
        var marks=new FieldMarks();
        var uid=UUID.randomUUID();
        int start=Integer.MAX_VALUE-50;
        marks.remember(uid,"a",BlockPos.ZERO,start);
        assertNotNull(marks.current(uid,"a",start+11999));
        assertNull(marks.current(uid,"a",start+12000));
        marks.remember(uid,"a",BlockPos.ZERO,50);
        marks.reset();
        assertNull(marks.current(uid,"a",51));
    }
    @Test void backtanksUseOnlyWholeStoredUnitsAndReportUnknownCapacity(){
        var air=FieldSupplies.Gauge.EMPTY.add(0,90).add(50.75f,100).add(110,100);
        assertEquals(3,air.tanks());
        assertEquals(150,air.stored());
        assertEquals(290,air.capacity());
        var partial=air.add(Float.NaN,100).add(-1,100).add(10,0).add(Float.POSITIVE_INFINITY,500);
        assertEquals(4,partial.uncertain());
        assertEquals(150,partial.stored());
        assertTrue(partial.text().contains("未计"));
        assertFalse(air.text().contains("秒"));
        assertFalse(air.text().contains("分钟"));
    }
    @Test void reserveQuotesCoverAllAnvilVisitsWithoutPromisingFreeMaintenance(){
        var rule=new Maintenance.Rule("fixture:part",25,100,3,2);
        var quote=FieldSupplies.Supplies.quote(rule,400,301,2,3);
        assertEquals(2,quote.bill().visits());
        assertEquals(4,quote.bill().units());
        assertEquals(1,quote.shortage());
        assertEquals(0,FieldSupplies.Supplies.quote(rule,400,301,2,5).shortage());
        assertNull(FieldSupplies.Supplies.quote(rule,400,301,40,5));
        assertNull(FieldSupplies.Supplies.quote(rule,400,0,0,5));
    }
    @Test void previewPrefersKeepingAWorkingSetAndWarnsBeforeBreakingIt(){
        var f=ArmorSets.Family.FARADAY;
        var full=new EnumMap<ArmorSets.Slot,ArmorSets.Piece>(ArmorSets.Slot.class);
        for(var slot:ArmorSets.Slot.values())full.put(slot,new ArmorSets.Piece(new ArmorSets.Part(f,slot),true));
        var outfit=new ArmorSets.Outfit(full);
        var cloth=new FieldPack.Spare(PATH.heads.get(0),0,null);
        var steel=new FieldPack.Spare(RUIN.heads.get(0),1,null);
        var cage=new FieldPack.Spare(PATH.heads.get(1),35,full.get(ArmorSets.Slot.HEAD));
        var goggles=new FieldPack.Spare(MINE.heads.get(0),40,null);
        var bag=List.of(cloth,steel,cage,goggles);
        assertEquals(cage,FieldPack.prefer(PATH,outfit,bag,false).spare());
        assertTrue(FieldPack.prefer(RUIN,outfit,bag,false).loss().contains("失去法拉第整套低压防护"));
        assertNull(FieldPack.prefer(RUIN,outfit,bag,true));
        assertEquals("",FieldPack.prefer(MINE,outfit,bag,true).loss());
        assertEquals("副手",goggles.place());
        assertEquals("快捷栏1",cloth.place());
        assertEquals("背包3行9列",cage.place());
        assertEquals(4,outfit.worn().size());
    }
    @Test void bearingIsRelativeToMinecraftYawAndSeparatesElevation(){
        var zero=BlockPos.ZERO;
        assertEquals("↑",FieldMarks.bearing(zero,0,zero.south()).arrow());
        assertEquals("→",FieldMarks.bearing(zero,0,zero.west()).arrow());
        assertEquals("←",FieldMarks.bearing(zero,450,zero.south()).arrow());
        assertEquals("↓",FieldMarks.bearing(zero,-90,zero.west()).arrow());
        assertEquals(5,FieldMarks.bearing(zero,0,new BlockPos(3,-12,4)).horizontal());
        assertEquals("同一列 · 下方 12 格",FieldMarks.bearing(zero,0,zero.below(12)).text());
        assertEquals("已到标记处",FieldMarks.bearing(zero,0,zero).text());
    }
}
