package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import net.minecraft.nbt.*;

/** Only pinned BiC fixtures and the versioned mound. No inference from nearby mobs. */
enum TowerCageSite {
    HOUND(BicPilot.HOUNDS,2,0,3,"dread_hound",null),
    LOWER(BicPilot.LOOKOUT,4,10,4,"restless_spirit",null),
    UPPER(BicPilot.LOOKOUT,3,31,6,"restless_spirit","minecraft:vex"),
    BABY(BicPilot.DARK_TOWER,14,2,12,"baby_skeleton",null),
    DECREPIT(BicPilot.DARK_TOWER,6,9,8,"decrepit_skeleton",null);

    final BicPilot pilot;
    final int x,y,z;
    final String entity,next;
    TowerCageSite(BicPilot pilot,int x,int y,int z,String entity,String next){
        this.pilot=pilot;this.x=x;this.y=y;this.z=z;this.entity="born_in_chaos_v1:"+entity;this.next=next;
    }

    boolean matches(DungeonCatalog.Choice choice) {
        if(pilot==BicPilot.DARK_TOWER && choice!=null && DarkSite.selected(choice.content()))return true;
        if(pilot==BicPilot.LOOKOUT && choice!=null && FleetSite.selected(choice.content())==FleetSite.LOOKOUT)return true;
        if(this==HOUND && choice!=null && HoundLayout.managed(choice.content()))return true;
        return choice!=null && choice.tier()==pilot.tier && choice.content().provider()==DungeonSpec.Provider.BIC
                && pilot.id.equals(choice.content().id()) && pilot.target.equals(choice.content().target());
    }

    private static boolean single(CompoundTag data,String expected) {
        var body=data.getCompound("entity");
        return data.size()==1 && body.size()==1 && expected.equals(body.getString("id"));
    }

    /** Current slot and potential are different SpawnData records. No custom rules or bonus NBT. */
    boolean original(CompoundTag tag,boolean initial) {
        if(!"minecraft:mob_spawner".equals(tag.getString("id"))
                || !tag.contains("Delay",Tag.TAG_SHORT) || (initial && tag.getInt("Delay")!=0)
                || tag.getInt("MinSpawnDelay")!=200 || tag.getInt("MaxSpawnDelay")!=800
                || tag.getInt("SpawnCount")!=4 || tag.getInt("MaxNearbyEntities")!=6
                || tag.getInt("RequiredPlayerRange")!=16 || tag.getInt("SpawnRange")!=4
                || !single(tag.getCompound("SpawnData"),entity)
                || !(tag.get("SpawnPotentials") instanceof ListTag list))return false;
        for(String flag:new String[]{"ignore_conditions","ignore_light","ignore_players","redstone_control",
                                     "no_ai","silent","baby"})
            if(tag.contains(flag) && (!tag.contains(flag,Tag.TAG_BYTE) || tag.getBoolean(flag)))return false;
        if(next==null)return list.isEmpty();
        if(list.size()!=1)return false;
        var potential=list.getCompound(0);
        return potential.size()==2 && potential.getInt("weight")==1 && single(potential.getCompound("data"),next);
    }
}
