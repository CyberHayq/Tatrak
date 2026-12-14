package eu.siacs.conversations.persistance;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Tatrak: the order of a chat's media list and of the media viewer, newest first. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application.class, sdk = 35)
public class RelativeFilePathsTest {

    @Test
    public void filesOfAnAlbumKeepTheirOrder() {
        try (var db = SQLiteDatabase.create(null)) {
            db.execSQL("create table conversations (uuid text, accountUuid text, contactJid text)");
            db.execSQL("create table messages (uuid text, relativeFilePath text, conversationUuid text,"
                    + " type integer, deleted integer, timeSent integer)");
            db.execSQL("insert into conversations values ('c','a','friend@example.org')");
            // the album's three files share a time; their names sort differently
            db.execSQL("insert into messages values ('1','/m.jpg','c',1,0,5),('2','/z.jpg','c',1,0,5),"
                    + "('3','/a.jpg','c',1,0,5),('later','/b.jpg','c',1,0,6),('earlier','/y.jpg','c',1,0,4)");
            final var uuids = new ArrayList<String>();
            final String[] args = {"a", "friend@example.org", "friend@example.org/%"};
            try (var cursor = db.rawQuery(DatabaseBackend.RELATIVE_FILE_PATHS_SQL, args)) {
                while (cursor.moveToNext()) uuids.add(cursor.getString(0));
            }
            assertEquals(List.of("later", "3", "2", "1", "earlier"), uuids);
        }
    }
}
