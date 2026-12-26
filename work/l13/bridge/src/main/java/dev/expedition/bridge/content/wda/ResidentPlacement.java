package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;

/** Per-build collector. Only the body's native block writes and successfully admitted villagers reach it. */
final class ResidentPlacement {
    private final PortalRecord portal;
    private final UUID run;
    private final Map<BlockPos,String> sites=new LinkedHashMap<>();
    private final List<ResidentTrace.Person> people=new ArrayList<>();
    private int filtered;
    ResidentPlacement(PortalRecord portal,UUID run){this.portal=portal;this.run=run;}
    void filtered(Entity e){if(e instanceof Villager)filtered++;}
    static boolean obsolete(String target,String dimension,BlockPos pos){
        if(!ResidentTrace.PUB.equals(target)||!SourceDimensions.OVERWORLD.equals(dimension)||pos==null)return false;
        return pos.equals(new BlockPos(-101,-37,-208))||pos.equals(new BlockPos(-94,-32,-210))
                ||pos.equals(new BlockPos(-110,-38,-206));
    }
    static FieldTrace.Point point(BlockPos p){return new FieldTrace.Point(p.getX(),p.getY(),p.getZ());}
    void accepted(Entity e){
        if(!(e instanceof Villager v))return;
        var brain=v.getBrain();
        var potential=brain.getMemory(MemoryModuleType.POTENTIAL_JOB_SITE).orElse(null);
        boolean cleared=potential!=null&&obsolete(portal.structureId(),potential.dimension().location().toString(),potential.pos());
        if(cleared)brain.eraseMemory(MemoryModuleType.POTENTIAL_JOB_SITE);
        v.addTag(FieldOffers.NATIVE);
        var tag=v.getPersistentData();
        tag.putUUID(FieldOffers.PORTAL,portal.id());
        tag.putUUID(FieldOffers.RUN,run);
        people.add(new ResidentTrace.Person(v.getUUID(),point(v.blockPosition()),cleared));
    }
    void wrote(BlockPos pos,BlockState state){
        if(state!=null){
            var b=state.getBlock();
            if(b==Blocks.BARREL||b==Blocks.LECTERN||b==Blocks.BREWING_STAND||b==Blocks.SMOKER
                    ||b==Blocks.CAULDRON||b==Blocks.WATER_CAULDRON||b==Blocks.LAVA_CAULDRON||b==Blocks.POWDER_SNOW_CAULDRON
                    ||b==Blocks.BELL||b==Blocks.FURNACE||b==Blocks.CRAFTING_TABLE||b==Blocks.DAMAGED_ANVIL
                    ||b==Blocks.ANVIL||b==Blocks.CHIPPED_ANVIL
                    ||(b==Blocks.LIME_BED||b==Blocks.CYAN_BED||b==Blocks.LIGHT_GRAY_BED||b==Blocks.LIGHT_BLUE_BED
                    ||b==Blocks.BROWN_BED)&&state.getValue(BedBlock.PART)==BedPart.HEAD){
                sites.put(pos.immutable(),BuiltInRegistries.BLOCK.getKey(b).toString());
                return;
            }
        }
        if(!sites.isEmpty())sites.remove(pos);
    }
    List<BlockPos> fixtures(){return List.copyOf(sites.keySet());}
    void seal(){
        var rows=sites.entrySet().stream().map(e->new ResidentTrace.Site(point(e.getKey()),e.getValue())).toList();
        portal.bindResidentTrace(new ResidentTrace(portal.id(),portal.destination().nativePocketId(),portal.seed(),
                run,portal.structureId(),portal.effectiveTier(),filtered,people,rows));
    }
}
