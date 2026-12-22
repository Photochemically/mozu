package dev.expedition.bridge.city;

import dev.expedition.bridge.domain.ExteriorStructure.Footprint;
import dev.expedition.bridge.worldgen.EntranceRetries;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RoofSurveyTest {
    private static final RoofBook.Section S=new RoofBook.Section(new Footprint("test:tower",-1,-2,1,1),-1,-2,71,8,-1);
    private static final RoofSite.Test YES=(x,y,z)->true,NO=(x,y,z)->false;
    private static final int[] X={0,1,0,-1},Z={-1,0,1,0};
    @Test void noLowerFallbackOrConfusionBetweenBlockedOccupiedAndSpacing() {
        int y=S.roof();
        assertEquals(RoofSite.Result.NO_LANE,RoofSite.survey(S,0,(x,z)->y-1,YES,YES,YES).result());
        assertEquals(RoofSite.Result.NO_LANE,RoofSite.survey(S,0,(x,z)->(x+z&1)+y,YES,YES,YES).result());
        var near=RoofSite.survey(S,0,(x,z)->y,NO,YES,YES);
        assertEquals(RoofSite.Result.SPACING,near.result());assertEquals(144,near.spacingChecks());
        assertEquals(0,near.safetyChecks());assertEquals(0,near.occupancyChecks());
        var unsafe=RoofSite.survey(S,0,(x,z)->y,YES,NO,YES);
        assertEquals(RoofSite.Result.UNSAFE,unsafe.result());assertEquals(144,unsafe.safetyChecks());
        assertEquals(0,unsafe.occupancyChecks());
        var crowded=RoofSite.survey(S,0,(x,z)->y,YES,YES,NO);
        assertNull(crowded.site());assertEquals(RoofSite.Result.OCCUPIED,crowded.result());
        assertEquals(144,crowded.spacingChecks());assertEquals(192,crowded.safetyChecks());assertEquals(144,crowded.occupancyChecks());
        var clear=RoofSite.survey(S,2,(x,z)->y,YES,YES,YES);
        assertEquals(RoofSite.Result.READY,clear.result());assertEquals(1,clear.spacingChecks());
        assertEquals(2,clear.safetyChecks());assertEquals(1,clear.occupancyChecks());
        assertEquals(new RoofSite.Spot(-9,119,-25,2),clear.site());
    }
    @Test void bothThreeByThreeFootprintsAreMandatoryAndEveryProbeStaysInTheSection(){
        var centreOnly=RoofSite.survey(S,0,(x,z)->119,YES,(x,y,z)->x==-9&&z==-25,YES);
        assertNull(centreOnly.site());assertEquals(RoofSite.Result.UNSAFE,centreOnly.result());
        Set<Long> seen=new HashSet<>();
        RoofSite.Test patch=(x,y,z)->{
            assertEquals(-1,x>>4);assertEquals(-2,z>>4);
            assertTrue(seen.add(RoofBook.pack(x,z)));
            return true;
        };
        var result=RoofSite.survey(S,0,(x,z)->119,YES,patch,NO);
        assertEquals(192,seen.size());assertEquals(RoofSite.Result.OCCUPIED,result.result());
    }
    // Independent brute force over the full rectangular lanes, including
    // staggered terraces, missing roof pieces and negative chunk coordinates.
    private static RoofSite.Spot reference(int[][] map,int facing,RoofSite.Test space,RoofSite.Test safe,RoofSite.Test empty){
        var options=new ArrayList<RoofSite.Spot>();
        for(int x=2;x<14;x++)for(int z=2;z<14;z++)for(int i=0;i<4;i++){
            int f=(facing+i)&3,y=map[x][z],px=x-16,pz=z-32;
            if(y<119||y>125)continue;
            boolean flat=true;
            for(int a=-1;a<=2;a++)for(int b=-1;b<=1;b++)
                if(map[x+a*X[f]+b*Z[f]][z+a*Z[f]+b*X[f]]!=y)flat=false;
            if(flat&&space.valid(px,y,pz)&&safe.valid(px,y,pz)&&safe.valid(px+X[f],y,pz+Z[f])&&empty.valid(px,y,pz))
                options.add(new RoofSite.Spot(px,y,pz,f));
        }
        options.sort(Comparator.comparingInt(RoofSite.Spot::y).reversed().thenComparingInt(RoofSite.Spot::centreDistance)
                .thenComparingInt(RoofSite.Spot::x).thenComparingInt(RoofSite.Spot::z));
        return options.isEmpty()?null:options.get(0);
    }
    @Test void sameChoiceAsExhaustiveOrderingAcrossTerracesAndDamage() {
        var rng=new Random(1222026);
        for(int round=0;round<256;round++){
            int[][] map=new int[16][16];int side=rng.nextInt(1,16),left=rng.nextInt(117,128),right=rng.nextInt(117,128);
            int f=rng.nextInt(4),k=rng.nextInt();
            for(int x=0;x<16;x++)for(int z=0;z<16;z++)map[x][z]=rng.nextInt(9)==0?116:x<side?left:right;
            RoofSite.Test space=(x,y,z)->(x+k)%3!=0,safe=(x,y,z)->(x+z+k)%5!=0,empty=(x,y,z)->(x-z+k)%7!=0;
            var expected=reference(map,f,space,safe,empty);
            var actual=RoofSite.survey(S,f,(x,z)->map[x&15][z&15],space,safe,empty);
            assertEquals(expected,actual.site(),"round "+round);
        }
    }
    @Test void noHeartbeatLoopAndNoRetryAfterCompletion(){
        var book=new RoofBook(()->{});book.add(S);assertEquals(S,book.poll());
        for(int n=0;n<3;n++){
            book.retry(S,n*20);book.blocked(S,RoofBook.State.OCCUPIED);
            book.resume(n*20+19);assertNull(book.poll());book.resume(n*20+20);assertEquals(S,book.poll());
        }
        book.retry(S,60);book.resume(10000);assertNull(book.poll());
        var tag=new CompoundTag();book.write(tag);var reload=new RoofBook(()->{});reload.read(tag);
        assertEquals(RoofBook.State.OCCUPIED,reload.get(S.chunk()).state());
        reload.resume(10001);assertNull(reload.poll());reload.wake(S.chunk());assertEquals(S,reload.poll());
        reload.retry(S,10002);reload.finish(S);reload.resume(10030);assertEquals(0,reload.ready());
    }
    @Test void retryQueueDeduplicatesAndReleasesOnlyOneSourcePerTick(){
        var retries=new EntranceRetries();List<Long> due=new ArrayList<>();
        retries.later(7,0);retries.later(7,1);retries.later(8,1);retries.later(9,2);
        retries.cancel(8);retries.resume(19,due::add);assertTrue(due.isEmpty());
        retries.resume(60,due::add);assertEquals(List.of(7L),due);
        retries.resume(61,due::add);assertEquals(List.of(7L,9L),due);
    }
}
