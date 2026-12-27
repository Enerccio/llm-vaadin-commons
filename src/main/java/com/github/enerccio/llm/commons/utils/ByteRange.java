package com.github.enerccio.llm.commons.utils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The part of a file an HTTP request asks for with its {@code Range} header (RFC 9110).
 *
 * @param start first byte
 * @param end   last byte, inclusive
 */
public record ByteRange(long start, long end) {

    /** The answer to a range that is not in the file ({@code 416 Range Not Satisfiable}). */
    public static final ByteRange UNSATISFIABLE = new ByteRange(-1, -1);

    // more digits than a long has are not a size of a file
    private static final Pattern SINGLE = Pattern.compile("\\s*bytes\\s*=\\s*(\\d{0,18})\\s*-\\s*(\\d{0,18})\\s*", Pattern.CASE_INSENSITIVE);

    /** How many bytes the range has. */
    public long length() {
        return end - start + 1;
    }

    /**
     * Reads the header.
     *
     * @param header the value of {@code Range}, may be null
     * @param size   the size of the file
     * @return the range cut to the file, {@link #UNSATISFIABLE}, or null for the whole file: no header, one that is not valid or
     * asks for several ranges (a server may ignore the header)
     */
    public static ByteRange parse(String header, long size) {
        Matcher matcher = header == null ? null : SINGLE.matcher(header);
        if (matcher == null || !matcher.matches()) {
            return null;
        }
        String first = matcher.group(1);
        String last = matcher.group(2);
        if (first.isEmpty()) {
            if (last.isEmpty()) {
                return null;
            }
            // the last bytes of the file
            long length = Math.min(Long.parseLong(last), size);
            return length == 0 ? UNSATISFIABLE : new ByteRange(size - length, size - 1);
        }
        long start = Long.parseLong(first);
        long end = last.isEmpty() ? Long.MAX_VALUE : Long.parseLong(last);
        if (end < start) {
            return null;
        }
        return start >= size ? UNSATISFIABLE : new ByteRange(start, Math.min(end, size - 1));
    }
}
