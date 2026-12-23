package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import java.util.*;
import java.util.function.BooleanSupplier;

/** One unmodified rigid mound. The separate sandstone shelter shades the original cage in daylight. */
record HoundLayout(BlockPos origin,Rotation rotation) implements BicLayout {
    static final String RESIDENT="born_in_chaos_v1:dread_hound_not_despawn";
    private static final int RADIUS=10, ROOF=5;

    static HoundLayout inspect(List<WdaTemplatePiece> pieces,WdaStructurePlanner.Environment environment) {
        var root=BicLayout.root(BicPilot.HOUNDS,pieces,environment);
        root.requireFrame(root.origin(),root.rotation(),5,4,5);
        return new HoundLayout(root.origin(),root.rotation());
    }

    @Override public HoundLayout move(int x,int y,int z) {
        return new HoundLayout(origin.offset(x,y,z),rotation);
    }

    @Override public boolean matchesEntities(List<Spawn> actual) {
        return matches(actual,3);
    }

    static boolean managed(DungeonSpec spec){
        return BicPilot.HOUNDS.target.equals(spec.target()) && ExternalSiteBatch.candidate(spec);
    }
    static int residents(DungeonSpec spec,int tier){
        return managed(spec)?Math.min(3,tier-1):3;
    }
    static int cageLimit(int tier){
        return switch(tier){
            case 1,2->0;
            case 3,4,5->tier+1;
            default->throw new IllegalArgumentException("Invalid mound tier");
        };
    }
    List<Spawn> original(){
        return List.of(new Spawn(block(3,1,1),RESIDENT),new Spawn(block(1,1,1),RESIDENT),
                new Spawn(block(3,1,0),RESIDENT));
    }
    boolean keep(BlockPos at,int count){
        int index=original().indexOf(new Spawn(at,RESIDENT));
        if(index<0)throw new IllegalStateException("Unexpected hound resident");
        return index<count;
    }
    boolean matches(List<Spawn> actual,int count){
        return actual.size()==count && new HashSet<>(original().subList(0,count)).equals(new HashSet<>(actual));
    }

    BlockBounds shelter() {
        var c=block(2,0,2);
        return new BlockBounds(-RADIUS,1,-RADIUS,RADIUS,ROOF,RADIUS).move(c.getX(),c.getY(),c.getZ());
    }

    // Face the island's east exit regardless of template rotation. Two wide paths turn around the screen.
    // The roof clears the entire native bounding box, including the template's air blocks.
    void masonry(BoundingBox clip,java.util.function.BiConsumer<BlockPos,Boolean> place) {
        var c=block(2,0,2);
        var b=shelter();
        for(int x=Math.max(clip.minX(),b.minX());x<=Math.min(clip.maxX(),b.maxX());x++)
            for(int z=Math.max(clip.minZ(),b.minZ());z<=Math.min(clip.maxZ(),b.maxZ());z++) {
                int dx=x-c.getX(),dz=Math.abs(z-c.getZ());
                boolean edge=Math.max(Math.abs(dx),dz)==RADIUS;
                boolean screen=dx==7 && dz<=7;
                for(int y=Math.max(clip.minY(),b.minY());y<=Math.min(clip.maxY(),b.maxY());y++) {
                    int h=y-c.getY();
                    if(h!=ROOF && !edge && !screen)continue;
                    if(dx==RADIUS && dz<=1 && h<=3)continue;
                    boolean trim=edge && (h==4 || (dx==RADIUS && dz==2) || (Math.abs(dx)==RADIUS && dz==RADIUS))
                            || screen && (h==4 || dz==7);
                    place.accept(new BlockPos(x,y,z),trim);
                }
            }
    }

    void place(IslandPlacementRegion region,BoundingBox clip) {
        masonry(clip,(pos,trim)->{
            var state=(trim?Blocks.CUT_SANDSTONE:Blocks.SANDSTONE).defaultBlockState();
            if(!region.getBlockState(pos).isAir() || !region.setBlock(pos,state,2|16))
                throw new IllegalStateException("Cannot place hound shelter at "+pos);
        });
    }

    @Override public BooleanSupplier survey(ServerLevel world,IslandPlan island,int exits) {
        return survey(new LookoutProbe(world),island,exits);
    }

    BooleanSupplier survey(TowerRoute.Probe world,IslandPlan island,int exits) {
        var cage=TowerCageSite.HOUND;
        if(!cage.original(world.saved(at(cage.x,cage.y,cage.z)),true))
            throw new IllegalStateException("Missing original hound spawner");
        return new DryPerimeterRoute(island,exits,world,List.of(at(2,1,4)),List.of(at(2,1,5)))::step;
    }
}
