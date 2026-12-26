package dev.expedition.bridge.portal;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class MechanicTickTest {
    @Test void skipOrdinaryUnitsWithoutDroppingEitherSideOfGuardOrTimedTraits(){
        assertFalse(MechanicState.needsTick(Set.of()));
        assertFalse(MechanicState.needsTick(Set.of("armor","strong","guard",MechanicState.tag("armor"),MechanicState.tag("symbiosis"))));
        assertTrue(MechanicState.needsTick(Set.of(MechanicState.GUARDED)));
        for(String id: new String[]{"guard","strong","frenzy","adaptation"})
            assertTrue(MechanicState.needsTick(Set.of(MechanicState.tag(id))));
    }

    @Test void dormantCueProjectionThrottlesOnlySteadyState(){
        int asleep=0,fighting=0;
        for(int i=0;i<20;i++){
            if(CombatCueSync.due(i,3,true,false))asleep++;
            if(CombatCueSync.due(i,3,false,false))fighting++;
            assertTrue(CombatCueSync.due(i,3,true,true));
            assertTrue(CombatCueSync.due(i,3,false,true));
        }
        assertEquals(2,asleep);
        assertEquals(10,fighting);
    }
}
