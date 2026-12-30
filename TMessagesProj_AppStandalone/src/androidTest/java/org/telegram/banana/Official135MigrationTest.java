package org.telegram.banana;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.telegram.SQLite.SQLiteCursor;
import org.telegram.SQLite.SQLiteDatabase;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DatabaseMigrationHelper;
import org.telegram.messenger.MessagesStorage;

import java.io.File;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.*;

/**
 * Runs the actual Android JNI SQLite migration on disposable local databases.
 * Official 186->188 adds exactly video_captions, its delete trigger, and
 * star_gift_attributes; revert precisely these additions to reconstruct the 186
 * schema from the real creation code. No account database is opened or touched.
 */
public class Official135MigrationTest {
    private static void sql(SQLiteDatabase db, String sql) throws Exception {
        db.executeFast(sql).stepThis().dispose();
    }

    private static int integer(SQLiteDatabase db, String sql) throws Exception {
        Integer result=db.executeInt(sql);
        assertNotNull(result);
        return result;
    }

    private static String string(SQLiteDatabase db, String sql) throws Exception {
        SQLiteCursor c=db.queryFinalized(sql);
        try {
            assertTrue(c.next());
            return c.stringValue(0);
        } finally { c.dispose(); }
    }

    private static Map<String,String> schema(SQLiteDatabase db) throws Exception {
        Map<String,String> out=new TreeMap<>();
        SQLiteCursor c=db.queryFinalized("SELECT type,name,tbl_name,sql FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' AND sql IS NOT NULL ORDER BY type,name");
        try {
            while(c.next()) {
                String definition=c.stringValue(3).replaceAll("(?i)IF NOT EXISTS\\s+","").replaceAll("\\s+"," ").trim();
                out.put(c.stringValue(0)+":"+c.stringValue(1)+":"+c.stringValue(2),definition);
            }
        } finally { c.dispose(); }
        return out;
    }

    private static void cleanup(File file) {
        for(String suffix:new String[]{"","-journal","-wal","-shm"}) new File(file.getPath()+suffix).delete();
    }

    @Test public void officialDatabase186MigratesTo188WithoutLosingMessagesOrAccounts() throws Exception {
        assertEquals(188,MessagesStorage.LAST_DB_VERSION);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(ApplicationLoader::postInitApplication);
        File dir=InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir();
        File previous=File.createTempFile("qa-schema186-",".db",dir);
        File clean=File.createTempFile("qa-schema188-",".db",dir);
        SQLiteDatabase old=null,fresh=null;
        try {
            fresh=new SQLiteDatabase(clean.getPath());
            MessagesStorage.createTables(fresh);
            Map<String,String> expected=schema(fresh);
            assertEquals(188, integer(fresh,"PRAGMA user_version"));
            old=new SQLiteDatabase(previous.getPath());
            MessagesStorage.createTables(old);
            sql(old,"DROP TRIGGER video_captions_with_message");
            sql(old,"DROP TABLE video_captions");
            sql(old,"DROP TABLE star_gift_attributes");
            sql(old,"PRAGMA user_version=186");
            assertFalse(old.tableExists("video_captions"));
            assertFalse(old.tableExists("star_gift_attributes"));
            // Two peers share a message id; old data/reply blobs and pinned folder state must survive.
            sql(old,"INSERT INTO messages_v2(mid,uid,read_state,send_state,date,data,replydata,out) VALUES(7,101,0,0,144,X'001122FF',X'AA55',0)");
            sql(old,"INSERT INTO messages_v2(mid,uid,read_state,send_state,date,data,out) VALUES(7,102,1,0,145,X'03040506',1)");
            sql(old,"INSERT INTO dialogs(did,date,unread_count,last_mid,folder_id,data) VALUES(101,144,1,7,4,X'CAFEBABE')");
            sql(old,"INSERT INTO users(uid,name,status,data) VALUES(101,'fixture peer',0,X'ABCD')");
            assertEquals(188,DatabaseMigrationHelper.migrate(null,old,186));
            assertEquals(188,integer(old,"PRAGMA user_version"));
            assertEquals("Fresh and upgraded database schema must be equivalent",expected,schema(old));
            assertEquals("001122FF",string(old,"SELECT hex(data) FROM messages_v2 WHERE uid=101 AND mid=7"));
            assertEquals("AA55",string(old,"SELECT hex(replydata) FROM messages_v2 WHERE uid=101 AND mid=7"));
            assertEquals("03040506",string(old,"SELECT hex(data) FROM messages_v2 WHERE uid=102 AND mid=7"));
            assertEquals(4,integer(old,"SELECT folder_id FROM dialogs WHERE did=101"));
            assertEquals("CAFEBABE",string(old,"SELECT hex(data) FROM dialogs WHERE did=101"));
            assertEquals("ABCD",string(old,"SELECT hex(data) FROM users WHERE uid=101"));
            sql(old,"INSERT INTO video_captions(uid,mid,chunk,doc,route,cut_from,cut_to,audio_end,text,words) VALUES(101,7,0,500,'fixture',0,100,100,'first',X'01')");
            sql(old,"INSERT INTO video_captions(uid,mid,chunk,doc,route,cut_from,cut_to,audio_end,text,words) VALUES(101,7,1,500,'fixture',100,200,200,'second',X'02')");
            sql(old,"INSERT INTO video_captions(uid,mid,chunk,doc,route,cut_from,cut_to,audio_end,text,words) VALUES(102,7,0,501,'fixture',0,100,100,'other',X'03')");
            sql(old,"INSERT INTO star_gift_attributes(id,data,hash) VALUES(88,X'1234',44)");
            sql(old,"DELETE FROM messages_v2 WHERE uid=101 AND mid=7");
            assertEquals(0,integer(old,"SELECT count(*) FROM video_captions WHERE uid=101 AND mid=7"));
            assertEquals(1,integer(old,"SELECT count(*) FROM video_captions WHERE uid=102 AND mid=7"));
            assertEquals("other",string(old,"SELECT text FROM video_captions WHERE uid=102 AND mid=7"));
            assertEquals("1234",string(old,"SELECT hex(data) FROM star_gift_attributes WHERE id=88"));
            assertEquals("ok",string(old,"PRAGMA integrity_check"));
            old.close(); old=null;
            old=new SQLiteDatabase(previous.getPath());
            assertEquals(188,DatabaseMigrationHelper.migrate(null,old,188));
            assertEquals(expected,schema(old));
            assertEquals("03040506",string(old,"SELECT hex(data) FROM messages_v2 WHERE uid=102 AND mid=7"));
            assertEquals("ok",string(old,"PRAGMA integrity_check"));
            assertEquals(0,integer(fresh,"SELECT count(*) FROM video_captions"));
        } finally {
            if(old!=null) old.close();
            if(fresh!=null) fresh.close();
            cleanup(previous); cleanup(clean);
        }
    }
}
