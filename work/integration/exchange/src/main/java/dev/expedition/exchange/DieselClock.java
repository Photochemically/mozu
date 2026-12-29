package dev.expedition.exchange;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;

/** Reads IE's persisted fuel clock. No independent countdown to resynchronise. */
public interface DieselClock {
    int exchange$countdown();
    int exchange$burnTime(Level level,Fluid fluid);
}
