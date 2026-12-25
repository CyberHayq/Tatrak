"""Probe blog publishing behaviour (XEP-0060/0277) on a disposable loopback XMPP server.

Prints what the server does; it judges nothing. Needs accounts tester and friend and an
unused microblog node. Run like blog_feed_check.py (knowledge/ops/test-environment.md).
"""

import argparse
import asyncio
import ssl
import uuid
from xml.etree import ElementTree as ET

import slixmpp
from slixmpp.exceptions import IqError, IqTimeout
from slixmpp.xmlstream.handler import Callback
from slixmpp.xmlstream.matcher import StanzaPath


PUBSUB = "http://jabber.org/protocol/pubsub"
OWNER = PUBSUB + "#owner"
EVENT = PUBSUB + "#event"
ERRORS = PUBSUB + "#errors"
FORM = "jabber:x:data"
ATOM = "http://www.w3.org/2005/Atom"
NODE = "urn:xmpp:microblog:0"
FIELDS = ("access_model", "persist_items", "max_items", "notify_retract")


def child(parent, namespace, name, text=None, **attributes):
    element = ET.SubElement(parent, f"{{{namespace}}}{name}", attributes)
    element.text = text
    return element


def form(parent, form_type, options):
    element = child(parent, FORM, "x", type="submit")
    values = {"FORM_TYPE": PUBSUB + "#" + form_type}
    values.update({"pubsub#" + name: value for name, value in options.items()})
    for name, value in values.items():
        extra = {"type": "hidden"} if name == "FORM_TYPE" else {}
        child(child(element, FORM, "field", var=name, **extra), FORM, "value", value)


class Session(slixmpp.ClientXMPP):
    def __init__(self, user, domain):
        self.address = f"{user}@{domain}"
        super().__init__(f"{self.address}/tatrak-publish-check", "secret123")
        self.ssl_context.check_hostname = False
        self.ssl_context.verify_mode = ssl.CERT_NONE  # Disposable loopback fixture certificate.
        for plugin in ("xep_0030", "xep_0092", "xep_0115", "xep_0163"):
            self.register_plugin(plugin)
        self.ready = asyncio.Event()
        self.events = []
        self.add_event_handler("session_start", self.start_session)
        self.register_handler(Callback("events", StanzaPath("message"), self.on_message))

    async def start_session(self, _):
        await self.get_roster()
        self.send_presence()
        self.ready.set()

    def on_message(self, message):
        for items in message.xml.findall(f"{{{EVENT}}}event/{{{EVENT}}}items"):
            if items.get("node") == NODE:
                for entry in items:
                    self.events.append((entry.tag.split("}")[1], entry.get("id")))

    def pubsub(self, kind, namespace=PUBSUB):
        iq = self.Iq()
        iq["type"] = kind
        return iq, child(iq.xml, namespace, "pubsub")


def describe(error):
    element = error.iq.xml.find("{jabber:client}error")
    extensions = [c.tag.split("}")[1] for c in element if c.tag.startswith("{" + ERRORS)]
    raw = ET.tostring(element, encoding="unicode")
    return (f"error type={element.get('type')} condition={error.iq['error']['condition']} "
            f"pubsub#errors={extensions or 'none'}\n    raw: {raw}")


async def attempt(label, iq):
    try:
        result = await iq.send(timeout=8)
    except IqError as exc:
        print(f"{label}: {describe(exc)}")
        return None
    except IqTimeout:
        print(f"{label}: TIMEOUT")
        return None
    print(f"{label}: accepted")
    return result


async def read_config(owner, label):
    iq, pubsub = owner.pubsub("get", OWNER)
    child(pubsub, OWNER, "configure", node=NODE)
    result = await attempt(f"{label} config GET", iq)
    if result is None:
        return
    values = {}
    for field in result.xml.iter(f"{{{FORM}}}field"):
        values[field.get("var")] = [v.text for v in field.findall(f"{{{FORM}}}value")]
    for name in FIELDS:
        print(f"    {name} = {values.get('pubsub#' + name, 'FIELD ABSENT')}")


async def create(owner, label, max_items=None):
    iq, pubsub = owner.pubsub("set")
    child(pubsub, PUBSUB, "create", node=NODE)
    if max_items is not None:
        form(child(pubsub, PUBSUB, "configure"), "node_config", {
            "access_model": "presence", "persist_items": "1",
            "max_items": max_items, "notify_retract": "1"})
    await attempt(label, iq)


async def configure(owner, label, options):
    iq, pubsub = owner.pubsub("set", OWNER)
    form(child(pubsub, OWNER, "configure", node=NODE), "node_config", options)
    await attempt(label, iq)


async def delete(owner):
    iq, pubsub = owner.pubsub("set", OWNER)
    child(pubsub, OWNER, "delete", node=NODE)
    await attempt("delete node", iq)


