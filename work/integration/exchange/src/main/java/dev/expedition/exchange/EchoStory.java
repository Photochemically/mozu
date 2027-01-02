package dev.expedition.exchange;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import static dev.expedition.exchange.EchoThread.*;

final class EchoStory {
    private EchoStory(){}
    static EchoThread trip(ServerPlayer p){return read(p.getPersistentData(),p.getUUID());}
    static Chapter stage(ServerPlayer p){return chapter(Exchange.ledger(p));}
    static int slowFall(ServerPlayer p){
        return LimboField.shore()?falling(stage(p),LimboTrial.pastVictory(p)):10;
    }
    static String bearing(ServerPlayer p,EchoThread t){
        return LimboSurvey.heading(t.shore().getX()+.5-p.getX(),t.shore().getZ()+.5-p.getZ())
            +" · Y "+t.shore().getY();
    }
    static String next(ServerPlayer p,WorldChapter state){
        var trip=trip(p);
        if(trip!=null && p.level().dimension().equals(LimboField.DIM))
            return "白门在"+bearing(p,trip)+"。双手空着，在门旁蹲下两秒可回外岛。";
        if(!state.has(WorldChapter.Mark.END) || !LimboField.shore())return state.next();
        return switch(stage(p)){
            case INVALID -> "余响的记录有异，原页未改。";
            case UNHEARD -> "屠龙后，外岛残照留下的余响可放副手。站上开阔末地石，跟着脚印走。";
            case REPLIED -> LimboTrial.pastVictory(p)?"还差回来的那一步。循余响入边狱，从白门回来。":
                "你已学会答到。带一颗裂隙珍珠进边狱，找点名人。";
            case HOME -> Vacancy.open(state,LimboField.archive(),true)?VacantWatch.clue(p,state):
                "已经数到七了。余响能让你多停留五秒。";
        };
    }
    static String detail(ServerPlayer p){
        if(trip(p)!=null && p.level().dimension().equals(LimboField.DIM)){
            if(!LimboField.shore())return "入口暂歇，已记下的返程仍可使用。";
            return switch(stage(p)){
                case UNHEARD -> "观察过任一异象后，副手持余响，回白门旁模仿三次。";
                case REPLIED -> LimboTrial.pastVictory(p)?"空手走白门回岛，听第七声。":"到边狱的点名人处查看规矩。练习不代替参战。";
                case HOME -> "第七声已答过。每次仍可从自己的白门回岛。";
                case INVALID -> "原记录已保留，仍可返程。";
            };
        }
        return "副手持余响，循外岛白痕入门。带普通书和裂隙珍珠。白门只为你留路。";
    }
    static void found(ServerPlayer p){
        if(LimboField.shore() && LightCourt.survival(p) && p.level().dimension()==Level.END
                && WorldEvents.get(p.server).has(WorldChapter.Mark.END) && stage(p)==Chapter.UNHEARD)
            LightCourt.hint(p,"影子散了。把余响放在副手，站上开阔的末地石。");
    }
    static void arrive(ServerPlayer p){
        say(p,"门后有张空椅子。你还没开口，有人替你答了声到。");
        say(p,"白门只记得你的来路。双手空着，在门旁蹲下两秒返回。走远后用 /mozu boss 辨向。");
        if(!LimboField.shore())return;
        if(stage(p)==Chapter.UNHEARD){
            if(LimboField.marks(p)==0)say(p,"纸上没有字。先用副手的书观察任一异象，再把余响放回副手，回白门旁。");
            else say(p,"同行簿上已有墨迹。在白门旁副手持余响，听那人说话。");
        }else if(stage(p)==Chapter.REPLIED)invitation(p);
    }
    static void invitation(ServerPlayer p){
        if(LimboTrial.pastVictory(p))won(p);
        else p.sendSystemMessage(Component.literal("「下一位。请你自己答。」")
            .append(Exchange.action("查看点名人的规矩","limbo rules")));
    }
    static void won(ServerPlayer p){
        if(stage(p)==Chapter.REPLIED && trip(p)!=null)say(p,"第六页翻过去，纸背有一道白门。空着双手，回门旁蹲下两秒。");
    }
    static void rehearse(ServerPlayer p,EchoWalk.Rehearsal drill){
        var pos=new LimboEncounter.Pose(p.getX(),p.getY(),p.getZ(),p.getXRot(),p.isShiftKeyDown(),
            p.onGround(),p.getDeltaMovement().horizontalDistanceSqr()>.0025);
        if(drill.step(pos)){
            var book=Exchange.ledger(p);
            if(learn(book,LimboField.marks(p))){
                p.getPersistentData().put(Player.PERSISTED_NBT_TAG,book);
                LightCourt.sound(p,1.65f);
                invitation(p);
            }
            return;
        }
        String line=switch(drill.rule()){
            case WATCH -> "「看一看，是谁叫你。」站直仰视";
            case HIDE -> "「别让它认出脸。」蹲下低头";
            case STILL -> "「把脚步留在外边。」站直平视，别动";
        };
        LightCourt.hint(p,line+"  "+(drill.frames()+1)+"/4");
    }
    static void say(ServerPlayer p,String line){
        p.sendSystemMessage(Component.literal(line).withStyle(ChatFormatting.LIGHT_PURPLE));
    }
}
