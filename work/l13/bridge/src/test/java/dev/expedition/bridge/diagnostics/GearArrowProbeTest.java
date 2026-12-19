package dev.expedition.bridge.diagnostics;

import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class GearArrowProbeTest {
    private static CompoundTag gear(Tag parts) {
        var construction=new CompoundTag();
        construction.put("Parts",parts);
        var data=new CompoundTag();
        data.put("Construction",construction);
        var root=new CompoundTag();
        root.put("SGear_Data",data);
        return root;
    }

    @Test void freshAndStatOnlyStacksHaveNoPartRecords() {
        assertEquals(0,GearArrowProbe.parts(null));
        var root=new CompoundTag();
        var data=new CompoundTag();
        data.put("Properties",new CompoundTag());
        root.put("SGear_Data",data);
        root.putInt("Damage",192);
        assertEquals(0,GearArrowProbe.parts(root));
        assertEquals(0,GearArrowProbe.parts(gear(new ListTag())));
    }

    @Test void countWithoutCreatingOrValidatingParts() {
        var parts=new ListTag();
        for(int i=0;i<3;i++)parts.add(new CompoundTag());
        var root=gear(parts);
        var saved=root.copy();
        assertEquals(3,GearArrowProbe.parts(root));
        assertEquals(saved,root);
    }

    @Test void malformedTagsAreNotReportedAsUnconfigured() {
        var root=new CompoundTag();
        root.putInt("SGear_Data",1);
        assertEquals(-1,GearArrowProbe.parts(root));
        root.put("SGear_Data",new CompoundTag());
        root.getCompound("SGear_Data").putString("Construction","?");
        assertEquals(-1,GearArrowProbe.parts(root));
        assertEquals(-1,GearArrowProbe.parts(gear(new CompoundTag())));
        var wrong=new ListTag();
        wrong.add(StringTag.valueOf("x"));
        assertEquals(-1,GearArrowProbe.parts(gear(wrong)));
    }

    @Test void bothCommandFormsShareDevelopmentGateAndNeverIssueAmmo() throws Exception {
        var dir=Path.of("src/main/java/dev/expedition/bridge/diagnostics");
        var command=Files.readString(dir.resolve("AcceptanceCommands.java"));
        var method=command.substring(command.indexOf("private int gearArrow("),command.indexOf("private int observe("));
        assertTrue(command.contains("gearArrow(c.getSource(),false)") && command.contains("gearArrow(c.getSource(),true)"));
        assertTrue(method.contains("require(source);") && method.indexOf("require(source);")<method.indexOf("GearArrowProbe.inspect("));
        assertTrue(command.contains("if(!source.hasPermission(4))") && command.contains("DevelopmentWorldGate.require("));
        var probe=Files.readString(dir.resolve("GearArrowProbe.java"));
        assertTrue(probe.contains("TagEntry.expandTag(ItemTags.ARROWS)") && probe.contains("describe(stack.copy())"));
        for(var token:new String[]{"addFreshEntity(","addItem(","setItem(","getInventory(",".shoot(",".shootFromRotation(",".releaseUsing("})
            assertFalse(probe.contains(token),token);
    }
}
