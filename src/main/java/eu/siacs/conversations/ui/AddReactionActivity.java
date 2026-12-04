package eu.siacs.conversations.ui;

import android.os.Bundle;
import android.widget.Toast;
import com.google.common.base.Strings;
import com.google.common.collect.ImmutableSet;
import eu.siacs.conversations.R;

public class AddReactionActivity extends XmppActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setTitle(R.string.add_reaction_title);
        // Tatrak: the Compose chat's reaction picker in place of activity_add_reaction
        AddReactionComposeKt.showReactionPicker(this, this::addReaction);
    }

    private void addReaction(final String emoji) {
        final var intent = getIntent();
        final var conversation = intent == null ? null : intent.getStringExtra("conversation");
        final var message = intent == null ? null : intent.getStringExtra("message");
        if (Strings.isNullOrEmpty(conversation) || Strings.isNullOrEmpty(message)) {
            Toast.makeText(this, R.string.could_not_add_reaction, Toast.LENGTH_LONG).show();
            return;
        }
        final var c = xmppConnectionService.findConversationByUuid(conversation);
        final var m = c == null ? null : c.findMessageWithUuid(message);
        if (m == null) {
            Toast.makeText(this, R.string.could_not_add_reaction, Toast.LENGTH_LONG).show();
            return;
        }
        final var aggregated = m.getAggregatedReactions();
        if (aggregated.ourReactions.contains(emoji)) {
            this.sendReactions(m, aggregated.ourReactions);
        } else {
            final ImmutableSet.Builder<String> reactionBuilder = new ImmutableSet.Builder<>();
            reactionBuilder.addAll(aggregated.ourReactions);
            reactionBuilder.add(emoji);
            this.sendReactions(m, reactionBuilder.build());
        }
        finish();
    }

    @Override
    protected void refreshUiReal() {}

    @Override
    protected void onBackendConnected() {}
}
