package dev.expedition.bridge.portal;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.NaturalEntryPlan.Type;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PoweredBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.registries.*;
import org.dimdev.dimdoors.block.entity.ModBlockEntityTypes;

public final class ExpeditionDoors {
    private static final DeferredRegister<Block> BLOCKS=DeferredRegister.create(ForgeRegistries.BLOCKS,ExpeditionBridge.MOD_ID);
    private ExpeditionDoors(){}

    // No BlockItem: only the managed placement service installs these doors and binds their rifts.
    public static void register(IEventBus bus) {
        for(var type:Type.values())if(type.exclusive())
            BLOCKS.register(ResourceLocation.parse(type.block).getPath(),()->new ExpeditionDoorBlock(type));
        // No item or loot. Keep the vanilla signal on surplus roof lamps, even after a reload.
        BLOCKS.register("temple_power",()->new PoweredBlock(BlockBehaviour.Properties.copy(Blocks.REDSTONE_BLOCK)
                .pushReaction(PushReaction.BLOCK).noLootTable()));
        BLOCKS.register("archive_shelf",()->new Block(BlockBehaviour.Properties.copy(Blocks.BOOKSHELF)
                .pushReaction(PushReaction.BLOCK).noLootTable()));
        BLOCKS.register("aviary_obsidian",()->new Block(BlockBehaviour.Properties.copy(Blocks.OBSIDIAN)
                .pushReaction(PushReaction.BLOCK).noLootTable()));
        for(var block:java.util.List.of(Blocks.DIAMOND_BLOCK,
                Blocks.NETHERITE_BLOCK,
                Blocks.RAW_GOLD_BLOCK,
                Blocks.RAW_IRON_BLOCK,
                Blocks.EMERALD_BLOCK,
                Blocks.LAPIS_BLOCK,
                Blocks.DEEPSLATE_DIAMOND_ORE,
                Blocks.NETHER_GOLD_ORE,
                Blocks.DEEPSLATE_COAL_ORE,
                Blocks.WAXED_COPPER_BLOCK)){
            var name=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block).getPath();
            BLOCKS.register("keep_"+name,()->new Block(BlockBehaviour.Properties.copy(block)
                    .pushReaction(PushReaction.BLOCK).noLootTable()));
        }
        BLOCKS.register("keep_magma_block",()->new net.minecraft.world.level.block.MagmaBlock(
                BlockBehaviour.Properties.copy(Blocks.MAGMA_BLOCK).pushReaction(PushReaction.BLOCK).noLootTable()));
        BLOCKS.register("sky_gold_block",()->new Block(BlockBehaviour.Properties.copy(Blocks.GOLD_BLOCK)
                .pushReaction(PushReaction.BLOCK).noLootTable()));
        BLOCKS.register("sky_coal_block",()->new Block(BlockBehaviour.Properties.copy(Blocks.COAL_BLOCK)
                .pushReaction(PushReaction.BLOCK).noLootTable()));
        BLOCKS.register("sky_bone_block",()->new net.minecraft.world.level.block.RotatedPillarBlock(
                BlockBehaviour.Properties.copy(Blocks.BONE_BLOCK).pushReaction(PushReaction.BLOCK).noLootTable()));
        dev.expedition.bridge.content.wda.MineRails.register(BLOCKS);
        BLOCKS.register(bus);
        bus.addListener(ExpeditionDoors::attachRifts);
    }

    private static void attachRifts(FMLCommonSetupEvent event) {
        event.enqueueWork(()->{
            var rifts=ModBlockEntityTypes.ENTRANCE_RIFT.get();
            for(var type:Type.values())if(type.exclusive()) {
                var block=ForgeRegistries.BLOCKS.getValue(ResourceLocation.parse(type.block));
                if(!(block instanceof ExpeditionDoorBlock))throw new IllegalStateException("Missing expedition door: "+type);
                rifts.addBlock(block);
                if(!rifts.isValid(block.defaultBlockState()))throw new IllegalStateException("Invalid DD rift host: "+type);
            }
        });
    }
}
