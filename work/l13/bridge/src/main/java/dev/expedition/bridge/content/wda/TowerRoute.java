package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.InteriorBlockRules.Type;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.state.properties.SlabType;
import java.util.function.BooleanSupplier;

/** Shared read-only checks. Never access a container inventory while its loot table is pending. */
abstract class TowerRoute implements BooleanSupplier {
    interface Probe extends InteriorSiteSearch.Probe {
        boolean slab(Cell p, SlabType half);
        CompoundTag saved(Cell p);
    }

    private final BicLayout layout;
    private final Probe probe;

    TowerRoute(BicLayout layout, Probe probe) {
        this.layout=layout;
        this.probe=probe;
    }

    final void chest(int x,int y,int z,String table) {
        chest(x,y,z,table,false);
    }

    final void chest(int x,int y,int z,String table,boolean originalCobweb) {
        var p=layout.at(x,y,z);
        var tag=probe.saved(p);
        if(!"minecraft:chest".equals(tag.getString("id")) || !originalCobweb && probe.at(p.move(0,1,0))!=Type.AIR
                || !("minecraft:chests/"+table).equals(tag.getString("LootTable")))
            throw new IllegalStateException("Missing, obstructed or changed tower chest at "+p);
    }

    final void barrel(int x,int y,int z,int slots) {
        var p=layout.at(x,y,z);
        var tag=probe.saved(p);
        if(!"minecraft:barrel".equals(tag.getString("id")) || tag.contains("LootTable")
                || tag.getList("Items",Tag.TAG_COMPOUND).size()!=slots)
            throw new IllegalStateException("Missing stocked tower barrel or contents at "+p);
        TowerBarrels.verify(layout,x,y,z,tag);
    }

    final void cage(int x,int y,int z,String current,String candidate) {
        var p=layout.at(x,y,z);
        var tag=probe.saved(p);
        var list=tag.getList("SpawnPotentials",Tag.TAG_COMPOUND);
        if(!"minecraft:mob_spawner".equals(tag.getString("id"))
                || !current.equals(tag.getCompound("SpawnData").getCompound("entity").getString("id"))
                || list.size()!=(candidate==null?0:1)
                || candidate!=null && (list.getCompound(0).getInt("weight")!=1 ||
                    !candidate.equals(list.getCompound(0).getCompound("data").getCompound("entity").getString("id"))))
            throw new IllegalStateException("Missing or changed tower spawner at "+p);
    }

}
