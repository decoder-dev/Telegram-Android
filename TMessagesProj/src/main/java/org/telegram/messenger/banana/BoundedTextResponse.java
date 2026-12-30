package org.telegram.messenger.banana;

import java.io.IOException;
import java.io.Reader;
import java.util.function.BooleanSupplier;

/** A bounded HTTP text response, with one lifetime check per chunk instead of per character. */
public final class BoundedTextResponse {
    private static final int CHUNK = 8192;

    private BoundedTextResponse() {}

    /** Returns null when the request loses its owner. The caller owns the reader/connection. */
    public static String read(Reader reader, int maxChars, BooleanSupplier current) throws IOException {
        if (maxChars < 0) throw new IllegalArgumentException("Negative response limit");
        char[] buffer = new char[CHUNK];
        StringBuilder output = new StringBuilder();
        while (current.getAsBoolean()) {
            int count = reader.read(buffer);
            if (!current.getAsBoolean()) return null;
            if (count < 0) return output.toString();
            if (count > maxChars - output.length()) throw new IOException("Response too large");
            output.append(buffer, 0, count);
        }
        return null;
    }
}
