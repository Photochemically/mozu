package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.FieldOffers;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.*;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observe completed vanilla resets. Never call restock or change its decision. */
@Mixin(value=Villager.class,remap=false)
public abstract class FieldRestockMixin extends AbstractVillager implements FieldOffers {
    protected FieldRestockMixin(EntityType<? extends AbstractVillager> type,Level level){super(type,level);}
    @Override public MerchantOffers expedition$existingOffers(){return super.offers;}
    @Unique private int expedition$beforeRefill;
    @Inject(method={"rewardTradeXp","m_8058_"},at=@At("RETURN"),require=1,allow=1,remap=false)
    private void expedition$onTrade(net.minecraft.world.item.trading.MerchantOffer trade,CallbackInfo ci){
        FieldOffers.traded((Villager)(Object)this,trade);
    }
    @Inject(method={"restock()V","m_35510_()V"},at=@At("HEAD"),require=1,allow=1,remap=false)
    private void expedition$beforeRestock(CallbackInfo ci){
        expedition$beforeRefill=FieldOffers.used((Villager)(Object)this);
    }
    @Inject(method={"restock()V","m_35510_()V"},at=@At("RETURN"),require=1,allow=1,remap=false)
    private void expedition$afterRestock(CallbackInfo ci){
        FieldOffers.refilled((Villager)(Object)this,expedition$beforeRefill);
        expedition$beforeRefill=0;
    }
}
