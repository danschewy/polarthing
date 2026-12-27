package org.fieldline.rr;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Offline compatibility check for unmodified, start-labelled RR files. No calendar correction. */
public final class RrFile {
    private static final String HEADER = "Phone timestamp;RR-interval [ms]";
    private static final Pattern ROW = Pattern.compile(
            "([0-9]{4}-[0-9]{2}-[0-9]{2}[T ][0-9]{2}:[0-9]{2}:[0-9]{2}\\.[0-9]{3});([0-9]{1,7})");
    private static final int LIMIT = 16 * 1024 * 1024; // Android sample keeps the immutable input in RAM.
    private static final long NS = 1_000_000L;
    private static final long PERIOD = 1L << 32;
    public enum Status { OVERFLOW, CONSISTENT, INCONCLUSIVE, MIXED }

    public static final class Point {
        public final int index, rrMs;
        public final long printedMs, elapsedMs;
        Point(int index, int rrMs, long printedMs, long elapsedMs) {
            this.index = index;
            this.rrMs = rrMs;
            this.printedMs = printedMs;
            this.elapsedMs = elapsedMs;
        }
    }

    public static final class Example {
        public final int index, rrMs;
        public final long stepMs;
        Example(int index, int rrMs, long stepMs) {
            this.index = index;
            this.rrMs = rrMs;
            this.stepMs = stepMs;
        }
    }

    private final String source;
    private Status status;
    private int rows, informative, wrapMatches, normalMatches, backward, shortMismatches;
    private long elapsedMs, printedMs, wraps;
    private final List<Point> points = new ArrayList<>();
    private final List<Example> examples = new ArrayList<>();

    private RrFile(String source) {
        this.source = source;
        try {
            scan(null);
        } catch (IOException e) {
            throw new AssertionError(e); // no writer during validation
        }
    }

    public Status status() { return status; }
    public int rows() { return rows; }
    public int informative() { return informative; }
    public int wrapMatches() { return wrapMatches; }
    public int normalMatches() { return normalMatches; }
    public int backward() { return backward; }
    public int shortMismatches() { return shortMismatches; }
    public long wraps() { return wraps; }
    public long elapsedMs() { return elapsedMs; }
    public long printedMs() { return printedMs; }
    public long deltaMs() { return elapsedMs - printedMs; }
    public List<Point> points() { return java.util.Collections.unmodifiableList(points); }
    public List<Example> examples() { return java.util.Collections.unmodifiableList(examples); }
    public boolean canExport() { return status == Status.OVERFLOW; }

    /** Caller owns the stream. Never reopen a document by name for export. */
    public static RrFile read(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int n; (n = input.read(buf)) != -1; ) {
            if (n > LIMIT - bytes.size()) throw new IllegalArgumentException("The Android limit is 16 MiB.");
            bytes.write(buf, 0, n);
        }
        return new RrFile(bytes.toString(StandardCharsets.UTF_8.name()));
    }

    /** Write an annotated copy. Keep the two original fields and add only elapsed time. */
    public void writeCsv(Writer out) throws IOException {
        if (!canExport()) throw new IllegalStateException("The complete historical signature is required.");
        if (out == null) throw new NullPointerException("A destination is required");
        out.write("original_phone_timestamp,rr_ms,inferred_elapsed_ms\r\n");
        scan(out);
    }

    private void scan(Writer out) throws IOException {
        int first = source.indexOf('\n');
        if (first < 1 || first > 64 || !source.substring(0, first)
                .replaceFirst("^\uFEFF", "").replaceFirst("\r$", "").equals(HEADER)) {
            throw new IllegalArgumentException("Use an original two-column _RR.txt file.");
        }
        int count = 1;
        for (int j = first; j < source.length(); j++) if (source.charAt(j) == '\n') count++;
        int stride = Math.max(1, (count + 497) / 498);
        long origin = 0, previousTime = 0, legacyTotal = 0, elapsed = 0;
        int previousRR = 0, i = 0;
        boolean exact = true, ordinary = true;
        for (int cur = first + 1; cur < source.length(); i++) {
            int end = source.indexOf('\n', cur);
            if (end < 0) end = source.length();
            int stop = end > cur && source.charAt(end - 1) == '\r' ? end - 1 : end;
            if (stop - cur > 40) throw malformed(i);
            Matcher row = ROW.matcher(source.substring(cur, stop));
            if (!row.matches()) throw malformed(i);
            String label = row.group(1);
            int rrMs = Integer.parseInt(row.group(2));
            if (rrMs <= 0 || rrMs > 2147483) throw malformed(i);
            if (i > 0) elapsed = RrClock.advanceMillis(elapsed, previousRR);
            cur = end + 1;
            if (out != null) {
                out.write(label + "," + row.group(2) + "," + elapsed + "\r\n");
                previousRR = rrMs;
                continue;
            }

            // Compare literal fields without applying the phone's current time zone.
            long time;
            try {
                time = LocalDateTime.parse(label.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli();
            } catch (java.time.DateTimeException badDate) {
                throw malformed(i);
            }
            if (i == 0) origin = time;
            else {
                long step = time - previousTime;
                if (step < 0) backward++;
                long ns = RrClock.durationNanos(previousRR);
                // Emulate the old rule ONLY here to diagnose legacy timestamps.
                long old = (int) ns;
                legacyTotal = Math.addExact(legacyTotal, old);
                if (old != ns) {
                    wraps += (ns - old) / PERIOD;
                    informative++;
                    if (Math.abs(step - old / (double) NS) <= 1.0) wrapMatches++;
                    else if (Math.abs(step - previousRR) <= 1) normalMatches++;
                    if (examples.size() < 8) examples.add(new Example(i - 1, previousRR, step));
                } else if (step != previousRR) shortMismatches++;
            }
            printedMs = time - origin;
            exact &= printedMs == Math.floorDiv(legacyTotal, NS);
            ordinary &= printedMs == elapsed;
            if (i % stride == 0 || cur >= source.length()) points.add(new Point(i, rrMs, printedMs, elapsed));
            previousTime = time;
            previousRR = rrMs;
        }
        if (i < 2) throw new IllegalArgumentException("At least two interval rows are needed.");
        rows = i;
        elapsedMs = elapsed;
        if (ordinary) status = informative > 0 ? Status.CONSISTENT : Status.INCONCLUSIVE;
        else status = exact && informative > 0 ? Status.OVERFLOW : Status.MIXED;
    }

    private static IllegalArgumentException malformed(int i) {
        return new IllegalArgumentException("Check the date or RR duration on line " + (i + 2) + ".");
    }
}
