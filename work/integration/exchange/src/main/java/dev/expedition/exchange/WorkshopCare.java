package dev.expedition.exchange;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** The ordinary repair price and the preservation floor overlap. Neither is charged twice. */
final class WorkshopCare {
    private WorkshopCare() {}

    record Fee(int base,int enchantments,boolean affixes,boolean gems) {
        int floor(){return (enchantments>0?1:0)+(affixes?1:0)+(gems?1:0);}
        int prior(){return Math.max(base,floor());}
        int extra(){return prior()-base;}
        String summary() {
            return "附魔 "+enchantments+" 项"+(affixes?"、词缀":"")+(gems?"、宝石":"")
                +" · 保护费 "+floor()+" 级，已有费用抵扣后加 "+extra()+" 级";
        }
    }
    static Fee assess(CompoundTag tag,int prior,int initial,boolean enabled) {
        if(prior<0 || initial<0)return null;
        int base=Math.max(prior,initial);
        if(!enabled || tag==null)return new Fee(base,0,false,false);
        var enchants=ArmorTags.read(tag);
        if(enchants==null)return null;
        var affix=tag.getCompound("affix_data");
        if(affix.contains("affixes") && !affix.contains("affixes",Tag.TAG_COMPOUND))return null;
        return new Fee(base,enchants.size(),!affix.getCompound("affixes").isEmpty(),
                EnhancementSafety.gems(affix)==EnhancementSafety.State.INLAID);
    }

    // A full restoration may need more than one visit. The last visit can be smaller.
    record Total(int visits,int units,int firstCost,int lastCost) {
        long levels(){return (long)(visits-1)*firstCost+lastCost;}
    }
    static Total restore(Maintenance.Rule rule,int max,int damage,int prior) {
        var first=rule.quote(max,damage,rule.limit(),prior);
        if(first==null)return null;
        int beforeLast=(damage-1)/first.restored();
        var last=rule.quote(max,damage-beforeLast*first.restored(),rule.limit(),prior);
        if(last==null)return null;
        return new Total(beforeLast+1,beforeLast*first.units()+last.units(),first.cost(),last.cost());
    }

    record Range(int low,int high) {
        static Range from(int[] counts) {
            if(counts==null || counts.length!=2 || counts[0]<0 || counts[1]<counts[0] || counts[1]>64)return null;
            return new Range(counts[0],counts[1]);
        }
        String display(){return low==high?Integer.toString(low):low+"～"+high;}
        String comparedTo(Range full) {
            if(equals(full))return "修满后范围不变";
            if(low==full.low && high<full.high)return "修满仅提高上限 "+(full.high-high)+"，最低不变";
            return "修满后 "+full.display();
        }
    }
}
