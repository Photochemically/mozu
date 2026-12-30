package dev.expedition.exchange;

import blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcessor;

/** Read the existing queue without requesting recipes or writing a full machine save. */
public interface QueueGauge {
    MultiblockProcessor<?,?> exchange$processor();
}
