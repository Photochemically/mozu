package dev.expedition.exchange;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.LimboSurvey.*;
import static dev.expedition.exchange.LimboEncounterTest.*;

class LimboSurveyTest {
    static Input input(float yaw,boolean crouch,boolean light){
        return new Input(0,64,0,yaw,0,true,crouch,light,!light);
    }
    static final Input north=input(180,false,false),south=input(0,false,false),
        crouch=input(0,true,false),lamp=input(0,false,true);
    static Observation focus(Kind k){return new Observation(k,south);}
    static Outcome hold(Observation o,Input s,int n){
        for(int i=1;i<n;i++)assertEquals(Outcome.ACTIVE,o.step(s));
        return o.step(s);
    }
    @Test void negativeChunkEdgesAndGuidanceCoverAllKinds(){
        assertEquals(new Cell(-1,-2),Cell.at(-32,-33));
        assertEquals(new Cell(-1,0),Cell.at(-1,31));
        for(long seed:new long[]{Long.MIN_VALUE,-1,0,7,Long.MAX_VALUE})
            for(int x=-17;x<=17;x++)for(int z=-12;z<=12;z++){
                Cell here=new Cell(x,z),left=new Cell(x-1,z),right=new Cell(x+1,z);
                assertEquals(3,Set.of(here.kind(seed),left.kind(seed),right.kind(seed)).size());
                assertEquals("",here.bearings(seed,ALL));
                assertEquals(left.kind(seed).name+" 向西 X "+((x-1)*32)+"～"+(x*32-1),here.bearings(seed,right.kind(seed).bit));
            }
    }
    @Test void readingRequiresContinuousHoldAndDoesNotRepeat(){
        var reading=new Reading();
        for(int i=0;i<7;i++)assertFalse(reading.ready(true));
        assertFalse(reading.ready(false));
        for(int i=1;i<=100;i++)assertEquals(i==8,reading.ready(true));
    }
    @Test void mothRejectsInterruptedLightAndFullHand(){
        var o=focus(Kind.MOTH);
        hold(o,lamp,5);o.step(south);hold(o,lamp,5);
        assertEquals(0,o.phase());
        o.step(lamp);assertEquals(1,o.phase());
        hold(o,new Input(0,64,0,0,0,true,false,false,false),5);
        assertEquals(Outcome.FOUND,hold(o,south,4));
        assertEquals(Outcome.FOUND,o.step(lamp));
    }
    @Test void hartNeedsThreeDistinctResponsesAndGround(){
        var o=focus(Kind.HART);
        hold(o,new Input(0,64,0,0,0,false,true,false,true),8);
        assertEquals(0,o.phase());
        hold(o,crouch,12);assertFalse(o.low());assertEquals(1,o.phase());
        hold(o,south,4);assertTrue(o.low());
        assertEquals(Outcome.FOUND,hold(o,crouch,4));
    }
    @Test void guestRequiresReturningGazeAndHandlesYawWrapping(){
        var o=new Observation(Kind.GUEST,input(358,false,false));
        hold(o,north,6);assertEquals(1,o.phase());
        hold(o,north,15);
        assertEquals(Outcome.FOUND,hold(o,south,4));
        o=focus(Kind.GUEST);
        assertEquals(Outcome.CAUGHT,hold(o,north,22));
        assertEquals(Outcome.CAUGHT,o.step(south));
    }
    @Test void guestRejectsStaringAtTheSkyDespiteCorrectHeading(){
        var o=focus(Kind.GUEST);
        hold(o,north,6);
        assertEquals(Outcome.ACTIVE,hold(o,new Input(0,64,0,0,-90,true,false,false,true),8));
        assertEquals(8,o.closing());
        assertEquals(Outcome.FOUND,hold(o,south,4));
    }
    @Test void noPartialCompletionAfterDistanceOrExpiry(){
        var o=focus(Kind.HART);
        assertEquals(Outcome.ACTIVE,o.step(new Input(6,64,0,0,0,true,true,false,true)));
        assertEquals(Outcome.OUTSIDE,o.step(new Input(6,64.01,0,0,0,true,true,false,true)));
        assertEquals(Outcome.EXPIRED,hold(focus(Kind.MOTH),south,DEADLINE));
        o=focus(Kind.MOTH);hold(o,south,50);hold(o,lamp,6);
        assertEquals(Outcome.FOUND,hold(o,south,4));
    }
    @Test void relicsSurviveReloadAndNeverTouchBossOrOtherReaders()throws Exception{
        var a=new CompoundTag();var b=new CompoundTag();
        a.putLong(LimboRecord.KEY,-1);
        for(Kind k:Kind.values()){
            assertFalse(imprint(a));
            assertTrue(record(a,k));assertFalse(record(a,k));
            assertTrue(k.found(read(a)));assertFalse(k.found(read(b)));
        }
        assertTrue(imprint(a));assertFalse(imprint(a));
        var bytes=new ByteArrayOutputStream();NbtIo.writeCompressed(a,bytes);
        var saved=NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()));
        assertEquals(15,read(saved));assertTrue(complete(read(saved)));
        assertEquals(LimboRecord.State.WON,LimboRecord.state(saved,0));
        assertEquals(0,read(b));
    }
    @Test void malformedFolioCannotUnlockAnything(){
        var t=new CompoundTag();
        t.putString(KEY,"7");assertEquals(-1,read(t));
        for(int invalid:new int[]{-1,8,9,14,16,255,Integer.MAX_VALUE}){
            t.putInt(KEY,invalid);
            assertFalse(complete(read(t)));assertFalse(record(t,Kind.HART));
            assertFalse(imprint(t));assertEquals(invalid,t.getInt(KEY));
            for(var k:Kind.values())assertFalse(k.found(read(t)));
        }
        assertEquals(-1,read(null));assertFalse(imprint(null));
    }
    @Test void bookSeparateFromPrizeFullBagCanRetryNoDuplicate(){
        var t=new CompoundTag();var bag=new ClaimsTest.Bag(-1);
        java.util.function.Predicate<String> earned=k->complete(read(t));
        assertEquals(Claims.Status.LOCKED,Claims.deliver(t,BOOK,"gear",earned,bag));
        t.putInt(KEY,ALL);
        assertEquals(Claims.Status.FULL,Claims.deliver(t,BOOK,"gear",earned,bag));
        bag.values[0]=0;
        assertEquals(Claims.Status.PAID,Claims.deliver(t,BOOK,"gear",earned,bag));
        assertEquals(Claims.Status.CLAIMED,Claims.deliver(t,BOOK,"gear",earned,bag));
        assertEquals(1,bag.values[0]);assertEquals(LimboRecord.State.OPEN,LimboRecord.state(t,0));
    }
    @Test void oldDataKeepsOldEventButUnknownProfilesAndFreePrizesAreRejected()throws Exception{
        var data=CatalogTest.read("limbo_trial","limbo");
        assertTrue(LimboRecord.enabled(data));
        data.addProperty("drift","unknown");
        assertThrows(IllegalArgumentException.class,()->LimboRecord.enabled(data));
        data.addProperty("schema",5);
        assertThrows(IllegalArgumentException.class,()->LimboRecord.enabled(data));
        data.remove("drift");assertTrue(LimboRecord.enabled(data));
        data.addProperty("schema",6);
        assertThrows(IllegalArgumentException.class,()->LimboRecord.enabled(data));
        data.addProperty("schema",5);
        data.addProperty("sites","unknown");
        assertThrows(IllegalArgumentException.class,()->LimboRecord.enabled(data));
        data.addProperty("schema",4);
        assertThrows(IllegalArgumentException.class,()->LimboRecord.enabled(data));
        data.remove("sites");assertTrue(LimboRecord.enabled(data));
        data.addProperty("schema",5);
        assertThrows(IllegalArgumentException.class,()->LimboRecord.enabled(data));
        data.addProperty("schema",4);
        data.addProperty("shore","unknown");
        assertThrows(IllegalArgumentException.class,()->LimboRecord.enabled(data));
        data.remove("shore");assertThrows(IllegalArgumentException.class,()->LimboRecord.enabled(data));
        data.addProperty("schema",3);assertTrue(LimboRecord.enabled(data));
        data.addProperty("ecology","new");
        assertThrows(IllegalArgumentException.class,()->LimboRecord.enabled(data));
        data.addProperty("ecology","folio");data.addProperty("hazards","wrong");
        assertThrows(IllegalArgumentException.class,()->LimboRecord.enabled(data));
        data.add("hazards",com.google.gson.JsonParser.parseString("[\"tide\"]"));
        assertThrows(IllegalArgumentException.class,()->LimboRecord.enabled(data));
        data.remove("hazards");
        assertThrows(IllegalArgumentException.class,()->LimboRecord.enabled(data));
        data.addProperty("schema",2);assertTrue(LimboRecord.enabled(data));
        data.remove("ecology");
        assertThrows(IllegalArgumentException.class,()->LimboRecord.enabled(data));
        data.addProperty("schema",1);assertTrue(LimboRecord.enabled(data));
        data.getAsJsonObject("mechanisms").addProperty("count",99);
        assertThrows(IllegalArgumentException.class,()->LimboRecord.enabled(data));
    }
    @Test void needleUsesMinecraftAxesNotTeleports(){
        assertEquals("北方约 10 格",heading(0,-10));assertEquals("东方约 7 格",heading(7,0));
        assertEquals("西南方约 5 格",heading(-3,4));assertEquals("就在脚下附近",heading(0,0));
    }
    private static LimboEncounter pair(boolean reverse,int marks){
        var f=new LimboEncounter(new Random(5),reverse);
        f.join(A,pose(0,0,false));f.join(B,pose(982,0,false));f.attune(A,marks);
        for(int i=0;i<LimboEncounter.LOBBY;i++)
            f.step(Map.of(A,pose(0,0,false),B,pose(982,0,false)));
        return f;
    }
    @Test void reverseOnlyChangesRecallOrderAndRejectsFirstError(){
        var f=pair(true,0);
        var steps=new ArrayList<LimboEncounter.Rule>();
        for(int i=1;i<=6;i++){
            var cue=f.cue();
            if(i<=3)steps.add(cue.rule());
            else{
                assertEquals(7-i,f.source(cue));assertEquals(steps.get(6-i),cue.rule());
            }
            var result=page(f,6,4);
            if(i==1)assertEquals(LimboEncounter.Result.LOST,result.get(B));
            if(i==6)assertEquals(LimboEncounter.Result.WON,result.get(A));
        }
        assertTrue(f.empty());
    }
    @Test void bellForgivesExactlyOneNearMissAndIsPersonal(){
        var f=pair(true,Kind.HART.bit);
        assertTrue(f.grace(A));assertFalse(f.grace(B));
        var p=page(f,5,5);
        assertEquals(LimboEncounter.Result.PASSED,p.get(A));
        assertEquals(LimboEncounter.Result.LOST,p.get(B));
        assertFalse(f.grace(A));
        f.attune(A,ALL);
        assertEquals(LimboEncounter.Result.LOST,page(f,5,0).get(A));
        assertEquals(LimboEncounter.Result.LOST,page(pair(true,ALL),4,8).get(A));
    }
    @Test void lanternWaitsForUnannotatedPageAndDoesNotLeak(){
        var f=pair(false,Kind.MOTH.bit);
        page(f,8,8);page(f,8,4);page(f,4,8);
        assertTrue(f.annotated(A,f.cue()));assertTrue(f.annotated(B,f.cue()));
        page(f,8,8);
        for(int i=0;i<8;i++)assertTrue(f.annotated(A,f.cue()));
        assertFalse(f.annotated(B,f.cue()));
        page(f,8,8);
        assertFalse(f.annotated(A,f.cue()));
    }
}
