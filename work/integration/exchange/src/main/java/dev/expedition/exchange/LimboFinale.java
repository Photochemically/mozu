package dev.expedition.exchange;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import org.joml.Vector3f;
import static dev.expedition.exchange.LimboEncounter.*;
import static dev.expedition.exchange.LimboDuel.Response;

/** The eye, ground mark, sounds and text share the server's strike clock. No additional damage samples. */
final class LimboFinale {
    private static final DustParticleOptions RED=new DustParticleOptions(new Vector3f(0.88f,0.07f,0.13f),1.1f);
    private static final DustParticleOptions INK=new DustParticleOptions(new Vector3f(0.26f,0.84f,0.84f),1.05f);
    private static final DustParticleOptions GOLD=new DustParticleOptions(new Vector3f(1,0.66f,0.13f),1.1f);
    static final int LAST=LimboDuel.WINDOW-4;
    static int remaining(int age){return Math.max(0,(LimboDuel.WINDOW-age+3)/4);}
    static boolean accent(int age){return age>=LAST && age<LimboDuel.WINDOW;}
    static double reach(int age){
        return 2.3+2.7*Math.pow(1-Math.min(LimboDuel.WINDOW,Math.max(0,age))/(double)LimboDuel.WINDOW,2);
    }
    static String clock(Cue c){
        if(c==null || c.round()<5)return "";
        int total=c.holding()?HOLD:TELL;
        int marks=(c.remaining()*4+total-1)/total;
        return " "+"◆".repeat(marks)+"◇".repeat(4-marks);
    }
    // Keep the action bar clear when a receipt and an expired click arrive on the same page.
    static String preview(boolean reverse,boolean unlocked){
        return "下页红眼在"+(reverse?"左":"右")+" · "+(unlocked?"原地潜行两秒守印":"反击、举盾或闪避")+"。末秒反击可截墨";
    }
    static void open(ServerPlayer p,Cue c,boolean stars){
        if(c==null || c.round()!=5 || c.holding() || c.remaining()!=TELL)return;
        for(int i=0;i<12;i++){
            double a=i*Math.PI/6;
            p.serverLevel().sendParticles(p,stars?GOLD:INK,false,p.getX()+2.4*Math.cos(a),p.getY()+1.2,
                p.getZ()+2.4*Math.sin(a),3,0.02,0.6,0.02,0);
        }
    }
    static void stroke(ServerPlayer p,LimboDuel edge,boolean sealed){
        int age=edge.age();
        var o=edge.anchor();
        boolean safe=edge.ready() || sealed;
        if(!safe && (age==4 || age==LAST))
            p.playNotifySound(SoundEvents.NOTE_BLOCK_CHIME.value(),SoundSource.HOSTILE,0.5f,age==LAST?1.1f:0.7f);
        // The circle stays on the real dodge boundary. The ribbon alone moves.
        if((age&1)==1)for(int i=0;i<8;i++){
            double a=i*Math.PI/4;
            p.serverLevel().sendParticles(p,safe?INK:RED,false,o.x()+Math.sin(a)*LimboDuel.DODGE_DISTANCE,o.y()+0.18,
                o.z()+Math.cos(a)*LimboDuel.DODGE_DISTANCE,2,0.015,0.025,0.015,0);
        }
        double a=Math.toRadians(edge.yaw()),d=reach(age)-1;
        for(int side=-1;side<=1;side+=2){
            double wing=side*(0.25+0.65*(LimboDuel.WINDOW-age)/LimboDuel.WINDOW);
            p.serverLevel().sendParticles(p,safe?INK:accent(age)?GOLD:RED,false,
                o.x()-Math.sin(a)*d+Math.cos(a)*wing,o.y()+0.95,
                o.z()+Math.cos(a)*d+Math.sin(a)*wing,2,0.02,0.1,0.02,0);
        }
    }
    static void impact(ServerPlayer p,LimboDuel edge,Response result,boolean hit){
        if(edge==null)return;
        boolean counter=result==Response.PARRY;
        var o=edge.anchor();
        double a=Math.toRadians(edge.yaw());
        var color=hit?RED:edge.perfect()?GOLD:INK;
        for(int i=0;i<9;i++){
            double t=i/8.0;
            double d=counter?0.7+2.4*t:1.25;
            double theta=counter?a:i*Math.PI*2/9;
            p.serverLevel().sendParticles(p,color,false,o.x()-Math.sin(theta)*d,o.y()+0.35+1.5*t,
                o.z()+Math.cos(theta)*d,3,0.05,0.08,0.05,0);
        }
        if(!hit)p.playNotifySound(edge.perfect()?SoundEvents.AMETHYST_BLOCK_CHIME:SoundEvents.SHIELD_BLOCK,
            SoundSource.HOSTILE,0.5f,counter?1.45f:0.85f);
    }
    static void close(ServerPlayer p,Result result,boolean reverse){
        boolean win=result==Result.WON || result==Result.ASSISTED;
        int closing=LimboEffect.closing(result,reverse);
        if(closing<0)return;
        // The final pose can leave the reader looking up or down. Offset the book towards that gaze.
        double pitch=Math.toRadians(Math.max(-65,Math.min(65,p.getXRot())));
        LimboImages.front(p,LimboEffect.CLOSE,closing,4*Math.cos(pitch),Math.max(.12,.65-4*Math.sin(pitch)));
        for(int i=0;i<12;i++){
            double angle=i*Math.PI/6;
            double radius=win?2.5:1.4;
            p.serverLevel().sendParticles(p,win?(reverse?GOLD:INK):RED,false,
                p.getX()+Math.cos(angle)*radius,p.getY()+1.55,p.getZ()+Math.sin(angle)*radius,4,0.08,0.45,0.08,0);
        }
        p.serverLevel().sendParticles(p,win?ParticleTypes.END_ROD:ParticleTypes.ASH,false,
            p.getX(),p.getY()+1.8,p.getZ(),20,0.7,0.3,0.7,0.035);
        p.playNotifySound(win?SoundEvents.AMETHYST_BLOCK_CHIME:SoundEvents.IRON_DOOR_CLOSE,SoundSource.AMBIENT,0.6f,win?1.3f:0.6f);
        String message=result==Result.ASSISTED?"合卷 · 陪读结束":!win?"墨色消散 · 本场结束":reverse?"合卷 · 逆读完成":"合卷 · 初读完成";
        p.displayClientMessage(Component.literal(message).withStyle(win?ChatFormatting.GOLD:ChatFormatting.GRAY),true);
    }
    private LimboFinale(){}
}
