package dev.expedition.bridge.content.wda;

import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.ServerLevelAccessor;

/** A template pumpkin is scenery. Its neighbours can still be in an unplaced clip. */
public final class TemplateDecor {
    private TemplateDecor(){}
    private record Write(Object level,BlockPos pos,Object state){}
    private static final ThreadLocal<Write> WRITING=new ThreadLocal<>();

    static boolean place(Object level,BlockPos pos,Object state,BooleanSupplier write){
        var outer=WRITING.get();
        WRITING.set(new Write(level,pos.immutable(),state));
        try{return write.getAsBoolean();}
        finally{
            if(outer==null)WRITING.remove();
            else WRITING.set(outer);
        }
    }
    public static boolean decorative(Object level,BlockPos pos,Object state){
        var current=WRITING.get();
        return current!=null && current.level==level && current.state==state && current.pos.equals(pos);
    }

    // Vanilla has already copied the template tag and transformed Pos. TileXYZ can
    // still point at the author's original world. The surveyed anchor is applied
    // afterwards by entityInClip; never mutate the cached template or a save.
    public static void beforeEntity(ServerLevelAccessor level,CompoundTag copy){
        if(level instanceof IslandPlacementRegion r && (r.kayraSlices!=null || r.hasGallery()))alignPainting(copy);
    }
    static void alignPainting(CompoundTag copy){
        if(!"minecraft:painting".equals(copy.getString("id")))return;
        var xyz=copy.getList("Pos",Tag.TAG_DOUBLE);
        if(xyz.size()!=3)return;
        var p=BlockPos.containing(xyz.getDouble(0),xyz.getDouble(1),xyz.getDouble(2));
        copy.putInt("TileX",p.getX());copy.putInt("TileY",p.getY());copy.putInt("TileZ",p.getZ());
    }
}
