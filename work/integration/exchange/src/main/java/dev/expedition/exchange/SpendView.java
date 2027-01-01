package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.SpendDesk.*;
import static dev.expedition.exchange.SpendResult.*;
import static dev.expedition.exchange.SpendPlan.*;
import static dev.expedition.exchange.SpendFollow.Review;

final class SpendView {
    private SpendView(){}
    private static final String CHECK=ROOT+" check",BALANCE=ROOT+" balance";
    static boolean isResult(String key){return Set.of("check","mark","renew","balance","clear").contains(key);}
    private static MutableComponent text(String value){return Component.literal(value);}
    static MutableComponent link(ServerPlayer p){
        return SpendFollow.active(p)?action("看结果",CHECK):action("记下现状",ROOT+" mark");
    }
    private static MutableComponent pages(String route,int page,int count){
        var nav=Component.empty();
        if(count>1)nav.append(" "+page+"/"+count);
        if(page>1)nav.append(action("上页",route+" "+(page-1)));
        if(page<count)nav.append(action("下页",route+" "+(page+1)));
        return nav;
    }
    static int show(ServerPlayer p,SpendProbe v,String key,int page){
        if(key.equals("clear")){
            SpendFollow.forget(p);
            p.sendSystemMessage(text("已清除这次用料对照。").append(action("返回",ROOT)));
            return 1;
        }
        var mark=SpendFollow.get(p);
        if(key.equals("mark")||key.equals("renew")){
            if(mark!=null&&key.equals("mark")){
                p.sendSystemMessage(text("沿用上次记录。").append(link(p)).append(action("重记现状",ROOT+" renew")));
                return 1;
            }
            mark=SpendFollow.mark(p,v);
            p.sendSystemMessage(text("记下 "+mark.recipes.size()+" 种候选成品、"+mark.worn.size()+" 件受损装备和当前进度。")
                .withStyle(ChatFormatting.AQUA));
            if(mark.skipped>0||v.partial)p.sendSystemMessage(text("同款难分或数据异常的装备已略过。"));
            p.sendSystemMessage(text("收好物品，10 分钟内点").append(link(p)).append(action("清除",ROOT+" clear"))
                .append(" · 离线、跨维度或重生失效"));
            return 1;
        }
        if(mark==null){
            p.sendSystemMessage(text("没有有效的事前记录，只看现状。").append(link(p)).append(action("怎么花",ROOT)));
            p.sendSystemMessage(next(p,v,null));
            return 1;
        }
        var review=SpendFollow.check(p,mark,v);
        boolean full=key.equals("balance");
        int size=full?review.balances().size():review.entries();
        int per=full?6:3;
        int count=Math.max(1,(size+per-1)/per);
        if(page>count)return Exchange.fail(p,"随身物资有变化，请重新点「看结果」。");
        var header=text(full?"余料明细":"本次变化").withStyle(ChatFormatting.GOLD)
            .append(pages(full?BALANCE:CHECK,page,count));
        if(full)header.append(action("看结果",CHECK));
        else header.append(action("重查",CHECK)).append(action("重记现状",ROOT+" renew")).append(action("清除",ROOT+" clear"));
        p.sendSystemMessage(header);
        if(full){
            p.sendSystemMessage(text("随身含副手和穿戴。可用只算主背包扣除留料后的普通材料。").withStyle(ChatFormatting.GRAY));
            review.balances().stream().skip((page-1L)*per).limit(per).forEach(b->p.sendSystemMessage(balance(b,true)));
            if(size==0)p.sendSystemMessage(text("已记用料没有可见变化。"));
            p.sendSystemMessage(action("查留料",ROOT+" hold"));
            return 1;
        }
        var mended=review.repairs().improved();
        for(int i=(page-1)*per;i<Math.min(size,page*per);i++){
            if(i<mended.size())p.sendSystemMessage(repair(mended.get(i)));
            else p.sendSystemMessage(product(p,review.gains().get(i-mended.size())));
        }
        if(page!=1)return 1;
        if(size==0&&review.registered().isEmpty()){
            String message=!mark.crafted.isEmpty()?"有取件记录，随身成品未净增。先查成品去向。":
                !review.balances().isEmpty()?"只看到普通用料变化，先查成品是否收好。":
                "还没看到成品净增、耐久回升或新登记。收好后可重查。";
            p.sendSystemMessage(text(message));
        }
        if(!review.registered().isEmpty()){
            var list=new StringJoiner("、");
            review.registered().forEach(k->list.add(criterion(k)));
            p.sendSystemMessage(text("新登记 · "+list).withStyle(ChatFormatting.GREEN));
        }
        if(review.repairs().unclear()+mark.skipped>0||v.partial)
            p.sendSystemMessage(text("装备有缺失、变化或同款难分，已略过不确定项。").withStyle(ChatFormatting.GRAY));
        if(!review.balances().isEmpty()){
            var row=text("普通余料 · ");
            int i=0;
            for(var b:review.balances()){
                if(i==2)break;
                if(i++>0)row.append("，");
                row.append(balance(b,false));
            }
            p.sendSystemMessage(row.append(action("查余料 "+review.balances().size(),BALANCE)));
        }
        p.sendSystemMessage(next(p,v,review));
        return 1;
    }

