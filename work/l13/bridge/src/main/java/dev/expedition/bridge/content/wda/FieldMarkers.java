package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import net.minecraft.nbt.*;
import java.util.*;

/** Read landmarks from the pinned, unrotated original. Tombstone names do not follow a uniform rule. */
final class FieldMarkers {
    private FieldMarkers(){}
    enum Role { STATION, BED, CRATE, MEMORIAL, STOCK, SHELL }
    record Mark(FieldTrace.Point at,Role role,String block,String slave){}
    static String station(String job){
        return "immersiveengineering:"+switch(job){
            case "engineer" -> "turntable";
            case "machinist" -> "craftingtable";
            case "electrician" -> "circuit_table";
            case "outfitter" -> "shader_banner";
            case "gunsmith" -> "workbench";
            default -> throw new IllegalArgumentException("Unknown career");
        };
    }
    static List<Mark> read(CompoundTag root,FieldTrace.Plot plot){
        var palette=root.getList("palette",Tag.TAG_COMPOUND);
        var blocks=root.getList("blocks",Tag.TAG_COMPOUND);
        var result=new ArrayList<Mark>();
        var taken=new HashSet<FieldTrace.Point>();
        var t=plot.template();
        String station=t.house()?station(t.id().substring(t.id().indexOf('_')+1)):"";
        var bounds=plot.bounds();
        for(Tag entry:blocks){
            var block=(CompoundTag)entry;
            var state=palette.getCompound(block.getInt("state"));
            var name=state.getString("Name");
            var tag=block.getCompound("nbt");
            Role role;
            if(t.house()&&name.equals(station))role=Role.STATION;
            else if(t.house()&&tag.getString("id").equals("minecraft:bed"))role=Role.BED;
            else if(t.house()&&tag.getString("id").equals("immersiveengineering:woodencrate"))role=Role.CRATE;
            else if(!t.house()&&name.startsWith("born_in_chaos_v1:tombstone_"))role=Role.MEMORIAL;
            else if(!t.house()&&!tag.getList("Items",Tag.TAG_COMPOUND).isEmpty())role=Role.STOCK;
            else if(name.endsWith("_planks")||name.endsWith("_bricks")||name.endsWith(":bricks")
                    ||name.endsWith("_slab")||name.endsWith("sandstone")||name.endsWith("cobblestone")
                    ||name.endsWith("_log")||name.equals("immersiveengineering:treated_wood_horizontal"))role=Role.SHELL;
            else continue;
            var pos=block.getList("pos",Tag.TAG_INT);
            var at=plot.origin().offset(pos.getInt(0),pos.getInt(1),pos.getInt(2));
            if(pos.size()!=3||!bounds.contains(at.x(),at.y(),at.z())||!taken.add(at))
                throw new IllegalArgumentException("Invalid field landmark");
            result.add(new Mark(at,role,name,state.getCompound("Properties").getString("multiblockslave")));
        }
        int stations=station.endsWith(":workbench")||station.endsWith(":circuit_table")?2:1;
        if(t.house()?count(result,Role.STATION)!=stations||count(result,Role.BED)!=2||count(result,Role.CRATE)!=2
                :count(result,Role.MEMORIAL)!=1||count(result,Role.STOCK)==0)
            throw new IllegalArgumentException("Missing landmarks in "+t.id());
        return List.copyOf(result);
    }
    static long count(List<Mark> marks,Role role){
        return marks.stream().filter(m->m.role()==role).count();
    }
}
