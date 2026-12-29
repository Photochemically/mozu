package dev.expedition.exchange.client;

import dev.expedition.exchange.LimboRole;
import org.junit.jupiter.api.Test;
import static java.lang.Math.*;
import static dev.expedition.exchange.LimboRole.*;
import static dev.expedition.exchange.client.LimboShapes.*;
import static org.junit.jupiter.api.Assertions.*;

class LimboScaleTest {
    @Test void actorsGrowButNotTheStrikeOrClosingCut(){
        for(var role:values()){
            if(role.reader()){
                assertEquals(24,role.displayScale(false));
                assertEquals(12,role.displayScale(true));
            }else assertEquals(role.displayScale(false),role.displayScale(true));
        }
        assertEquals(12,STRIKE.displayScale(false));
        assertTrue(range(true)<range(false));
    }
    @Test void allActsStandOverFourBlocksAndFitLevelSeventyDegreeView(){
        for(var role:new LimboRole[]{READER,ECHO,SEAL})for(int cue=0;cue<3;cue++)for(int step=0;step<STEPS;step++){
            double lo=100,hi=-100,maxSlope=0,scale=role.displayScale(false)/160.0;
            for(var p:model(role,cue,step))for(int mask=0;mask<8;mask++){
                int a=(mask&1)*2-1,b=(mask&2)-1,c=(mask&4)/2-1;
                double x=scale*(p.x()+a*p.ax()+b*p.bx()+c*p.cx());
                double y=FOOT+scale*(p.y()+a*p.ay()+b*p.by()+c*p.cy());
                double depth=range(true)-scale*(p.z()+a*p.az()+b*p.bz()+c*p.cz());
                assertTrue(depth>4);
                // Worst bob, from crouching to standing. Include a square viewport.
                maxSlope=max(maxSlope,max(abs(x),max(y+.09-1.27,1.62-y+.09))/depth);
                lo=min(lo,y);hi=max(hi,y);
            }
            assertTrue(lo>=.09 && hi-lo>4,role+" "+cue+" "+lo+".."+hi);
            assertTrue(maxSlope<tan(toRadians(35)),role+" "+cue+" "+toDegrees(atan(maxSlope)));
        }
    }
}
