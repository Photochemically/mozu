package dev.expedition.exchange;

import java.util.*;
import java.util.stream.Collectors;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import static dev.expedition.exchange.ArmorSets.*;

/** An on-demand search, no inventory writes. Rank changes in suit effects only, never gear quality. */
final class SuitBag {
    private SuitBag() {}
    record Candidate(int index,Piece piece) {
        String label() {
            String pos=index<9?"快捷栏"+(index+1):"背包"+(index/9)+"行"+(index%9+1)+"列";
            return piece.part().family().title+"·"+piece.part().slot().label+"（"+pos+"）";
        }
        Outfit apply(Outfit outfit) { return outfit.replace(piece.part().slot(),piece); }
    }
    record Plan(List<Candidate> swaps,Result after,String loss) {
        boolean full(){return after.counts().containsValue(4);}
        String details(){
            return swaps.stream().map(Candidate::label).collect(Collectors.joining(" + "))+" → "+SuitGuide.summary(after);
        }
    }

    private static final Comparator<Plan> PREFERENCE=Comparator
        .comparing((Plan p)->!p.loss().isEmpty())
        .thenComparingInt(p->p.swaps().size())
        .thenComparingInt(p->p.after().linked()?0:p.full()?1:p.after().mixed()?2:3)
        .thenComparingInt(p->p.swaps().get(0).index())
        .thenComparingInt(p->p.swaps().size()==1?-1:p.swaps().get(1).index());

    private static boolean gains(Result before,Result after) {
        for(var f:Family.values())if(after.power(f)>before.power(f))return true;
        return false;
    }
    private static void add(Map<List<Integer>,Plan> choices,Result before,Result after,List<Candidate> swaps) {
        if(!gains(before,after))return;
        var key=Arrays.stream(Family.values()).map(after::power).toList();
        var plan=new Plan(swaps,after,SuitGuide.loss(before,after));
        choices.merge(key,plan,(left,right)->PREFERENCE.compare(left,right)<=0?left:right);
    }

    static List<Plan> suggest(Outfit now,List<Candidate> bag,Set<Slot> locked) {
        // At most one option per real part (24), prefer a piece satisfying the link condition.
        var unique=new LinkedHashMap<Part,Candidate>();
        for(var candidate:bag) {
            Part part=candidate.piece.part();
            if(locked.contains(part.slot()))continue;
            unique.merge(part,candidate,(a,b)->b.piece.ready()&&!a.piece.ready()?b:a);
        }
        Result before=now.resolve();
        var choices=new HashMap<List<Integer>,Plan>();
        var items=List.copyOf(unique.values());
        var singles=items.stream().map(c->c.apply(now).resolve()).toList();
        for(int i=0;i<items.size();i++) {
            var first=items.get(i);
            add(choices,before,singles.get(i),List.of(first));
            for(int j=i+1;j<items.size();j++) {
                var second=items.get(j);
                if(first.piece.part().slot()==second.piece.part().slot())continue;
                Result next=second.apply(first.apply(now)).resolve();
                // Each proposed replacement must unlock something not reached by the other alone.
                if(gains(singles.get(i),next) && gains(singles.get(j),next))
                    add(choices,before,next,List.of(first,second));
            }
        }
        return choices.values().stream().sorted(PREFERENCE).limit(3).toList();
    }

    static boolean bound(ItemStack item) {
        return !item.isEmpty() && EnchantmentHelper.hasBindingCurse(item.copy());
    }

    static int show(ServerPlayer player) {
        var rules=Exchange.loaded.sets();
        if(rules.parts().isEmpty())return SuitGuide.show(player,false);
        var locked=EnumSet.noneOf(Slot.class);
        for(EquipmentSlot where:EquipmentSlot.values())if(where.isArmor() && bound(player.getItemBySlot(where)))
            locked.add(SuitEffects.slot(where));
        var candidates=new ArrayList<Candidate>();
        var inventory=player.getInventory().items;
        for(int i=0;i<inventory.size();i++) {
            var item=inventory.get(i);
            if(item.isEmpty() || !(item.getItem() instanceof ArmorItem armor))continue;
            var where=armor.getEquipmentSlot();
            var piece=SuitEffects.piece(rules,where,item);
            if(piece!=null && !bound(item) && item.copy().canEquip(where,player))candidates.add(new Candidate(i,piece));
        }
        var now=SuitEffects.worn(player,rules);
        var plans=suggest(now,candidates,locked);
        player.sendSystemMessage(Component.literal("只看套装专长，跳过绑定诅咒。请另核对护甲、供气、耐久和词缀。")
                .withStyle(ChatFormatting.GRAY).append(Exchange.action("看当前","gear set")));
        if(plans.isEmpty())player.sendSystemMessage(Component.literal("背包里没有只换一两件就能新增或提升专长的组合。"));
        for(var plan:plans) {
            var line=Component.literal(plan.details()).withStyle(ChatFormatting.AQUA);
            if(Exchange.loaded.loadout())line.append(Exchange.action("完整对照","gear swap "+plan.swaps().stream()
                .map(p->Integer.toString(p.index()+1)).collect(Collectors.joining(" "))));
            player.sendSystemMessage(line);
            if(!plan.loss().isEmpty())player.sendSystemMessage(Component.literal(plan.loss()).withStyle(ChatFormatting.RED));
        }
        return 1;
    }
}
