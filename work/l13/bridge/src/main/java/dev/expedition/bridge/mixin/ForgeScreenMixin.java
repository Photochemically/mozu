package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.MenuWindow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.network.FriendlyByteBuf;
import java.util.function.Consumer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The two convenience overloads delegate to this one. Only enter after validating the payload. */
@Mixin(value=net.minecraftforge.network.NetworkHooks.class,remap=false)
public abstract class ForgeScreenMixin {
    @org.spongepowered.asm.mixin.Unique private static final String OPEN="openScreen(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/MenuProvider;Ljava/util/function/Consumer;)V";
    @Inject(method=OPEN,at={
        @At(value="INVOKE",target="Lnet/minecraft/world/MenuProvider;createMenu(ILnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/entity/player/Player;)Lnet/minecraft/world/inventory/AbstractContainerMenu;"),
        @At(value="INVOKE",target="Lnet/minecraft/world/MenuProvider;m_7208_(ILnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/entity/player/Player;)Lnet/minecraft/world/inventory/AbstractContainerMenu;")
    },require=1,allow=1)
    private static void expedition$screenStart(ServerPlayer p,MenuProvider provider,Consumer<FriendlyByteBuf> extra,CallbackInfo ci){
        MenuWindow.enterForge((MenuWindow.Scope)(Object)p);
    }
    @Inject(method=OPEN,at=@At(value="INVOKE",target="Lnet/minecraftforge/eventbus/api/IEventBus;post(Lnet/minecraftforge/eventbus/api/Event;)Z"),require=1,allow=1)
    private static void expedition$screenBound(ServerPlayer p,MenuProvider provider,Consumer<FriendlyByteBuf> extra,CallbackInfo ci){
        MenuWindow.bind(p);
    }
    @Inject(method=OPEN,at=@At("RETURN"),require=3,allow=3)
    private static void expedition$screenEnd(ServerPlayer p,MenuProvider provider,Consumer<FriendlyByteBuf> extra,CallbackInfo ci){
        if(!p.level().isClientSide)MenuWindow.exitForge(p);
    }
}
