package dev.expedition.bridge.domain;

import java.util.UUID;
import static dev.expedition.bridge.domain.PumpkinChain.Role.*;

/** Only after the server adapter verifies the physical pocket, tags and parent lineage. */
public final class PumpkinFinale {
    private PumpkinFinale() {}
    public enum Return { KEEP, RESUME_DEATH, RETIRE }

    private static PumpkinChain chain(PortalRecord portal) {
        return PumpkinTrigger.pilot(portal) && portal.phase()==PortalRecord.Phase.READY
                && portal.pumpkin()!=null ? portal.pumpkin().chain() : null;
    }
    public static String encounter(PumpkinTrigger.Branch branch) {
        return switch(branch) {
            case SIR -> "bic_pumpkin_sir";
            case LORD -> "bic_pumpkin_lord";
        };
    }
    public static boolean completed(PortalRecord portal) {
        // A one-use gate may be closed after victory. Its final receipt is still final.
        if(PumpkinSite.selected(portal) && (portal.phase()==PortalRecord.Phase.CLOSING
                || portal.phase()==PortalRecord.Phase.CLOSED))
            return portal.defeatedBosses().stream().anyMatch(id->PumpkinSite.matchesDeath(portal,id));
        var chain=chain(portal);
        return chain!=null && chain.acceptedDeath()!=null
                && portal.defeatedBosses().contains(encounter(portal.pumpkin().claim().branch()));
    }
    public static boolean canDie(PortalRecord portal,UUID id,String type) {
        var chain=chain(portal);
        return chain!=null && portal.defeatedBosses().isEmpty() && chain.acceptedDeath()==null
                && chain.joinedHead(id,type);
    }

    /** A cancelled Forge event can leave zero health. Only the superclass dead flag proves acceptance. */
    public static boolean accept(PortalRecord portal,UUID id,String type,boolean accepted,boolean dying) {
        return accepted && dying && canDie(portal,id,type) && portal.pumpkin().chain().acceptDeath(id,type);
    }

    /** Both pinned head classes remove themselves at deathTime == 20. Never infer death from absence. */
    public static boolean finish(PortalRecord portal,UUID id,String type,boolean killed,boolean dying,int deathTime) {
        var chain=chain(portal);
        return killed && dying && deathTime>=20 && chain!=null && chain.joinedHead(id,type)
                && id.equals(chain.acceptedDeath()) && portal.defeatedBosses().isEmpty()
                && portal.recordBossDefeat(encounter(portal.pumpkin().claim().branch()));
    }

    public static Return onReturn(PortalRecord portal,UUID id,String type) {
        var chain=chain(portal);
        if(chain==null || chain.acceptedDeath()==null)return Return.KEEP;
        boolean head=chain.joinedHead(id,type);
        if(!completed(portal))return head && portal.defeatedBosses().isEmpty()?Return.RESUME_DEATH:Return.KEEP;
        // Old chunks may contain a predecessor from before either successful split.
        if(head || chain.retired(id,type))return Return.RETIRE;
        for(var role:new PumpkinChain.Role[]{MOUNT,BODY}) {
            var entry=chain.get(role);
            if(entry!=null && entry.status()==PumpkinChain.Status.JOINED
                    && entry.entity().equals(id) && chain.type(role).equals(type))return Return.RETIRE;
        }
        return Return.KEEP;
    }
}
