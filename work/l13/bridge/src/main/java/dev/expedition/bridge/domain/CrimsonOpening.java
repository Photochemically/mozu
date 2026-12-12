package dev.expedition.bridge.domain;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Server thread only. DD emits one BLOCK_OPEN per use, not one per player in range.
 * Collapse duplicate notifications for either half, but honor a true close/reopen within a tick. */
public final class CrimsonOpening {
    private int tick;
    private final Set<UUID> heard=new HashSet<>();

    public boolean notify(int now,PortalRecord portal,PortalRecord.Site lower,UUID target,
                          boolean opened,boolean isOpen,boolean playerUse) {
        if(tick!=now){heard.clear();tick=now;}
        if(portal==null || !SourceDimensions.OVERWORLD.equals(lower.dimension())
                || portal.door()!=NaturalEntryPlan.Type.CRIMSON || !portal.entrance().equals(lower)
                || !portal.id().equals(target) || opened!=isOpen)return false;
        if(!opened){heard.remove(target);return false;}
        return playerUse && heard.add(target);
    }
}
