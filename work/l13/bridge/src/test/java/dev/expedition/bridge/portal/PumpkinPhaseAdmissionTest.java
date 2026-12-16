package dev.expedition.bridge.portal;

import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.domain.PumpkinChain.Status.*;
import static dev.expedition.bridge.portal.PumpkinPhases.classify;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PumpkinPhaseAdmissionTest {
    @Test void successRequiresTheSameLivingObjectAtTheReservedIdentity() {
        var mob=new Object();
        assertEquals(JOINED,classify(true,mob,mob,true,false,true,true));
        assertEquals(PENDING,classify(true,mob,null,true,false,true,true));
        assertEquals(PENDING,classify(true,mob,new Object(),true,false,true,true));
        assertEquals(PENDING,classify(true,mob,mob,true,false,true,false));
        assertEquals(PENDING,classify(true,mob,mob,true,false,false,true));
        assertEquals(PENDING,classify(true,mob,mob,false,false,true,true));
        assertEquals(PENDING,classify(true,mob,mob,true,true,true,true));
    }

    @Test void onlyUnambiguousRejectionPermitsAutomaticRetry() {
        var mob=new Object();
        assertEquals(REFUSED,classify(false,mob,null,false,false,true,true));
        assertEquals(PENDING,classify(false,mob,mob,false,false,true,true));
        assertEquals(PENDING,classify(false,mob,null,true,false,true,true));
        assertEquals(PENDING,classify(false,mob,null,false,true,true,true));
        assertEquals(PENDING,classify(false,mob,null,false,false,true,false));
        assertEquals(PENDING,classify(false,mob,null,false,false,false,true));
    }
}
