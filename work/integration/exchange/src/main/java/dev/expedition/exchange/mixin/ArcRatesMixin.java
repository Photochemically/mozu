package dev.expedition.exchange.mixin;

import dev.expedition.exchange.ArcBalance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import blusunrize.immersiveengineering.api.crafting.IngredientWithSize;
import blusunrize.immersiveengineering.common.crafting.ArcRecyclingRecipe;
import com.mojang.datafixers.util.Pair;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.Lazy;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.crafting.ArcRecyclingCalculator",remap=false)
abstract class ArcRatesMixin {
    // A direct factory avoids an auxiliary Args class that Forge cannot resolve in IE's module.
    @Redirect(method="makeRecipe",at=@At(value="NEW",
            target="(Lnet/minecraft/resources/ResourceLocation;Ljava/util/function/Supplier;Ljava/util/List;"+
                "Lblusunrize/immersiveengineering/api/crafting/IngredientWithSize;II)"+
                "Lblusunrize/immersiveengineering/common/crafting/ArcRecyclingRecipe;"),
            remap=false,require=1,allow=1)
    private ArcRecyclingRecipe exchange$rates(ResourceLocation key, Supplier<RegistryAccess> access,
            List<Pair<Lazy<ItemStack>,Double>> outputs, IngredientWithSize input, int time, int energy) {
        return ArcBalance.balance(key,access,outputs,input,time,energy);
    }
}
