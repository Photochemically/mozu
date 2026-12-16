package dev.expedition.bridge.domain;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import static dev.expedition.bridge.domain.PumpkinChain.Role;
import static dev.expedition.bridge.domain.PumpkinTrigger.Branch;

/** The carrier and the encounter outlive the caster. Never rebind a hazard by proximity. */
public final class PumpkinHazard {
    private PumpkinHazard() {}

    public static boolean live(PortalRecord p) {
        return PumpkinTrigger.pilot(p) && p.phase()==PortalRecord.Phase.READY
                && p.destination()!=null && p.defeatedBosses().isEmpty() && p.pumpkin()!=null
                && p.pumpkin().state()==PumpkinTrigger.State.JOINED
                && p.pumpkin().aligned(p.destination());
    }

    /** Only the four original power levels are valid. Invalid values cannot expand the query area. */
    public static int chunkMargin(float power) {
        return power>=3 && power<=6 && power==(int)power?2*(int)power+2:0;
    }

    public record Origin(UUID portal,int pocket,UUID root,UUID carrier) {
        public static Origin of(PortalRecord p,UUID carrier) {
            return new Origin(p.id(),p.pumpkin().pocket(),p.pumpkin().claim().entity(),carrier);
        }

        public boolean matches(PortalRecord p,UUID actual) {
            return live(p) && portal.equals(p.id()) && pocket==p.pumpkin().pocket()
                    && root.equals(p.pumpkin().claim().entity()) && carrier.equals(actual);
        }

        public CompoundTag save() {
            var tag=new CompoundTag();
            tag.putUUID("Portal",portal);
            tag.putInt("Pocket",pocket);
            tag.putUUID("Root",root);
            tag.putUUID("Carrier",carrier);
            return tag;
        }

        public static Origin read(CompoundTag tag) {
            if(!tag.hasUUID("Portal") || !tag.contains("Pocket",Tag.TAG_INT)
                    || !tag.hasUUID("Root") || !tag.hasUUID("Carrier"))return null;
            return new Origin(tag.getUUID("Portal"),tag.getInt("Pocket"),tag.getUUID("Root"),tag.getUUID("Carrier"));
        }
    }

    /** The native callbacks run after discard. Require both accepted children of this exact root. */
    public static boolean transition(PortalRecord p,UUID parent,String type) {
        if(!live(p) || !p.pumpkin().matches(parent,type))return false;
        var chain=p.pumpkin().chain();
        for(var role:new Role[]{Role.MOUNT,Role.RIDER}) {
            var child=chain.get(role);
            if(child==null || child.status()!=PumpkinChain.Status.JOINED || !parent.equals(child.parent()))return false;
        }
        return true;
    }

    public static boolean caster(PortalRecord p,UUID id,String type) {
        if(!live(p) || p.pumpkin().claim().branch()!=Branch.LORD || !PumpkinIsolation.activeBoss(p,id,type))return false;
        return p.pumpkin().matches(id,type) || p.pumpkin().chain().type(Role.BODY).equals(type);
    }

    public static boolean actor(PortalRecord p,UUID id,String type) {
        if(!live(p))return false;
        if(PumpkinIsolation.activeBoss(p,id,type))return true;
        var follower=p.pumpkin().chain().minions().get(id);
        return follower!=null && follower.state()==PumpkinMinions.State.ACTIVE && follower.kind().type.equals(type);
    }

    public static boolean visitor(PortalRecord p,UUID id) {
        return live(p) && PocketMovement.active(p,id);
    }

    /** A fuse is spent after native discard, not after a combat kill or an abandoned reservation. */
    public static boolean discardedBomb(PortalRecord p,UUID id,String type) {
        if(!live(p))return false;
        var e=p.pumpkin().chain().minions().get(id);
        return e!=null && e.kind()==PumpkinMinions.Kind.BOMB && e.kind().type.equals(type)
                && (e.state()==PumpkinMinions.State.REMOVED || e.state()==PumpkinMinions.State.ACTIVE);
    }
}
