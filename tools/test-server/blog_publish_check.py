"""Probe blog publishing behaviour (XEP-0060/0277) on a disposable loopback XMPP server.

Prints what the server does; it judges nothing. Needs accounts tester and friend and an
unused microblog node. Run like blog_feed_check.py (knowledge/ops/test-environment.md).
--audience and --whitelist also need accounts colleague, stranger and outsider.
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
        field = child(element, FORM, "field", var=name, **extra)
        for entry in value if isinstance(value, list) else [value]:
            child(field, FORM, "value", entry)


class Session(slixmpp.ClientXMPP):
    def __init__(self, user, domain, resource="tatrak-publish-check", notify=False):
        self.notify = notify
        self.address = f"{user}@{domain}"
        super().__init__(f"{self.address}/{resource}", "secret123")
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
        if self.notify:  # PEP +notify through entity caps; no explicit <subscribe>.
            self["xep_0163"].add_interest(NODE)
            await self["xep_0115"].update_caps(broadcast=False)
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


# --audience: server probes for changing who may read a blog.

def short(jid):
    return jid.split("@")[0]


async def query(iq):
    """Send without noise: (result, None) or (None, the error condition)."""
    try:
        return await iq.send(timeout=8), None
    except IqError as exc:
        error = exc.iq.xml.find("{jabber:client}error")
        extensions = [c.tag.split("}")[1] for c in error if c.tag.startswith("{" + ERRORS)]
        return None, "/".join([exc.iq["error"]["condition"], *extensions])
    except IqTimeout:
        return None, "TIMEOUT"


async def get_audience(owner):
    iq, pubsub = owner.pubsub("get", OWNER)
    child(pubsub, OWNER, "configure", node=NODE)
    result, error = await query(iq)
    if result is None:
        return {"error": error}
    return {f.get("var").removeprefix("pubsub#"): [v.text for v in f.findall(f"{{{FORM}}}value")]
            for f in result.xml.iter(f"{{{FORM}}}field") if f.get("var")}


async def owner_list(owner, plural, label=None):
    """Owner <affiliations/> or <subscriptions/>: {jid: attributes}, or None on an error."""
    iq, pubsub = owner.pubsub("get", OWNER)
    child(pubsub, OWNER, plural, node=NODE)
    result, error = await query(iq)
    if result is None:
        print(f"    owner {plural} GET: {error}")
        return None
    if label:
        print(f"{label} raw: {ET.tostring(result.xml.find(f'{{{OWNER}}}pubsub'), encoding='unicode')}")
    return {e.get("jid"): dict(e.attrib) for e in result.xml.iter(f"{{{OWNER}}}{plural[:-1]}")}


async def owner_set(owner, singular, jid, value):
    iq, pubsub = owner.pubsub("set", OWNER)
    parent = child(pubsub, OWNER, singular + "s", node=NODE)
    child(parent, OWNER, singular, jid=jid, **{singular: value})
    await attempt(f"    set {singular} {short(jid)}={value}", iq)


async def subscribe(reader, owner):
    iq, pubsub = reader.pubsub("set")
    iq["to"] = owner.address
    child(pubsub, PUBSUB, "subscribe", node=NODE, jid=reader.address)
    result, error = await query(iq)
    got = error or result.xml.find(f".//{{{PUBSUB}}}subscription").get("subscription")
    print(f"    {short(reader.address)} <subscribe>: {got}")


async def can_read(reader, owner):
    iq, pubsub = reader.pubsub("get")
    iq["to"] = owner.address
    child(pubsub, PUBSUB, "items", node=NODE)
    result, error = await query(iq)
    return error or f"yes({len(list(result.xml.iter(f'{{{PUBSUB}}}item')))})"


async def own_subscription(reader, owner):
    iq, pubsub = reader.pubsub("get")
    iq["to"] = owner.address
    child(pubsub, PUBSUB, "subscriptions", node=NODE)
    result, error = await query(iq)
    return error or [e.get("subscription") for e in result.xml.iter(f"{{{PUBSUB}}}subscription")]


def members_of(affiliations):
    return [jid for jid, a in (affiliations or {}).items() if a["affiliation"] == "member"]


async def state(owner, readers, label, event=True):
    config = await get_audience(owner)
    model = (config.get("access_model") or [None])[0]
    affiliations = await owner_list(owner, "affiliations")
    subscriptions = await owner_list(owner, "subscriptions")
    print(f"  STATE {label}")
    print(f"    config: model={model} groups={config.get('roster_groups_allowed', 'ABSENT')}"
          + (f" error={config['error']}" if "error" in config else ""))
    if affiliations is not None:
        print("    affiliations:", {short(j): a["affiliation"] for j, a in affiliations.items()})
    if subscriptions is not None:
        print("    subscriptions:", {short(j): a["subscription"] for j, a in subscriptions.items()})
    own = {short(r.address): await own_subscription(r, owner) for r in readers}
    print("    readers' own <subscriptions/>:", own)
    reads = {short(r.address): await can_read(r, owner) for r in readers}
    print("    items request:", reads)
    got = {name for name, answer in reads.items() if answer.startswith("yes")}
    if not event:
        return got
    for reader in readers:
        reader.events.clear()
    item_id = await publish(owner, "    marker publish", model, quiet=True)
    if item_id is None:
        return got
    await asyncio.sleep(3)
    events = {short(r.address): r.events.count(("item", item_id)) for r in readers}
    print("    next event (copies within 3 s):", events)
    return got | {name for name, count in events.items() if count}


async def fresh_node(owner, model, groups=(), members=(), subscribers=()):
    left = await owner_list(owner, "subscriptions")
    if left is None:  # No listing: cancel for every test reader.
        domain = owner.address.split("@")[1]
        left = [f"{u}@{domain}" for u in ("friend", "colleague", "stranger", "outsider")]
    for jid in left:  # Each scenario starts without subscriptions; errors are expected here.
        iq, pubsub = owner.pubsub("set", OWNER)
        parent = child(pubsub, OWNER, "subscriptions", node=NODE)
        child(parent, OWNER, "subscription", jid=jid, subscription="none")
        await query(iq)
    iq, pubsub = owner.pubsub("set", OWNER)
    child(pubsub, OWNER, "delete", node=NODE)
    await query(iq)
    await create(owner, f"    create node, then {model} {list(groups)}", "20")
    if model != "presence":
        options = {"access_model": model}
        if groups:
            options["roster_groups_allowed"] = list(groups)
        await configure(owner, f"    configure {model} {list(groups)}", options)
    await publish(owner, "    seed publish", model, quiet=True)
    for jid in members:
        await owner_set(owner, "affiliation", jid, "member")
    for reader in subscribers:
        await subscribe(reader, owner)


async def change(owner, model, groups=(), members=()):
    """Decision 2's order, one IQ per write; yields a label after each write is answered."""
    affiliations = await owner_list(owner, "affiliations")
    subscriptions = await owner_list(owner, "subscriptions")
    for jid in members_of(affiliations):
        if model == "whitelist" and jid in members:
            continue
        if subscriptions is None or jid in subscriptions:  # No listing: cancel blindly.
            await owner_set(owner, "subscription", jid, "none")
            yield f"step 1 revoke: subscription none for {short(jid)}"
        await owner_set(owner, "affiliation", jid, "none")
        yield f"step 1 revoke: affiliation none for {short(jid)}"
    options = {"access_model": model}
    if model == "roster":
        options["roster_groups_allowed"] = list(groups)
    await configure(owner, f"    reconfigure {options}", options)
    yield "step 2 reconfigure"
    current = members_of(await owner_list(owner, "affiliations"))
    listed = await owner_list(owner, "subscriptions")
    if listed is None:
        print("    step 3 cleanup: SKIPPED, the owner cannot list subscriptions")
    for jid in listed or ():
        if jid == owner.address:
            continue
        contact = owner.client_roster[jid]
        allowed = {"open": True,
                   "presence": contact["subscription"] in ("from", "both"),
                   "roster": bool(set(groups) & set(contact["groups"])),
                   "whitelist": jid in current}[model]
        if not allowed:
            await owner_set(owner, "subscription", jid, "none")
            yield f"step 3 cleanup: subscription none for {short(jid)}"
    if model == "whitelist":
        for jid in members:
            if jid not in current:
                await owner_set(owner, "affiliation", jid, "member")
                yield f"step 4 grant: member {short(jid)}"


