package dev.expedition.bridge.domain;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.domain.DimensionDoorProfile.Door.*;

class DimensionDoorProfileTest {
    @Test void allApprovedIntervalsAndRareDoorSharesAreExact() {
        for (var profile : DimensionDoorProfile.values()) {
            var actual = new EnumMap<DimensionDoorProfile.Door, Integer>(DimensionDoorProfile.Door.class);
            for (int i = 0; i < 1000; i++) actual.merge(profile.choose(i), 1, Integer::sum);
            var ordered = List.of(CHERRY,OAK,DARK_OAK,WARPED,CRIMSON,GOLD,UNSTABLE,EMBER,ECHO);
            var expected = switch (profile) {
                case OVERWORLD -> List.of(150,300,300,150,50,25,25,0,0);
                case NETHER -> List.of(0,150,300,250,100,25,25,150,0);
                case END -> List.of(0,50,250,350,150,25,25,0,150);
            };
            assertEquals(expected, ordered.stream().map(x -> actual.getOrDefault(x,0)).toList());
            assertThrows(IllegalArgumentException.class, () -> profile.choose(-1));
            assertThrows(IllegalArgumentException.class, () -> profile.choose(1000));
        }
    }

    @Test void onlyThreeSourcesAndNoLegacySlotDrift() {
        assertEquals(EMBER, DimensionDoorProfile.forSource("minecraft:the_nether").choose(0));
        assertEquals(ECHO, DimensionDoorProfile.forSource("minecraft:the_end").choose(0));
        assertThrows(IllegalArgumentException.class, () -> DimensionDoorProfile.forSource("dimdoors:dungeon_pockets"));
        var overworld = DimensionDoorProfile.forSource("minecraft:overworld");
        for (int i = 0; i < 1000; i++)
            assertEquals(NaturalEntryPlan.choose(NaturalEntryPlan.Policy.defaults().weights(), i).name(), overworld.choose(i).name());
    }

    @Test void eachDoorHasFourDistinctRgbaStatesWithTwoSixteenPixelHalves() throws Exception {
        for (String name : List.of("ember","echo")) {
            var frames = new HashSet<List<Integer>>();
            for (int frame = 0; frame < 4; frame++) {
                var pixels = new java.util.ArrayList<Integer>();
                for (var half : List.of("top","bottom")) {
                    var path = "/assets/expedition_bridge/textures/block/expedition_doors/" + name + "_" + frame + "_" + half + ".png";
                    try (var data = Objects.requireNonNull(getClass().getResourceAsStream(path), path)) {
                        var image = ImageIO.read(data);
                        assertEquals(16,image.getWidth());
                        assertEquals(16,image.getHeight());
                        assertTrue(image.getColorModel().hasAlpha());
                        assertEquals(32,image.getColorModel().getPixelSize());
                        for (int y=0; y<16; y++) for (int x=0; x<16; x++) pixels.add(image.getRGB(x,y));
                    }
                }
                frames.add(pixels);
            }
            assertEquals(4,frames.size());
        }
    }
}
