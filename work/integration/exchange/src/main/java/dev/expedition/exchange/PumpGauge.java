package dev.expedition.exchange;

import net.minecraftforge.fluids.capability.templates.FluidTank;

/** Available only on the pump itself. Never poll a neighbouring fluid or energy capability. */
public interface PumpGauge {
    int exchange$pumpFE();
    FluidTank exchange$pumpTank();
}
