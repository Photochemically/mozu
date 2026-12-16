package dev.expedition.bridge.domain;

import dev.expedition.bridge.diagnostics.StateAuditSnapshot;
import dev.expedition.bridge.domain.PumpkinMinions.*;
import dev.expedition.bridge.domain.PumpkinChain.Role;
import dev.expedition.bridge.domain.PumpkinTrigger.Branch;
import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.domain.PumpkinIsolation.*;
import static dev.expedition.bridge.domain.PumpkinIsolation.Cell.*;
import static dev.expedition.bridge.domain.PumpkinMinions.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class PumpkinIsolationTest {
    static class Arena extends PumpkinChainTest.World {
        Arena(){super(Branch.LORD);}
        Entry add(Kind kind,Result outcome) {
            var minions=chain().minions();
            assertEquals(outcome,minions.admit(root(),type(),kind,false,new Admission(){
                public boolean checkpoint(){return true;}
                public Result insert(Entry e){return outcome;}
            }));
            return minions.entries().get(minions.entries().size()-1);
        }
        Entry add(Kind k){return add(k,Result.JOINED);}
        boolean heal(Entry healer,UUID target,String type){
            return canRegen(p,healer.entity(),healer.kind().type,p,target,type);
        }
        boolean heal(Entry healer,Entry target){return heal(healer,target.entity(),target.kind().type);}
    }

    @Test void bothChainsRequireConfirmedCurrentFormAcrossReloads(){
        for(var branch:Branch.values()) {
            var w=new PumpkinChainTest.World(branch);
            assertTrue(activeBoss(w.p,w.root(),w.type()));
            assertFalse(activeBoss(w.p,w.root(),"other"));
            assertFalse(activeBoss(w.p,UUID.randomUUID(),w.type()));
            assertTrue(w.split(1));
            assertFalse(activeBoss(w.p,w.root(),w.type()));
            assertTrue(activeBoss(w.p,w.chain().get(Role.RIDER).entity(),w.chain().type(Role.RIDER)));
            assertTrue(w.next());
            w.restart();
            for(var e:w.chain().entries())assertEquals(e.role()!=Role.RIDER,activeBoss(w.p,e.entity(),w.chain().type(e.role())));
            assertFalse(activeBoss(w.p,w.root(),w.type()));
        }
    }
    @Test void partialStageDoesNotAuthorizePendingOrRefusedChild(){
        for(var status:List.of(PumpkinChain.Status.PENDING,PumpkinChain.Status.REFUSED)){
            var w=new Arena();
            w.results.put(Role.RIDER,status);
            assertFalse(w.split(1));
            w.restart();
            assertFalse(activeBoss(w.p,w.chain().get(Role.RIDER).entity(),w.chain().type(Role.RIDER)));
            assertTrue(activeBoss(w.p,w.root(),w.type()));
        }
    }
    @Test void sameBranchAndCoordinatesDoNotImplySameOwner(){
        var a=new Arena();
        var b=new Arena();
        var nurse=a.add(MRS);
        var other=b.add(MRS);
        assertTrue(a.heal(nurse,a.root(),a.type()));
        assertTrue(a.heal(nurse,nurse));
        assertFalse(canRegen(a.p,nurse.entity(),MRS.type,b.p,b.root(),b.type()));
        assertFalse(canRegen(b.p,other.entity(),MRS.type,a.p,nurse.entity(),MRS.type));
        assertFalse(a.heal(nurse,other));
        assertFalse(a.heal(nurse,b.root(),b.type()));
        assertFalse(canRegen(null,nurse.entity(),MRS.type,null,a.root(),a.type()));
        assertFalse(canRegen(a.p,nurse.entity(),MRS.type,null,a.root(),a.type()));
        assertFalse(a.heal(nurse,UUID.randomUUID(),"born_in_chaos_v1:seared_spirit"));
        var sir=new PumpkinChainTest.World(Branch.SIR);
        assertFalse(canRegen(a.p,nurse.entity(),MRS.type,sir.p,sir.root(),sir.type()));
    }
    @Test void phaseChangeKeepsActiveAlliesButNotRetiredBodies(){
        var a=new Arena();
        var nurse=a.add(MRS);
        var ally=a.add(BRUISER);
        assertTrue(a.heal(nurse,ally));
        assertFalse(a.heal(ally,nurse));
        assertFalse(a.heal(nurse,a.add(BOMB)));
        assertFalse(canRegen(a.p,nurse.entity(),SENOR.type,a.p,a.root(),a.type()));
        assertFalse(a.heal(nurse,ally.entity(),DUNCE.type));
        assertTrue(a.split(1));
        assertTrue(a.next());
        a.restart();
        assertTrue(a.heal(nurse,ally));
        assertFalse(a.heal(nurse,a.root(),a.type()));
        for(var e:a.chain().entries())assertEquals(e.role()==Role.MOUNT || e.role()==Role.HEAD,
                a.heal(nurse,e.entity(),a.chain().type(e.role())));
        a.p.recordBossDefeat("done");
        assertFalse(a.heal(nurse,ally));
        assertFalse(activeBoss(a.p,a.chain().get(Role.HEAD).entity(),a.chain().type(Role.HEAD)));
    }
    @Test void noHealingFromOrToUnconfirmedAndTerminalMinions(){
        var a=new Arena();
        var nurse=a.add(MRS,Result.UNCERTAIN);
        var ally=a.add(SENOR,Result.UNCERTAIN);
        a.restart();
        assertFalse(a.heal(nurse,a.root(),a.type()));
        var ledger=a.chain().minions();
        assertTrue(ledger.recover(nurse.entity(),a.root(),MRS.type));
        assertFalse(a.heal(nurse,ally));
        assertTrue(ledger.recover(ally.entity(),a.root(),SENOR.type));
        assertTrue(a.heal(nurse,ally));
        assertTrue(ledger.finish(ally.entity(),a.root(),SENOR.type,true));
        assertFalse(a.heal(nurse,ally));
        assertTrue(ledger.finish(nurse.entity(),a.root(),MRS.type,false));
        a.restart();
        assertFalse(a.heal(nurse,a.root(),a.type()));
    }

    private static final BlockBounds B=new BlockBounds(-16,0,-16,15,14,15);
    private static final BlockBounds REQUEST=PocketMovement.corridor(B,-2.4,6,-1.5,0.1,9,0.0);
    @Test void preservesHorizontalFootprintAndStopsAtFirstStableSupport(){
        for(int floor=1;floor<=6;floor++){
            int y0=floor;
            var actual=landing(B,REQUEST,(x,y,z)->{
                assertTrue(x>=-3 && x<=0 && z>=-2 && z<=-1 && y>=y0);
                return y==y0?SUPPORT:OPEN;
            });
            assertEquals(floor>=2 && floor<=5?OptionalInt.of(floor+1):OptionalInt.empty(),actual);
        }
    }
    @Test void noFallThroughPartialSupportOrThinHazard(){
        for(var obstacle:List.of(SUPPORT,BLOCKED))
            for(int layer=3;layer<=8;layer++){
                int bad=layer;
                assertTrue(landing(B,REQUEST,(x,y,z)->x==-3 && z==-2 && y==bad?obstacle:y==2?SUPPORT:OPEN).isEmpty());
            }
        assertTrue(landing(B,REQUEST,(x,y,z)->OPEN).isEmpty());
    }
    @Test void outsideBoxAndInvalidCoordinatesNeverReadTerrain(){
        Probe never=(x,y,z)->{throw new AssertionError("foreign cell");};
        for(double maxX:new double[]{16.01,Double.NaN,Double.POSITIVE_INFINITY})
            assertTrue(landing(B,PocketMovement.corridor(B,15,6,1,maxX,9,2),never).isEmpty());
        assertTrue(landing(B,REQUEST.move(0,0,-15),never).isEmpty());
        assertTrue(landing(B,PocketMovement.corridor(B,1,0,1,2,3,2),never).isEmpty());
        assertTrue(landing(B,PocketMovement.corridor(B,1,1,1,2,3,2),(x,y,z)->{
            assertTrue(y>=0);return OPEN;
        }).isEmpty());
    }
    @Test void closedChunkAtAnyCornerIncludingCollisionMarginDeniesLanding(){
        var cells=new BlockBounds(-17,1,12,-15,4,14);
        Set<String> visits=new HashSet<>();
        assertTrue(loaded(cells,(x,z)->visits.add(x+","+z)));
        assertEquals(Set.of("-2,0","-2,1","-1,0","-1,1"),visits);
        for(String absent:visits)assertFalse(loaded(cells,(x,z)->!absent.equals(x+","+z)));
        assertFalse(loaded(null,(x,z)->{throw new AssertionError("no bounds");}));
    }
    @Test void countersAreLocalToTheLoadedWindow(){
        var a=new Arena();
        var b=new Arena();
        a.p.movement().record(PocketMovement.Signal.PUMPKIN_REGEN_DENIED);
        b.p.movement().record(PocketMovement.Signal.PUMPKIN_MOVED);
        var rows=StateAuditSnapshot.capture(List.of(a.p,b.p),List.of()).getAsJsonArray("portals");
        for(var e:rows){
            var row=e.getAsJsonObject();
            var window=row.getAsJsonObject("specialMobWindow");
            boolean first=row.get("id").getAsString().equals(a.p.id().toString());
            assertEquals(first?1:0,window.get("PUMPKIN_REGEN_DENIED").getAsInt());
            assertEquals(first?0:1,window.get("PUMPKIN_MOVED").getAsInt());
        }
        a.restart();
        assertTrue(a.p.movement().snapshot().isEmpty());
    }
}
