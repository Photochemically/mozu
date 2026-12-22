package dev.expedition.bridge.city;

import dev.expedition.bridge.domain.NaturalEntryPlan;
import dev.expedition.bridge.domain.PortalRecord;
import dev.expedition.bridge.portal.EntranceInspection;
import net.minecraft.server.level.ServerLevel;

/** Read the already resident local section only. A ledger entry is not evidence
 * that both door halves and the link survived a save. Never repair on read. */
enum RoofAudit {
    OTHER_SECTION, UNLOADED, RECORD_MISMATCH, BROKEN_HALVES, NO_RIFT, WRONG_TARGET,
    INTACT, CLOSED_CLEAR, CLOSED_REMNANT;

    static RoofAudit classify(boolean closed,EntranceInspection view) {
        if(view.state()==EntranceInspection.State.UNLOADED)return UNLOADED;
        if(closed)return view.doorPresent()||view.riftPresent()?CLOSED_REMNANT:CLOSED_CLEAR;
        return switch(view.state()){
            case INTACT -> INTACT;
            case NO_RIFT -> NO_RIFT;
            case WRONG_TARGET -> WRONG_TARGET;
            default -> BROKEN_HALVES;
        };
    }

    static RoofAudit inspect(ServerLevel level,RoofBook.Section s,PortalRecord portal,NaturalEntryPlan.Type type){
        var site=portal.entrance();
        if(portal.door()!=type||!site.dimension().equals(level.dimension().location().toString()))return RECORD_MISMATCH;
        if((site.x()>>4)!=s.x()||(site.z()>>4)!=s.z())return OTHER_SECTION;
        if(!s.atRoof(site.y()))return RECORD_MISMATCH;
        return classify(portal.phase()==PortalRecord.Phase.CLOSED,EntranceInspection.inspect(level,portal));
    }
}
