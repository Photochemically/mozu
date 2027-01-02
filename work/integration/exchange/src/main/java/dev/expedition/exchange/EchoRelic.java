package dev.expedition.exchange;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Separate identity keeps new drops out of vanilla echo shard recipes. Never rewrite stored inventories. */
final class EchoRelic extends Item {
    private static final DeferredRegister<Item> ITEMS=DeferredRegister.create(ForgeRegistries.ITEMS,"expedition_exchange");
    static final RegistryObject<Item> ITEM=ITEMS.register("weightless_echo",EchoRelic::new);
    static void register(IEventBus bus){ITEMS.register(bus);}
    private EchoRelic(){super(new Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant());}
    @Override public void appendHoverText(ItemStack stack,Level level,List<Component> lines,TooltipFlag flags){
        for(String suffix:new String[]{"use","brake","delay","trail","seat"})
            lines.add(Component.translatable("item.expedition_exchange.weightless_echo."+suffix).withStyle(ChatFormatting.GRAY));
    }
    static void convert(ServerPlayer p,ItemStack held){
        if(held.getCount()!=1){
            LightCourt.hint(p,"请把旧余响单独拿出一枚再转换。");return;
        }
        var data=EchoMemory.upgrade(held.save(new CompoundTag()));
        if(data==null){LightCourt.hint(p,"旧余响附有额外数据，保留原样。");return;}
        var next=ItemStack.of(data);
        if(next.is(ITEM.get()) && next.getCount()==1 && held==p.getMainHandItem()){
            p.setItemInHand(InteractionHand.MAIN_HAND,next);
            LightCourt.hint(p,"余响脱离了碎片。现在可以放心携带。");
        }
    }
    static void catchFall(ServerPlayer p){
        if(!p.isShiftKeyDown() || p.onGround() || p.isPassenger() || p.isFallFlying() || p.getAbilities().flying
                || p.isInWaterOrBubble() || p.isInLava())return;
        var velocity=p.getDeltaMovement();
        var next=EchoMemory.brake(velocity);
        if(next!=velocity){p.setDeltaMovement(next);p.hurtMarked=true;}
    }
}
