package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.Tags;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.joml.Vector3f;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.FieldLens.Surface;

/** Server-only, private cues. No chunk tickets, block entities, global particles or compass writes. */
public final class FieldSurvey {
    private static final FieldMarks marks=new FieldMarks();
    private static String dimension(ServerPlayer p){return p.level().dimension().location().toString();}
    private static int now(ServerPlayer p){return p.serverLevel().getServer().getTickCount();}
    private static FieldMarks.Mark current(ServerPlayer p){return marks.current(p.getUUID(),dimension(p),now(p));}
    static void stop(){marks.reset();}

    // Per-use only. A mutable DDA cursor must never be retained in the cache.
    private static FieldLens.Lookup view(ServerLevel level,Set<Mode> modes,boolean submerged,FieldFind powder){
        var cells=new HashMap<BlockPos,Surface>();
        return pos->{
            var found=cells.get(pos);
            if(found!=null)return found;
            var sample=surface(level,pos,modes,submerged,powder);
            cells.put(pos.immutable(),sample);
            return sample;
        };
    }
    private static Surface surface(ServerLevel level,BlockPos pos,Set<Mode> modes,boolean submerged,FieldFind powder){
        if(level.isOutsideBuildHeight(pos)||!level.getWorldBorder().isWithinBounds(pos))return Surface.UNKNOWN;
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(chunk==null)return Surface.UNKNOWN;
        var state=chunk.getBlockState(pos);
        if(state.isAir()||state.is(Blocks.WATER)||state.is(Blocks.BUBBLE_COLUMN))return Surface.AIR;
        var id=BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        boolean ore=state.is(Tags.Blocks.ORES);
        if(powder==null)return Surface.block(modes,id,ore,submerged);
        return powder.sees(id,ore,submerged)?new Surface(FieldLens.Stop.WALL,powder.mode,id):Surface.WALL;
    }
    static boolean compass(ItemStack stack){
        if(!stack.is(Items.COMPASS))return false;
        var tag=stack.getTag();
        return tag==null || !tag.contains("LodestonePos") && !tag.contains("LodestoneDimension") && !tag.contains("LodestoneTracked");
    }
    private static void hint(ServerPlayer p,String text){
        p.displayClientMessage(Component.literal(text).withStyle(ChatFormatting.AQUA),true);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void use(LivingEntityUseItemEvent.Tick event){
        if(!(event.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer || p.isSpectator() || !p.isAlive()
                || !event.getItem().is(Items.SPYGLASS) || event.getItem().getUseDuration()-event.getDuration()!=FieldLens.DELAY
                || !p.isUsingItem())return;
        if(BestiaryWatch.observe(p,event))return;
        if(DiscoveryDesk.enabled() && p.isShiftKeyDown() && p.getUsedItemHand()==InteractionHand.MAIN_HAND
                && p.getOffhandItem().is(Items.BRUSH)){
            DiscoveryDesk.copy(p);
            return;
        }
        if(Exchange.loaded.finds() && p.isShiftKeyDown() && p.getUsedItemHand()==InteractionHand.MAIN_HAND){
            var stack=p.getOffhandItem();
            var powder=stack.isEmpty()?null:FieldFind.of(SilentParts.key(stack));
            if(powder!=null){
                survey(p,stack,powder);
                return;
            }
        }
        if(!FieldWear.available())return;
        var modes=Exchange.loaded.field().equipped(FieldWear.read(p));
        if(modes.isEmpty())return;
        if(p.isShiftKeyDown() && p.getUsedItemHand()==InteractionHand.MAIN_HAND && compass(p.getOffhandItem())){
            marks.remember(p.getUUID(),dimension(p),p.blockPosition(),now(p));
            hint(p,"已记下脚下位置 · 主手拿普通指南针查看方向 · 保留十分钟");
            return;
        }
        boolean wet=p.isUnderWater();
        if(!wet && modes.remove(Mode.DIVE) && modes.isEmpty()){
            hint(p,"打捞 · 潜入水中再举镜");
            return;
        }
        var eye=p.getEyePosition();
        var level=p.serverLevel();
        var scan=FieldLens.scan(eye,p.getLookAngle(),view(level,modes,wet,null));
        var hit=scan.hit();
        if(hit==null){
            hint(p,scan.incomplete()?"视野未完整加载 · 靠近后再观察":"32 格内没有可辨认的目标 · 对准露出的表面再举镜");
            return;
        }
        var block=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(hit.id()));
        int rgb=hit.mode().tint;
        p.displayClientMessage(Component.literal(hit.mode().title+" · ").append(block.getName())
            .append(" · "+Math.round(hit.distance())+" 格").withStyle(s->s.withColor(rgb)),true);
        cue(p,hit);
    }

    private static void survey(ServerPlayer p,ItemStack stack,FieldFind powder){
        var item=stack.getItem();
        if(p.getCooldowns().isOnCooldown(item)){hint(p,"稍等片刻再举镜");return;}
        boolean wet=p.isUnderWater();
        if(powder==FieldFind.DIVE && !wet){hint(p,"沉潮粉 · 潜入水中再举镜，未消耗");return;}
        boolean kit=CampMeal.equipped(p).contains(powder.mode);
        var result=FieldLens.sweep(p.getEyePosition(),p.getLookAngle(),view(p.serverLevel(),Set.of(),wet,powder),kit,
            DiscoveryDesk.trained(p,powder.mode));
        if(result.hits().isEmpty()){
            hint(p,(result.incomplete()?"视野未完整加载":FieldLens.range(kit)+" 格内未辨认到目标")+" · 未消耗");
            return;
        }
        // Charge once after a positive observation. Never modify a swapped stack.
        if(p.getOffhandItem()!=stack || stack.isEmpty() || !stack.is(item))return;
        boolean spend=result.spend(p.getAbilities().instabuild);
        if(spend){
            stack.shrink(1);
            p.getInventory().setChanged();
            JourneyLog.powder(p,powder);
        }
        p.getCooldowns().addCooldown(item,20);
        var lead=result.hits().get(0);
        int rgb=powder.mode.tint;
        var msg=Component.literal(powder.mode.title+" · "+result.hits().size()+" 处 · ")
            .append(BuiltInRegistries.BLOCK.get(ResourceLocation.parse(lead.id())).getName())
            .append(" "+FieldLens.bearing(p.getEyePosition(),p.getLookAngle(),p.getYRot(),lead)+Math.round(lead.distance()));
        for(int i=1;i<result.hits().size();i++){
            var hit=result.hits().get(i);
            msg.append(" "+FieldLens.bearing(p.getEyePosition(),p.getLookAngle(),p.getYRot(),hit)+Math.round(hit.distance()));
        }
        msg.append(" 格").append(spend?" · 副手余 "+stack.getCount():" · 未消耗");
        p.displayClientMessage(msg.withStyle(s->s.withColor(rgb)),true);
        for(var hit:result.hits())cue(p,hit);
    }
    private static void cue(ServerPlayer p,FieldLens.Hit hit){
        int rgb=hit.mode().tint;
        var level=p.serverLevel();
        var cue=FieldLens.cue(p.getEyePosition(),hit);
        var color=new Vector3f((rgb>>16&255)/255f,(rgb>>8&255)/255f,(rgb&255)/255f);
        level.sendParticles(p,new DustParticleOptions(color,.8f),false,cue.x,cue.y,cue.z,4,.06,.06,.06,0);
    }

    private static String direction(ServerPlayer p,FieldMarks.Mark mark){
        return FieldMarks.bearing(p.blockPosition(),p.getYRot(),mark.pos()).text();
    }
    @SubscribeEvent public static void navigate(TickEvent.PlayerTickEvent e){
        if(e.phase!=TickEvent.Phase.END || !(e.player instanceof ServerPlayer p) || p.tickCount%20!=0 || marks.empty())return;
        var mark=current(p);
        if(mark!=null && !p.isSpectator() && p.isAlive() && !p.isUsingItem() && compass(p.getMainHandItem())
                && !Exchange.loaded.field().equipped(FieldWear.read(p)).isEmpty())hint(p,"回程 · "+direction(p,mark));
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){forget(e);}
    @SubscribeEvent public static void changed(PlayerEvent.PlayerChangedDimensionEvent e){forget(e);}
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent e){forget(e);}
    private static void forget(PlayerEvent e){if(e.getEntity() instanceof ServerPlayer p)marks.clear(p.getUUID());}
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void death(LivingDeathEvent e){
        if(e.getEntity() instanceof ServerPlayer p)marks.clear(p.getUUID());
    }

