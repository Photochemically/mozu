package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.multiblocks.blocks.registry.MultiblockBlockEntityDummy;
import blusunrize.immersiveengineering.api.utils.SafeChunkUtils;
import blusunrize.immersiveengineering.common.blocks.multiblocks.blockimpl.MultiblockBEHelperMaster;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.mixer.MixerLogic;
import java.util.function.BooleanSupplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.items.IItemHandler;

/** An IE master shares the same StoredCapability across its physical parts.
 * Give each queried part its own lifetime without invalidating the master on part unload. */
public final class LinePorts {
    public interface Holder { void exchange$forgetPorts(); }

    public static void detach(BlockEntity part) {
        if (part instanceof MultiblockBlockEntityDummy<?> dummy && dummy.getHelper() instanceof Holder holder)
            holder.exchange$forgetPorts();
    }

    private final LineLinks cache = new LineLinks();
    public void clear() { cache.clear(); }

    public <T> LazyOptional<T> wrap(BlockEntity port, MultiblockBEHelperMaster<?> helper,
                                    Capability<T> cap, LazyOptional<T> parent) {
        if (helper == null || !(port.getLevel() instanceof ServerLevel level) || !parent.isPresent()
                || (cap != ForgeCapabilities.ITEM_HANDLER && cap != ForgeCapabilities.FLUID_HANDLER
                    && cap != ForgeCapabilities.ENERGY)) return parent;
        Object state = helper.getState();
        if (!(state instanceof ArcFurnaceLogic.State || state instanceof MixerLogic.State)) return parent;
        if (!level.getServer().isSameThread()) return LazyOptional.empty();
        var owner = helper.getMasterBE();
        return cache.view(parent, active -> {
            var lease = new Lease(port, owner, level, state, active);
            var delegate = parent.orElseThrow(IllegalStateException::new);
            if (delegate instanceof IItemHandler items) return new LineItems(lease, items);
            if (delegate instanceof IFluidHandler fluids && state instanceof MixerLogic.State mixer)
                return new LineTank(lease, mixer, fluids);
            if (delegate instanceof IEnergyStorage energy) return new Power(lease, energy);
            throw new IllegalStateException("Unexpected IE machine port");
        });
    }

    static final class Lease {
        private final BlockEntity port, master;
        final ServerLevel level;
        final Object machine;
        private final BooleanSupplier active;

        Lease(BlockEntity port, BlockEntity master, ServerLevel level, Object machine, BooleanSupplier active) {
            this.port = port;
            this.master = master;
            this.level = level;
            this.machine = machine;
            this.active = active;
        }

        private boolean current(BlockEntity entity) {
            return entity.getLevel() == level && !entity.isRemoved()
                    && SafeChunkUtils.getSafeBE(level, entity.getBlockPos()) == entity;
        }

        boolean live() {
            return level.getServer().isSameThread() && active.getAsBoolean() && !LineFlow.sending(machine)
                    && current(port) && (master == port || current(master));
        }

        void changed(int amount, boolean simulate) {
            if (!simulate && amount > 0) master.setChanged();
        }
    }

    private record Power(Lease lease, IEnergyStorage raw) implements IEnergyStorage {
        public boolean canReceive() { return raw.canReceive(); }
        public boolean canExtract() { return raw.canExtract(); }
        public int getMaxEnergyStored() { return raw.getMaxEnergyStored(); }
        public int getEnergyStored() { return lease.live() ? raw.getEnergyStored() : 0; }

        public int receiveEnergy(int max, boolean simulate) {
            if (max <= 0 || !lease.live()) return 0;
            int n = raw.receiveEnergy(max, simulate);
            lease.changed(n, simulate);
            return n;
        }

        public int extractEnergy(int max, boolean simulate) {
            if (max <= 0 || !lease.live()) return 0;
            int n = raw.extractEnergy(max, simulate);
            lease.changed(n, simulate);
            return n;
        }
    }
}
