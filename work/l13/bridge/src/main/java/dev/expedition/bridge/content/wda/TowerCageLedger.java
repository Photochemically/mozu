package dev.expedition.bridge.content.wda;

import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Non-portable half of the proof. A copied BlockEntityTag never registers a cage. */
final class TowerCageLedger extends SavedData {
    private static final String FILE="expedition_bic_cages";
    static final String TOKEN="expedition_bridge:tower_cage";
    record Binding(UUID portal,UUID token,TowerCageSite site) {}
    private final Map<Long,Binding> entries=new HashMap<>();
    private boolean valid=true;

    static TowerCageLedger get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TowerCageLedger::load,TowerCageLedger::new,FILE);
    }
    void bind(long pos,Binding value) {
        if(!valid)throw new IllegalStateException("Invalid tower cage data");
        entries.put(pos,value);
        setDirty();
    }
    Binding match(long pos,CompoundTag marker) {
        var value=entries.get(pos);
        return valid && value!=null && marker.hasUUID(TOKEN) && value.token.equals(marker.getUUID(TOKEN))?value:null;
    }
    void revoke(long pos) {
        if(valid && entries.remove(pos)!=null)setDirty();
    }
    static TowerCageLedger load(CompoundTag tag) {
        var ledger=new TowerCageLedger();
        try {
            if(tag.getInt("Version")!=1 || !(tag.get("Sites") instanceof ListTag list))
                throw new IllegalArgumentException("Invalid cage ledger");
            for(Tag raw:list) {
                if(!(raw instanceof CompoundTag row) || !row.contains("Pos",Tag.TAG_LONG)
                        || !row.hasUUID("Portal") || !row.hasUUID("Token"))
                    throw new IllegalArgumentException("Invalid cage entry");
                var value=new Binding(row.getUUID("Portal"),row.getUUID("Token"),TowerCageSite.valueOf(row.getString("Site")));
                if(ledger.entries.putIfAbsent(row.getLong("Pos"),value)!=null)
                    throw new IllegalArgumentException("Duplicate cage");
            }
        } catch(IllegalArgumentException bad) {
            // Do not overwrite unreadable evidence. Disable the optional adaptation.
            ledger.valid=false;
            ledger.entries.clear();
        }
        return ledger;
    }
    boolean valid(){return valid;}
    // Only read during a scoped operator audit. Do not create or bind cages from saved tile data.
    List<Long> positions(UUID portal,TowerCageSite site){
        return entries.entrySet().stream().filter(e->e.getValue().portal.equals(portal)&&e.getValue().site==site)
                .map(Map.Entry::getKey).sorted().toList();
    }
    @Override public CompoundTag save(CompoundTag tag) {
        if(!valid)throw new IllegalStateException("Refusing to overwrite invalid cage data");
        var list=new ListTag();
        entries.forEach((pos,value)->{
            var row=new CompoundTag();
            row.putLong("Pos",pos);
            row.putUUID("Portal",value.portal);
            row.putUUID("Token",value.token);
            row.putString("Site",value.site.name());
            list.add(row);
        });
        tag.putInt("Version",1);
        tag.put("Sites",list);
        return tag;
    }
}
