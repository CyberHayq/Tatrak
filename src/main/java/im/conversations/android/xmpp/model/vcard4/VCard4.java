package im.conversations.android.xmpp.model.vcard4;

import im.conversations.android.annotation.XmlElement;
import im.conversations.android.xmpp.model.Extension;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.HashMap;

@XmlElement(name = "vcard", namespace = VCard4.NAMESPACE)
public class VCard4 extends Extension {

    public static final String NAMESPACE = "urn:ietf:params:xml:ns:vcard-4.0";
    public static final String NODE = "urn:xmpp:vcard4";

    public VCard4() {
        super(VCard4.class);
    }

    public ZoneId timeZone() {
        final var tz = findChild("tz", NAMESPACE);
        final var text = tz == null ? null : tz.findChild("text", NAMESPACE);
        final var value = text == null ? null : text.getContent();
        if (value == null) {
            return null;
        }
        try {
            return ZoneId.of(value);
        } catch (final DateTimeException e) {
            return null;
        }
    }

    public VCard4 withTimeZone(final ZoneId zone) {
        final var card = new VCard4();
        card.setAttributes(new HashMap<>(getAttributes()));
        for (final var child : getChildren()) {
            if (!"tz".equals(child.getName()) || !NAMESPACE.equals(child.getNamespace())) {
                card.addChild(child);
            }
        }
        if (zone != null) {
            card.addChild("tz", NAMESPACE).addChild("text", NAMESPACE).setContent(zone.getId());
        }
        return card;
    }
}
