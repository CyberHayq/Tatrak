/*
 * Copyright (c) 2018, Daniel Gultsch All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without modification,
 * are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this
 * list of conditions and the following disclaimer.
 *
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 * this list of conditions and the following disclaimer in the documentation and/or
 * other materials provided with the distribution.
 *
 * 3. Neither the name of the copyright holder nor the names of its contributors
 * may be used to endorse or promote products derived from this software without
 * specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR
 * ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
 * (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
 * LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON
 * ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */

package eu.siacs.conversations.ui.util;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;
import androidx.annotation.StringRes;
import com.google.common.collect.Iterables;
import de.gultsch.common.Linkify;
import eu.siacs.conversations.R;
import eu.siacs.conversations.entities.Message;
import eu.siacs.conversations.persistance.FileBackend;
import eu.siacs.conversations.ui.ConversationsActivity;
import eu.siacs.conversations.ui.ShareWithActivity;
import eu.siacs.conversations.ui.XmppActivity;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;

public class ShareUtil {

    private static final Collection<String> SCHEMES_COPY_PATH_ONLY =
            Arrays.asList("xmpp", "mailto", "tel");

    public static void share(final XmppActivity activity, final Message message) {
        share(activity, message, false);
    }

    // Tatrak: "Forward" opens the in-app chat picker (ShareWithActivity) instead of the system chooser
    public static void forward(final XmppActivity activity, final Message message) {
        share(activity, message, true);
    }

    /** Tatrak: the files of a message: its own and its further ones (XEP-0447), without deleted ones. */
    public static List<Message> files(final Message message) {
        final var files = new ArrayList<Message>();
        files.add(message);
        for (final var child : message.getChildren()) {
            if (child.isFileOrImage() && !child.isDeleted() && child.getRelativeFilePath() != null) {
                files.add(child);
            }
        }
        return files;
    }

    private static void share(
            final XmppActivity activity, final Message message, final boolean inApp) {
        final var intent = new Intent();
        intent.setAction(Intent.ACTION_SEND);
        if (message.isGeoUri()) {
            intent.putExtra(Intent.EXTRA_TEXT, message.getBody());
            intent.setType("text/plain");
        } else if (!message.isFileOrImage()) {
            intent.putExtra(Intent.EXTRA_TEXT, message.getBody());
            intent.setType("text/plain");
            intent.putExtra(
                    ConversationsActivity.EXTRA_AS_QUOTE,
                    message.getStatus() == Message.STATUS_RECEIVED);
        } else {
            final var uris = new ArrayList<Uri>();
            final var mimeTypes = new HashSet<String>();
            for (final var part : files(message)) {
                final var file = activity.xmppConnectionService.getFileBackend().getFile(part);
                // Tatrak: getUriForFile throws for a file outside file_paths.xml; catch it here
                try {
                    uris.add(
                            FileBackend.getUriForFile(activity, file)
                                    .buildUpon()
                                    .appendQueryParameter("uuid", part.getUuid())
                                    .build());
                } catch (final SecurityException e) {
                    Toast.makeText(
                                    activity,
                                    activity.getString(
                                            R.string.no_permission_to_access_x,
                                            file.getAbsolutePath()),
                                    Toast.LENGTH_SHORT)
                            .show();
                    return;
                }
                mimeTypes.add(ViewUtil.nullToWildcard(part.getMimeType()));
            }
            if (uris.size() == 1) {
                intent.putExtra(Intent.EXTRA_STREAM, uris.get(0));
            } else {
                intent.setAction(Intent.ACTION_SEND_MULTIPLE);
                intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                // our own forward of several files goes into the composer (ChatFragment.processExtras)
                if (inApp) intent.putExtra(ConversationsActivity.EXTRA_AS_QUOTE, true);
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.setType(mimeTypes.size() == 1 ? mimeTypes.iterator().next() : ViewUtil.WILDCARD);
        }
        try {
            if (inApp) {
                activity.startActivity(intent.setClass(activity, ShareWithActivity.class));
                return;
            }
            activity.startActivity(
                    Intent.createChooser(intent, activity.getText(R.string.share_with)));
        } catch (final ActivityNotFoundException e) {
            // This should happen only on faulty androids because normally chooser is always
            // available
            Toast.makeText(activity, R.string.no_application_found_to_open_file, Toast.LENGTH_SHORT)
                    .show();
        }
    }

    public static void copyToClipboard(final XmppActivity activity, final Message message) {
        if (activity.copyTextToClipboard(message.getBodyWithoutReplyFallback(), R.string.message)
                && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(activity, R.string.message_copied_to_clipboard, Toast.LENGTH_SHORT)
                    .show();
        }
    }

    public static void copyUrlToClipboard(final XmppActivity activity, final Message message) {
        final String url;
        final int resId;
        if (message.isGeoUri()) {
            resId = R.string.location;
            url = message.getBody();
        } else if (message.hasFileOnRemoteHost()) {
            resId = R.string.file_url;
            url = message.getFileParams().url;
        } else {
            final Message.FileParams fileParams = message.getFileParams();
            url =
                    (fileParams != null && fileParams.url != null)
                            ? fileParams.url
                            : message.getBody().trim();
            resId = R.string.file_url;
        }
        if (activity.copyTextToClipboard(url, resId)
                && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(activity, R.string.url_copied_to_clipboard, Toast.LENGTH_SHORT).show();
        }
    }

    public static void copyLinkToClipboard(final XmppActivity activity, final Message message) {
        final var firstUri = Iterables.getFirst(Linkify.getLinks(message.getBody()), null);
        if (firstUri == null) {
            return;
        }
        final String clip;
        if (SCHEMES_COPY_PATH_ONLY.contains(firstUri.getScheme())) {
            clip = firstUri.getPath();
        } else {
            clip = firstUri.getRaw();
        }
        final @StringRes int label =
                switch (firstUri.getScheme()) {
                    case "http", "https", "gemini" -> R.string.web_address;
                    case "xmpp" -> R.string.account_settings_jabber_id;
                    default -> R.string.uri;
                };
        final @StringRes int toast =
                switch (firstUri.getScheme()) {
                    case "http", "https", "gemini", "web+ap" -> R.string.url_copied_to_clipboard;
                    case "xmpp" -> R.string.jabber_id_copied_to_clipboard;
                    case "tel" -> R.string.copied_phone_number;
                    case "mailto" -> R.string.copied_email_address;
                    default -> R.string.uri_copied_to_clipboard;
                };
        if (activity.copyTextToClipboard(clip, label)
                && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(activity, toast, Toast.LENGTH_SHORT).show();
        }
    }
}
