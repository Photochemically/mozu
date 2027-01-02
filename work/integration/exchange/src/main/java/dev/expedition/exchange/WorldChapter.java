package dev.expedition.exchange;

import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

/** Shared by the dimensions of one save. Stable bits, never enum ordinals. */
final class WorldChapter extends SavedData {
    static final String FILE="expedition_world_chapters";
    enum Mark {
        SEA(1,"远古守卫者","神殿深处传来一声闷响。海里有一列灯正向上浮。","潜潮莓果附加夜视 60 秒"),
        ASH(2,"凋灵","炉火里落了一层灰。下界的灰地上亮起两排金柱。","余烬蜜果附加抗性提升 20 秒"),
        END(4,"末影龙","末地外岛出现了不肯散去的长影。","轻羽巧克力附加速度 30 秒"),
        NAME(8,"点名人","人已散场。远处有人把椅子一把把拉开。","夜行甜卷附加急迫 45 秒");
        String gift(boolean meals){
            String gift=switch(this){
                case SEA -> "水下主手持海洋之心，蹲下对空使用，疾泳 8 秒。深海与神殿附近有上升的回流";
                case ASH -> "着火时主手持下界之星，蹲下对空使用，灭火并抗火 5 秒。留意下界要塞和灵魂沙峡谷的灰渡";
                case END -> "外岛「残照」锁住脚下时，移开或迎面举盾。它会留下失重的余响";
                case NAME -> "有人完成初读。逆读仍需个人资格";
            };
            return meals?gift+"。"+benefit:gift;
        }
        final int bit;
        final String title,omen,benefit;
        Mark(int bit,String title,String omen,String benefit){
            this.bit=bit;this.title=title;this.omen=omen;this.benefit=benefit;
        }
    }
    private static final int KNOWN=Mark.SEA.bit|Mark.ASH.bit|Mark.END.bit|Mark.NAME.bit;
    private int bits;
    private CompoundTag original;
    static WorldChapter read(CompoundTag tag){
        var result=new WorldChapter();
        if(!tag.getAllKeys().equals(Set.of("version","victories")) || !tag.contains("version",Tag.TAG_INT)
                || tag.getInt("version")!=1 || !tag.contains("victories",Tag.TAG_INT)
                || (tag.getInt("victories") & ~KNOWN)!=0){
            result.original=tag.copy();
        }else result.bits=tag.getInt("victories");
        return result;
    }
    @Override public CompoundTag save(CompoundTag tag){
        if(original!=null)return original.copy();
        tag.putInt("version",1);
        tag.putInt("victories",bits);
        return tag;
    }
    boolean valid(){return original==null;}
    boolean has(Mark mark){return valid() && (bits&mark.bit)!=0;}
    boolean win(Mark mark){
        if(!valid() || has(mark))return false;
        bits|=mark.bit;
        setDirty();
        return true;
    }
    boolean resonance(){return has(Mark.SEA) && has(Mark.ASH);}
    boolean outer(double x,double z,int roll){
        return has(Mark.END) && WorldRules.outside(x,z) && roll==0;
    }
    String next(){
        if(!valid())return "世界记录格式异常，已保留原件。";
        if(has(Mark.END))return "去末地外岛，留意「残照」。";
        if(!has(Mark.SEA) && !has(Mark.ASH))return "神殿深处，或灰烬中的凋灵。";
        if(!has(Mark.SEA))return "海下还有一颗心脏在跳。";
        if(!has(Mark.ASH))return "去听凋灵降临时的第一声。";
        return "末地的天还没亮。";
    }
}
