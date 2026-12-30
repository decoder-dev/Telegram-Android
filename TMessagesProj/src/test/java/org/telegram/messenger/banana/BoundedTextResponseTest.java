package org.telegram.messenger.banana;

import org.junit.Test;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class BoundedTextResponseTest {
    @Test public void checksLifetimePerChunkNotPerCharacter() throws IOException {
        String text = "x".repeat(1_000_000);
        AtomicInteger checks = new AtomicInteger();
        assertEquals(text, BoundedTextResponse.read(new StringReader(text), text.length(), () -> {
            checks.incrementAndGet();
            return true;
        }));
        assertTrue("Lifetime checks should scale with bounded chunks", checks.get() < 300);
    }

    @Test public void jobOrAccountCancellationPreventsFurtherReadsAndResult() throws IOException {
        AtomicBoolean current = new AtomicBoolean(true);
        AtomicInteger reads = new AtomicInteger();
        Reader source = new Reader() {
            @Override public int read(char[] buffer, int offset, int count) {
                if (reads.incrementAndGet() != 1) fail("Read after lifetime cancelled");
                buffer[offset] = 'x';
                current.set(false);
                return 1;
            }
            @Override public void close() {}
        };
        assertNull(BoundedTextResponse.read(source, 100, current::get));
        assertEquals(1, reads.get());
        assertNull(BoundedTextResponse.read(source, 100, current::get));
        assertEquals(1, reads.get());
    }

    @Test public void exactLimitAllowedAndOverflowRejected() throws IOException {
        assertEquals("123", BoundedTextResponse.read(new StringReader("123"), 3, () -> true));
        try {
            BoundedTextResponse.read(new StringReader("1234"), 3, () -> true);
            fail("Oversized response accepted");
        } catch (IOException expected) {}
    }
}
