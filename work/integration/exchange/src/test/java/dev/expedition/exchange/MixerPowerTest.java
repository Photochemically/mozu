package dev.expedition.exchange;

import java.io.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MixerPowerTest {
    private static CompoundTag charge(int value) {
        var data = new CompoundTag();
        data.putInt("energy", value);
        data.putInt("averageInsertion", 43);
        data.putInt("averageExtraction", 42);
        return data;
    }

    @Test void reloadingAndSavingAgainPreservesQueueAndAbsoluteBalance() throws IOException {
        var tag = new CompoundTag();
        tag.putString("processor", "queue");
        tag.putString("tank", "liquids");
        tag.putString("inventory", "solids");
        var input = charge(10821);
        MixerPower.write(tag, input);
        input.putInt("energy", 0);
        for (int i = 0; i < 3; i++) {
            var stream = new ByteArrayOutputStream();
            NbtIo.writeCompressed(tag, stream);
            tag = NbtIo.readCompressed(new ByteArrayInputStream(stream.toByteArray()));
            var saved = MixerPower.read(tag, 16000);
            assertEquals(charge(10821), saved);
            assertEquals("queue", tag.getString("processor"));
            assertEquals("liquids", tag.getString("tank"));
            assertEquals("solids", tag.getString("inventory"));
            assertEquals(4, tag.size());
            MixerPower.write(tag, saved);
        }
        MixerPower.write(tag, charge(0));
        assertEquals(charge(0), MixerPower.read(tag, 16000));
    }

    @Test void legacyAndCorruptTagsNeverAwardEnergy() {
        var tag = new CompoundTag();
        tag.putInt("energy", 3000);
        assertNull(MixerPower.read(tag, 16000));
        assertEquals(1, tag.size());
        tag.putString(MixerPower.KEY, "16000");
        assertNull(MixerPower.read(tag, 16000));
        for (int n : new int[]{-1, 16001, Integer.MAX_VALUE}) {
            MixerPower.write(tag, charge(n));
            assertNull(MixerPower.read(tag, 16000));
        }
        var wrong = charge(0);
        wrong.putLong("energy", 5);
        MixerPower.write(tag, wrong);
        assertNull(MixerPower.read(tag, 16000));
    }

    @Test void badAveragesDoNotOverrideValidChargeOrContaminateOtherMachines() {
        var a = new CompoundTag();
        var b = new CompoundTag();
        var bad = charge(16000);
        bad.putInt("averageInsertion", -2);
        bad.putInt("averageExtraction", 16001);
        MixerPower.write(a, bad);
        MixerPower.write(b, charge(10));
        var read = MixerPower.read(a, 16000);
        assertEquals(16000, read.getInt("energy"));
        assertEquals(0, read.getInt("averageInsertion"));
        assertEquals(0, read.getInt("averageExtraction"));
        read.putInt("energy", 9);
        assertEquals(16000, MixerPower.read(a, 16000).getInt("energy"));
        assertEquals(charge(10), MixerPower.read(b, 16000));
    }
}