    static int clear(ServerPlayer p){
        p.sendSystemMessage(Component.literal(marks.clear(p.getUUID())?"已清除回程标记":"没有回程标记"));
        return 1;
    }
    private static Component item(String id){
        if(!FieldWear.known(id))return Component.literal(id).withStyle(ChatFormatting.RED);
        return Component.translatable(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)).getDescriptionId());
    }
    static int show(ServerPlayer p){
        if(!FieldWear.available())return Exchange.fail(p,"远征观测未启用");
        var worn=FieldWear.read(p);
        var field=Exchange.loaded.field();
        var equipped=field.equipped(worn);
        var pack=new FieldPack(p,field);
        p.sendSystemMessage(Component.literal("佩戴一组装备，举起望远镜片刻。只看 32 格内露出的目标。"));
        p.sendSystemMessage(Component.literal(pack.tools()).withStyle(ChatFormatting.AQUA).append(DepartureDesk.link(null)));
        FieldSupplies.show(p,field);
        if(Exchange.loaded.finds())p.sendSystemMessage(Exchange.action("显迹粉与采集","finds"));
        if(Exchange.loaded.rations())p.sendSystemMessage(Exchange.action("行粮与营火加成","food"));
        if(Exchange.loaded.loadout())p.sendSystemMessage(Exchange.action("换装对照","gear swap"));
        if(Exchange.loaded.roster())p.sendSystemMessage(Exchange.action("核对整套耐久与维修缺口","service set"));
        for(var m:Mode.values()){
            if(!field.modes().contains(m))continue;
            boolean ready=equipped.contains(m);
            String state=!FieldWear.enabled(m)?"饰品停用":ready?"就绪":worn.head(m)?"缺饰品":worn.item(m)?"缺头具":"未配齐";
            var line=Component.literal(m.title+" · "+state+"  ").withStyle(ready?ChatFormatting.GREEN:ChatFormatting.GRAY)
                    .append(item(m.item)).append(" + ");
            for(int i=0;i<m.heads.size();i++){
                if(i>0)line.append(" 或 ");
                line.append(item(m.heads.get(i)));
            }
            p.sendSystemMessage(line.append("  · "+m.focus));
            if(!ready && FieldWear.enabled(m))pack.hints(p,m,worn);
        }
        p.sendSystemMessage(Component.literal("备选只查背包和副手，跳过绑定。套装提示不含词缀与供气，饰品槽请自行确认。").withStyle(ChatFormatting.GRAY));
        p.sendSystemMessage(Component.literal("副手拿普通指南针，蹲下用主手举镜记下位置。改用主手持针看方向。"));
        var mark=current(p);
        if(mark!=null){
            int seconds=(FieldMarks.TTL-(now(p)-mark.since())+19)/20;
            var detail=equipped.isEmpty()?"重新配齐后可看方向":direction(p,mark);
            p.sendSystemMessage(Component.literal("回程 · "+detail+" · 剩余 "+seconds+" 秒").append(Exchange.action("清除","gear field clear")));
        }
        return 1;
    }
}
