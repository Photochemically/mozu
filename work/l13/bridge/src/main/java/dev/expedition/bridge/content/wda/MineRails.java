package dev.expedition.bridge.content.wda;

import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraftforge.registries.*;

/** No BlockItem or drops. Vanilla rails built by players after generation stay vanilla. */
public final class MineRails {
    private MineRails(){}
    private static RegistryObject<MagmaBlock> rock;
    private static RegistryObject<RailBlock> plain;
    private static RegistryObject<PoweredRailBlock> boost;
    private static final class DriveRail extends PoweredRailBlock {
        // The one-argument Forge constructor creates an activator, not a booster.
        DriveRail(){super(Properties.copy(Blocks.POWERED_RAIL).pushReaction(PushReaction.BLOCK).noLootTable(),true);}
    }
    public static void register(DeferredRegister<Block> blocks){
        rock=blocks.register("mine_magma",()->new MagmaBlock(Properties.copy(Blocks.MAGMA_BLOCK)
                .pushReaction(PushReaction.BLOCK).noLootTable()));
        plain=blocks.register("mine_rail",()->new RailBlock(Properties.copy(Blocks.RAIL)
                .pushReaction(PushReaction.BLOCK).noLootTable()));
        boost=blocks.register("mine_powered_rail",DriveRail::new);
    }
    static BlockState convert(BlockState state){
        if(state.is(Blocks.RAIL))return plain.get().withPropertiesOf(state);
        if(state.is(Blocks.POWERED_RAIL))return boost.get().withPropertiesOf(state);
        return state;
    }
    static MagmaBlock magma(){return rock.get();}
    static BlockState siding(){return plain.get().defaultBlockState();}
    static boolean matches(BlockState state,boolean powered){return state.is(powered?boost.get():plain.get());}
}
