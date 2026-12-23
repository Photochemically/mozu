package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import java.util.List;
import java.util.function.BooleanSupplier;
import static dev.expedition.bridge.domain.ApoTowerPilot.*;

record ApoTowerLayout(ApoTowerPilot pilot, BlockPos origin, Rotation rotation, StructureTemplate body,
                      List<ApoTowerFrames.Frame> frames) implements PerimeterLayout {
    static final String LOOT="apotheosis:chests/tome_tower";
    static final List<BlockPos> TRAPS=List.of(new BlockPos(3,17,6),new BlockPos(5,17,6),
            new BlockPos(6,17,4),new BlockPos(6,17,5));

    static WdaTemplatePiece root(ApoTowerPilot pilot,List<WdaTemplatePiece> pieces,WdaStructurePlanner.Environment env) {
        var e=ApoTowerPilot.ENVIRONMENT;
        if(pieces.size()!=1 || !env.equals(new WdaStructurePlanner.Environment(e.firstFreeY(),
                e.padding(),e.rim(),e.foundationDepth(),e.surface())))
            throw new IllegalArgumentException("Expected a single Apotheosis tower on its grass island");
        var root=pieces.get(0);
        if(!pilot.target.equals(root.id()) || root.terrainMatching() || root.origin().getY()+1!=e.firstFreeY())
            throw new IllegalArgumentException("Invalid Apotheosis tower foundation");
        int width=pilot==SPRUCE?11:9;
        root.requireFrame(root.origin(),root.rotation(),width,pilot==MAIN?31:25,width);
        return root;
    }

    @Override public ApoTowerLayout move(int x,int y,int z) {
        return new ApoTowerLayout(pilot,origin.offset(x,y,z),rotation,body,frames);
    }

    // Only the four pinned single pieces use this path. They have no jigsaw connectors, markers
    // or other entities. Keep native block rotation, chest seeds, clipping and update flags.
    void place(IslandPlacementRegion region,BoundingBox clip,RandomSource random) {
        var settings=new StructurePlaceSettings().setRotation(rotation).setBoundingBox(clip)
                .setKnownShape(true).setIgnoreEntities(true).addProcessor(BlockIgnoreProcessor.STRUCTURE_BLOCK)
                .addProcessor(JigsawReplacementProcessor.INSTANCE);
        if(clip.intersects(body.getBoundingBox(settings,origin)) &&
                !body.placeInWorld(region,origin,origin,settings,random,18))
            throw new IllegalStateException("Incomplete Apotheosis tower");
    }

    static BlockPos chest(ApoTowerPilot pilot) {
        return switch(pilot) {
            case SPRUCE -> new BlockPos(3,16,6);
            case LEAF -> new BlockPos(4,23,4);
            case MAIN,SAND -> new BlockPos(6,19,5);
        };
    }

    private BlockPos at(BlockPos local) { return local.rotate(rotation).offset(origin); }
    static boolean soften(ApoTowerPilot pilot,DungeonSpec spec,int tier) {
        return (pilot==MAIN||pilot==SAND)&&pilot.target.equals(spec.target())&&ExternalSiteBatch.candidate(spec)
                &&(tier==1||tier==2);
    }
    // Survey the untouched trap first. Never replace the trapped chest or its table/seed.
    void adaptTrap(ServerLevel world,DungeonSpec spec,int tier) {
        if(!soften(pilot,spec,tier))return;
        var finish=(pilot==MAIN?Blocks.STONE_BRICKS:Blocks.CUT_SANDSTONE).defaultBlockState();
        for(var local:TRAPS) {
            var pos=at(local);
            if(!world.getBlockState(pos).is(Blocks.TNT)||!world.setBlock(pos,finish,18)
                    ||!world.getBlockState(pos).equals(finish))
                throw new IllegalStateException("Tower trap adaptation failed at "+pos);
        }
    }

    private Cell entry(int x) {
        var p=at(new BlockPos(x,1,pilot==SPRUCE?5:4));
        return new Cell(p.getX(),p.getY(),p.getZ());
    }

    @Override public BooleanSupplier survey(ServerLevel world,IslandPlan island,int exits) {
        var probe=new InteriorBlockProbe(world);
        var box=at(chest(pilot));
        boolean trapped=pilot==MAIN || pilot==SAND;
        if(!world.getBlockState(box).is(trapped?Blocks.TRAPPED_CHEST:Blocks.CHEST) ||
                !(world.getBlockEntity(box) instanceof RandomizableContainerBlockEntity chest) ||
                !LOOT.equals(chest.saveWithoutMetadata().getString("LootTable")) ||
                !world.getBlockState(box.above()).is(pilot==SPRUCE?Blocks.BOOKSHELF:Blocks.AIR))
            throw new IllegalStateException("Original tower chest or cover missing");
        if(trapped && (!world.getBlockState(box.below()).is(Blocks.BOOKSHELF) ||
                !TRAPS.stream().allMatch(pos->world.getBlockState(at(pos)).is(Blocks.TNT))))
            throw new IllegalStateException("Tower trap changed during placement");
        int threshold=pilot==SPRUCE?3:1;
        if(pilot!=LEAF && !probe.spruceDoor(entry(threshold),rotation.rotate(pilot==SAND?Direction.WEST:Direction.EAST)))
            throw new IllegalStateException("Missing or misaligned tower door");
        for(int y=1;y<=2;y++) {
            var inside=world.getBlockState(at(new BlockPos(threshold+1,y,pilot==SPRUCE?5:4)));
            if(!inside.isAir())throw new IllegalStateException("Blocked tower threshold");
            if(pilot==LEAF) {
                var gap=world.getBlockState(at(new BlockPos(1,y,4)));
                if(!gap.isAir() && !gap.is(Blocks.VINE))throw new IllegalStateException("Blocked vine entrance");
            }
        }
        var route=new DryPerimeterRoute(island,exits,probe,List.of(),List.of(entry(threshold-1)));
        return route::step;
    }
}
