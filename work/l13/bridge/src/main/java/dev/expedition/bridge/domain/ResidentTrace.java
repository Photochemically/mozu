package dev.expedition.bridge.domain;

import java.util.*;
import dev.expedition.bridge.domain.FieldTrace.Point;

/** The actual WDA body, never its career annex. Immutable, optional and bound to one generation. */
public record ResidentTrace(UUID portal,int pocket,long seed,UUID run,String target,int tier,
                            int filtered,List<Person> people,List<Site> sites) {
    public static final String CAMP="dungeons_arise:merchant_campsite";
    public static final String PUB="dungeons_arise:greenwood_pub";
    public static final String ABBEY="dungeons_arise:monastery";
    public static final int MAX_PEOPLE=256, MAX_SITES=1024;
    public static boolean applies(DungeonCatalog.Choice choice){
        return choice!=null&&!choice.field().isEmpty()&&choice.content().provider()==DungeonSpec.Provider.WDA
                &&Set.of(CAMP,PUB,ABBEY).contains(choice.content().target());
    }
    public record Person(UUID id,Point spawn,boolean stalePotential){
        public Person {Objects.requireNonNull(id);Objects.requireNonNull(spawn);}
    }
    // Only blocks actually found in reachable pieces of these three structures.
    public enum Kind { JOB, BED, BELL, UTILITY }
    public static Kind kind(String name){
        return switch(name){
            case "minecraft:barrel","minecraft:lectern","minecraft:brewing_stand","minecraft:smoker",
                 "minecraft:cauldron","minecraft:water_cauldron","minecraft:lava_cauldron",
                 "minecraft:powder_snow_cauldron" -> Kind.JOB;
            case "minecraft:brown_bed","minecraft:light_blue_bed","minecraft:cyan_bed","minecraft:lime_bed",
                 "minecraft:light_gray_bed" -> Kind.BED;
            case "minecraft:bell" -> Kind.BELL;
            case "minecraft:furnace","minecraft:crafting_table","minecraft:anvil",
                 "minecraft:chipped_anvil","minecraft:damaged_anvil" -> Kind.UTILITY;
            default -> throw new IllegalArgumentException("Unknown WDA village site");
        };
    }
    public record Site(Point at,String block){
        public Site {Objects.requireNonNull(at);kind(block);}
    }
    public ResidentTrace{
        Objects.requireNonNull(portal);Objects.requireNonNull(run);
        people=List.copyOf(people);sites=List.copyOf(sites);
        if(!Set.of(CAMP,PUB,ABBEY).contains(target)||tier<1||tier>5||filtered<0||filtered>MAX_PEOPLE
                ||people.size()>MAX_PEOPLE||sites.size()>MAX_SITES
                ||people.stream().map(Person::id).distinct().count()!=people.size()
                ||sites.stream().map(Site::at).distinct().count()!=sites.size()
                ||!PUB.equals(target)&&people.stream().anyMatch(Person::stalePotential))
            throw new IllegalArgumentException("Invalid WDA village receipt");
    }
    private static boolean inside(BlockBounds bounds,Point p){return bounds.contains(p.x(),p.y(),p.z());}
    public void validate(PortalRecord p){
        var dest=p.destination();
        var choice=p.selection();
        if(!applies(choice)||dest==null||!portal.equals(p.id())||seed!=p.seed()||pocket!=dest.nativePocketId()
                ||!"dimdoors:dungeon_pockets".equals(dest.dimension())||!target.equals(p.structureId())
                ||!target.equals(choice.content().target())||tier!=choice.tier())
            throw new IllegalArgumentException("Foreign WDA village receipt");
        boolean keep=EncounterPolicy.keepsTemplateEntity(choice.content(),tier,"minecraft:villager");
        var field=p.fieldTrace();
        if((keep?filtered!=0:!people.isEmpty())
                ||field==null||!field.run().equals(run)
                ||people.stream().anyMatch(v->v.id().equals(field.resident())||!inside(dest.bounds(),v.spawn()))
                ||sites.stream().anyMatch(s->!inside(dest.bounds(),s.at())||
                    field.plots().stream().anyMatch(plot->inside(plot.bounds(),s.at()))))
            throw new IllegalArgumentException("Invalid WDA village scope");
    }
}
