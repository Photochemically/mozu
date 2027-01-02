package dev.expedition.exchange;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import static dev.expedition.exchange.LimboArchive.Site;
import static dev.expedition.exchange.WorldChapter.Mark;

/** Three loose ends. One trip to the chorus can settle any number of them. */
final class Vacancy {
    private Vacancy(){}
    static final String KEY="expedition_exchange:vacant_seats";
    static final int ALL=7;
    enum Seat {
        PLATFORM(Site.PLATFORM,LimboSurvey.Kind.MOTH,
            "站牌底下，半张车票还在滴水。背面写着「回程两人」。",
            "有人从车窗里递还了另一半。票上的两个名字都是我的。"),
        BELL(Site.BELFRY,LimboSurvey.Kind.HART,
            "椅子上搁着一口小钟。钟舌早掉了，椅背却一下下地颤。",
            "我听见钟声，伸手捂住嘴。最后一声，果然没敲响。"),
        LETTER(Site.STACKS,LimboSurvey.Kind.GUEST,
            "纸上只写了半句。「倘若你先回到家里，请替我」",
            "紫颂枝上挂着后半张。「把门闩好。我也许还会回来。」");
        final Site site;
        final LimboSurvey.Kind witness;
        final String fragment,reply;
        Seat(Site site,LimboSurvey.Kind witness,String fragment,String reply){
            this.site=site;this.witness=witness;this.fragment=fragment;this.reply=reply;
        }
        int bit(){return site.bit;}
        static Seat at(Site site){
            for(var seat:values())if(seat.site==site)return seat;
            return null;
        }
    }
    static boolean open(WorldChapter world,boolean archive,boolean island){
        return archive && world!=null && world.has(Mark.NAME) && (!island || world.has(Mark.END));
    }
    // The low three bits are finds. The next three are answers heard in the End.
    static int answered(int bits){return bits>>>3;}
    static boolean valid(int bits){return bits>=0 && bits<64 && (answered(bits)&bits)==answered(bits);}
    static int read(CompoundTag book){
        if(book==null)return -1;
        if(!book.contains(KEY))return 0;
        int n=book.getByte(KEY);
        return book.contains(KEY,Tag.TAG_BYTE) && n>0 && valid(n)?n:-1;
    }
    static boolean known(int bits,Seat seat){return valid(bits) && seat!=null && (bits&seat.bit())!=0;}
    static int pending(int bits){return valid(bits)?bits&ALL&~answered(bits):0;}
    static boolean find(CompoundTag book,Seat seat){
        int bits=read(book);
        if(bits<0 || seat==null || known(bits,seat))return false;
        book.putByte(KEY,(byte)(bits|seat.bit()));
        return true;
    }
    static int settle(CompoundTag book){
        int bits=read(book),n=pending(bits);
        if(n!=0)book.putByte(KEY,(byte)(bits|(n<<3)));
        return n;
    }
    static boolean counter(int bits,EchoThread.Chapter stage,boolean won){
        return valid(bits) && answered(bits)!=0 && stage==EchoThread.Chapter.HOME && won;
    }
    static String clue(int bits,boolean end,boolean ready){
        if(bits<0)return "空席记录有异，原页已保留。";
        if(!end)return "边狱三处常驻遗址多了一把椅子。屠龙后带回外岛的余响。";
        if(bits==0)return "在还乡站、丧钟廊或遗书库，主手拿余响，副手留空。";
        if(pending(bits)!=0)return "主手持余响，副手留空，盯住外岛紫颂植株的根。";
        return "紫颂根能听见附近的城和折跃门。"+(ready?"残照红框内握余响，背向它蹲稳。":"亲自走完第七声，余响还可接住红影。");
    }
}
