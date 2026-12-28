package dev.expedition.exchange;

import java.util.Arrays;

/** An arc job owns the exact counts saved against its five source slots, not the entire furnace. */
final class ArcDebit {
    private ArcDebit() {}

    static boolean layout(int[] slots, int[] reserved, int primary) {
        if (slots == null || reserved == null || slots.length != 5 || reserved.length != 5 ||
                slots[0] < 0 || slots[0] >= 12 || primary <= 0 || reserved[0] != primary) return false;
        for (int i = 1; i < 5; i++)
            if (slots[i] != 11 + i || reserved[i] < 0) return false;
        return true;
    }

    static boolean matches(int[] reserved, int[] live) {
        return reserved != null && reserved.length == 5 && live != null && live.length == 4 &&
                Arrays.equals(reserved, 1, 5, live, 0, 4);
    }
}
