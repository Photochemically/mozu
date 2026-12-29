package dev.expedition.exchange;

import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.LimboEncounter.*;
import static dev.expedition.exchange.LimboRecord.*;
import static dev.expedition.exchange.ForgeGuide.Pick.*;

class LimboEncounterTest {
    @Test void departureMentionsOnlyNewMonolithTeleports(){
        assertEquals("离开校对范围，本次挑战结束。",departure(3,3));
        for(int[] counts:new int[][]{{-1,-1},{-1,1},{1,-1},{2,1},{0,0}})
            assertFalse(departure(counts[0],counts[1]).contains("巨碑怪"));
        assertTrue(departure(0,1).contains("巨碑怪"));
        assertTrue(departure(7,9).contains("本场"));
    }
    @Test void claimFeedbackDistinguishesAlreadyPaidFromIneligibleOrUnfinished(){
        for(State record:State.values())for(boolean eligible:new boolean[]{true,false})
            for(boolean ready:new boolean[]{true,false}){
                var error=claimProblem(record,eligible,ready);
                assertEquals(record==State.WON && eligible && ready,error==null);
                if(record==State.CLAIMED)assertTrue(error.contains("已领取"));
                if(record==State.INVALID)assertTrue(error.contains("异常"));
            }
        assertTrue(claimProblem(State.WON,true,false).contains("关闭容器"));
        assertTrue(claimProblem(State.WON,false,true).contains("生存"));
        assertTrue(claimProblem(State.OPEN,true,true).contains("先完成"));
    }
    static final UUID A=new UUID(0,1), B=new UUID(0,2);
    static Pose pose(double x,float pitch,boolean sneak){
        return new Pose(x,64,0,pitch,sneak,true,false);
    }
    static Pose comply(Rule rule,double x){
        return switch(rule){
            case WATCH -> pose(x,-60,false);
            case HIDE -> pose(x,60,true);
            case STILL -> pose(x,0,false);
        };
    }
    static LimboEncounter enrolled(boolean pair){
        var f=new LimboEncounter(new Random(123));
        assertTrue(f.join(A,pose(0,0,false)));
        if(pair)assertTrue(f.join(B,pose(982,0,false)));
        for(int i=0;i<LOBBY;i++)assertEquals(Result.WAIT,f.step(Map.of(A,pose(0,0,false),B,pose(982,0,false))).get(A));
        return f;
    }
    static Map<UUID,Result> page(LimboEncounter f,int correctA,int correctB){
        var rule=f.cue().rule();
        Map<UUID,Result> result=null;
        for(int i=0;i<TELL+HOLD;i++){
            assertEquals(i>=TELL,f.cue().holding());
            result=f.step(Map.of(A,i<TELL+correctA?comply(rule,0):pose(0,40,false),
                B,i<TELL+correctB?comply(rule,982):pose(982,40,false)));
        }
        return result;
    }
    @Test void threeDistinctTellsThenThreeMemoryPagesAcrossSeeds(){
        for(int seed=0;seed<64;seed++){
            var f=new LimboEncounter(new Random(seed));
            assertTrue(f.join(A,pose(0,0,false)));
            for(int i=0;i<LOBBY;i++)f.step(Map.of(A,pose(0,0,false)));
            var first=new ArrayList<Rule>();
            for(int i=0;i<ROUNDS;i++){
                assertEquals(i>=3,f.cue().echo());
                if(i<3)first.add(f.cue().rule());else assertEquals(first.get(i-3),f.cue().rule());
                assertEquals(i==5?Result.WON:Result.PASSED,page(f,6,0).get(A));
            }
            assertEquals(3,new HashSet<>(first).size());
            assertEquals(6,f.broken());assertTrue(f.empty());assertNull(f.cue());
            assertTrue(f.step(Map.of(A,pose(0,0,false))).isEmpty());
        }
    }
    @Test void twoReadersCanAnnotateOnlyPagesTheyBothPassed(){
        var f=enrolled(true);
        page(f,8,8); page(f,8,4); page(f,6,6);
        assertTrue(f.helped(f.cue()));page(f,8,8);
        assertFalse(f.helped(f.cue()));page(f,8,8);
        assertTrue(f.helped(f.cue()));
        var solo=enrolled(false);
        for(int i=0;i<3;i++)page(solo,8,0);
        assertFalse(solo.helped(solo.cue()));
    }
    @Test void latePlayersCannotReplaceSeatsOrRideSomeoneElsesVictory(){
        var f=enrolled(true);
        assertFalse(f.join(new UUID(0,77),pose(0,0,false)));
        assertEquals(Result.MISSED,page(f,5,8).get(A));
        assertEquals(Result.LOST,page(f,4,8).get(A));
        assertFalse(f.has(A));
        for(int i=2;i<5;i++)assertEquals(Map.of(B,Result.PASSED),page(f,8,8));
        assertEquals(Map.of(B,Result.WON),page(f,8,8));
        assertEquals(6,f.broken());
    }
    @Test void oneMissForgivenIncludingLastButNoSpuriousSharedSuccess(){
        var f=enrolled(true);
        for(int i=0;i<5;i++)page(f,7,6);
        assertEquals(Map.of(A,Result.WON,B,Result.WON),page(f,5,0));
        assertEquals(5,f.broken());
    }
    @Test void leaveDeathAndDistanceInvalidateImmediately(){
        var f=enrolled(true);
        assertEquals(Result.TELL,f.step(Map.of(A,pose(8,0,false),B,pose(982,0,false))).get(A));
        assertEquals(Map.of(A,Result.OUT,B,Result.OUT),f.step(Map.of(A,pose(8.01,0,false))));
        assertTrue(f.empty());
        f=enrolled(true);assertTrue(f.remove(A));assertFalse(f.remove(A));assertFalse(f.has(A));
        assertEquals(Set.of(B),f.players());
    }
    @Test void lobbyBoundedAndDuplicateDoesNotResetOrigin(){
        var f=new LimboEncounter(new Random());
        assertTrue(f.join(A,pose(0,0,false)));
        assertFalse(f.join(A,pose(100,0,false)));
        for(int i=2;i<=CAP;i++)assertTrue(f.join(new UUID(0,i),pose(1,0,false)));
        assertFalse(f.join(new UUID(0,91),pose(1,0,false)));
        assertEquals(Result.WAIT,f.step(Map.of(A,pose(0,0,false))).get(A));
    }
    @Test void movementAnchorsAtLastTellNotAtEnrollment(){
        var f=enrolled(false);
        while(f.cue().rule()!=Rule.STILL)page(f,8,0);
        for(int i=0;i<TELL;i++)f.step(Map.of(A,pose(3,0,false)));
        for(int i=0;i<HOLD-1;i++)f.step(Map.of(A,pose(3.15,0,false)));
        assertEquals(Result.MISSED,f.step(Map.of(A,pose(3,0,false))).get(A));
        assertFalse(Rule.STILL.accepts(new Pose(0,0,0,0,false,true,true)));
        assertFalse(Rule.WATCH.accepts(new Pose(0,0,0,-90,false,false,false)));
        assertFalse(Rule.HIDE.accepts(pose(0,90,false)));
    }
    @Test void rejectChangedPricePrizesAndMissingFeature(){
        assertFalse(enabled(null));
        var data=assertDoesNotThrow(()->CatalogTest.read("limbo_trial","limbo"));
        assertTrue(enabled(data));
        data.getAsJsonObject("steel").addProperty("count",3);
        assertThrows(IllegalArgumentException.class,()->enabled(data));
        data.getAsJsonObject("steel").addProperty("count",2);
        data.addProperty("offering","minecraft:dirt");
        assertThrows(IllegalArgumentException.class,()->enabled(data));
        assertFalse(Catalog.KEYS.contains(PRIZE.id()));
    }
    @Test void cooldownUsesServerTimeAndOldReceiptCannotAuthorizeNewEnrollment(){
        var user=new CompoundTag();
        long r=begin(user,700);
        assertEquals(700+REST,r);assertEquals(0,begin(user,r-1));
        assertEquals(State.OPEN,state(user,r));long current=begin(user,r);
        assertFalse(win(user,r));assertTrue(win(user,current));
        assertFalse(win(user,current));assertEquals(0,begin(user,current+1));
        assertEquals(State.WON,state(user,current+1));
    }
    @Test void fullInventoryCanRetryAcrossReloadAndMutuallyExclusiveAfterPayment()throws Exception{
        var tag=new CompoundTag();
        var bag=new ClaimsTest.Bag(-1,64);
        var completed=(java.util.function.Predicate<String>)key->state(tag,0)==State.WON;
        assertEquals(Claims.Status.LOCKED,Claims.deliver(tag,PRIZE,"gear",completed,bag));
        assertTrue(win(tag,begin(tag,7)));
        assertEquals(Claims.Status.FULL,Claims.deliver(tag,PRIZE,"gear",completed,bag));
        assertEquals(State.WON,state(tag,80000));
        bag.values[0]=0;
        assertEquals(Claims.Status.PAID,Claims.deliver(tag,PRIZE,"materials",completed,bag));
        assertEquals(2,bag.values[0]);
        var bytes=new ByteArrayOutputStream();
        NbtIo.writeCompressed(tag,bytes);
        var saved=NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()));
        assertEquals(State.CLAIMED,state(saved,80000));
        assertEquals(Claims.Status.CLAIMED,Claims.deliver(saved,PRIZE,"gear",key->true,bag));
        assertEquals(2,bag.values[0]);
    }
    @Test void invalidRecordsNeverResetOrReissue(){
        assertEquals(State.INVALID,state(null,0));
        var tag=new CompoundTag();tag.putString(KEY,"-1");
        assertEquals(State.INVALID,state(tag,0));assertEquals(0,begin(tag,5));
        tag.putLong(KEY,-2);assertEquals(State.INVALID,state(tag,0));
        tag.putLong(KEY,-1);tag.putString(Claims.KEY,"lost");
        assertEquals(State.INVALID,state(tag,0));
    }
    @Test void reserveLastStoneAndWorkshopMechanismByDefault(){
        assertEquals(MISSING,ForgeGuide.suggest(0,0,true));
        assertEquals(KEEP_ONLY,ForgeGuide.suggest(0,1,false));
        assertEquals(KEEP_ONLY,ForgeGuide.suggest(1,1,true));
        assertEquals(SPARE,ForgeGuide.suggest(1,2,true));
        assertEquals(INDUSTRY,ForgeGuide.suggest(2,1,true));
        assertEquals(INDUSTRY,ForgeGuide.suggest(1,1,false));
    }
    @Test void spareStonesMatchOneSlotAndChargeThePriorAtMostOnce(){
        var regular=new Maintenance.Rule("create:precision_mechanism",10,192,4,2);
        for(var part:ForgeGuide.PARTS){
            assertNull(ForgeGuide.restoration(part.item(),part.spare(),regular,1000,299));
            assertNull(ForgeGuide.restoration(part.item(),part.spare(),null,1000,500));
            for(var alt:ForgeGuide.PARTS)if(!part.equals(alt))
                assertNull(ForgeGuide.restoration(part.item(),alt.spare(),regular,1000,500));
            var heavy=ForgeGuide.restoration(part.item(),part.spare(),regular,1000,300);
            assertEquals(new Maintenance.Quote(1,300,11),heavy.quote(1000,300,64,3));
            assertEquals(new Maintenance.Quote(1,500,39),heavy.quote(1000,950,2,31));
            assertEquals(5,WorkshopCare.restore(regular,1000,500,3).units());
            assertNull(heavy.quote(1000,500,1,32));
            assertEquals(960,heavy.quote(5000,4000,1,0).restored());
        }
    }
    @Test void packAndActualGuideRecognizeSameTrimmedRecipes()throws Exception{
        var path=Path.of(System.getProperty("modulesDir"),"relic_forging.json");
        var data=JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonObject("resources");
        int total=0;
        for(var part:ForgeGuide.PARTS){
            var row=data.getAsJsonObject("kubejs/data/enigmaticlegacy/recipes/etherium_"+part.slot()+".json");
            String grid="";
            for(var line:row.getAsJsonArray("pattern"))if(!line.getAsString().isBlank())grid+=line.getAsString();
            assertEquals(grid,part.cells());total+=part.cost();
            var key=row.getAsJsonObject("key");
            assertEquals(ForgeGuide.INGOT,key.getAsJsonObject("X").get("item").getAsString());
            assertEquals(part.supply(),key.getAsJsonArray("Y").get(0).getAsJsonObject().get("item").getAsString());
            assertEquals(part.spare(),key.getAsJsonArray("Y").get(1).getAsJsonObject().get("item").getAsString());
        }
        assertEquals(24,total);
    }
}
