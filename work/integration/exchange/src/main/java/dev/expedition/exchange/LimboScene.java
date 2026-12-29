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
import net.minecraftforge.common.ToolActions;
import static dev.expedition.exchange.LimboEncounter.*;

/** Viewer-local marker columns. A tell locks to the player's stance, then strikes once. */
final class LimboScene {
    private final Map<UUID,LimboDuel> edges=new HashMap<>();
    private boolean finale=LimboField.currents();
    void legacy(){finale=false;}
    private final Map<UUID,LimboActs> acts=new HashMap<>();
    void enroll(UUID id,int flags){acts.putIfAbsent(id,new LimboActs(flags));}
    void classic(){acts.clear();}
    private record Impact(LimboDuel.Response response,String prompt,LimboDuel.Guard guard){}
    private final Map<UUID,Impact> pending=new HashMap<>();
    private final LimboCover cover=new LimboCover();
    // Keep the receipt readable through the last second of the tell, never over an answer.
    private final Map<UUID,String> feedback=new HashMap<>();
    String feedback(UUID id,Cue cue){
        return LimboDuel.recovering(cue)?feedback.getOrDefault(id,""):"";
    }
    void remove(UUID id){edges.remove(id);pending.remove(id);acts.remove(id);feedback.remove(id);}
    private static boolean swing(ServerPlayer p){
        return p.swinging && p.swingingArm==InteractionHand.MAIN_HAND;
    }
    private static boolean usingShield(ServerPlayer p){
        return p.isUsingItem() && p.getUseItem().canPerformAction(ToolActions.SHIELD_BLOCK);
    }
    void input(PlayerList players){
        edges.forEach((id,edge)->{
            if(!edge.live())return;
            var p=players.getPlayer(id);
            if(p!=null && p.containerMenu==p.inventoryMenu && !p.isSleeping()){
                edge.observeSwing(swing(p),p.getYRot(),p.getXRot(),p.onGround());
                edge.trackShield(usingShield(p));
            }
        });
    }
    private static void arena(ServerPlayer p,Pose o,Cue cue,LimboActs seat,boolean mirror){
        var act=seat==null || cue==null?LimboActs.Act.FIRST:LimboActs.phase(cue.round());
        double t=cue==null?0:(cue.holding()?TELL+HOLD:TELL)-cue.remaining();
        if(cue!=null && cue.round()%2==0)t+=TELL+HOLD;
        for(int i=0;i<4;i++){
            if(mirror && i==3)continue;
            double dx=(i&1)==0?5.5:-5.5,dz=i<2?5.5:-5.5,height=0;
            int glyph=LimboImages.PILLAR;
            if(act==LimboActs.Act.FOLD){
                // Two banks rise alternately before the red eye and mirror appear.
                if(i<2)dx*=0.55;
                height=(1+Math.cos(t*Math.PI/12+i*Math.PI))*0.8;
            }else if(act==LimboActs.Act.SEAL){
                double radius=7-t/16.0,angle=i*Math.PI/2+t*Math.PI/48;
                dx=Math.cos(angle)*radius;dz=Math.sin(angle)*radius;
                height=1.6+t/32.0;
                if(seat.stars && i%2==0)glyph=LimboImages.STAR;
            }
            LimboImages.place(p,i+1,glyph,i,o.x()+dx,o.y()+height,o.z()+dz);
        }
    }
    boolean show(ServerPlayer p,Pose pose,Pose origin,Cue cue,int form,int frame,String prompt,boolean linked,boolean reverse){
        if(!LimboDuel.recovering(cue))feedback.remove(p.getUUID());
        var act=acts.get(p.getUUID());
        if(finale && act!=null)LimboFinale.open(p,cue,act.stars);
        if(act!=null && cue!=null && !cue.holding() && cue.remaining()==TELL && (cue.round()==3 || cue.round()==5)){
            String preview=finale && cue.round()==5?LimboFinale.preview(reverse,act.unlocked()):act.prompt(cue.round(),reverse);
            p.sendSystemMessage(Component.literal(preview).withStyle(ChatFormatting.GOLD));
            p.playNotifySound(SoundEvents.BOOK_PAGE_TURN,SoundSource.HOSTILE,0.7f,cue.round()==3?0.75f:1.25f);
        }
        var edge=edges.computeIfAbsent(p.getUUID(),id->new LimboDuel());
        float offset=linked && cue!=null?LimboDuel.turn(cue.round(),reverse):0;
        boolean blocking=LimboDuel.attacks(cue) && p.isBlocking();
        var result=edge.step(cue,pose,p.getYRot(),swing(p),blocking,offset);
        if(act!=null)result=act.sample(cue,pose,p.getYRot(),reverse,edge,result);
        boolean mirror=act!=null && result!=LimboDuel.Response.NONE && cue.round()==4 && !act.unlocked();
        arena(p,origin,cue,act,mirror);
        if(result==LimboDuel.Response.NONE){
            int phase=cue==null?0:LimboActs.phase(cue.round()).ordinal();
            LimboImages.showCue(p,form,frame,p.getYRot(),LimboRole.range(cue!=null && cue.holding()),LimboRole.FOOT,phase);
            return false;
        }
        boolean using=blocking || usingShield(p);
        edge.trackShield(using);
        var guard=edge.guard(p.getYRot(),using,blocking);
        var a=edge.anchor();
        double angle=Math.toRadians(edge.yaw());
        boolean last=finale && cue.round()==6;
        double range=last?LimboFinale.reach(edge.age()):4.35-edge.age()*0.16;
        LimboImages.place(p,0,LimboImages.STRIKE,Math.min(3,edge.age()/3),
            a.x()-Math.sin(angle)*range,a.y()+0.35,a.z()+Math.cos(angle)*range);
        if(mirror){
            double shadow=Math.toRadians(act.mirror(edge.yaw(),reverse));
            LimboImages.place(p,4,LimboImages.REFLECTION,0,a.x()-3.7*Math.sin(shadow),a.y()+0.6,a.z()+3.7*Math.cos(shadow));
        }
        if(edge.age()==1){
            p.playNotifySound(SoundEvents.IRON_DOOR_CLOSE,SoundSource.HOSTILE,0.65f,0.55f);
            if(!linked)p.sendSystemMessage(Component.literal("第 "+cue.round()+" 页 · "+prompt+"。先应付落笔，再作答。")
                .withStyle(ChatFormatting.RED));
        }
        if(result==LimboDuel.Response.WARN){
            if(last)LimboFinale.stroke(p,edge,act!=null && act.sealed());
            else if(edge.age()%2==1)for(int j=0;j<8;j++)
                p.serverLevel().sendParticles(p,ParticleTypes.ASH,false,a.x()+Math.sin(j*Math.PI/4)*LimboDuel.DODGE_DISTANCE,
                    a.y()+0.18,a.z()+Math.cos(j*Math.PI/4)*LimboDuel.DODGE_DISTANCE,2,0.02,0.03,0.02,0);
            String hint=edge.ready()?"已反击 · 准备作答"
                :edge.advice(guard,p.getYRot());
            if(act!=null && !edge.ready()){
                if(act.sealed())hint="已守印 · 起身准备作答";
                else hint=act.meter(cue.round())+hint;
            }
            if(last && !edge.ready() && (act==null || !act.sealed()) && LimboFinale.accent(edge.age()))hint="落笔！"+hint;
            if(last && edge.perfect())hint="截墨 · 准备作答";
            p.displayClientMessage(Component.literal(hint+" · "+LimboFinale.remaining(edge.age())+" 秒")
                .withStyle(edge.ready() || act!=null && act.sealed()?ChatFormatting.GREEN:ChatFormatting.RED),true);
        }else pending.put(p.getUUID(),new Impact(result,prompt,guard));
        return true;
    }

