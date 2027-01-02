package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.HashSet;
import java.util.UUID;
import static dev.expedition.exchange.LightFight.*;

class LightFightTest {
    private final LightFight fight=new LightFight();
    private static UUID id(long n){return new UUID(0,n);}
    private void advance(int n,Point p){for(int i=0;i<n;i++)fight.advance(false,p);}
    private void next(Point p){advance(fight.span()-fight.age(),p);}
    @Test void timingAndLockedAim(){
        assertTrue(fight.join(id(1)));
        assertFalse(fight.join(id(1)));
        assertFalse(fight.vulnerable(id(1)));
        advance(54,ZERO);assertEquals(Step.RISE,fight.step());
        fight.advance(false,new Point(1,7));
        assertEquals(Step.TELL,fight.step());
        assertEquals(2,fight.sweep().row());
        assertTrue(fight.vulnerable(id(1)));
        assertFalse(fight.vulnerable(id(2)));
        var old=fight.sweep();
        advance(43,new Point(1,-9));
        assertEquals(old,fight.sweep());
        assertTrue(fight.join(id(2)));
        next(ZERO);assertEquals(Step.RUSH,fight.step());
        assertEquals(old.at(0),fight.position());
        assertFalse(fight.join(id(3)));
        assertFalse(fight.vulnerable(id(1)));
        advance(9,ZERO);assertEquals(old.at(1),fight.position());
        next(ZERO);assertEquals(Step.OPEN,fight.step());
        assertTrue(fight.vulnerable(id(2)));
        assertEquals(34,fight.span());
        next(ZERO);assertFalse(fight.join(id(3)));
    }
    @Test void fourVolunteersAndAWithdrawalCannotTurnIntoRevolvingSlots(){
        for(int i=1;i<=4;i++)assertTrue(fight.join(id(i)));
        assertFalse(fight.join(id(5)));
        for(int i=1;i<=4;i++){
            assertEquals(id(i),fight.focus());
            if(i==1)next(ZERO);
            else {next(ZERO);next(ZERO);next(ZERO);}
        }
        assertTrue(fight.leave(id(3)));
        assertFalse(fight.member(id(3)));
        assertFalse(fight.vulnerable(id(3)));
        assertFalse(fight.join(id(3)));
        for(var id:fight.members())fight.leave(id);
        assertTrue(fight.empty());
    }
    @Test void cancelledMemberCannotRejoinWhileTheFirstWarningIsStillOpen(){
        fight.join(id(1));fight.join(id(2));next(ZERO);
        fight.leave(id(1));assertFalse(fight.join(id(1)));
        assertEquals(id(2),fight.focus());
        assertTrue(fight.join(id(3)));
        assertTrue(fight.join(id(4)));
        assertFalse(fight.join(id(5)));
    }
    @Test void evenLethalDamageMustPassThroughTheTurn(){
        fight.join(id(1));next(ZERO);
        assertEquals(63f,fight.damageFloor(63,84));
        assertEquals(42f,fight.damageFloor(-1000,84));
        fight.advance(true,ZERO);
        assertTrue(fight.second());
        assertEquals(Step.TURN,fight.step());
        assertFalse(fight.vulnerable(id(1)));
        assertEquals(38,fight.span());
        for(int i=0;i<38;i++)fight.advance(true,ZERO);
        assertEquals(Step.TELL,fight.step());
        assertTrue(fight.vulnerable(id(1)));
        assertEquals(32,fight.span());
        assertEquals(0f,fight.damageFloor(0,84));
        assertTrue(fight.sweep().cross());
        assertEquals(2,Math.sqrt(fight.sweep().refuge().d2()));
        next(ZERO);next(ZERO);assertEquals(25,fight.span());
    }
    @Test void noHitsOutsideWarningOrInsideGoldEvenAtCrossing(){
        for(boolean along:new boolean[]{true,false})for(boolean cross:new boolean[]{true,false})
            for(int row=-2;row<=2;row++)for(int side:new int[]{-1,1}){
                Point safe=along?new Point(2,row):new Point(row,2);
                var lane=new Sweep(along,side,row,cross,safe);
                var parts=LightScene.warning(lane);
                assertEquals(cross?7:4,parts.size());
                var tile=parts.get(parts.size()-1);
                assertEquals(LightScene.GLOW,tile.block());
                assertEquals(safe.x(),tile.x());assertEquals(safe.z(),tile.z());
                for(int x=-15;x<=15;x++)for(int z=-15;z<=15;z++){
                    var p=new Point(x*.25,z*.25);
                    boolean warned=false;
                    for(var piece:parts)if(piece.block().equals(LightScene.DARK))
                        warned|=Math.abs(p.x()-piece.x())<=piece.w()/2 && Math.abs(p.z()-piece.z())<=piece.d()/2;
                    assertEquals(warned && !safe.close(p,LAMP),lane.danger(p));
                }
            }
        assertEquals(4,LightScene.border().size());
    }
    @Test void travellingHitboxCoversEntireWarningAndNeverHitsTwice(){
        var variants=new HashSet<String>();
        for(int x=-7;x<=7;x++)for(int z=-7;z<=7;z++){
            var f=new LightFight();
            var player=id(1);f.join(player);
            var p=new Point(x*.5,z*.5);
            int rounds=0;
            while(rounds<16){
                while(f.step()!=Step.RUSH)f.advance(rounds>=4,new Point(rounds%5-2,rounds%5-2));
                var lane=f.sweep();
                variants.add(lane.alongX()+" "+lane.side()+" "+lane.cross());
                int hits=0;
                while(f.step()==Step.RUSH){
                    assertFalse(f.hit(id(2),p));
                    if(f.hit(player,p))hits++;
                    f.advance(false,ZERO);
                }
                assertEquals(lane.danger(p)?1:0,hits);
                assertFalse(f.hit(player,p));rounds++;
            }
        }
        assertEquals(8,variants.size());
    }
    @Test void restartsCannotExtendTheBattleClock(){
        fight.join(id(1));
        advance(LIMIT-1,ZERO);assertFalse(fight.expired());
        fight.advance(true,ZERO);assertTrue(fight.expired());
    }
}