    private static MutableComponent balance(Balance b,boolean detail){
        var out=name(b.item()).append(" 随身 "+b.was()+"→"+b.carried());
        if(detail||b.free()!=b.carried())out.append(" · 主包可用 "+b.free());
        if(detail&&b.held()>0)out.append(" · 留 "+b.held());
        return out;
    }
    private static MutableComponent product(ServerPlayer p,Gain gain){
        var out=name(gain.item()).append(" 净增 "+gain.count());
        if(gain.batches()>0)out.append(" · 取件与 "+gain.batches()+" 批用料相符");
        else out.append(" · 来源待核");
        var slot=gain.recipe().slot();
        if(slot!=null){
            var worn=p.getItemBySlot(slot);
            if(!worn.isEmpty()&&SilentParts.key(worn).equals(gain.item()))out.append(" · 已穿戴");
        }
        return out;
    }
    private static MutableComponent repair(Mended m){
        var old=m.worn().before();
        var out=name(old.item()).append(old.id()==null?" 同型耐久 ":" 耐久 ")
            .append(old.left()+"→"+m.now().left()+"/"+m.now().max()+"（+"+m.restored()+"）");
        if(m.took())out.append(" · 铁砧取件相符");
        if(m.low())out.append(" · 仍偏低");
        return out;
    }
    private static MutableComponent next(ServerPlayer p,SpendProbe v,Review r){
        var out=text("下一步 · ").withStyle(ChatFormatting.YELLOW);
        if(v.repairs!=null)for(var row:v.repairs.rows())if(row.job().critical()){
            out.append("先停用"+row.job().place()+"低耐久装备");
            for(var draw:row.draws())if(draw.missing()>0){
                out.append("，补").append(name(draw.step().material().id())).append(" ×"+draw.missing());
                break;
            }
            return out.append(action("核对维修",ROOT+" care"));
        }
        if(r!=null)for(var g:r.gains()){
            var slot=g.recipe().slot();
            if(slot!=null&&p.getItemBySlot(slot).isEmpty())return out.append("试穿").append(name(g.item())).append("，补上"+RepairWatch.place(slot)+"空位");
        }
        var b=v.ledger;
        if(b.hasPair())return out.append(b.split()?"把 4 份稳定织物合在同一格":"重新拿起暗金属锭和稳定织物")
            .append("，核对登记，材料保留").append(action("备料","path mid base"));
        if(v.job!=null&&WorkFollow.tracking(p,v.job))return out.append("沿用「"+v.job.title()+"」").append(action("看工序","trip next"));
        if(r!=null){
            for(var gain:r.gains()){
                var id=gain.item();
                var note=follow(id,v.pending);
                if(!note.isEmpty())return out.append(note).append(action("细看","path mid "+route(id).key()));
                if(id.equals(BUCKET))return out.append("带上铁桶取水，给农田或工坊供水");
                if(id.equals(MasterGoods.FIBER)&&MasterDesk.pearlPending(p))
                    return out.append("核对星纤维研习，再决定是否织成钢织星线").append(action("研习","path master arcana"));
            }
            for(String key:r.registered()){
                var id=SpendResult.product(key);
                var note=follow(id,v.pending);
                if(!note.isEmpty())return out.append(note).append(action("细看","path mid "+route(id).key()));
            }
            if(!r.registered().isEmpty())return out.append("沿新登记的进度选一条路线").append(action("成长","path mid"));
        }
        var spent=new HashSet<String>();
        if(r!=null)for(var change:r.balances())if(change.net()<0)spent.add(change.item());
        var choice=forward(b,v.shortlist(),r!=null&&!r.repairs().improved().isEmpty(),spent);
        if(choice.isPresent()){
            var c=choice.get();
            if(!c.supplied(b)){
                // Show just the first gap. The lane lists every required input.
                for(var e:c.cost().entrySet()){
                    int shortBy=e.getValue()-b.left(e.getKey());
                    if(shortBy<=0)continue;
                    out.append("为"+c.title()+"补").append(name(e.getKey())).append(" ×"+shortBy);
                    if(e.getKey().equals(SpendProbe.IRON_BAR))out.append(b.left("minecraft:raw_iron")>0?"，先熔炼粗铁":"，下矿找粗铁");
                    break;
                }
            }else if(c.actionable(b))out.append(c.site().station()+"制作"+c.title());
            else out.append("核对"+c.title()+" · "+c.site().station());
            return out.append(action("用料",ROOT+" "+c.lane().key()));
        }
        if(!v.spares.isEmpty())return out.append("先试穿已有的备用防具");
        if(v.job!=null&&JourneyLog.enabled())return out.append("核对已记目标的缺料").append(action("清单","trip source"));
        return out.append("按现有装备检查进门准备").append(action("准备","start door"));
    }
}
