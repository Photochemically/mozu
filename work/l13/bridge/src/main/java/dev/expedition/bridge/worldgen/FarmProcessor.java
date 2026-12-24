package dev.expedition.bridge.worldgen;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureEntityInfo;

/** Private, per-placement processor. Only attached to the exact BiC single pool element, never registered globally. */
public final class FarmProcessor extends StructureProcessor {
    public static final FarmProcessor INSTANCE=new FarmProcessor();
    private static final StructureProcessorType<FarmProcessor> TYPE=()->Codec.unit(INSTANCE);
    private FarmProcessor(){}
    @Override protected StructureProcessorType<?> getType(){return TYPE;}
    @Override public StructureEntityInfo processEntity(LevelReader access,BlockPos origin,StructureEntityInfo original,
            StructureEntityInfo current,StructurePlaceSettings settings,StructureTemplate source){
        if(current==null||!(access instanceof WorldGenRegion region)||region.getLevel().dimension()!=Level.OVERWORLD
                ||settings.getMirror()!=Mirror.NONE||!settings.getRotationPivot().equals(BlockPos.ZERO)
                ||source.getSize().getX()!=18||source.getSize().getY()!=10||source.getSize().getZ()!=13)return current;
        var audit=TowerRouting.audit(region.getLevel().getServer());
        boolean routed=audit!=null?audit.routed():TowerRouting.settlements(region.getLevel());
        if(audit==null&&!routed)return current;
        var site=new FarmSite(origin.immutable(),settings.getRotation());
        if(!origin.offset(original.blockPos.rotate(site.rotation())).equals(current.blockPos))return current;
        var tag=site.stamp(current.nbt,original.blockPos,routed);
        return tag==current.nbt?current:new StructureEntityInfo(current.pos,current.blockPos,tag);
    }
}
