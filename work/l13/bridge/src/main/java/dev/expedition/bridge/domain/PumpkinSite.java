package dev.expedition.bridge.domain;

import java.util.*;
import static dev.expedition.bridge.domain.PumpkinTrigger.*;

/** Version eleven. The altar and its native followers do not compete with the opening draw. */
public final class PumpkinSite {
    private PumpkinSite(){}
    public static final String ID="expedition_bridge:external_v11/infernal_pumpkin";
    public static final int BOSS_POINTS=12;
    public static final List<Integer> WEIGHTS=List.of(55*399,45*399,35*399,27*399,20*399);
    public static boolean selected(DungeonSpec s){
        return s!=null && s.provider()==DungeonSpec.Provider.BIC && ID.equals(s.id()) && BicPilot.PUMPKIN.target.equals(s.target());
    }
    public static boolean selected(PortalRecord p){
        return p!=null && p.kind()!=PortalKind.GOLD && p.selection()!=null && selected(p.selection().content());
    }
    public static boolean active(PortalRecord p){return selected(p) && p.effectiveTier()==5;}
    /** Applies to natural attempts and optional wave positions, never to saved mobs or the native chain. */
    public static boolean reserveSpawn(PortalRecord p,int x,int z){
        if(!selected(p))return false;
        var altar=p.pumpkin();
        if(p.effectiveTier()==1 || p.phase()!=PortalRecord.Phase.READY || altar==null)return true;
        if(altar.state()!=State.ARMED && !PumpkinFinale.completed(p))return true;
        long dx=(long)x-altar.site().x(),dz=Math.abs((long)z-altar.site().z());
        return Math.abs(dx)<=5 && dz<=5 || dx>5 && dx<=ARENA_RADIUS+7 && dz<=3;
    }
    public static boolean participant(PortalRecord p,UUID player){
        return present(p,player) && p.pumpkin().state()==State.ARMED;
    }
    public static boolean present(PortalRecord p,UUID player){
        return active(p) && p.phase()==PortalRecord.Phase.READY && p.pumpkin()!=null &&
                p.defeatedBosses().isEmpty() && player!=null &&
                p.visits().presence(player)==VisitLedger.Presence.ACTIVE && !p.inLivingSpace(player);
    }

    /** Only the original core, its footing and the two overhead cells. Release on confirmed admission. */
    public static boolean protectedCell(PortalRecord p,PortalRecord.Site s){
        if(p==null || p.pumpkin()==null || p.pumpkin().state()==State.JOINED || !selected(p)
                || p.phase()==PortalRecord.Phase.CLOSED)return false;
        var c=p.pumpkin().site();
        long dy=(long)s.y()-c.y();
        return c.dimension().equals(s.dimension()) && c.x()==s.x() && c.z()==s.z() && dy>=-1 && dy<=2;
    }
    public static int limit(Branch branch){return branch==Branch.LORD?24:12;}
    public static int cost(PumpkinMinions.Kind kind){
        return switch(kind){
            case MR, DUNCE -> 1;
            case SENOR, BOMB -> 2;
            case MRS, BRUISER -> 3;
        };
    }
    // PENDING, retired and unloaded tickets all remain paid. A refused insertion removes its ticket.
    public static int spent(PumpkinMinions minions){
        return minions.entries().stream().mapToInt(e->cost(e.kind())).sum();
    }
    public static boolean affordable(PortalRecord p,PumpkinMinions.Kind kind){
        if(!selected(p))return true;
        var altar=p.pumpkin();
        return active(p) && kind!=null && altar!=null && altar.chain()!=null
                && altar.chain().acceptedDeath()==null && p.defeatedBosses().isEmpty()
                && spent(altar.chain().minions())+cost(kind)<=limit(altar.claim().branch());
    }
    static void validateBinding(PortalRecord p,PumpkinTrigger altar){
        if(altar.actor()!=null && (!active(p) || !p.visits().hasParticipant(altar.actor())))
            throw new IllegalArgumentException("Unknown altar operator");
        if(!selected(p))return;
        if(altar.state()!=State.ARMED && !active(p)
                || altar.chain()!=null && spent(altar.chain().minions())>limit(altar.claim().branch()))
            throw new IllegalArgumentException("Unfunded pumpkin encounter in saved selection");
    }
    static boolean matchesDeath(PortalRecord p,String encounterId){
        var altar=p.pumpkin();
        return active(p) && altar!=null && altar.chain()!=null && altar.chain().acceptedDeath()!=null
                && PumpkinFinale.encounter(altar.claim().branch()).equals(encounterId);
    }
    /** Run after the chain and accepted head identity have both been restored. */
    public static void validateRestored(PortalRecord p){
        if(!selected(p))return;
        boolean built=switch(p.phase()){
            case READY -> true;
            case CLOSING,CLOSED -> p.destination()!=null;
            default -> false;
        };
        if(built && p.pumpkin()==null)throw new IllegalArgumentException("Built altar lacks a binding");
        if(p.bossDropPermit()!=null || p.defeatedBosses().stream().anyMatch(id->!matchesDeath(p,id)))
            throw new IllegalArgumentException("Foreign or premature altar settlement");
    }
}
