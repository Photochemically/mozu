package dev.expedition.bridge.city;

import net.minecraftforge.common.ForgeConfigSpec;
import static dev.expedition.bridge.city.CityDanger.*;

public final class CityConfig {
    private CityConfig() {}
    public static final ForgeConfigSpec SPEC;
    private static final ForgeConfigSpec.EnumValue<Mode> MODE;
    private static final ForgeConfigSpec.IntValue LIT,QUIET,STREET,BUILDING,DEEP,DISTRICT,NATURAL,CAGE,SUMMON,EVENT,DIMENSION;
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
        b.pop();SPEC=b.build();
    }
    static Rules rules(){
        return new Rules(MODE.get(),LIT.get(),QUIET.get(),STREET.get(),BUILDING.get(),DEEP.get(),
                DISTRICT.get(),NATURAL.get(),CAGE.get(),SUMMON.get(),EVENT.get(),DIMENSION.get());
    }
}