async def raw_max_items(owner, label, request):
    iq, pubsub = owner.pubsub("get", OWNER)
    child(pubsub, OWNER, request, **({"node": NODE} if request == "configure" else {}))
    result = await attempt(f"{label}: owner <{request}/>", iq)
    if result is None:
        return
    fields = [f for f in result.xml.iter(f"{{{FORM}}}field") if f.get("var") == "pubsub#max_items"]
    print("    raw:", ET.tostring(fields[0], encoding="unicode") if fields else "FIELD ABSENT")


async def follow_up(owner):
    print("\n== A. raw pubsub#max_items field")
    for max_items in ("max", "200"):
        await create(owner, f"create with max_items={max_items}", max_items)
        await raw_max_items(owner, f"node max_items={max_items}", "configure")
        await delete(owner)
    await raw_max_items(owner, "node defaults", "default")

    print("\n== B. trimming")
    for max_items, ids in (("3", list("abcd")), ("max", [f"n{n:03d}" for n in range(1, 261)])):
        await create(owner, f"create with max_items={max_items}", max_items)
        refused = 0
        for item_id in ids:
            refused += not await publish(owner, f"publish {item_id}", "presence", item_id, quiet=True)
        print(f"published {len(ids) - refused} of {len(ids)} items ({ids[0]}..{ids[-1]}), {refused} refused")
        kept = await stored_ids(owner, show=len(ids) < 10)
        if kept is not None:
            print(f"    kept {len(kept)}; first published kept: {min(kept)}, last: {max(kept)}")
        await read_config(owner, "after publishing")
        await delete(owner)


async def publish(owner, label, access_model, item_id=None, quiet=False,
                  text="Synthetic blog text", published="2026-12-24T12:00:00Z", updated=None):
    item_id = item_id or str(uuid.uuid4())
    iq, pubsub = owner.pubsub("set")
    item = child(child(pubsub, PUBSUB, "publish", node=NODE), PUBSUB, "item", id=item_id)
    entry = child(item, ATOM, "entry")
    child(entry, ATOM, "id", "urn:uuid:" + item_id)
    child(entry, ATOM, "title", "")
    child(entry, ATOM, "content", text, type="text")
    child(entry, ATOM, "published", published)
    child(entry, ATOM, "updated", updated or published)
    form(child(pubsub, PUBSUB, "publish-options"), "publish-options",
         {"access_model": access_model, "persist_items": "1"})
    if quiet:  # Bulk publishing: print only failures.
        try:
            await iq.send(timeout=8)
        except IqError as exc:
            print(f"{label}: {describe(exc)}")
            return None
        except IqTimeout:
            print(f"{label}: TIMEOUT")
            return None
    else:
        await attempt(f"{label} (item {item_id})", iq)
    return item_id


async def stored_ids(owner, show=True):
    iq, pubsub = owner.pubsub("get")
    child(pubsub, PUBSUB, "items", node=NODE)
    result = await attempt("    read items", iq)
    if result is not None:
        ids = [i.get("id") for i in result.xml.iter(f"{{{PUBSUB}}}item")]
        if show:
            print("    stored ids:", ids)
        rsm = result.xml.find(".//{http://jabber.org/protocol/rsm}set")
        if rsm is not None:
            print("    result is paged (RSM):", ET.tostring(rsm, encoding="unicode"))
        return ids


