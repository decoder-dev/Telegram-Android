package org.telegram.messenger;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

public class ChannelPtsQueryTest {
    @Test public void usesNegativeDialogIdsWithoutTruncation() {
        assertEquals("SELECT did, pts FROM dialogs WHERE did IN (-7,-4294967301)",
                ChannelPtsQuery.forChannels(Arrays.asList(7L, 4294967301L)));
    }

    @Test public void singleChannelAndLargeSlicesUseTheSameProjection() {
        assertEquals("SELECT did, pts FROM dialogs WHERE did IN (-21)",
                ChannelPtsQuery.forChannels(Collections.singletonList(21L)));
        ArrayList<Long> ids = new ArrayList<>();
        for (long id = 1; id <= 1556; id++) {
            ids.add(id);
        }
        String query = ChannelPtsQuery.forChannels(ids);
        assertTrue(query.startsWith("SELECT did, pts FROM dialogs WHERE did IN (-1,-2,"));
        assertTrue(query.endsWith(",-1556)"));
        assertEquals(1556, query.split("-").length - 1);
    }
}
