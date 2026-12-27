package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FirstVisitWaitersTest {
    private final UUID portal=UUID.randomUUID(),a=UUID.randomUUID(),b=UUID.randomUUID();
    private final PortalRecord.Site site=new PortalRecord.Site("minecraft:overworld",12,68,14);
    private final FirstVisitWaiters waiters=new FirstVisitWaiters(portal,PortalKind.EXPLORATION);
    private final TravelLedger ledger=new TravelLedger();

    private TravelOperation entry(UUID player) {
        return ledger.begin(player,portal,TravelRoute.EXPLORATION_ENTER,site,site,()->9999);
    }

    @Test void leavingOnceDoesNotAutoDepartWhenPassingAgainAndDoesNotReroll() {
        var first=entry(a);
        var second=entry(b);
        waiters.join(first);waiters.join(second);
        waiters.retain(b::equals);
        waiters.retain(id->true);
        assertFalse(waiters.permits(a,first));
        assertTrue(waiters.permits(b,second));
        var retry=ledger.begin(a,portal,TravelRoute.EXPLORATION_ENTER,site,site,()->fail("second draw"));
        assertSame(first,retry);
        waiters.join(retry);
        assertTrue(waiters.permits(a,retry));
    }

    @Test void staleIntentFailedAttemptAndAnotherPlayersOperationCannotBoard() {
        var stale=entry(a);
        var second=entry(b);
        waiters.join(second);
        assertFalse(waiters.permits(a,stale));
        assertFalse(waiters.permits(a,second));
        assertFalse(waiters.permits(b,null));
        var retryBuild=new FirstVisitWaiters(portal,PortalKind.EXPLORATION);
        assertFalse(retryBuild.permits(b,second));
        var replacement=new TravelLedger().begin(b,portal,TravelRoute.EXPLORATION_ENTER,site,site,()->9999);
        assertFalse(waiters.permits(b,replacement));
        waiters.retain(id->false);
        assertFalse(waiters.permits(b,second));
    }

    @Test void onlyPreparedArrivalsOfThisBuildCanJoin(){
        for(var invalid:List.of(
                new TravelLedger().begin(a,portal,TravelRoute.EXPLORATION_ENTER,site,site,()->0),
                new TravelLedger().begin(a,UUID.randomUUID(),TravelRoute.EXPLORATION_ENTER,site,site,()->9999),
                new TravelLedger().begin(a,portal,TravelRoute.EXPLORATION_EXIT,site,site,()->9999),
                new TravelLedger().begin(a,portal,TravelRoute.UNSTABLE_ENTER,site,site,()->9999)))
            assertThrows(IllegalArgumentException.class,()->waiters.join(invalid));
        var arrival=entry(a);waiters.join(arrival);
        arrival.bindLanding(new PortalRecord.Site("dimdoors:dungeon_pockets",230,72,314));
        arrival.landed(31);
        assertFalse(waiters.permits(a,arrival));
        assertThrows(IllegalArgumentException.class,()->waiters.join(arrival));
    }
}