async def probe(owner, friend, domain):
    try:
        version = (await owner["xep_0092"].get_version(domain, timeout=8))["software_version"]
        print(f"server version reply: {version['name']} {version['version']}")
    except (IqError, IqTimeout) as exc:
        print(f"server version reply: unavailable ({type(exc).__name__})")

    print("\n== 1. disco#info on the account bare JID")
    info = await owner["xep_0030"].get_info(jid=owner.address, cached=False, timeout=8)
    features = info["disco_info"]["features"]
    for name in ("config-node-max", "publish-options"):
        print(f"{PUBSUB}#{name}: {'advertised' if PUBSUB + '#' + name in features else 'NOT advertised'}")

    print("\n== 2. owner configuration GET on a missing node")
    await read_config(owner, "missing node")

    print("\n== 3. create + configure in one IQ, then read back")
    for max_items in ("max", "1000", "200"):
        await create(owner, f"create with max_items={max_items}", max_items)
        await read_config(owner, f"after max_items={max_items}")
        await delete(owner)

    print("\n== 4. configure SET with only max_items")
    await create(owner, "create with max_items=10", "10")
    await read_config(owner, "before")
    await configure(owner, "configure FORM_TYPE + max_items=20", {"max_items": "20"})
    await read_config(owner, "after")

    print("\n== 5. publish with publish-options")
    await publish(owner, "publish options access_model=presence persist_items=1", "presence")
    await stored_ids(owner)
    await publish(owner, "publish options access_model=open persist_items=1", "open")
    await stored_ids(owner)
    await read_config(owner, "after the publishes")

    print("\n== 6. create an existing node")
    await create(owner, "bare create of existing node")
    await create(owner, "create + configure of existing node", "10")
    await read_config(owner, "after the duplicate creates")

    print("\n== 7. retract with notify=true, friend with mutual presence subscription")
    owner.send_presence_subscription(pto=friend.address)
    await asyncio.sleep(1)
    friend.send_presence_subscription(pto=owner.address)
    await asyncio.sleep(2)
    for session, other in ((owner, friend), (friend, owner)):
        await session.get_roster()
        print(f"{session.address} roster subscription with {other.address}: "
              f"{session.client_roster[other.address]['subscription']}")
    # Implicit subscription: friend advertises +notify through entity caps; no explicit <subscribe>.
    friend["xep_0163"].add_interest(NODE)
    await friend["xep_0115"].update_caps(broadcast=False)
    friend.send_presence(pstatus="caps")
    await asyncio.sleep(3)
    friend.events.clear()
    item_id = await publish(owner, "publish before retract", "presence")
    await asyncio.sleep(3)
    print("friend events after publish:", friend.events)
    friend.events.clear()
    iq, pubsub = owner.pubsub("set")
    child(child(pubsub, PUBSUB, "retract", node=NODE, notify="true"), PUBSUB, "item", id=item_id)
    await attempt("retract notify=true", iq)
    await asyncio.sleep(3)
    print("friend events after retract:", friend.events)
    print("friend received the retract event:", ("retract", item_id) in friend.events)


async def print_order(owner, label, max_items=None):
    iq, pubsub = owner.pubsub("get")
    request = child(pubsub, PUBSUB, "items", node=NODE)
    if max_items is not None:
        request.set("max_items", max_items)
    result = await attempt(f"    {label}: <items max_items={max_items}/>", iq)
    if result is None:
        return
    items = list(result.xml.iter(f"{{{PUBSUB}}}item"))
    print("    ids in reply order:", [i.get("id") for i in items])
    print("    texts in reply order:", [i.findtext(f".//{{{ATOM}}}content") for i in items])
    rsm = result.xml.find(".//{http://jabber.org/protocol/rsm}set")
    if rsm is not None:
        print("    result is paged (RSM):", ET.tostring(rsm, encoding="unicode"))


async def order(owner):
    print("\n== item order in <items> replies")
    await delete(owner)  # A missing node answers item-not-found; that is fine.
    await create(owner, "create with max_items=20", "20")
    await read_config(owner, "order node")

    async def put(number, text, updated_second=None):
        published = f"2026-12-24T12:00:0{number}Z"
        updated = f"2026-12-24T12:00:{updated_second}Z" if updated_second else None
        await publish(owner, f"publish o{number} '{text}'", "presence", f"o{number}",
                      text=text, published=published, updated=updated)

    for number in range(1, 6):
        await put(number, f"o{number} original")
    await print_order(owner, "after o1..o5")
    await put(2, "o2 edited", 10)
    await print_order(owner, "after editing o2")
    await print_order(owner, "after editing o2", "3")
    iq, pubsub = owner.pubsub("set")
    child(child(pubsub, PUBSUB, "retract", node=NODE), PUBSUB, "item", id="o4")
    await attempt("retract o4", iq)
    await print_order(owner, "after retracting o4")
    await put(6, "o6 original")
    await put(1, "o1 edited", 11)
    await print_order(owner, "after publishing o6 and editing o1")
    await print_order(owner, "after publishing o6 and editing o1", "3")


async def check(domain, port, only_follow_up, only_order=False):
    owner, friend = sessions = [Session(user, domain) for user in ("tester", "friend")]
    try:
        for session in sessions:
            session.connect(host="127.0.0.1", port=port)
        await asyncio.wait_for(asyncio.gather(*(s.ready.wait() for s in sessions)), 12)
        try:
            if only_order:
                await order(owner)
            else:
                await (follow_up(owner) if only_follow_up else probe(owner, friend, domain))
        finally:
            print("\n== cleanup")
            await delete(owner)
    finally:
        for session in sessions:
            if session.transport:
                session.disconnect()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("domain", choices=("10.0.2.2", "localhost"))
    parser.add_argument("port", type=int)
    parser.add_argument("--follow-up", action="store_true",
                        help="only the max_items field and trimming probes")
    parser.add_argument("--order", action="store_true",
                        help="only the item order in <items> replies after edits and retractions")
    args = parser.parse_args()
    asyncio.run(check(args.domain, args.port, args.follow_up, args.order))