    void finish(PlayerList players,Cue cue,boolean linked,LimboEncounter fight){
        if(pending.isEmpty())return;
        var batch=Map.copyOf(pending);
        pending.clear();
        if(cue==null)return;
        var live=new HashMap<UUID,LimboDuel.Response>();
        batch.forEach((id,impact)->{
            var p=players.getPlayer(id);
            if(p!=null && fight.has(id) && LimboTrial.eligible(p) && p.level().dimension().equals(LimboField.DIM))
                live.put(id,impact.response());
        });
        Map<UUID,UUID> aid=linked?cover.pair(cue.round(),live):Map.of();
        var wounds=new java.util.ArrayList<ServerPlayer>();
        for(var id:live.keySet()){
            var p=players.getPlayer(id);
            if(p==null || !fight.has(id))continue;
            var result=live.get(id);
            String prompt=batch.get(id).prompt();
            boolean hit=result==LimboDuel.Response.HIT && !aid.containsKey(id);
            var edge=edges.get(id);
            boolean perfect=edge!=null && edge.perfect();
            String label=switch(result){
                case PARRY -> LimboCover.report(aid,id,fight,perfect);
                case BLOCK -> "挡住了落笔";
                case DODGE -> "已闪开";
                case SEAL -> "印记挡下落笔";
                default -> hit?LimboDuel.miss(batch.get(id).guard()):LimboCover.report(aid,id,fight,false);
            };
            var fx=LimboEffect.impact(result,perfect,aid.containsKey(id));
            if(fx!=null)LimboImages.front(p,fx,aid.containsValue(id)?1:0,2.65,.35);
            if(finale && cue.round()==6){
                LimboFinale.impact(p,edge,result,hit);
            }
            p.playNotifySound(hit?SoundEvents.FIRE_EXTINGUISH:SoundEvents.BOOK_PAGE_TURN,
                SoundSource.HOSTILE,0.6f,1f);
            p.displayClientMessage(Component.literal(label+" · "+prompt).withStyle(ChatFormatting.GOLD),true);
            feedback.put(id,label+" · ");
            if(hit)wounds.add(p);
        }
        // Damage callbacks can revoke a seat. Finish both sides of each report first.
        for(var p:wounds)if(fight.has(p.getUUID()))LimboWeather.wound(p,true);
    }
}
