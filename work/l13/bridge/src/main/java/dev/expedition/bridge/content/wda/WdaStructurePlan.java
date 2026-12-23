package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pools.JigsawJunction;
import java.util.*;

/** Owns a complete native piece graph. Relocation preserves the original elements, processors and junctions. */
public final class WdaStructurePlan {
    private final ResourceLocation id;
    private StructureStart start;
    private IslandPlan island;
    private final boolean boarding;
    private final DungeonSpec.EntryMode entryMode;
    private List<InteriorRoom> interiorRooms;
    private MechanicalBridgeLayout gateBridges;
    private BlimpLadderLayout ladder;
    private MushroomMineLayout mine;
    private ScorchedWellLayout well;
    private TyphonDiveLayout dive;
    private LighthouseLayout lighthouse;
    private PerimeterLayout perimeterLayout;
    private PlagueLayout plague;
    private KayraLayout kayra;
    KayraLayout kayra(){return kayra;}
    WdaStructurePlan kayra(KayraLayout value){
        if((KayraSite.target(id.toString())&&entryMode==DungeonSpec.EntryMode.START_ROOM)!=(value!=null)||relocated||kayra!=null)
            throw new IllegalArgumentException("Unexpected keep attachment");
        kayra=value;return this;
    }
    private SkyLayout sky;
    SkyLayout sky(){return sky;}
    WdaStructurePlan sky(SkyLayout layout){
        if((SkySite.find(id.toString())!=null)!=(layout!=null)||relocated||sky!=null)
            throw new IllegalArgumentException("Unexpected airship attachment");
        sky=layout;
        return this;
    }
    private AviaryLayout aviary;
    AviaryLayout aviary(){return aviary;}
    WdaStructurePlan aviary(AviaryLayout layout){
        if(AviarySite.target(id.toString())!=(layout!=null)||relocated||aviary!=null)
            throw new IllegalArgumentException("Unexpected aviary attachment");
        aviary=layout;
        return this;
    }
    private MiningLayout mining;
    MiningLayout mining(){return mining;}
    WdaStructurePlan mining(MiningLayout layout){
        if(MiningSite.target(id.toString())!=(layout!=null)||relocated||mining!=null)
            throw new IllegalArgumentException("Unexpected mining attachment");
        mining=layout;
        return this;
    }
    private FoundryLayout foundry;
    FoundryLayout foundry(){return foundry;}
    WdaStructurePlan foundry(FoundryLayout layout){
        if(FoundrySite.target(id.toString())!=(layout!=null)||relocated||foundry!=null)
            throw new IllegalArgumentException("Unexpected foundry attachment");
        foundry=layout;
        return this;
    }
    private List<WdaLootRepair.Site> lootSites;
    private boolean relocated;
    WdaStructurePlan(ResourceLocation id,StructureStart start,IslandPlan island,boolean boarding,DungeonSpec.EntryMode entryMode,List<InteriorRoom> rooms,MechanicalBridgeLayout gateBridges,BlimpLadderLayout ladder,MushroomMineLayout mine,ScorchedWellLayout well,TyphonDiveLayout dive,LighthouseLayout lighthouse,PerimeterLayout perimeterLayout,PlagueLayout plague,List<WdaLootRepair.Site> lootSites) {
        this.lootSites=List.copyOf(lootSites);
        if(entryMode==DungeonSpec.EntryMode.START_DECK && AerialContentPolicy.needsGateBridge(id.toString()) && gateBridges==null)
            throw new IllegalArgumentException("Mechanical aerial entry requires its original connected bridges");
        this.id=id;this.start=start;this.island=island;this.boarding=boarding;this.entryMode=entryMode;this.interiorRooms=List.copyOf(rooms);
        this.gateBridges=gateBridges;
        if((entryMode==DungeonSpec.EntryMode.START_LADDER)!=(ladder!=null))throw new IllegalArgumentException("Missing or unexpected ladder route");
        this.ladder=ladder;
        if((entryMode==DungeonSpec.EntryMode.START_MINE)!=(mine!=null))throw new IllegalArgumentException("Missing or unexpected sparse mine route");
        this.mine=mine;
        if((entryMode==DungeonSpec.EntryMode.START_WELL)!=(well!=null))throw new IllegalArgumentException("Missing or unexpected original well route");this.well=well;
        if((entryMode==DungeonSpec.EntryMode.SHORE_DIVE)!=(dive!=null))throw new IllegalArgumentException("Missing or unexpected seabed approach");this.dive=dive;
        this.lighthouse = lighthouse;
        this.perimeterLayout = perimeterLayout;
        this.plague = plague;
    }
    public ResourceLocation id() { return id; }
    public StructureStart start() { return start; }
    public IslandPlan island() { return island; }
    public boolean boarding(){return boarding;}
    public DungeonSpec.EntryMode entryMode(){return entryMode;}
    public List<InteriorRoom> interiorRooms(){return interiorRooms;}
    public MechanicalBridgeLayout gateBridges(){return gateBridges;}
    public BlimpLadderLayout ladder(){return ladder;}
    public MushroomMineLayout mine(){return mine;}
    public ScorchedWellLayout well(){return well;}
    public TyphonDiveLayout dive(){return dive;}
    public LighthouseLayout lighthouse() { return lighthouse; }
    PerimeterLayout perimeterLayout() { return perimeterLayout; }
    PlagueLayout plague() { return plague; }
    List<WdaLootRepair.Site> lootSites() { return lootSites; }
    public void relocateTo(BlockBounds allocatedContent) {
        if(relocated)throw new IllegalStateException("Plan already assigned to a pocket");
        var original=island.completeBounds();
        int x=Math.subtractExact(allocatedContent.minX(),original.minX());
        int y=Math.subtractExact(allocatedContent.minY(),original.minY());
        int z=Math.subtractExact(allocatedContent.minZ(),original.minZ());
        if(!original.move(x,y,z).equals(allocatedContent))throw new IllegalArgumentException("Reservation changed content dimensions");
        var pieces=start.getPieces();
        for(var piece:pieces) {
            var pool=(PoolElementStructurePiece)piece;
            List<JigsawJunction> moved=new ArrayList<>();
            for(var j:pool.getJunctions())moved.add(new JigsawJunction(Math.addExact(j.getSourceX(),x),
                    Math.addExact(j.getSourceGroundY(),y),Math.addExact(j.getSourceZ(),z),j.getDeltaY(),j.getDestProjection()));
            piece.move(x,y,z);
            // Vanilla move() does NOT move junction coordinates.
            pool.getJunctions().clear();moved.forEach(pool::addJunction);
        }
        // Rebuild to invalidate the cached bounds and keep the persisted start chunk inside our reservation.
        var anchor=new ChunkPos(pieces.get(0).getBoundingBox().getCenter());
        start=new StructureStart(start.getStructure(),anchor,0,new PiecesContainer(pieces));
        island=island.move(x,y,z);interiorRooms=interiorRooms.stream().map(r->r.move(x,y,z)).toList();
        if(gateBridges!=null)gateBridges=gateBridges.move(x,y,z);
        if(ladder!=null)ladder=ladder.move(x,y,z);
        if(mine!=null)mine=mine.move(x,y,z);
        if(well!=null)well=well.move(x,y,z);
        if(dive!=null)dive=dive.move(x,y,z);
        if (lighthouse != null) lighthouse = lighthouse.move(x, y, z);
        if (perimeterLayout != null) perimeterLayout = perimeterLayout.move(x,y,z);
        if(kayra!=null)kayra=kayra.move(x,y,z);
        if(sky!=null)sky=sky.move(x,y,z);
        if(aviary!=null)aviary=aviary.move(x,y,z);
        if(mining!=null)mining=mining.move(x,y,z);
        if(foundry!=null)foundry=foundry.move(x,y,z);
        if (plague != null) plague = plague.move(x,y,z);
        if (!lootSites.isEmpty()) lootSites=lootSites.stream().map(site->site.move(x,y,z)).toList();
        relocated=true;
    }
    static BlockBounds bounds(BoundingBox box) {
        return new BlockBounds(box.minX(),box.minY(),box.minZ(),box.maxX(),box.maxY(),box.maxZ());
    }
}
