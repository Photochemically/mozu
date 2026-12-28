package dev.expedition.exchange;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import static dev.expedition.exchange.LimboEncounter.*;

/** Private, stationary marker columns. A tell locks to the player's stance, then strikes once. */
final class LimboScene {
    private final Map<UUID,LimboDuel> edges=new HashMap<>();
    void remove(UUID id){edges.remove(id);}
    private static boolean swing(ServerPlayer p){
        return p.swinging && p.swingingArm==InteractionHand.MAIN_HAND;
    }
    void input(PlayerList players){
        edges.forEach((id,edge)->{
            if(!edge.live())return;
            var p=players.getPlayer(id);
            if(p!=null && p.containerMenu==p.inventoryMenu && !p.isSleeping())
                edge.observeSwing(swing(p),p.getYRot(),p.getXRot(),p.onGround());
        });
    }
    boolean show(ServerPlayer p,Pose pose,Pose origin,Cue cue,int form,int frame,String prompt){
        for(int i=0;i<4;i++){
            double dx=(i&1)==0?5.5:-5.5,dz=i<2?5.5:-5.5;
            LimboImages.place(p,i+1,LimboImages.PILLAR,i,origin.x()+dx,origin.y(),origin.z()+dz);
        }
        var edge=edges.computeIfAbsent(p.getUUID(),id->new LimboDuel());
        var result=edge.step(cue,pose,p.getYRot(),swing(p),p.isBlocking());
        if(result==LimboDuel.Response.NONE){
            LimboImages.show(p,form,frame,p.getYRot(),cue!=null && cue.holding()?4.8:6.0,0.7);
            return false;
        }
        var a=edge.anchor();
        double angle=Math.toRadians(edge.yaw());
        double range=4.35-edge.age()*0.16;
        LimboImages.place(p,0,LimboImages.STRIKE,Math.min(3,edge.age()/3),
            a.x()-Math.sin(angle)*range,a.y()+0.35,a.z()+Math.cos(angle)*range);
        if(edge.age()==1){
            p.playNotifySound(SoundEvents.IRON_DOOR_CLOSE,SoundSource.HOSTILE,0.65f,0.55f);
            p.sendSystemMessage(Component.literal("第 "+cue.round()+" 页 · "+prompt+"。先应付落笔，再作答。")
                .withStyle(ChatFormatting.RED));
        }
        if(result==LimboDuel.Response.WARN){
            if(edge.age()%2==1)for(int j=0;j<8;j++)
                p.serverLevel().sendParticles(p,ParticleTypes.ASH,false,a.x()+Math.sin(j*Math.PI/4)*1.25,
                    a.y()+0.18,a.z()+Math.cos(j*Math.PI/4)*1.25,2,0.02,0.03,0.02,0);
            p.displayClientMessage(Component.literal("第 "+cue.round()+" 页 · 正对红眼挥击 / 举盾 / 移开两格 · "
                +((LimboDuel.WINDOW-edge.age()+3)/4)+" 秒").withStyle(ChatFormatting.RED),true);
        }else{
            String label=switch(result){
                case PARRY -> "反击成功";
                case BLOCK -> "挡住了落笔";
                case DODGE -> "已闪开";
                default -> "落笔命中";
            };
            p.playNotifySound(result==LimboDuel.Response.HIT?SoundEvents.FIRE_EXTINGUISH:SoundEvents.BOOK_PAGE_TURN,
                SoundSource.HOSTILE,0.6f,1f);
            p.displayClientMessage(Component.literal(label+" · "+prompt).withStyle(ChatFormatting.GOLD),true);
            if(result==LimboDuel.Response.HIT)LimboWeather.wound(p,true);
        }
        return true;
    }
}
