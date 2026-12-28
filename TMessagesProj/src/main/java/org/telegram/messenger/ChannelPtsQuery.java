package org.telegram.messenger;

import java.util.List;

final class ChannelPtsQuery {
    private ChannelPtsQuery() {}

    static String forChannels(List<Long> channelIds) {
        StringBuilder sql = new StringBuilder("SELECT did, pts FROM dialogs WHERE did IN (");
        for (int i = 0; i < channelIds.size(); i++) {
            if (i > 0) {
                sql.append(',');
            }
            sql.append(-channelIds.get(i));
        }
        return sql.append(')').toString();
    }
}
