package dev.expedition.bridge.portal;

import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class LandingClaimTest {
    private final UUID a=UUID.randomUUID(),b=UUID.randomUUID();
    private final Object level=new Object();
    private final AABB body=new AABB(0,1,0,1,3,1);

    @Test void nestedTripsReserveTheActualBodyOnlyInTheirOwnWorld(){
        try(var first=LandingClaim.take(a,level,body)){
            assertNotNull(first);
            assertTrue(LandingClaim.permits(a,level,new AABB(0,1,0,1,3,1)));
            assertFalse(LandingClaim.permits(a,level,body.inflate(0.2)));
            assertNull(LandingClaim.take(a,new Object(),body));
            assertNull(LandingClaim.take(b,level,body));
            assertNull(LandingClaim.take(b,level,body.move(0.99,1,0)));
            try(var other=LandingClaim.take(b,new Object(),body)){assertNotNull(other);}
            try(var next=LandingClaim.take(b,level,body.move(1,0,0))){assertNotNull(next);}
            assertTrue(LandingClaim.moving(a));
        }
        assertFalse(LandingClaim.moving(a));assertTrue(LandingClaim.permits(b,level,body));
    }
    @Test void thrownCallbackAndStaleCloseLeaveNoGhostOrEarlyUnlock(){
        var old=LandingClaim.take(a,level,body);
        assertThrows(IllegalStateException.class,()->{
            try(old){throw new IllegalStateException("cancel trip");}
        });
        try(var current=LandingClaim.take(a,level,body)){
            assertNotNull(current);old.close();
            assertNull(LandingClaim.take(b,level,body));
        }
        assertFalse(LandingClaim.moving(a));
    }
}