async def setup_roster(owner, friend, colleague):
    for contact, group in ((friend, "A"), (colleague, "B")):
        owner.send_presence_subscription(pto=contact.address)
        await asyncio.sleep(1)
        contact.send_presence_subscription(pto=owner.address)
        await asyncio.sleep(2)
        await owner.update_roster(contact.address, groups=[group])
    await owner.get_roster()
    await asyncio.sleep(1)


async def audience(sessions, domain, port):
    owner, friend, colleague, stranger, outsider = sessions
    readers = sessions[1:]
    f, c, s, o = (r.address for r in readers)
    try:
        version = (await owner["xep_0092"].get_version(domain, timeout=8))["software_version"]
        print(f"server version reply: {version['name']} {version['version']}")
    except (IqError, IqTimeout) as exc:
        print(f"server version reply: unavailable ({type(exc).__name__})")
    await setup_roster(owner, friend, colleague)
    for reader in readers:
        item = owner.client_roster[reader.address]
        print(f"roster {short(reader.address)}: subscription={item['subscription']} groups={item['groups']}")

    print("\n== PROBE 1: explicit member who is neither a contact nor in the group (stranger)")
    for model, groups in (("presence", ()), ("roster", ("A",))):
        print(f"\n-- probe 1 under {model} {list(groups)}")
        await fresh_node(owner, model, groups)
        await state(owner, [friend, stranger], "before the affiliation")
        await owner_set(owner, "affiliation", s, "member")
        await state(owner, [friend, stranger], "stranger is member, no explicit subscription")
        await subscribe(stranger, owner)
        await state(owner, [friend, stranger], "stranger is member, after its <subscribe>")

    print("\n== PROBE 2: narrowing while a losing reader holds an explicit subscription")
    for name, start, groups, members, subscribers, target, target_groups, watched, loser in (
            ("open -> presence (stranger loses, friend keeps)", "open", (), (),
             (stranger, friend), "presence", (), [stranger, friend], s),
            ("presence -> whitelist (friend loses, member colleague keeps)", "presence", (), (c,),
             (friend, colleague), "whitelist", (), [friend, colleague], f),
            ("roster A -> roster B (friend loses)", "roster", ("A",), (),
             (friend,), "roster", ("B",), [friend, colleague], f)):
        print(f"\n-- probe 2 {name}")
        await fresh_node(owner, start, groups, members, subscribers)
        await state(owner, watched, "before narrowing")
        options = {"access_model": target}
        if target_groups:
            options["roster_groups_allowed"] = list(target_groups)
        await configure(owner, f"    narrow {options}", options)
        await state(owner, watched, "after narrowing, no cleanup")
        await asyncio.sleep(2)
        await state(owner, watched, "after narrowing, second event")
        if target == "roster":
            await subscribe(colleague, owner)
            await state(owner, watched, "after narrowing, control: colleague (group B) subscribed")
        await owner_set(owner, "subscription", loser, "none")
        await state(owner, watched, f"after the owner set {short(loser)}'s subscription to none")

    print("\n== PROBE 3: features, owner affiliations and subscriptions")
    info = await owner["xep_0030"].get_info(jid=owner.address, cached=False, timeout=8)
    print("identities:", sorted((i[0], i[1]) for i in info["disco_info"]["identities"]))
    for feature in sorted(info["disco_info"]["features"]):
        if feature.startswith(PUBSUB):
            print("feature", feature)
    await fresh_node(owner, "whitelist")
    await owner_list(owner, "affiliations", "affiliations GET, no members,")
    await owner_set(owner, "affiliation", f, "member")
    await subscribe(friend, owner)
    await owner_list(owner, "affiliations", "affiliations GET, friend member,")
    await owner_list(owner, "subscriptions", "subscriptions GET, friend subscribed,")
    await owner_set(owner, "subscription", f, "none")
    await owner_list(owner, "subscriptions", "subscriptions GET, after none,")
    await owner_set(owner, "affiliation", f, "none")
    await owner_list(owner, "affiliations", "affiliations GET, after none,")
    print("  repeated removals of what is already gone:")
    await owner_set(owner, "subscription", f, "none")
    await owner_set(owner, "affiliation", f, "none")

    print("\n== PROBE 4: partial owner configure")

    async def show(label):
        config = await get_audience(owner)
        print(f"    {label}:", {n: config.get(n, "FIELD ABSENT")
                               for n in (*FIELDS, "roster_groups_allowed")})

    await fresh_node(owner, "presence")
    await show("before")
    await configure(owner, "    only access_model=whitelist", {"access_model": "whitelist"})
    await show("after")
    for groups in (["A"], ["A", "B"], ["B"]):
        await configure(owner, f"    access_model=roster + roster_groups_allowed={groups}",
                        {"access_model": "roster", "roster_groups_allowed": groups})
        await show("after")
    await configure(owner, "    only access_model=open", {"access_model": "open"})
    await show("after leaving roster")

    print("\n== PROBE 5: the order of decision 2")
    transitions = (
        # name, start model/groups/members/subscribers, target model/groups/members
        ("open -> presence (stale member stranger)", ("open", (), (s,), (friend, stranger)),
         ("presence", (), ())),
        ("presence -> whitelist {friend, stranger} (stale member outsider)",
         ("presence", (), (o,), (friend, colleague, outsider)), ("whitelist", (), (f, s))),
        ("whitelist {friend, stranger} -> presence",
         ("whitelist", (), (f, s), (friend, stranger)), ("presence", (), ())),
        ("whitelist A {friend, stranger} -> whitelist B {stranger, outsider}",
         ("whitelist", (), (f, s), (friend, stranger)), ("whitelist", (), (s, o))),
        ("whitelist {friend, stranger} -> roster B",
         ("whitelist", (), (f, s), (friend, stranger)), ("roster", ("B",), ())),
        ("roster A -> open (stale member stranger)", ("roster", ("A",), (s,), (friend, stranger)),
         ("open", (), ())),
    )
    for name, start, target in transitions:
        print(f"\n-- probe 5 {name}")
        await fresh_node(owner, *start)
        await state(owner, readers, "start")
        async for step in change(owner, *target):
            await state(owner, readers, f"after {step}")

    print("\n== PROBE 6: owner connection dropped after each write, read by a fresh owner resource")
    dropped = []  # Keeps aborted sessions alive, so their task warnings do not interleave.
    for name, start, target in (transitions[1], transitions[3]):
        stop = 1
        while True:
            print(f"\n-- probe 6 {name}, drop after write {stop}")
            await fresh_node(owner, *start)
            steps = change(owner, *target)
            last = None
            done = 0
            async for last in steps:
                done += 1
                if done == stop:
                    break
            await steps.aclose()
            if done < stop:
                print("    no further write; transition complete")
                break
            dropped.append(owner)
            owner.transport.abort()
            await asyncio.sleep(1)
            owner = sessions[0] = Session("tester", domain, f"tatrak-audience-{uuid.uuid4().hex[:6]}")
            owner.connect(host="127.0.0.1", port=port)
            await asyncio.wait_for(owner.ready.wait(), 12)
            print(f"    dropped after {last}; reconnected as {owner.boundjid.resource}")
            await state(owner, readers, "read by the fresh resource", event=False)
            stop += 1


