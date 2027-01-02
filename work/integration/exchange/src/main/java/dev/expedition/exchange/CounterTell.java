package dev.expedition.exchange;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import static dev.expedition.exchange.CounterBeat.*;

/** Sound and short captions give the full timing even on minimal particles. */
final class CounterTell {
    private CounterTell(){}
    static String ready(Paths k){
        return (k.steel()?"蹲稳架势 · ":"")+(k.spell()?"高音后空副手凝视 · ":"")+"高音后重击或举盾";
    }
    static String start(boolean sea,Paths k){
        return (sea?"深海 · ":"灰烬 · ")+ready(k);
    }
    static String notes(boolean sea,Paths k,boolean suits){
        return (sea?"被光束锁定时可绕墙。接招成功能截住这一束光。":
            "照常躲开飞弹。接招成功能挡一枚的伤害，爆风仍会推人。")+
            "\n低音提示接招，每轮只取一种。此刻可用\n"+ready(k)+
            "\n◆ 高音后贴身打出蓄满一击，伤害提高。够不着就迎面举盾，提前举盾不算。"+
            (suits?"\n◆ 同系工业甲两件，原地蹲稳。"+(sea?"水下截光可回气。":"能挡两枚。"):"")+
            "\n◆ 高音后空出副手，持续看向首领，下一击更强。需防具嵌有效宝石、两件保护Ⅱ"+
            (suits?"，或同系神秘甲两件且其中一件有耐久附魔。":"。");
    }
    static String won(boolean sea,Answer a){
        return switch(a){
            case STEEL -> sea?"架稳了 · 截光时回气":"架稳了 · 能挡两枚飞弹";
            case SPELL -> (sea?"封光":"挡一枚飞弹")+" · 趁光未散还击一次";
            case PARRY -> sea?"盾面截光":"盾面接住下一枚飞弹";
            case STRIKE -> sea?"重击截光":"重击 · 能挡一枚飞弹";
            default -> throw new IllegalArgumentException();
        };
    }
    static void cue(ServerPlayer p,String message,ChatFormatting color,float pitch){
        p.displayClientMessage(Component.literal(message).withStyle(color),true);
        LightCourt.sound(p,pitch);
    }
    // Two brackets closing around a moving target, then a flash on the actual counter.
    static void draw(ServerPlayer p,Mob boss,CounterBeat beat,boolean flash){
        double x=boss.getX(),y=boss.getY(.66),z=boss.getZ();
        double dx=x-p.getX(),dz=z-p.getZ();
        double r=boss.getBbWidth()*.55+(flash?0:1.1*Math.max(0,1-beat.age()/(double)BRIGHT));
        double len=Math.hypot(dx,dz);
        for(int i:new int[]{-1,1}){
            double ox=i*r*(len<.01?1:dz/len),oz=i*r*(len<.01?0:-dx/len);
            p.serverLevel().sendParticles(p,flash?ParticleTypes.END_ROD:beat.bright()?ParticleTypes.CRIT:
                beat.sea?ParticleTypes.ELECTRIC_SPARK:ParticleTypes.FLAME,false,
                x+ox,y,z+oz,flash?9:4,.04,.25,.04,flash?.065:.01);
        }
    }
}
