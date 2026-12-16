package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import java.util.UUID;
import java.util.function.IntPredicate;

/** The deferred decision is saved inside the same block entity as the original unopened table. */
final class TechClaim {
    static final String KEY="expedition_bridge:tech_supply_v1";
    private TechClaim() {}

    static boolean matches(PortalRecord portal,String target,PortalRecord.Phase phase) {
        return portal!=null && portal.phase()==phase && portal.kind()!=PortalKind.GOLD
                && portal.destination()!=null && TechSupplies.DIMENSION.equals(portal.destination().dimension())
                && portal.selection()!=null && portal.selection().content().provider()==DungeonSpec.Provider.WDA
                && target.equals(portal.structureId()) && target.equals(portal.selection().content().target());
    }

    static boolean stamp(CompoundTag data,PortalRecord portal,TechSupplies.Award award) {
        var site=award.site();
        if(data.contains(KEY) || !matches(portal,portal.structureId(),PortalRecord.Phase.GENERATING)
                || !portal.destination().bounds().contains(site.x(),site.y(),site.z())
                || !TechSupplies.eligible(portal.structureId(),site.table())
                || !TechSupplies.accepts(award.item(),award.count(),portal.effectiveTier()))return false;
        var n=new CompoundTag();
        n.putUUID("Portal",portal.id());n.putInt("Pocket",portal.destination().nativePocketId());
        n.putInt("X",site.x());n.putInt("Y",site.y());n.putInt("Z",site.z());
        n.putString("Table",site.table());n.putInt("Tier",portal.effectiveTier());
        n.putString("Item",award.item());n.putInt("Count",award.count());
        data.put(KEY,n);
        return true;
    }

    static UUID owner(CompoundTag n) {return n.hasUUID("Portal")?n.getUUID("Portal"):null;}

    // Take on the first physical fill, even for a bad/moved marker or a full container. No later make-up roll.
    static TechSupplies.Award take(CompoundTag data,PortalRecord portal,TechSupplies.Site actual) {
        var n=data.getCompound(KEY);
        data.remove(KEY);
        if(portal==null || !portal.id().equals(owner(n)) || !matches(portal,portal.structureId(),PortalRecord.Phase.READY))
            return null;
        for(String key:new String[]{"X","Y","Z","Pocket","Tier","Count"})if(!n.contains(key,Tag.TAG_INT))return null;
        if(n.getInt("X")!=actual.x() || n.getInt("Y")!=actual.y() || n.getInt("Z")!=actual.z()
                || !n.getString("Table").equals(actual.table()) || n.getInt("Tier")!=portal.effectiveTier()
                || n.getInt("Pocket")!=portal.destination().nativePocketId()
                || !portal.destination().bounds().contains(actual.x(),actual.y(),actual.z())
                || !TechSupplies.eligible(portal.structureId(),actual.table())
                || !TechSupplies.accepts(n.getString("Item"),n.getInt("Count"),portal.effectiveTier()))return null;
        return new TechSupplies.Award(actual,n.getString("Item"),n.getInt("Count"));
    }

    static int spareSlot(int size,IntPredicate empty) {
        for(int i=0;i<size;i++)if(empty.test(i))return i;
        return -1;
    }
}
