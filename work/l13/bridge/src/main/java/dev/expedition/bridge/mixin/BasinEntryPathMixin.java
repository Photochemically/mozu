package dev.expedition.bridge.mixin;

import com.simibubi.create.content.processing.basin.*;
import dev.expedition.bridge.content.wda.BasinFreight;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import dev.expedition.bridge.content.wda.MillFreight;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.wrapper.CombinedInvWrapper;

@Pseudo
@Mixin(targets="com.simibubi.create.content.processing.basin.BasinBlock",remap=false)
public abstract class BasinEntryPathMixin {
    @Inject(method="lambda$use$2",at=@At("HEAD"),require=1,allow=1)
    private static void expedition$beforeWater(ItemStack held,Level level,Player player,InteractionHand hand,BlockPos pos,BasinBlockEntity tile,CallbackInfoReturnable<InteractionResult> ci){
        dev.expedition.bridge.content.wda.BasinWater.begin(tile,held,player,hand);
    }
    @Inject(method="lambda$use$2",at=@At("RETURN"),require=6,allow=6)
    private static void expedition$afterWater(ItemStack held,Level level,Player player,InteractionHand hand,BlockPos pos,BasinBlockEntity tile,CallbackInfoReturnable<InteractionResult> ci){
        dev.expedition.bridge.content.wda.BasinWater.filled(tile,player,hand);
    }
    @Inject(method="lambda$updateEntityAfterFallOn$3",at=@At("HEAD"),require=1,allow=1)
    private static void expedition$enterBasin(ItemEntity drop,BasinBlockEntity tile,CallbackInfo ci){
        BasinFreight.enter(drop,tile.inputInventory);
    }
    @Inject(method="lambda$updateEntityAfterFallOn$3",at=@At("RETURN"),require=2,allow=2)
    private static void expedition$enteredBasin(ItemEntity drop,BasinBlockEntity tile,CallbackInfo ci){
        BasinFreight.entered(drop);
    }
    @Inject(method="lambda$use$2",at=@At(value="FIELD",target="Lcom/simibubi/create/content/processing/basin/BasinBlockEntity;itemCapability:Lnet/minecraftforge/common/util/LazyOptional;"),require=1,allow=1)
    private static void expedition$beforeTake(ItemStack held,Level level,Player player,InteractionHand hand,BlockPos pos,BasinBlockEntity tile,CallbackInfoReturnable<InteractionResult> ci){
        if(!BasinFreight.observing()||!((Object)tile instanceof BasinFreight.Slots b))return;
        var inv=new CombinedInvWrapper((IItemHandlerModifiable)b.expedition$inputs(),(IItemHandlerModifiable)b.expedition$outputs());
        MillFreight.beforeTake(tile,player,inv,inv);
    }
    @Inject(method="lambda$use$2",at=@At("TAIL"),require=1,allow=1)
    private static void expedition$afterTake(ItemStack held,Level level,Player player,InteractionHand hand,BlockPos pos,BasinBlockEntity tile,CallbackInfoReturnable<InteractionResult> ci){
        MillFreight.taken(tile,player);
    }
}
