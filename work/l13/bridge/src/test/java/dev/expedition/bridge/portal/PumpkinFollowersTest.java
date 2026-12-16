package dev.expedition.bridge.portal;

import net.minecraft.world.entity.Entity.RemovalReason;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PumpkinFollowersTest {
    @Test void unloadAndTransfersNeverReleaseCapacity() {
        assertFalse(PumpkinFollowers.terminal(null));
        for(var reason:RemovalReason.values())
            assertEquals(reason==RemovalReason.KILLED || reason==RemovalReason.DISCARDED,
                    PumpkinFollowers.terminal(reason),reason.name());
    }
}
