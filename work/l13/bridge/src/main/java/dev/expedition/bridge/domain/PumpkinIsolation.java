package dev.expedition.bridge.domain;

import java.util.OptionalInt;
import java.util.UUID;

/** Decisions for the two BiC altar branches. World and NBT identity checks precede these checks. */
public final class PumpkinIsolation {
    private PumpkinIsolation() {}

    private static boolean live(PortalRecord p) {
        return PumpkinTrigger.pilot(p) && p.phase()==PortalRecord.Phase.READY && p.defeatedBosses().isEmpty()
                && p.pumpkin()!=null && p.pumpkin().state()==PumpkinTrigger.State.JOINED;
    }

    public static boolean activeBoss(PortalRecord p,UUID id,String type) {
        if(!live(p))return false;
        var trigger=p.pumpkin();
        var chain=trigger.chain();
        if(id.equals(chain.acceptedDeath()) || chain.retired(id,type))return false;
        if(trigger.matches(id,type))return true;
        for(var role:PumpkinChain.Role.values()) {
            var entry=chain.get(role);
            if(entry!=null && entry.status()==PumpkinChain.Status.JOINED
                    && entry.entity().equals(id) && chain.type(role).equals(type))return true;
        }
        return false;
    }

    /** Identity of the active saved record matters even for two arenas with the same branch and layout. */
    public static boolean canRegen(PortalRecord from,UUID healer,String healerType,
                                   PortalRecord to,UUID target,String targetType) {
        if(from!=to || !live(from))return false;
        var chain=from.pumpkin().chain();
        var source=chain.minions().get(healer);
        if(source==null || source.state()!=PumpkinMinions.State.ACTIVE || source.kind()!=PumpkinMinions.Kind.MRS
                || !source.kind().type.equals(healerType))return false;
        // The native type filter excludes the headless body and bombs. Never broaden it.
        if(activeBoss(to,target,targetType))return !chain.type(PumpkinChain.Role.BODY).equals(targetType);
        var follower=chain.minions().get(target);
        return follower!=null && follower.state()==PumpkinMinions.State.ACTIVE
                && follower.kind()!=PumpkinMinions.Kind.BOMB && follower.kind().type.equals(targetType);
    }

    /** Property protection survives a split, bomb discard, or missing entity tag. Never authorize
     * a destructive callback merely because the actor is no longer a live combatant. */
    public static boolean protectProperty(boolean tracked,PortalRecord from,PortalRecord at) {
        return tracked || PumpkinTrigger.pilot(from) || PumpkinTrigger.pilot(at);
    }

    /** Only the Lord branch has a boat curse. Check the actual recipient, not the closest player. */
    public static boolean canCurse(PortalRecord from,UUID boss,String type,PortalRecord to,UUID player) {
        return from==to && activeBoss(from,boss,type)
                && from.pumpkin().claim().branch()==PumpkinTrigger.Branch.LORD
                && PocketMovement.active(from,player);
    }

    public enum Cell { OPEN, SUPPORT, BLOCKED }
    @FunctionalInterface public interface Probe { Cell at(int x,int y,int z); }
    @FunctionalInterface public interface Chunks { boolean loaded(int chunkX,int chunkZ); }

    /** Vanilla collision iteration includes neighbours and rounds exact block faces outwards. */
    public static boolean loaded(BlockBounds cells,Chunks chunks) {
        if(cells==null)return false;
        for(int cx=(cells.minX()-2)>>4;cx<=(cells.maxX()+2)>>4;cx++)
            for(int cz=(cells.minZ()-2)>>4;cz<=(cells.maxZ()+2)>>4;cz++)
                if(!chunks.loaded(cx,cz))return false;
        return true;
    }

    /** The requested box includes the row below the feet. Never tunnel through a partial floor. */
    public static OptionalInt landing(BlockBounds pocket,BlockBounds cells,Probe probe) {
        if(cells==null || !pocket.contains(cells) || cells.height()<2)return OptionalInt.empty();
        for(int y=cells.maxY();y>=cells.minY()-3 && y>=pocket.minY();y--) {
            boolean open=false,solid=false;
            for(int x=cells.minX();x<=cells.maxX();x++)for(int z=cells.minZ();z<=cells.maxZ();z++) {
                switch(probe.at(x,y,z)) {
                    case OPEN -> open=true;
                    case SUPPORT -> solid=true;
                    case BLOCKED -> {return OptionalInt.empty();}
                }
                if(solid && (open || y>cells.minY()))return OptionalInt.empty();
            }
            if(solid)return OptionalInt.of(y+1);
        }
        return OptionalInt.empty();
    }
}
