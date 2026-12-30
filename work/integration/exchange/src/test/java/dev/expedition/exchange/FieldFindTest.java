package dev.expedition.exchange;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FieldLens.*;
import static dev.expedition.exchange.FieldFind.*;

class FieldFindTest {
    static final Vec3 EYE=new Vec3(.5,.5,.5),LOOK=new Vec3(0,0,1);
    static final Surface ORE=Surface.block(Set.of(MINE.mode),"fixture:ore",true,false);
    static JsonObject config()throws Exception{
        var file=Path.of(System.getProperty("modulesDir"),"field_finds.json");
        var root=new JsonObject();
        var rows=new JsonArray();
        for(var entry:JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonArray("finds")){
            var group=entry.getAsJsonObject();
            var mode=group.get("mode").getAsString();
            for(var s:group.getAsJsonArray("sources")){
                var raw=s.getAsJsonObject().deepCopy();
                raw.addProperty("mode",mode);
                raw.addProperty("item","kubejs:expedition_powder_"+mode);
                rows.add(raw);
            }
        }
        root.addProperty("schema",1);root.add("finds",rows);
        return root;
    }
    static Catalog.Load load(JsonElement file){
        return Catalog.load(k->k.equals("finds")?file:null,k->false,(n,e)->assertEquals("finds",n));
    }
    @Test void noFoodOrAccessoryDependency()throws Exception{
        var on=load(config());
        assertTrue(on.finds());
        assertFalse(on.rations());
        assertEquals(FieldKits.EMPTY,on.field());
        assertTrue(on.invalid().isEmpty());
        assertFalse(load(null).finds());
        assertTrue(load(null).invalid().isEmpty());
        assertNull(of("kubejs:expedition_ration_ruin"));
        var ids=new HashSet<String>();
        for(var f:values()){
            assertSame(f,of(f.item));
            for(var s:f.sources)for(boolean mill:new boolean[]{true,false})assertTrue(ids.add(f.recipe(s,mill)));
        }
        assertEquals(24,ids.size());
    }
    @Test void invalidOrPartialLedgerNeverEnablesUse()throws Exception{
        for(var change:List.of("extra","duplicate","gone","item","count","mode","input","fraction")){
            var file=config();
            var a=file.getAsJsonArray("finds");
            var r=a.get(0).getAsJsonObject();
            switch(change){
                case "extra" -> r.addProperty("hidden",true);
                case "duplicate" -> a.set(1,r.deepCopy());
                case "gone" -> a.remove(0);
                case "count" -> r.addProperty("count",2);
                case "fraction" -> r.addProperty("count",1.5);
                case "mode" -> r.addProperty("mode","dive");
                case "item" -> r.addProperty("item",PATH.item);
                case "input" -> r.addProperty("input","minecraft:nether_star");
            }
            var loaded=load(file);
            assertFalse(loaded.finds(),change);
            assertEquals(List.of("finds"),loaded.invalid(),change);
        }
    }
    @Test void independentRoutesNeverDoubleCountStock(){
        for(var f:values())for(var s:f.sources){
            assertEquals(0,new Supply(s,17,false,0).possible());
            assertEquals(17*s.count(),new Supply(s,17,true,0).possible());
            assertEquals(17*s.count(),new Supply(s,17,false,1600).possible());
            assertEquals(17*s.count(),new Supply(s,17,true,3200).possible());
            assertThrows(IllegalArgumentException.class,()->new Supply(s,2369,true,1600));
        }
    }
    @Test void individualTargetsDoNotExpandFreeSurvey(){
        assertTrue(MINE.sees("fixture:zinc",true,false));
        assertTrue(MINE.sees("minecraft:amethyst_cluster",false,false));
        assertFalse(MINE.mode.sees("minecraft:amethyst_cluster",false,false));
        assertTrue(DIVE.sees("immersiveengineering:crate",false,true));
        assertFalse(DIVE.sees("minecraft:chest",false,false));
        assertFalse(RUIN.sees("minecraft:chest",false,false));
        assertTrue(RUIN.sees("minecraft:suspicious_sand",false,false));
        assertTrue(RUIN.sees("minecraft:tripwire",false,true));
        assertTrue(PATH.sees("minecraft:powered_rail",false,false));
        assertTrue(PATH.sees("dimdoors:dungeon_door",false,false));
        assertFalse(PATH.mode.sees("minecraft:rail",false,false));
        for(var f:values())assertFalse(f.sees("fixture:trapped_chest",false,true));
    }
    @Test void boundedEvenOnMissAndNeverSpendOnInvalidOrEmpty(){
        var calls=new AtomicInteger();
        var miss=sweep(EYE,new Vec3(-1,1,1),p->{calls.incrementAndGet();return Surface.AIR;},true);
        assertEquals(49,miss.rays());
        assertTrue(calls.get()<=49*60);
        assertFalse(miss.spend(false));
        assertFalse(sweep(EYE,Vec3.ZERO,p->fail(),true).spend(false));
        assertFalse(sweep(EYE,new Vec3(0,0,Double.NaN),p->fail(),false).spend(false));
    }
    @Test void wallsAndUnloadedCellsStopEveryRay(){
        for(var stop:List.of(Surface.WALL,Surface.UNKNOWN)){
            var result=sweep(EYE,LOOK,p->{
                assertTrue(p.getZ()<=6);
                return p.getZ()==6?stop:Surface.AIR;
            },true);
            assertEquals(stop==Surface.UNKNOWN,result.incomplete());
            assertFalse(result.spend(false));
        }
    }
    @Test void noDoubleChargeEvenWhenManyRaysSeeOneCell(){
        var first=new BlockPos(0,0,2);
        var seen=sweep(EYE,LOOK,p->p.equals(first)?ORE:Surface.AIR,true);
        assertEquals(49,seen.rays());
        assertEquals(1,seen.hits().size());
        assertEquals(first,seen.hits().get(0).pos());
        assertTrue(seen.spend(false));
        assertFalse(seen.spend(true));
        assertThrows(UnsupportedOperationException.class,()->seen.hits().clear());
    }
    @Test void centreFirstThenDistinctCellsAndHardLimit(){
        for(boolean kit:new boolean[]{false,true}){
            var hits=sweep(EYE,LOOK,p->p.getZ()==16?ORE:Surface.AIR,kit).hits();
            assertEquals(kit?5:3,hits.size());
            assertEquals(new BlockPos(0,0,16),hits.get(0).pos());
            assertEquals(hits.size(),hits.stream().map(Hit::pos).distinct().count());
            for(var hit:hits)assertTrue(cue(EYE,hit).z<16);
        }
    }
    @Test void rightSetExtendsRangeEvenVertically(){
        for(boolean kit:new boolean[]{false,true}){
            int max=kit?32:18;
            assertTrue(sweep(EYE,new Vec3(0,-1,0),p->p.getY()==-max?ORE:Surface.AIR,kit).spend(false));
            assertFalse(sweep(EYE,LOOK,p->p.getZ()==max+1?ORE:Surface.AIR,kit).spend(false));
        }
        var off=new BlockPos(2,0,12);
        Lookup world=p->p.equals(off)?ORE:Surface.AIR;
        assertNull(scan(EYE,LOOK,world).hit());
        assertTrue(sweep(EYE,LOOK,world,false).spend(false));
        assertTrue(sweep(EYE,LOOK,world,true).spend(false));
    }
    @Test void textDirectionsRemainMeaningfulWithParticlesOff(){
        var right=new Hit(new BlockPos(-1,0,12),MINE.mode,"test",LOOK,12);
        assertEquals("右",bearing(EYE,LOOK,0,right));
        assertEquals("左",bearing(EYE,new Vec3(0,0,-1),180,right));
        assertEquals("上",bearing(EYE,new Vec3(0,-1,0),0,right));
        assertEquals("下",bearing(EYE,new Vec3(0,1,0),0,right));
    }
}
