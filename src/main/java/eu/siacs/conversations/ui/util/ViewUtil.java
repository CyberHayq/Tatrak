package eu.siacs.conversations.ui.util;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;
import com.google.common.base.Strings;
import eu.siacs.conversations.R;
import eu.siacs.conversations.persistance.DatabaseBackend;
import eu.siacs.conversations.persistance.FileBackend;
import eu.siacs.conversations.ui.MediaViewerActivity;
import eu.siacs.conversations.utils.MimeUtils;
import java.io.File;
import java.util.Objects;
import java.util.function.Supplier;

public class ViewUtil {

    public static final String WILDCARD = "*/*";

    public static void view(final Context context, final Attachment attachment) {
        view(context, attachment, null, null, false);
    }

    /**
     * Tatrak: with the chat's account uuid and address the in-app viewer swipes through that chat's
     * media even when the message is not loaded (media browser); with allChats it swipes through
     * the media of all chats (of the account, if given).
     */
    public static void view(
            final Context context,
            final Attachment attachment,
            final String account,
            final String jid,
            final boolean allChats) {
        File file = new File(Objects.requireNonNull(attachment.getUri().getPath()));
        if (!file.exists()) {
            Toast.makeText(context, R.string.file_deleted, Toast.LENGTH_SHORT).show();
            return;
        }
        final var known = attachment.getMime();
        final var mime =
                nullToWildcard(
                        Strings.isNullOrEmpty(known) || WILDCARD.equals(known)
                                ? mimeOf(
                                        file,
                                        () ->
                                                DatabaseBackend.getInstance(context)
                                                        .getAnnouncedFileName(file))
                                : known);
        if (MediaViewerActivity.canShow(mime)) {
            context.startActivity(
                    MediaViewerActivity.intent(
                            context,
                            file,
                            attachment.getUuid().toString(),
                            mime,
                            account,
                            jid,
                            allChats));
            return;
        }
        view(context, file, attachment.getUuid().toString(), mime);
    }

    /** Tatrak: a message's file; the in-app viewer swipes through the message's chat. */
    public static void view(
            final Context context, final File file, final eu.siacs.conversations.entities.Message message) {
        if (!file.exists()) {
            Toast.makeText(context, R.string.file_deleted, Toast.LENGTH_SHORT).show();
            return;
        }
        final var mime = nullToWildcard(mimeOf(file, message::getFileName));
        if (MediaViewerActivity.canShow(mime)) {
            final var chat = message.getConversation();
            context.startActivity(
                    MediaViewerActivity.intent(
                            context,
                            file,
                            message.getUuid(),
                            mime,
                            chat.getAccount().getUuid(),
                            chat.getAddress().asBareJid().toString()));
            return;
        }
        view(context, file, message.getUuid(), mime);
    }

    public static void view(final Context context, final File file, final String uuid) {
        if (!file.exists()) {
            Toast.makeText(context, R.string.file_deleted, Toast.LENGTH_SHORT).show();
            return;
        }
        final var mime = nullToWildcard(MimeUtils.getMimeType(file));
        view(context, file, uuid, mime);
    }

    /**
     * Tatrak: the type from the stored file's extension; a file stored without a known one (a link
     * without an extension, served as octet-stream) takes it from the name the sender announced
     * (XEP-0446), so a video still opens in the app's own viewer. The name is looked up only then
     * (a database read). Its extension is what follows the last dot of the literal name: it is a
     * file name, not a URL, so '#' and '?' are part of it.
     */
    static String mimeOf(final File file, final Supplier<String> announcedName) {
        final var mime = MimeUtils.getMimeType(file);
        if (!Strings.isNullOrEmpty(mime)) {
            return mime;
        }
        final var name = announcedName.get();
        if (name == null) {
            return mime;
        }
        final var base = name.substring(name.lastIndexOf('/') + 1);
        final int dot = base.lastIndexOf('.');
        return dot < 0 ? null : MimeUtils.guessMimeTypeFromExtension(base.substring(dot + 1));
    }

    public static String nullToWildcard(final String mime) {
        return Strings.isNullOrEmpty(mime) ? WILDCARD : mime;
    }

    private static void view(
            final Context context, final File file, final String uuid, final String mime) {
        // Tatrak: photos and videos open in the app's own viewer
        if (MediaViewerActivity.canShow(mime)) {
            context.startActivity(MediaViewerActivity.intent(context, file, uuid, mime));
            return;
        }
        viewExternally(context, file, uuid, mime);
    }

    /** Hands the file to another app (the viewer's "Open with…"). */
    public static void viewExternally(
            final Context context, final File file, final String uuid, final String mime) {
        final Intent openIntent = new Intent(Intent.ACTION_VIEW);
        final Uri uri;
        try {
            uri =
                    FileBackend.getUriForFile(context, file)
                            .buildUpon()
                            .appendQueryParameter("uuid", uuid)
                            .build();
        } catch (final SecurityException e) {
            Toast.makeText(
                            context,
                            context.getString(
                                    R.string.no_permission_to_access_x, file.getAbsolutePath()),
                            Toast.LENGTH_SHORT)
                    .show();
            return;
        }
        openIntent.setDataAndType(uri, mime);
        openIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            context.startActivity(openIntent);
        } catch (final ActivityNotFoundException e) {
            Toast.makeText(context, R.string.no_application_found_to_open_file, Toast.LENGTH_SHORT)
                    .show();
        }
    }
}
