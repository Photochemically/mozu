package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.LimboDuel.Response.*;
import static dev.expedition.exchange.LimboEncounter.*;

class LimboCooperationTest {
    private static final UUID A=id(1), B=id(2), C=id(3);
    private static UUID id(int i){return new UUID(0,i);}
    private static Pose pose(int i,Cue c){
        var rule=c==null?Rule.STILL:c.rule();
        return new Pose(100*i,10*i,-30*i,rule==Rule.WATCH?-60:rule==Rule.HIDE?60:0,rule==Rule.HIDE,true,false);
    }
    private static LimboEncounter duo(){
        var f=new LimboEncounter(new Random(47));
        assertTrue(f.join(A,pose(1,null)));
        assertTrue(f.assist(B,pose(2,null),LimboRecord.State.WON));
        return f;
    }
    @Test void protectionIsSphericalPersonalAndRevokedWithoutMovingTheOrigin(){
        var f=duo();
        assertTrue(f.sheltered(A,108,10,-30));
        assertTrue(f.sheltered(B,200,28,-60));
        assertFalse(f.sheltered(A,200,20,-60));
        assertFalse(f.sheltered(C,100,10,-30));
        assertFalse(f.sheltered(A,108,10.001,-30));
        assertFalse(f.sheltered(B,200,28.01,-60));
        assertFalse(f.sheltered(B,Double.NaN,20,-60));
        f.step(Map.of(A,new Pose(107,10,-30,0,false,true,false),B,pose(2,null)));
        assertFalse(f.sheltered(A,110,10,-30));
        assertTrue(f.remove(B));
        assertFalse(f.sheltered(B,200,20,-60));
        assertTrue(f.sheltered(A,100,10,-30));
        assertEquals(Result.OUT,f.step(Map.of(A,new Pose(109,10,-30,0,false,true,false))).get(A));
        assertFalse(f.sheltered(A,100,10,-30));
    }
    @Test void freeLobbyCannotBeRecycledForProtection(){
        var f=new LimboEncounter(new Random(9),true);
        assertTrue(f.join(A,pose(1,null)));
        for(int i=0;i<LOBBY;i++){
            assertFalse(f.sheltered(A,100,10,-30));
            f.step(Map.of(A,pose(1,null)));
        }
        for(int i=0;i<ROUNDS*(TELL+HOLD);i++){
            assertTrue(f.sheltered(A,100,10,-30));
            f.step(Map.of(A,pose(1,f.cue())));
        }
        assertTrue(f.empty());
        assertFalse(f.sheltered(A,100,10,-30));
    }
    @Test void stableNumbersAndNoAssistOnTheLastBeatWithoutAChallenger(){
        var f=duo();
        assertTrue(f.join(C,pose(3,null)));
        assertEquals(3,f.number(C));
        assertTrue(f.remove(A));
        assertEquals(3,f.number(C));
        assertTrue(f.join(A,pose(1,null)));
        assertEquals(1,f.number(A));
        assertEquals("2 号陪读 · 挑战 2 · 陪读 1",f.roster(B));
        assertTrue(f.remove(C));
        for(int i=1;i<LOBBY+ROUNDS*(TELL+HOLD);i++){
            var c=f.cue();
            f.step(Map.of(A,pose(1,c),B,pose(2,c)));
        }
        var c=f.cue();
        assertEquals(6,c.round());
        assertTrue(c.holding());
        assertEquals(1,c.remaining());
        assertEquals(Map.of(A,Result.OUT,B,Result.DISMISSED),f.step(Map.of(B,pose(2,c))));
        assertTrue(f.empty());
        assertEquals(5,f.broken());
        assertFalse(f.annotated(B,c));
    }
    @Test void nonMembersAndDeparturesCannotCreateAClueOrSpendAnotherReadersCrystal(){
        var f=duo();
        var ink=new LimboInk();
        assertTrue(ink.request(ink.ticket,null,true));
        assertFalse(ink.request(new LimboInk().ticket,null,false));
        int[] paid={0};
        for(int i=0;i<LOBBY+ROUNDS*(TELL+HOLD);i++){
            var c=f.cue();
            var samples=new HashMap<>(Map.of(A,pose(1,c),C,pose(3,c)));
            if(c==null || c.round()==1 || c.round()==2 && !(c.holding() && c.remaining()==1))samples.put(B,pose(2,c));
            var results=f.step(samples);
            assertFalse(results.containsKey(C));
            if(c==null)continue;
            if(c.holding() && c.remaining()==1 && !c.echo())assertEquals(c.round()==1,f.sharedNote(c));
            if(!c.echo() || !f.has(A))continue;
            assertFalse(f.annotated(C,c));
            var use=ink.resolve(c,f.annotated(A,c),()->{paid[0]++;return true;});
            if(c.round()==4)assertEquals(LimboInk.Use.FREE,use);
        }
        assertEquals(5,ink.page());
        assertEquals(1,paid[0]);
    }
    @Test void eightReadersResolveAllAttacksAndRotateOneCoverPerParryIndependentOfInputOrder(){
        for(int seed=0;seed<12;seed++){
            var random=new Random(seed);
            var f=new LimboEncounter(random);
            var order=new ArrayList<Integer>();
            var edges=new HashMap<UUID,LimboDuel>();
            var cover=new LimboCover();
            for(int i=1;i<=CAP;i++){
                order.add(i);
                assertTrue(i<=5?f.join(id(i),pose(i,null)):f.assist(id(i),pose(i,null),LimboRecord.State.CLAIMED));
                edges.put(id(i),new LimboDuel());
            }
            assertEquals(3,f.helpers());
            assertFalse(f.join(id(9),pose(9,null)));
            var saved=new ArrayList<UUID>();
            int receipts=0;
            for(int t=0;t<LOBBY+ROUNDS*(TELL+HOLD);t++){
                var c=f.cue();
                Collections.shuffle(order,random);
                var samples=new LinkedHashMap<UUID,Pose>();
                for(int i:order)samples.put(id(i),pose(i,c));
                var results=f.step(samples);
                assertEquals(CAP,results.size());
                if(f.empty()){
                    for(int i:order)assertEquals(i<=5?Result.WON:Result.ASSISTED,results.get(id(i)));
                    break;
                }
                if(LimboDuel.recovering(c))receipts++;
                var impacts=new LinkedHashMap<UUID,LimboDuel.Response>();
                for(int i:order){
                    var edge=edges.get(id(i));
                    float yaw=17*i,turn=c==null?0:LimboDuel.turn(c.round(),false);
                    boolean responding=LimboDuel.attacks(c) && c.remaining()<TELL;
                    if(responding && i==6)edge.observeSwing(true,yaw+turn,0,true);
                    var response=edge.step(c,samples.get(id(i)),responding?yaw+turn:yaw,false,i>=4 && i!=6,turn);
                    if(response!=NONE && response!=WARN)impacts.put(id(i),response);
                }
                if(impacts.isEmpty())continue;
                for(int i:order)assertEquals(i==6?PARRY:i<=3?HIT:BLOCK,impacts.get(id(i)));
                var aid=cover.pair(c.round(),impacts);
                var target=id(c.round()/2);
                assertEquals(Map.of(target,id(6)),aid);
                assertEquals("6 号替你挡下落笔",LimboCover.report(aid,target,f,false));
                assertEquals("反击 · 已掩护 "+f.number(target)+" 号",LimboCover.report(aid,id(6),f,false));
                assertTrue(cover.pair(c.round(),impacts).isEmpty());
                saved.add(target);
            }
            assertEquals(List.of(A,B,C),saved);
            assertEquals(12,receipts);
            assertTrue(f.empty());
            assertEquals(6,f.broken());
        }
    }
}
