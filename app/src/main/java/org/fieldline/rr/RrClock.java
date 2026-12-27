package org.fieldline.rr;

/**
 * Drop-in clock arithmetic for a single ordered, contiguous stream of RR durations in ms.
 * No Android, Bluetooth or clock-source dependency. All methods are stateless.
 */
public final class RrClock {
    private static final long NANOS_PER_MS = 1_000_000L;

    private RrClock() {}

    public static long durationNanos(int rrMs) {
        if (rrMs <= 0) throw new IllegalArgumentException("Expected a positive RR duration in ms");
        // The multiplication itself must be 64-bit. Widening the product is too late.
        return Math.multiplyExact((long) rrMs, NANOS_PER_MS);
    }

    /** The caller supplies the start of this interval on its own nanosecond time base. */
    public static long advanceNanos(long startNs, int rrMs) {
        return Math.addExact(startNs, durationNanos(rrMs));
    }

    /** Use this instead when all values are already in whole milliseconds. */
    public static long advanceMillis(long startMs, int rrMs) {
        if (rrMs <= 0) throw new IllegalArgumentException("Expected a positive RR duration in ms");
        return Math.addExact(startMs, (long) rrMs);
    }
}
