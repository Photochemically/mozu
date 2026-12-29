package dev.expedition.exchange;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** A closed, finite vocabulary. The printed book and HUD never carry the stage marker. */
public enum LimboRole {
    MOTH(0,7), HART(1,7), GUEST(2,7), READER(3,12), ECHO(4,12), SEAL(5,12),
    RELIC(6,8), KNOCK(7,9), MIRROR(8,9), PILLAR(9,16), STRIKE(10,12), SIGNS(11,9),
    BORROWER(2,7), TRAIN(0,8), STAR(5,8), SHADOW(4,8), REFLECTION(8,9), LANE(9,8);
    private static final LimboRole[] ALL=values();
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
        if(marker==null || !FONT.equals(style.getFont()) || !text.getSiblings().isEmpty())return null;
        for(var form:ALL)if(form.marker.equals(marker)){
            String s=text.getString();
            if(s.length()==1 && ((s.charAt(0)-LimboImages.FIRST)>>2)==form.glyph)return form;
            return null;
        }
        return null;
    }
    // Model front is local +Z. Display uses a negative Y rotation, measured from world +Z.
    static float facing(double dx,double dz){return (float)Math.toDegrees(Math.atan2(-dx,dz));}
}
