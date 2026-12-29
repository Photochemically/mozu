package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Separate from the progression catalogue. The existing transactional payout handles both choices. */
final class LimboRecord {
    static final String TICKET="dimdoors:rift_pearl";
    static final String KEY="expedition_exchange:limbo";
    static final long REST=24000;
    static final Catalog.Node PRIZE=new Catalog.Node("limbo_proofreader","边狱 · 校对者",
        List.of(List.of("expedition:limbo_victory")),new Catalog.Bundle("create:precision_mechanism",3),
        new Catalog.Bundle("silentgear:tyrian_steel_ingot",2));
    enum State { OPEN, RESTING, WON, CLAIMED, INVALID }
    private static boolean exact(JsonElement e,String text){
        return e!=null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() && text.equals(e.getAsString());
    }
    static boolean enabled(JsonElement element){
        if(element==null)return false;
        var obj=element.getAsJsonObject();
        int schema=Catalog.integer(obj,"schema",6);
        if(schema>=4){
            if(schema>=5){
                if(schema==6){
                    Catalog.fields(obj,"schema","offering","mechanisms","steel","ecology","hazards","shore","sites","drift");
                    Catalog.require(exact(obj.get("drift"),"crystals"),"Unknown Limbo drift");
                }else Catalog.fields(obj,"schema","offering","mechanisms","steel","ecology","hazards","shore","sites");
                Catalog.require(exact(obj.get("sites"),"archive"),"Unknown Limbo archive");
            }else Catalog.fields(obj,"schema","offering","mechanisms","steel","ecology","hazards","shore");
            Catalog.require(exact(obj.get("shore"),"echoes") && exact(obj.get("hazards"),"tide")
                && exact(obj.get("ecology"),"folio"),"Unknown Limbo shore");
        }else if(schema==3){
            Catalog.fields(obj,"schema","offering","mechanisms","steel","ecology","hazards");
            Catalog.require(exact(obj.get("hazards"),"tide")
                && exact(obj.get("ecology"),"folio"),"Unknown Limbo tide");
        }else if(schema==2){
            Catalog.fields(obj,"schema","offering","mechanisms","steel","ecology");
            Catalog.require(exact(obj.get("ecology"),"folio"),"Unknown Limbo survey");
        } else Catalog.fields(obj,"schema","offering","mechanisms","steel");
        Catalog.require(TICKET.equals(obj.get("offering").getAsString())
            && PRIZE.gear().equals(Catalog.Bundle.read(obj.getAsJsonObject("mechanisms")))
            && PRIZE.materials().equals(Catalog.Bundle.read(obj.getAsJsonObject("steel"))),"Invalid Limbo offering or prizes");
        return true;
    }
    static State state(CompoundTag tag,long now){
        if(tag==null || (tag.contains(KEY) && !tag.contains(KEY,Tag.TAG_LONG)))return State.INVALID;
        long until=tag.getLong(KEY);
        if(until< -1 || (tag.contains(KEY) && until==0))return State.INVALID;
        return switch(Claims.status(tag,PRIZE,k->until==-1)){
            case INVALID -> State.INVALID;
            case CLAIMED -> until==-1?State.CLAIMED:State.INVALID;
            case READY -> State.WON;
            default -> until>now?State.RESTING:State.OPEN;
        };
    }
    static String departure(int baseline,int current){
        return baseline>=0 && current>baseline
            ?"已离场。本场有巨碑怪传送记录，建议在有遮挡的地方重试。"
            :"离开校对范围，本次挑战结束。";
    }
    static String claimProblem(State state,boolean eligible,boolean ownMenu){
        return switch(state){
            case INVALID -> "记录异常，已暂停挑战和领奖。";
            case CLAIMED -> "初读已完成。你已领取过这份奖励。";
            case OPEN, RESTING -> "请先完成初读挑战。";
            case WON -> !eligible ? "请在生存模式下离开载具后领取。"
                : !ownMenu ? "请先关闭容器后领取。" : null;
        };
    }
    static long begin(CompoundTag tag,long now){
        if(state(tag,now)!=State.OPEN)return 0;
        long until=Math.addExact(now,REST);
        tag.putLong(KEY,until);
        return until;
    }
    static boolean win(CompoundTag tag,long receipt){
        if(receipt<=0 || state(tag,0)!=State.RESTING || tag.getLong(KEY)!=receipt)return false;
        tag.putLong(KEY,-1);
        return true;
    }
    private LimboRecord(){}
}
