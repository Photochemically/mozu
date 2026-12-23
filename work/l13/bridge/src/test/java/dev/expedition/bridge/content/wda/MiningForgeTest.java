package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.junit.jupiter.api.Assertions.*;

/** Check the Forge fork actually on the compile classpath without starting the game. */
class MiningForgeTest {
    private static final String BOOST="net/minecraft/world/level/block/PoweredRailBlock";
    private ClassNode read(String name) throws Exception {
        var node=new ClassNode();
        try(var in=Objects.requireNonNull(getClass().getResourceAsStream("/"+name+".class"))){
            new ClassReader(in).accept(node,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        }
        return node;
    }
    private static boolean checksPower(ClassNode c,String method){
        return c.methods.stream().filter(m->m.name.equals(method))
            .flatMap(m->Arrays.stream(m.instructions.toArray()))
            .anyMatch(i->i instanceof MethodInsnNode call&&call.owner.equals(BOOST)&&call.name.equals("isActivatorRail"));
    }
    @Test void driveTrackUsesBoosterConstructorAndForgeRecognizesSubclasses() throws Exception{
        var block=read(BOOST);
        var drive=read("dev/expedition/bridge/content/wda/MineRails$DriveRail");
        assertEquals(BOOST,drive.superName);
        var call=drive.methods.stream().filter(m->m.name.equals("<init>"))
            .flatMap(m->Arrays.stream(m.instructions.toArray())).filter(i->i instanceof MethodInsnNode c
                &&c.name.equals("<init>")&&c.owner.equals(BOOST)&&c.desc.endsWith(";Z)V")).findFirst().orElseThrow();
        assertEquals(Opcodes.ICONST_1,call.getPrevious().getOpcode());
        assertTrue(checksPower(block,"isSameRailWithPower"));
        assertTrue(checksPower(read("net/minecraft/world/entity/vehicle/AbstractMinecart"),"moveAlongTrack"));
    }
    @Test void trackDropsAreDisabledOnlyOnMineRegistrations() throws Exception{
        var paths=List.of("MineRails","MineRails$DriveRail");
        long disabled=0;
        for(var name:paths)for(var m:read("dev/expedition/bridge/content/wda/"+name).methods)
            for(var i:m.instructions)if(i instanceof MethodInsnNode call&&call.name.equals("noLootTable"))disabled++;
        assertEquals(3,disabled);
        for(String id:List.of("minecraft:rail","minecraft:powered_rail","expedition_bridge:mine_rail","expedition_bridge:mine_powered_rail")){
            assertEquals(InteriorBlockRules.Type.PASSABLE,InteriorBlockRules.classify(id,"",false,false));
            assertEquals(InteriorBlockRules.Type.BLOCKED,InteriorBlockRules.classify(id,"",true,false));
        }
    }
    @Test void nativeRootsAndVanillaMineSubtableNeverProduceUnpricedBaseRewards(){
        for(String path:("brown_mushroom red_mushroom baked_potato music_disc_13 coal gold_ore iron_ore iron_ingot "+
                "diamond_pickaxe stone_pickaxe iron_pickaxe golden_pickaxe diamond_chestplate diamond_leggings "+
                "diamond_helmet diamond_boots iron_chestplate iron_leggings iron_helmet iron_boots slime_ball "+
                "emerald diamond gold_ingot golden_apple enchanted_golden_apple name_tag book enchanted_book "+
                "redstone lapis_lazuli bread glow_berries melon_seeds pumpkin_seeds beetroot_seeds rail "+
                "powered_rail detector_rail activator_rail torch").split(" ")){
            String key="minecraft:"+path;
            for(int tier=1;tier<=5;tier++){
                var base=BuildingBudget.quote(tier,key,0,false,null,true);
                var price=MiningSite.price(tier,key,null,base);
                assertTrue(price==BuildingBudget.Offer.BLOCK||price.price()>0,key+" at tier "+tier);
            }
        }
        assertSame(BuildingBudget.Offer.BLOCK,MiningSite.price(2,"minecraft:iron_pickaxe","apotheosis:mythic",BuildingBudget.Offer.PASS));
    }
}
