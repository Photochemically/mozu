package dev.expedition.exchange;

import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.mixer.MixerLogic;
import blusunrize.immersiveengineering.common.fluids.ArrayFluidHandler;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;

final class LineTank implements IFluidHandler {
    private final LinePorts.Lease lease;
    private final MixerLogic.State mixer;
    private final IFluidHandler raw;

    LineTank(LinePorts.Lease lease, MixerLogic.State mixer, IFluidHandler raw) {
        this.lease = lease;
        this.mixer = mixer;
        this.raw = raw;
    }

    public int getTanks() { return raw.getTanks(); }
    public int getTankCapacity(int tank) { return raw.getTankCapacity(tank); }

    public boolean isFluidValid(int tank, FluidStack stack) {
        return lease.live() && raw instanceof ArrayFluidHandler port && port.allowFill()
                && raw.isFluidValid(tank, stack);
    }

    public FluidStack getFluidInTank(int tank) {
        if (!lease.live()) return FluidStack.EMPTY;
        if (tank == 0 && raw instanceof ArrayFluidHandler port && port.allowDrain())
            return LineTransfer.select(lease.level, mixer, null).copy();
        return raw.getFluidInTank(tank).copy();
    }

    public int fill(FluidStack resource, FluidAction action) {
        if (resource.isEmpty() || !lease.live() || !(raw instanceof ArrayFluidHandler port)
                || !port.allowFill() || mixer.tank.getFluidAmount() >= mixer.tank.getCapacity()) return 0;
        // The native fill-only array can append a zero-amount layer when already full.
        // Simulating the native array also calls its dirty callback. Probe its single tank directly.
        if (action.simulate()) return mixer.tank.fill(resource, action);
        return raw.fill(resource.copy(), action);
    }

    public FluidStack drain(int max, FluidAction action) {
        return pull(null, max, action);
    }

    public FluidStack drain(FluidStack requested, FluidAction action) {
        return requested.isEmpty() ? FluidStack.EMPTY : pull(requested, requested.getAmount(), action);
    }

    private FluidStack pull(FluidStack requested, int max, FluidAction action) {
        if (max <= 0 || !lease.live() || !(raw instanceof ArrayFluidHandler port) || !port.allowDrain())
            return FluidStack.EMPTY;
        var layer = LineTransfer.select(lease.level, mixer, requested);
        if (layer.isEmpty()) return FluidStack.EMPTY;
        // Always drain the selected layer by fluid and NBT. The native array calls markDirty.
        var amount = new FluidStack(layer, Math.min(max, layer.getAmount()));
        return action.simulate() ? mixer.tank.drain(amount, action) : raw.drain(amount, action);
    }
}
