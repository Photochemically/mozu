package dev.expedition.bridge.domain;

import java.util.*;

/** A frozen optional edition. No setting is consulted when an old entrance is resumed. */
public final class FieldEdition {
    private FieldEdition(){}
    public static final String VERSION="grass_v1";
    public static final List<String> JOBS=List.of("engineer","machinist","electrician","outfitter","gunsmith");
    public static final List<String> CHERRY=List.of("dungeons_arise:small_prairie_house",
            "dungeons_arise:merchant_campsite","dungeons_arise:monastery");
    public static boolean supports(DungeonSpec spec){
        return spec.provider()==DungeonSpec.Provider.WDA && (spec.environment().surface()==IslandPlan.Surface.GRASS
                || spec.target().equals("dungeons_arise:plague_asylum"));
    }
    public static void checkCherry(DungeonSpec spec){
        if(!CHERRY.contains(spec.target()) || spec.provider()!=DungeonSpec.Provider.WDA
                || spec.environment().surface()!=IslandPlan.Surface.GRASS || spec.environment().entryMode()!=DungeonSpec.EntryMode.PERIMETER
                || !spec.tiers().contains(1))throw new IllegalArgumentException("Missing safe cherry field");
    }
    public static String cherryTarget(int roll) {
        if(roll<0||roll>=100)throw new IllegalArgumentException("Cherry roll out of range");
        return CHERRY.get(roll<70?0:roll<90?1:2);
    }
    public static String job(long seed){return JOBS.get(new Random(seed^0x434845525259L).nextInt(JOBS.size()));}
    public static void validate(String field,DungeonSpec spec,int tier){
        if(field.isEmpty())return;
        if(!supports(spec))throw new IllegalArgumentException("Unsupported field site");
        if(field.equals(VERSION))return;
        if(!JOBS.contains(field)||tier!=1)throw new IllegalArgumentException("Invalid field career");
        checkCherry(spec);
    }
}