# --whitelist: the probe slice 3c-2 (Selected contacts) of the audience plan needs.

def sees_status(owner, jid):
    return owner.client_roster[jid]["subscription"] in ("from", "both")


async def planned(owner, old, target, members=(), keep=(), grant_first=True):
    """The 3c-2 outline's order, one IQ per write; yields a label after each write is answered."""
    if target == "open":
        await configure(owner, "    reconfigure open", {"access_model": "open"})
        yield "reconfigure"
        return

    def allowed(jid):
        return jid in members if target == "whitelist" else sees_status(owner, jid)

    current = members_of(await owner_list(owner, "affiliations"))
    listed = await owner_list(owner, "subscriptions")
    for jid in current:
        if jid in members or jid in keep:
            continue
        if not allowed(jid) and (listed is None or jid in listed):
            await owner_set(owner, "subscription", jid, "none")
            yield f"revoke: subscription none for {short(jid)}"
        await owner_set(owner, "affiliation", jid, "none")
        yield f"revoke: affiliation none for {short(jid)}"
    if grant_first:
        for jid in members:
            if jid not in current and (old == "open" or old == "presence" and sees_status(owner, jid)):
                await owner_set(owner, "affiliation", jid, "member")
                yield f"grant before the switch: member {short(jid)}"
    await configure(owner, f"    reconfigure {target}", {"access_model": target})
    yield "reconfigure"
    current = members_of(await owner_list(owner, "affiliations"))
    for jid in members:
        if jid not in current:
            await owner_set(owner, "affiliation", jid, "member")
            yield f"grant after the switch: member {short(jid)}"
    listed = await owner_list(owner, "subscriptions")
    if listed is None:
        print("    cleanup: SKIPPED, the owner cannot list subscriptions")
    for jid in listed or ():
        if jid != owner.address and not allowed(jid):
            await owner_set(owner, "subscription", jid, "none")
            yield f"cleanup: subscription none for {short(jid)}"


