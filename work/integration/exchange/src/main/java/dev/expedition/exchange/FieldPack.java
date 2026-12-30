package dev.expedition.exchange;

import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import static dev.expedition.exchange.ArmorSets.*;
import static dev.expedition.exchange.FieldKits.*;

/** Inventory hints only, evaluated on demand. Never simulate Curios swaps or promise slot availability. */
final class FieldPack {
    record Spare(String id,int index,Piece armor){
        String place(){
            if(index==40)return "副手";
            return index<9?"快捷栏"+(index+1):"背包"+(index/9)+"行"+(index%9+1)+"列";
        }
    }
    record Choice(Spare spare,String loss){}
    static Choice prefer(Mode mode,Outfit worn,List<Spare> options,boolean locked){
        var before=worn.resolve();
        return options.stream().filter(s->mode.heads.contains(s.id))
            .filter(s->!locked || s.id.equals("create:goggles"))
            .map(s->new Choice(s,s.id.equals("create:goggles")?"":SuitGuide.loss(before,worn.replace(Slot.HEAD,s.armor).resolve())))
            .min(Comparator.comparing((Choice c)->!c.loss.isEmpty()).thenComparingInt(c->c.spare.index)).orElse(null);
    }
    private final List<Spare> spares=new ArrayList<>();
    private final Outfit outfit;
    private final boolean bound;
    private String lens="未携带",needle="未携带";
    FieldPack(ServerPlayer p,FieldKits field){
        var rules=Exchange.loaded.sets();
        outfit=SuitEffects.worn(p,rules);
        bound=SuitBag.bound(p.getItemBySlot(EquipmentSlot.HEAD));
        var inventory=p.getInventory();
        for(int i=0;i<=40;i++){
            if(i>=36 && i<40)continue;
            var stack=inventory.getItem(i);
            if(stack.isEmpty())continue;
            String id=SilentParts.key(stack);
            if(stack.is(Items.SPYGLASS)){lens=new Spare(id,i,null).place();continue;}
            if(FieldSurvey.compass(stack)){needle=new Spare(id,i,null).place();continue;}
            boolean head=field.modes().stream().anyMatch(m->m.heads.contains(id));
            if(!head && field.modes().stream().noneMatch(m->m.item.equals(id)))continue;
            if(!FieldWear.usable(stack) || SuitBag.bound(stack))continue;
            if(head && !id.equals("create:goggles") && !stack.copy().canEquip(EquipmentSlot.HEAD,p))continue;
            spares.add(new Spare(id,i,head?SuitEffects.piece(rules,EquipmentSlot.HEAD,stack):null));
        }
    }
    String tools(){return "望远镜 · "+lens+"    普通指南针 · "+needle;}
    void hints(ServerPlayer p,Mode m,Worn worn){
        var line=Component.empty().withStyle(ChatFormatting.AQUA);
        if(!worn.item(m))spares.stream().filter(s->s.id.equals(m.item)).findFirst().ifPresent(s->line.append(" 饰品在"+s.place()));
        if(!worn.head(m)){
            var swap=prefer(m,outfit,spares,bound);
            if(swap!=null){
                line.append(" 头具在"+swap.spare.place());
                if(Exchange.loaded.loadout() && m!=Mode.MINE)line.append(Exchange.action("完整对照",
                    "gear swap "+(swap.spare.index==40?37:swap.spare.index+1)));
                if(m==Mode.MINE)line.append("（先看头部饰品槽，可保留头盔）");
                if(!swap.loss.isEmpty())line.append(Component.literal(" · 换后"+swap.loss).withStyle(ChatFormatting.GOLD));
            }else if(bound)line.append(" 头盔已绑定");
        }
        if(!line.getSiblings().isEmpty())p.sendSystemMessage(line);
    }
}
