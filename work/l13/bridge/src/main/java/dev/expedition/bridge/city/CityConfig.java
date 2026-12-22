package dev.expedition.bridge.city;

import net.minecraftforge.common.ForgeConfigSpec;
import static dev.expedition.bridge.city.CityDanger.*;

public final class CityConfig {
    private CityConfig() {}
    public static final ForgeConfigSpec SPEC;
    private static final ForgeConfigSpec.EnumValue<Mode> MODE;
    private static final ForgeConfigSpec.IntValue LIT,QUIET,STREET,BUILDING,DEEP,DISTRICT,NATURAL,CAGE,SUMMON,EVENT,DIMENSION;
    private static final ForgeConfigSpec.BooleanValue FLOORS;
    private static final ForgeConfigSpec.IntValue PER_CAGE,DISTRICT_CAGES,DIMENSION_CAGES;
    private static final ForgeConfigSpec.IntValue DISTRICT_ELITE;
    private static final java.util.Map<Band,Row> ROWS=new java.util.EnumMap<>(Band.class);
    private record Row(ForgeConfigSpec.IntValue elite,ForgeConfigSpec.IntValue specialists,
                       ForgeConfigSpec.IntValue ranged,ForgeConfigSpec.IntValue blast,
                       ForgeConfigSpec.IntValue control,ForgeConfigSpec.IntValue flank){
        CityFormation.Limits read(){return new CityFormation.Limits(elite.get(),specialists.get(),
                ranged.get(),blast.get(),control.get(),flank.get());}
    }
    static {
        var b=new ForgeConfigSpec.Builder();
        var r=Rules.defaults();
        MODE=b.comment("OFF bypasses L12. OBSERVE records decisions without blocking. ENFORCE limits new arrivals only.",
                "Only recognised Lost Cities areas. No extra spawns or changes to existing mobs. Restart after editing.")
                .defineEnum("mode",r.mode());
        b.comment("Live hostile counts within 12 blocks horizontally, 4 vertically. Cleared living rooms allow zero.")
                .push("local");
        LIT=b.defineInRange("lit_room",r.lit(),1,512);
        QUIET=b.defineInRange("park_open",r.quiet(),1,512);
        STREET=b.defineInRange("street_highway_roof",r.street(),1,512);
        BUILDING=b.defineInRange("building",r.building(),1,512);
        DEEP=b.defineInRange("cellar_rail_ruin",r.deep(),1,512);
        b.pop();
        DISTRICT=b.comment("Live hostiles in a 32 block radius, 10 blocks vertically.")
                .defineInRange("district",r.district(),1,512);
        b.comment("Sliding 200 tick arrival limits. Local per source plus all managed arrivals in this dimension.")
                .push("arrivals");
        NATURAL=b.defineInRange("natural",r.natural(),1,512);
        CAGE=b.defineInRange("spawner",r.cage(),1,512);
        SUMMON=b.defineInRange("summon_reinforcement",r.summon(),1,512);
        EVENT=b.defineInRange("event_patrol",r.event(),1,512);
        DIMENSION=b.defineInRange("dimension_total",r.dimension(),1,512);
        b.pop();
        var farm=CityFarm.Limits.defaults();
        FLOORS=b.comment("A verified continuous full floor separates local pressure only. District caps always apply.")
                .define("separate_floors",farm.separateFloors());
        b.comment("Extra spawner admissions per 200 ticks. Zero disables that extra limit, never the basic caps.").push("farm");
        PER_CAGE=b.defineInRange("per_block",farm.perCage(),0,512);
        DISTRICT_CAGES=b.defineInRange("district",farm.district(),0,512);
        DIMENSION_CAGES=b.defineInRange("dimension_total",farm.dimension(),0,512);
        b.pop();
        var formation=CityFormation.Policy.defaults();
        b.comment("Live caps for new hostile arrivals. Zero suppresses this role. No added spawns.",
                "Elites overlap roles. Specialists are ranged, blast, control and flank combined.").push("formation");
        DISTRICT_ELITE=b.defineInRange("district_elite",formation.districtElite(),0,512);
        for(var band:CityFormation.Policy.defaultBands()){
            b.push(band.name().toLowerCase(java.util.Locale.ROOT));
            var row=formation.bands().get(band);
            ROWS.put(band,new Row(b.defineInRange("elite",row.elite(),0,512),
                    b.defineInRange("specialists",row.specialists(),0,512),
                    b.defineInRange("ranged",row.ranged(),0,512),
                    b.defineInRange("blast",row.blast(),0,512),
                    b.defineInRange("control",row.control(),0,512),
                    b.defineInRange("flank",row.flank(),0,512)));
            b.pop();
        }
        b.pop();SPEC=b.build();
    }
    static CityFarm.Limits farm(){
        return new CityFarm.Limits(FLOORS.get(),PER_CAGE.get(),DISTRICT_CAGES.get(),DIMENSION_CAGES.get());
    }
    static CityFormation.Policy formation(){
        var out=new java.util.EnumMap<Band,CityFormation.Limits>(Band.class);
        ROWS.forEach((k,v)->out.put(k,v.read()));
        return new CityFormation.Policy(DISTRICT_ELITE.get(),out);
    }
    static Rules rules(){
        return new Rules(MODE.get(),LIT.get(),QUIET.get(),STREET.get(),BUILDING.get(),DEEP.get(),
                DISTRICT.get(),NATURAL.get(),CAGE.get(),SUMMON.get(),EVENT.get(),DIMENSION.get());
    }
}
