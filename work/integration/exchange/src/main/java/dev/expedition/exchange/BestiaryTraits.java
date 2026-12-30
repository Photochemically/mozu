package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.*;

/** Optional read-only view of the bridge's paid abilities. Never resolve other entities or links. */
final class BestiaryTraits {
    static final String STATE="expedition_bridge:mechanic_state";
    static final String PREFIX="expedition_bridge:mechanic_";
    private BestiaryTraits(){}
    static List<String> describe(UUID unit,Set<String> tags,CompoundTag data){
        if(!data.hasUUID("Unit") || !unit.equals(data.getUUID("Unit")) || !data.hasUUID("Portal")
            || !data.contains("Native",Tag.TAG_INT) || !data.contains("Ids",Tag.TAG_LIST))return List.of();
        var ids=data.getList("Ids",Tag.TAG_STRING);
        int bound=data.getInt("Native");
        if(bound<0 || bound>2 || ids.isEmpty() || ids.size()>2-bound)return List.of();
        var seen=new HashSet<String>();
        var hints=new ArrayList<String>();
        for(int i=0;i<ids.size();i++){
            var id=ids.getString(i);
            if(!tags.contains(PREFIX+id) || !seen.add(id))return List.of();
            var text=switch(id){
                case "armor" -> armor(data);
                case "tough" -> "坚韧";
                case "tough_rare" -> "坚韧·稀有";
                case "strong" -> "强壮";
                case "guard" -> "守护";
                case "symbiosis" -> "共生";
                case "adaptation" -> "适应";
                case "frenzy" -> data.getBoolean("FrenzyTriggered")?"狂乱已触发":
                    data.getBoolean("FrenzyWarned")?"狂乱将至":"狂乱";
                default -> "";
            };
            if(text.isEmpty())return List.of();
            hints.add(text);
        }
        return List.copyOf(hints);
    }
    private static String armor(CompoundTag state){
        double n=state.getDouble("ArmorPool");
        if(!state.contains("ArmorPool",Tag.TAG_DOUBLE) || !Double.isFinite(n) || n<0 || n>Integer.MAX_VALUE)return "";
        return n==0?"已破甲":"剩余护甲 "+(int)Math.ceil(n);
    }
}
