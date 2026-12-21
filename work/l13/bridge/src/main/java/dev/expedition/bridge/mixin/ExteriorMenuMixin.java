package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.MenuWindow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import java.util.OptionalInt;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
public abstract class ExteriorMenuMixin implements MenuWindow.Scope {
    @Unique private long expedition$menuEpoch;
    @Override public long expedition$epoch(){return expedition$menuEpoch;}
    @Override public void expedition$changedMenu(){expedition$menuEpoch++;}
    @Unique private MenuWindow expedition$activeMenu;
    @Override public MenuWindow expedition$window(){return expedition$activeMenu;}
    @Override public void expedition$window(MenuWindow current){expedition$activeMenu=current;}

    @Inject(method={"openMenu(Lnet/minecraft/world/MenuProvider;)Ljava/util/OptionalInt;","m_5893_(Lnet/minecraft/world/MenuProvider;)Ljava/util/OptionalInt;"},
        at=@At("HEAD"),remap=false,require=1,allow=1)
    private void expedition$openStart(MenuProvider source,CallbackInfoReturnable<OptionalInt> ci){
        MenuWindow.enter(this);
    }
    @Inject(method={"openMenu(Lnet/minecraft/world/MenuProvider;)Ljava/util/OptionalInt;","m_5893_(Lnet/minecraft/world/MenuProvider;)Ljava/util/OptionalInt;"},
        at=@At(value="INVOKE",target="Lnet/minecraftforge/eventbus/api/IEventBus;post(Lnet/minecraftforge/eventbus/api/Event;)Z"),remap=false,require=1,allow=1)
    private void expedition$openBound(MenuProvider source,CallbackInfoReturnable<OptionalInt> ci){
        MenuWindow.bind((ServerPlayer)(Object)this);
    }
    @Inject(method={"openMenu(Lnet/minecraft/world/MenuProvider;)Ljava/util/OptionalInt;","m_5893_(Lnet/minecraft/world/MenuProvider;)Ljava/util/OptionalInt;"},
        at=@At("RETURN"),remap=false,require=1)
    private void expedition$openEnd(MenuProvider source,CallbackInfoReturnable<OptionalInt> ci){
        MenuWindow.exit((ServerPlayer)(Object)this,this,ci.getReturnValue());
    }
}
