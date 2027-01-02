package dev.expedition.exchange;

import java.util.EnumSet;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static dev.expedition.exchange.FieldKits.Mode;

/** Native food handles use, hunger, the first effect and consumption. Never poll players. */
public final class CampMeal {
    private CampMeal(){}

    static EnumSet<Mode> equipped(ServerPlayer player){
        try{return Exchange.loaded.field().equipped(FieldWear.read(player));}
        catch(LinkageError|RuntimeException unavailable){return EnumSet.noneOf(Mode.class);}
    }

    // Adjacent campfire, up to one step above/below. No tickets for the search or the ray.
    static boolean warm(ServerPlayer player){
        var world=player.serverLevel();
        BlockPos feet=player.blockPosition();
        for(var target:BlockPos.betweenClosed(feet.offset(-1,-1,-1),feet.offset(1,1,1))){
            var chunk=world.getChunkSource().getChunkNow(target.getX()>>4,target.getZ()>>4);
            if(chunk==null || !CampfireBlock.isLitCampfire(chunk.getBlockState(target)))continue;
            var eye=player.getEyePosition();
            int x=feet.getX(),z=feet.getZ();
            if(!world.hasChunksAt(Math.min(x,target.getX()),feet.getY()-1,Math.min(z,target.getZ()),
                    Math.max(x,target.getX()),feet.getY()+2,Math.max(z,target.getZ())))continue;
            var hit=world.clip(new ClipContext(eye,Vec3.atBottomCenterOf(target).add(0,.2,0),
                ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
            if(hit.getType()==HitResult.Type.BLOCK && hit.getBlockPos().equals(target))return true;
        }
        return false;
    }

    static boolean matches(FieldRation r,ItemStack stack,ServerPlayer p){
        if(stack.isEmpty() || !r.item.equals(SilentParts.key(stack)) || stack.getMaxStackSize()!=16)return false;
        var food=stack.getFoodProperties(p);
        if(food==null || food.getNutrition()!=4 || Float.compare(food.getSaturationModifier(),.4f)!=0
                || !food.canAlwaysEat() || food.isFastFood() || food.isMeat())return false;
        var effects=food.getEffects();
        if(effects.size()!=1 || Float.compare(effects.get(0).getSecond(),1f)!=0)return false;
        var effect=effects.get(0).getFirst();
        return effect!=null && effect.getAmplifier()==0 && effect.getDuration()==20*r.seconds
            && effect.getEffect()==BuiltInRegistries.MOB_EFFECT.get(ResourceLocation.parse(r.effect));
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void finish(LivingEntityUseItemEvent.Finish event){
        if(!Exchange.loaded.rations() || !(event.getEntity() instanceof ServerPlayer p)
                || p instanceof FakePlayer || p.isSpectator() || !p.isAlive())return;
        var stack=event.getItem();
        var r=FieldRation.of(SilentParts.key(stack));
        if(r==null || !matches(r,stack,p))return;
        var type=BuiltInRegistries.MOB_EFFECT.get(ResourceLocation.parse(r.effect));
        var old=type==null?null:p.getEffect(type);
        if(old==null)return;
        WorldEvents.meal(p,r);
        boolean kit=equipped(p).contains(r.mode);
        int duration=r.extension(old.getDuration(),old.getAmplifier(),kit,!kit && warm(p));
        if(duration==0)return;
        if(p.addEffect(new MobEffectInstance(type,duration,0,old.isAmbient(),old.isVisible(),old.showIcon()))){
            p.displayClientMessage(Component.literal((kit?r.mode.title:"营火")+" · "+r.label+" "+duration/20+" 秒")
                .withStyle(ChatFormatting.GOLD),true);
        }
    }
}
