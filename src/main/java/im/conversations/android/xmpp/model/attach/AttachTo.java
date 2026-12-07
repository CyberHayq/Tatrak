package im.conversations.android.xmpp.model.attach;

import com.google.common.base.Strings;
import im.conversations.android.annotation.XmlElement;
import im.conversations.android.xmpp.model.Extension;

/** Tatrak: XEP-0367, the message this one belongs to (a XEP-0447 album's announce). */
@XmlElement
public class AttachTo extends Extension {

    public AttachTo() {
        super(AttachTo.class);
    }

    public AttachTo(final String id) {
        this();
        this.setAttribute("id", id);
    }

    public String getId() {
        return Strings.emptyToNull(this.getAttribute("id"));
    }
}
