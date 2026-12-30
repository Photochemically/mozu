package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import static dev.expedition.exchange.Bestiary.*;
import static dev.expedition.exchange.BestiarySight.*;

/** Piggyback on the spyglass's one reading. A book is a mode selector, never a data store. */
final class BestiaryWatch {
    private BestiaryWatch(){}
    private static boolean open(ServerLevel level,BlockPos pos){
        if(level.isOutsideBuildHeight(pos)||!level.getWorldBorder().isWithinBounds(pos))return false;
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(chunk==null)return false;
        var block=chunk.getBlockState(pos);
        return block.isAir() || block.is(Blocks.WATER) || block.is(Blocks.BUBBLE_COLUMN);
    }
    private static Hit<LivingEntity> look(ServerPlayer p,boolean equipped){
        var level=p.serverLevel();
        var eye=p.getEyePosition();
        var ray=p.getLookAngle();
        var bounds=new AABB(eye,eye.add(ray.scale(range(equipped)))).inflate(.1);
        var entities=new ArrayList<LivingEntity>();
        level.getEntities(EntityTypeTest.forClass(LivingEntity.class),bounds,
            e->e!=p && e.isAlive() && !e.isSpectator() && !e.isRemoved(),entities,LIMIT+1);
        if(entities.size()>LIMIT)return null;
        var bodies=new ArrayList<Body<LivingEntity>>();
        for(var e:entities)bodies.add(new Body<>(e.getBoundingBox(),e));
        var result=nearest(eye,ray,equipped,bodies,pos->open(level,pos));
        if(result==null || !(result.value() instanceof Mob mob) || mob.isInvisibleTo(p)
            || !mob.isPickable() || !level.getWorldBorder().isWithinBounds(mob.blockPosition())
            || level.getChunkSource().getChunkNow(mob.getBlockX()>>4,mob.getBlockZ()>>4)==null)return null;
        return result;
    }
    static boolean observe(ServerPlayer p,LivingEntityUseItemEvent.Tick event){
        if(!BestiaryDesk.enabled() || p.getUsedItemHand()!=InteractionHand.MAIN_HAND
            || !(p.getOffhandItem().is(Items.BOOK)||p.getOffhandItem().is(Items.WRITABLE_BOOK)))return false;
        if(event.isCanceled() || p.server.getPlayerList().getPlayer(p.getUUID())!=p || p.isRemoved())return true;
        boolean equipped=!CampMeal.equipped(p).isEmpty();
        var hit=look(p,equipped);
        if(hit==null){
            if(p.isShiftKeyDown()){BestiaryDesk.index(p);return true;}
            p.displayClientMessage(Component.literal("异闻录 · 对准无遮挡的生物，最远 "+range(equipped)+" 格"),true);
            return true;
        }
        var mob=(Mob)hit.value();
        String id=BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
        if(!Exchange.loaded.bestiary().pages().containsKey(id)){
            p.displayClientMessage(Component.literal("异闻录中没有这一页"),true);
            return true;
        }
        var root=Exchange.ledger(p);
        Journal old,next;
        boolean targeting=mob.getTarget()==p;
        float health=mob.getHealth(),max=mob.getMaxHealth();
        try{
            old=Journal.load(root,p.getUUID());
            next=old.observe(id,hit.distance(),targeting,health,max);
        }catch(IllegalArgumentException malformed){
            p.displayClientMessage(Component.literal("异闻录或目标状态异常，未写入"),true);
            return true;
        }
        if(next!=old){
            root.put(LEDGER,next.write());
            p.getPersistentData().put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG,root);
            BestiaryDesk.discovered(p,next,id);
        }
        boolean studied=next.rank(id)==Rank.STUDIED;
        var line=Component.empty().append(mob.getType().getDescription()).append(" · "+(int)Math.ceil(hit.distance())+" 格");
        if(targeting)line.append(" · 正盯着你");
        if(studied||equipped){
            line.append(" · 生命 "+(int)Math.ceil(health)+"/"+(int)Math.ceil(max)+" · 防具 "+mob.getArmorValue());
            var tags=mob.getTags();
            if(tags.stream().anyMatch(s->s.startsWith(BestiaryTraits.PREFIX))){
                for(String trait:BestiaryTraits.describe(mob.getUUID(),tags,mob.getPersistentData().getCompound(BestiaryTraits.STATE)))
                    line.append(" · "+trait);
            }
        }else line.append(" · 待辨认");
        p.displayClientMessage(line,true);
        return true;
    }
}
