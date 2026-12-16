package dev.expedition.bridge.domain;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/** Geometric and identity checks shared by the native teleport and combat callbacks. */
public final class PocketMovement {
    private PocketMovement() {}
    public enum Signal {
        VANISH_KEPT, BURN_KEPT, ROOT_DENIED, ROOT_PREVIEW, ROOT_MOVED, ROOT_MISSED,
        CLONE_MOVED, CLONE_DENIED, SMASH_MOVED, SMASH_DENIED, SMASH_MISSED,
        FIRE_KEPT, LIGHTNING_KEPT, MINION_ADMITTED, MINION_DENIED,
        PUMPKIN_PROBE_DENIED, PUMPKIN_MOVE_DENIED, PUMPKIN_MOVED, PUMPKIN_MOVE_MISSED,
        PUMPKIN_REGEN_DENIED, PUMPKIN_REGEN_APPLIED, PUMPKIN_REGEN_REJECTED,
        PUMPKIN_BOAT_KEPT, PUMPKIN_CURSE_DENIED, PUMPKIN_CURSE_APPLIED, PUMPKIN_CURSE_REJECTED,
        PUMPKIN_SOIL_BLOCKED, PUMPKIN_DECAY_STOPPED,
        PUMPKIN_BOLT_JOINED, PUMPKIN_BOLT_DENIED, PUMPKIN_STRIKE_ALLOWED, PUMPKIN_STRIKE_DENIED,
        PUMPKIN_ATTACK_DENIED, PUMPKIN_FUSE_ARMED, PUMPKIN_FUSE_DENIED, PUMPKIN_BLAST_ATTEMPT,
        PUMPKIN_BLAST_DENIED, PUMPKIN_BLAST_FILTERED, PUMPKIN_FLAME_DENIED
    }

    /** Lifetime is one loaded portal record. No saved references to worlds, players or mobs. */
    public static final class Window {
        private final EnumMap<Signal,Long> counts=new EnumMap<>(Signal.class);
        public void record(Signal signal){counts.merge(signal,1L,Long::sum);}
        public Map<Signal,Long> snapshot(){return Map.copyOf(counts);}
    }

    public static boolean matches(PortalRecord p,UUID portal,int pocket,String dimension) {
        return p!=null && p.phase()==PortalRecord.Phase.READY && p.id().equals(portal)
                && p.destination()!=null && p.destination().nativePocketId()==pocket
                && p.destination().dimension().equals(dimension);
    }

    public static boolean active(PortalRecord p,UUID player) {
        return p.visits().snapshot().get(player)==VisitLedger.Presence.ACTIVE
                && !p.livingVisitors().contains(player) && p.returnAnchor(player)!=null;
    }

    // BlockBounds are inclusive. The top/right faces of an AABB are exclusive.
    public static boolean contains(BlockBounds b,double x0,double y0,double z0,double x1,double y1,double z1) {
        return x0<x1 && y0<y1 && z0<z1 && x0>=b.minX() && y0>=b.minY() && z0>=b.minZ()
                && x1<=b.maxX()+1.0 && y1<=b.maxY()+1.0 && z1<=b.maxZ()+1.0;
    }

    public static boolean request(BlockBounds b,double x,double y,double z) {
        return x>=b.minX() && x<b.maxX()+1.0 && z>=b.minZ() && z<b.maxZ()+1.0
                && y>=b.minY()+1.0 && y<b.maxY()+1.0;
    }

    /** Inclusive touched cells from stable support through the top of the standing body. */
    public static BlockBounds corridor(BlockBounds b,double minX,double minY,double minZ,
                                       double maxX,double maxY,double maxZ) {
        if(!contains(b,minX,minY,minZ,maxX,maxY,maxZ) || minY<b.minY()+1.0)return null;
        return new BlockBounds((int)Math.floor(minX),(int)Math.floor(minY)-1,(int)Math.floor(minZ),
                (int)Math.floor(Math.nextDown(maxX)),(int)Math.floor(Math.nextDown(maxY)),(int)Math.floor(Math.nextDown(maxZ)));
    }

    @FunctionalInterface public interface Cell {
        boolean clear(int x,int y,int z,boolean support);
    }

    public static boolean clear(BlockBounds cells,Cell test) {
        if(cells==null)return false;
        for(int y=cells.minY();y<=cells.maxY();y++)
            for(int z=cells.minZ();z<=cells.maxZ();z++)
                for(int x=cells.minX();x<=cells.maxX();x++)
                    if(!test.clear(x,y,z,y==cells.minY()))return false;
        return true;
    }

    /** Native smash launches the victim 7-8 or 13-14 blocks. Never add a cliff to that drop. */
    public static boolean smash(double dx,double dy,double dz) {
        return Math.abs(dx)<=7.000001 && Math.abs(dz)<=7.000001 && dy>0 && dy<=14.000001;
    }
}
