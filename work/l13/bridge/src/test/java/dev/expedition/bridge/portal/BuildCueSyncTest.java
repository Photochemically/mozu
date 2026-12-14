package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.BuildProgress;
import dev.expedition.bridge.domain.NaturalEntryPlan;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BuildCueSyncTest {
    @Test void compactUpdatesRetainSourceNotPocketCoordinates() {
        for(var door:NaturalEntryPlan.Type.values())
            for(var state:List.of(BuildProgress.START,BuildProgress.index(1,2),BuildProgress.SAVING,
                    BuildProgress.READY,BuildProgress.FAILED)) {
                var update=new BuildCueSync.Update(ResourceLocation.parse("minecraft:the_end"),
                        new BlockPos(-21110,79,1569),door,state);
                var buf=new FriendlyByteBuf(Unpooled.buffer());
                try {
                    update.encode(buf);
                    assertTrue(buf.readableBytes()<48);
                    assertEquals(update,BuildCueSync.Update.decode(buf));
                    assertFalse(buf.isReadable());
                } finally {buf.release();}
            }
    }
}
