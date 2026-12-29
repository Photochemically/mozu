package dev.expedition.exchange;

import java.util.HashSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.LimboArchive.*;
import static dev.expedition.exchange.LimboRiddle.*;
import static dev.expedition.exchange.LimboSurvey.Input;

class LimboRiddleTest {
    private static final SitePoint PT=new SitePoint(-16,16);
    private static Input at(float yaw,boolean crouch){
        return new Input(-16,0,16,yaw,0,true,crouch,false,true);
    }
    private static LimboRiddle start(Site site,long seed){
        return new LimboRiddle(new Stop(site,PT,0,site.rare()?1:0),at(179,false),seed,0);
    }
    private static Input look(int lane,boolean crouch){return at((179+42*(lane-1))-360,crouch);}
    private static Result choose(LimboRiddle r,int lane,boolean crouch){
        Result result=null;
        for(int i=0;i<DWELL;i++)result=r.sample(look(lane,crouch));
        return result;
    }
    @Test void trainDoesNotIndicateAnAnswerLaneAndTheBorrowerOnlyShowsTheQuestion(){
        for(int seed=0;seed<6;seed++){
            var train=start(Site.TRAIN,seed);
            while(train.listening()){
                for(int i=0;i<3;i++)assertEquals(i==train.lit()?LimboImages.TRAIN:LimboImages.LANE,
                    LimboExcursion.laneRole(train,i));
                train.sample(look(1,false));
            }
            for(int i=0;i<3;i++)assertEquals(LimboImages.LANE,LimboExcursion.laneRole(train,i));
            var borrower=start(Site.BORROWER,seed);
            for(int i=0;i<3;i++)assertEquals(i==2-borrower.target()?LimboImages.BORROWER:LimboImages.MIRROR,
                LimboExcursion.laneRole(borrower,i));
        }
    }
    @Test void everyPerformanceCanBeSolvedFromDisplayedCluesAcrossAllPermutations(){
        for(var site:Site.values())for(int seed=0;seed<6;seed++){
            var r=start(site,seed);
            var heard=new java.util.ArrayList<Integer>();
            var visited=new HashSet<Integer>();
            Result state=Result.PLAYING;
            for(int step=0;step<r.rounds();step++){
                if(site==Site.TRAIN)heard.clear();
                while(r.listening()){
                    if(r.chime())heard.add(r.lit());
                    assertTrue(r.cue().contains(LANE[r.lit()]));
                    assertEquals(Result.PLAYING,r.sample(look(1,false)));assertEquals(0,r.held());
                }
                int lane=switch(site){
                    case PLATFORM -> r.lit();
                    case BELFRY -> heard.get(step);
                    case STACKS -> {
                        var signs=r.cue().split(" ");
                        yield signs[0].equals(signs[1])?2:signs[1].equals(signs[2])?0:1;
                    }
                    case TRAIN -> 3-heard.get(0)-heard.get(1);
                    case BORROWER -> 2-r.lit();
                };
                assertTrue(visited.add(lane));
                assertEquals(lane,r.facing(look(lane,false)));
                state=choose(r,lane,site==Site.BORROWER && lane==1);
                assertEquals(step+1,r.progress());
            }
            assertEquals(Result.COMPLETE,state);
            assertEquals(state,r.sample(look(0,true)));
            assertTrue(r.remaining()>=1);
        }
    }
    @Test void noEarlyStartNoOutsideEntryNoLaneSwitchWhileMoving(){
        assertThrows(IllegalArgumentException.class,()->new LimboRiddle(new Stop(Site.TRAIN,PT,1,0),at(0,false),1,0));
        assertThrows(IllegalArgumentException.class,()->new LimboRiddle(new Stop(Site.TRAIN,new SitePoint(16,16),0,1),at(0,false),1,0));
        var r=start(Site.PLATFORM,3);
        assertEquals(Result.LEFT,r.sample(new Input(-13.99,0,16,0,0,true,false,false,true)));
        assertEquals(Result.LEFT,r.sample(at(179,false)));
        var edge=new LimboRiddle(new Stop(Site.TRAIN,PT,0,1),new Input(-0.2,0,16,0,0,true,false,false,true),1,0);
        assertEquals(Result.LEFT,edge.sample(new Input(0,0,16,0,0,true,false,false,true)));
    }
    @Test void missedSamplesAndMenusResetDwellAndBorrowedShadowRequiresCrouch(){
        var r=start(Site.BORROWER,0);
        while(r.lit()!=1)choose(r,2-r.lit(),false);
        int step=r.progress();
        assertEquals(Result.PLAYING,choose(r,1,false));assertEquals(step,r.progress());
        for(int i=0;i<DWELL-1;i++)r.sample(look(1,true));
        r.sample(new Input(-16,0,16,179,0,false,true,false,true));
        assertEquals(0,r.held());
        assertEquals(-1,r.facing(new Input(-16,0,16,179,33,true,true,false,true)));
        choose(r,1,true);assertEquals(step+1,r.progress());
    }
    @Test void expirationIsTerminalAndLookingAwayDoesNotPass(){
        var r=start(Site.STACKS,4);
        for(int i=0;i<LIMIT-1;i++)assertEquals(Result.PLAYING,r.sample(at(0,false)));
        assertEquals(0,r.progress());
        assertEquals(Result.EXPIRED,r.sample(look(r.target(),false)));
        assertEquals(Result.EXPIRED,choose(r,r.target(),false));
    }
    @Test void finalDwellOnDeadlineCountsAndPitchGetsAnAccessibleHint(){
        var r=start(Site.PLATFORM,1);
        assertEquals("平视",r.direction(new Input(-16,0,16,179,50,true,false,false,true)));
        for(int i=0;i<LIMIT-DWELL*3;i++)r.sample(at(0,false));
        for(int k=0;k<2;k++)assertEquals(Result.PLAYING,choose(r,r.target(),false));
        assertEquals(Result.COMPLETE,choose(r,r.target(),false));
        assertEquals(0,r.remaining());
    }
    @Test void approachingLaneUsesFixedMarkerNotViewerYawOrTranslation(){
        var r=start(Site.TRAIN,9);
        var s=new Input(-14.1,0,16,179,0,true,false,false,true);
        assertNotEquals(1,r.facing(s));
        float yaw=(float)Math.toDegrees(Math.atan2(s.x()-r.x(1),r.z(1)-s.z()));
        assertEquals(1,r.facing(new Input(s.x(),0,s.z(),yaw,0,true,false,false,true)));
    }
}