async def judged(owner, readers, label, union):
    got = await state(owner, readers, label)
    print(f"    readers now={sorted(got)} outside old∪new={sorted(got - union)}")


async def run_change(owner, readers, union, old, target, members=(), **order):
    await judged(owner, readers, "start", union)
    async for step in planned(owner, old, target, members, **order):
        await judged(owner, readers, f"after {step}", union)
    await asyncio.sleep(2)
    await judged(owner, readers, "end, 2 s later", union)


async def whitelist(sessions, domain, port):
    owner, friend, colleague, stranger, outsider = sessions
    readers = sessions[1:]  # Updated in place when a reader logs in again.
    f, c, s, o = (r.address for r in readers)
    try:
        version = (await owner["xep_0092"].get_version(domain, timeout=8))["software_version"]
        print(f"server version reply: {version['name']} {version['version']}")
    except (IqError, IqTimeout) as exc:
        print(f"server version reply: unavailable ({type(exc).__name__})")
    await setup_roster(owner, friend, colleague)
    for reader in readers:
        item = owner.client_roster[reader.address]
        print(f"roster {short(reader.address)}: subscription={item['subscription']}")
    contacts = {"friend", "colleague"}
    everyone = contacts | {"stranger", "outsider"}

    for title, grant_first in (("planned order (grant before the switch)", True),
                               ("opposite order (switch first, grant after)", False)):
        print(f"\n== SCENARIO 1: presence -> whitelist {{friend}}, {title}")
        await fresh_node(owner, "presence", subscribers=(friend, colleague))
        await run_change(owner, readers, contacts, "presence", "whitelist", (f,),
                         grant_first=grant_first)

    print("\n== SCENARIO 2: open -> whitelist {friend, stranger}")
    await fresh_node(owner, "open", subscribers=readers)
    await run_change(owner, readers, everyone, "open", "whitelist", (f, s))

    for title, keep in (("contact member's affiliation left until after", (f,)),
                        ("every member's affiliation revoked first", ())):
        print(f"\n== SCENARIO 3: whitelist {{friend, stranger}} -> presence, {title}")
        await fresh_node(owner, "whitelist", members=(f, s), subscribers=(friend, stranger))
        await run_change(owner, readers, contacts | {"stranger"}, "whitelist", "presence", keep=keep)
        if keep:
            await owner_set(owner, "affiliation", f, "none")
            await judged(owner, readers, "after friend's affiliation none, under presence", contacts)

    print("\n== SCENARIO 4: whitelist {friend, stranger} -> open, one partial configure")
    await fresh_node(owner, "whitelist", members=(f, s), subscribers=(friend, stranger))
    print("    config before:", await get_audience(owner))
    await run_change(owner, readers, everyone, "whitelist", "open")
    print("    config after:", await get_audience(owner))

    print("\n== SCENARIO 5: editing members while staying on whitelist")
    await fresh_node(owner, "whitelist", members=(f,), subscribers=(friend,))
    await state(owner, readers, "start: friend member and subscriber")
    for reader in (colleague, stranger):
        name = short(reader.address)
        await owner_set(owner, "affiliation", reader.address, "member")
        await state(owner, readers, f"after adding {name}, before its <subscribe>")
        await subscribe(reader, owner)
        await state(owner, readers, f"after {name}'s <subscribe>")
    await owner_set(owner, "affiliation", f, "none")
    await state(owner, readers, "friend removed, affiliation only")
    await asyncio.sleep(2)
    await state(owner, readers, "friend removed, affiliation only, 2 s later")
    await owner_set(owner, "subscription", c, "none")
    await state(owner, readers, "colleague's subscription none, still member")
    await owner_set(owner, "affiliation", c, "none")
    await state(owner, readers, "colleague removed: subscription none, then affiliation none")

    print("\n== SCENARIO 7: owner dropped after the grant before the switch")
    await fresh_node(owner, "presence", subscribers=(friend, colleague))
    steps = planned(owner, "presence", "whitelist", (f,))
    print("    last write:", await anext(steps))
    await steps.aclose()
    dropped = owner  # Keeps the aborted session alive, so its task warnings stay quiet.
    dropped.transport.abort()
    await asyncio.sleep(1)
    owner = sessions[0] = Session("tester", domain, f"tatrak-whitelist-{uuid.uuid4().hex[:6]}")
    owner.connect(host="127.0.0.1", port=port)
    await asyncio.wait_for(owner.ready.wait(), 12)
    await state(owner, readers, f"read by the fresh resource {owner.boundjid.resource}", event=False)

    print("\n== SCENARIO 6: PEP +notify, no explicit subscriptions")

    async def login_again(label):
        for index, old in enumerate(readers):
            old.disconnect()
            await asyncio.sleep(0.5)
            new = Session(short(old.address), domain, f"tatrak-notify-{uuid.uuid4().hex[:6]}",
                          notify=True)
            new.connect(host="127.0.0.1", port=port)
            readers[index] = sessions[index + 1] = new
        await asyncio.wait_for(asyncio.gather(*(r.ready.wait() for r in readers)), 12)
        await asyncio.sleep(3)
        print(f"    {label}: readers logged in again with +notify; item events received at login:",
              {short(r.address): sum(e[0] == "item" for e in r.events) for r in readers})

    for model, members in (("whitelist", (f,)), ("presence", ())):
        print(f"\n-- 6 steady state under {model} members={[short(j) for j in members]}")
        await fresh_node(owner, model, members=members)
        await login_again(model)
        await state(owner, readers, f"+notify under {model}")

    for title, old, target, start_members, members, union in (
            ("presence -> whitelist {friend}", "presence", "whitelist", (), (f,), contacts),
            ("open -> whitelist {friend}", "open", "whitelist", (), (f,), everyone),
            ("whitelist {friend, stranger} -> presence", "whitelist", "presence", (f, s), (),
             contacts | {"stranger"})):
        print(f"\n-- 6 transition with +notify readers already online: {title}")
        await fresh_node(owner, old, members=start_members)
        await login_again("before the change")
        await run_change(owner, readers, union, old, target, members)
        await login_again("after the change")
        await state(owner, readers, "after the change and a new login")

    print("\n-- 6 member edits under whitelist with +notify readers online")
    await fresh_node(owner, "whitelist", members=(f,))
    await login_again("start")
    await state(owner, readers, "start: friend member")
    await owner_set(owner, "affiliation", c, "member")
    await state(owner, readers, "colleague added, no new login")
    await login_again("colleague added")
    await state(owner, readers, "colleague added, after a new login")
    await owner_set(owner, "affiliation", c, "none")
    await state(owner, readers, "colleague removed (affiliation only), no new login")
    await login_again("colleague removed")
    await state(owner, readers, "colleague removed, after a new login")


async def check(domain, port, only_follow_up, only_order=False, only_audience=False,
                only_whitelist=False):
    users = ["tester", "friend"] + (
        ["colleague", "stranger", "outsider"] if only_audience or only_whitelist else [])
    sessions = [Session(user, domain) for user in users]
    owner, friend = sessions[:2]
    try:
        for session in sessions:
            session.connect(host="127.0.0.1", port=port)
        await asyncio.wait_for(asyncio.gather(*(s.ready.wait() for s in sessions)), 12)
        try:
            if only_whitelist:
                await whitelist(sessions, domain, port)
            elif only_audience:
                await audience(sessions, domain, port)
            elif only_order:
                await order(owner)
            else:
                await (follow_up(owner) if only_follow_up else probe(owner, friend, domain))
        finally:
            print("\n== cleanup")
            await delete(sessions[0])  # --audience and --whitelist replace the owner session.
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
    parser.add_argument("--audience", action="store_true",
                        help="only the blog audience probes 1-6")
    parser.add_argument("--whitelist", action="store_true",
                        help="only the Selected contacts (whitelist) change probes")
    args = parser.parse_args()
    asyncio.run(check(args.domain, args.port, args.follow_up, args.order, args.audience,
                      args.whitelist))
