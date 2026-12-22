package dev.expedition.bridge.city;

import dev.expedition.bridge.domain.NaturalEntryPlan.Type;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SkylineTest {
    @Test void fixedAcrossMovesAndIndependentOfDimensionDoorWeights() {
        var counts=new EnumMap<Type,Integer>(Type.class);
        var ids=new HashSet<UUID>();
        for(int x=-5000;x<5000;x++) {
            var a=Skyline.candidate(132,x,-4,16*x+3,-60);
            var b=Skyline.candidate(132,x,-4,16*x+22,-44);
            assertEquals(a.id(),b.id());assertEquals(a.type(),b.type());
            assertEquals(a.contentSeed(),b.contentSeed());assertTrue(ids.add(a.id()));
            assertNotEquals(Skyline.id(133,x,-4),a.id());
            counts.merge(a.type(),1,Integer::sum);
        }
        assertEquals(Set.of(Type.GOLD,Type.UNSTABLE,Type.CRIMSON),counts.keySet());
        counts.values().forEach(n->assertTrue(n>3100&&n<3600));
    }
    @Test void onlySpatialWinnersMayReachTheOriginalCap() {
        int wins=0;
        for(int x=-96;x<96;x++)for(int z=-96;z<96;z++) {
            assertEquals(4,Skyline.limit(73,x,z,4));
            if(Skyline.eligible(73,x,z)) {
                wins++;
                assertEquals(8,Skyline.limit(73,x,z,8));
                for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++)
                    if(dx!=0||dz!=0)assertFalse(Skyline.eligible(73,x+dx,z+dz));
            } else assertEquals(5,Skyline.limit(73,x,z,8));
        }
        assertTrue(wins>600&&wins<900);
    }

    // Same coordinates for both profiles. Replay the ordinary, non-sphere,
    // non-predefined City.isCityCenter and getCityRadius RNGs. Superpose city
    // factors on a flat eligible biome, before terrain, styles and highways.
    record Estimate(int scanned,int centres,int city,int rolled,int high,int eight,double radius,int checks,int walks,int reached,int p50Blocks) {}
    static Estimate estimate(boolean mozu) {
        int min=mozu?Skyline.MIN_RADIUS:50,max=mozu?Skyline.MAX_RADIUS:128;
        int lo=mozu?Skyline.MIN_ROLL:4,hi=mozu?Skyline.MAX_ROLL:6;
        int size=768,margin=(max+15)/16,half=size/2,centres=0,radii=0,city=0,rolled=0,high=0;
        var weights=new float[size][size];
        for(int x=-half-margin;x<half+margin;x++)for(int z=-half-margin;z<half+margin;z++) {
            if(new Random(z*797003437L+x*295075153L).nextDouble()>=(mozu?Skyline.CHANCE:0.01))continue;
            int r=min+new Random(z*100001653L+x*295075153L).nextInt(max-min);
            if(x>=-half&&x<half&&z>=-half&&z<half){centres++;radii+=r;}
            for(int dx=-margin;dx<=margin;dx++)for(int dz=-margin;dz<=margin;dz++) {
                int i=x+dx+half,j=z+dz+half;
                if(i<0||j<0||i>=size||j>=size)continue;
                float d=(float)Math.sqrt(dx*dx+dz*dz)*16;
                if(d<r)weights[i][j]+=(r-d)/r;
            }
        }
        // Synthetic rolls compare the distribution, not actual building sites.
        var sample=new Random(1222);int eight=0;
        for(int x=-half;x<half;x++)for(int z=-half;z<half;z++) {
            double occupied=sample.nextDouble(),roll=sample.nextDouble();
            float f=Math.min(1,weights[x+half][z+half]);
            if(f<=0.2f)continue;
            city++;
            if(occupied>=0.3)continue;
            int floors=1+(int)(roll*(int)(lo+(f+0.1f)*(hi-lo)));
            rolled++;
            if(mozu)floors=Math.min(floors,Skyline.limit(1222,x,z,8));
            if(floors>=Skyline.HIGH_RISE){
                high++;
                if(Skyline.rooftop(floors,-1))eight++;
            }
        }
        var walks=new ArrayList<Integer>();int reached=0;
        for(int i=0;i<size-128;i+=8)for(int j=0;j<size;j+=8) {
            if(weights[i][j]>0.2f)continue;
            int n=1;
            while(n<=128&&weights[i+n][j]<=0.2f)n++;
            if(n<=128)reached++;
            walks.add(n*16);
        }
        Collections.sort(walks);
        return new Estimate(size*size,centres,city,rolled,high,eight,(double)radii/centres,
                (margin*2+1)*(margin*2+1),walks.size(),reached,walks.get(walks.size()/2));
    }
    @Test void comparativeLayout() {
        var base=estimate(false);var preset=estimate(true);
        System.out.println("default "+base+" mozu "+preset);
        assertTrue(preset.centres<base.centres*0.7&&preset.city<base.city);
        assertTrue(preset.radius>base.radius&&preset.checks<base.checks);
        assertTrue(preset.high>0&&preset.high*4.0/preset.rolled<base.high*1.0/base.rolled);
        assertEquals(0,base.eight);assertTrue(preset.eight>0&&preset.eight<preset.high);
        assertTrue(preset.p50Blocks>base.p50Blocks&&preset.reached>preset.walks*0.9);
    }
}
