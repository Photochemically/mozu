package dev.expedition.exchange;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** A closed, finite vocabulary. The printed book and HUD never carry the stage marker. */
public enum LimboRole {
    MOTH(0,7), HART(1,7), GUEST(2,7), READER(3,24), ECHO(4,24), SEAL(5,24),
    RELIC(6,8), KNOCK(7,9), MIRROR(8,9), PILLAR(9,16), STRIKE(10,12), SIGNS(11,9),
    BORROWER(2,7), TRAIN(0,8), STAR(5,8), SHADOW(4,8), REFLECTION(8,9), LANE(9,8);
    private static final LimboRole[] ALL=values();
    public static final int COUNT=ALL.length;
    private static final ResourceLocation FONT=ResourceLocation.parse("expedition_exchange:limbo");
    final int glyph,scale;
    private final String marker;
    LimboRole(int glyph,int scale){
        this.glyph=glyph;this.scale=scale;this.marker="expedition_exchange:figure/"+name();
    }
    static LimboRole of(int row){return ALL[row];}
    Component projection(int frame){
        return LimboImages.icon(glyph,frame).copy().withStyle(style->style.withInsertion(marker));
    }
    /** Match exactly one marked glyph. Other text displays, even those using this font, stay vanilla. */
    public static LimboRole identify(Component text){
        var style=text.getStyle();
        String marker=style.getInsertion();
        if(marker!=null)for(var form:ALL)if(form.marker.equals(marker))
            return matches(text,form.glyph)?form:null;
        return null;
    }
    static boolean matches(Component text,int glyph){
        if(!FONT.equals(text.getStyle().getFont()) || !text.getSiblings().isEmpty())return false;
        String s=text.getString();
        return s.length()==1 && ((s.charAt(0)-LimboImages.FIRST)>>2)==glyph;
    }
    public boolean reader(){return this==READER || this==ECHO || this==SEAL;}
    // Only the full actor moves back. Close-up effects borrow its glyph, not its world size.
    public int displayScale(boolean effect){return reader() && effect?12:scale;}
    public static final double FOOT=.14;
    public static double range(boolean holding){return holding?6.6:7.5;}
    static boolean newAct(int old,int key){
        return old>=0 && (key&3)>(old&3) && of(old/4).reader() && of(key/4).reader();
    }
    // Model front is local +Z. Display uses a negative Y rotation, measured from world +Z.
    static float facing(double dx,double dz){return (float)Math.toDegrees(Math.atan2(-dx,dz));}
}
