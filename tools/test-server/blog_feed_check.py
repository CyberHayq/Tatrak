"""Check the Contacts feed protocol against a disposable loopback XMPP server."""

import argparse
import asyncio
import ssl
from xml.etree import ElementTree as ET

import slixmpp
from slixmpp.exceptions import IqError


PUBSUB = "http://jabber.org/protocol/pubsub"
OWNER = PUBSUB + "#owner"
ERRORS = PUBSUB + "#errors"
RSM = "http://jabber.org/protocol/rsm"
FORM = "jabber:x:data"
ATOM = "http://www.w3.org/2005/Atom"
NODE = "urn:xmpp:microblog:0"
PAGE_SIZE = 20


def child(parent, namespace, name, text=None, **attributes):
    element = ET.SubElement(parent, f"{{{namespace}}}{name}", attributes)
    element.text = text
    return element


class Session(slixmpp.ClientXMPP):
    def __init__(self, user, domain):
        self.address = f"{user}@{domain}"
        super().__init__(f"{self.address}/tatrak-feed-check", "secret123")
        self.ssl_context.check_hostname = False
        self.ssl_context.verify_mode = ssl.CERT_NONE  # Disposable loopback fixture certificate.
        self.ready = asyncio.Event()
        self.add_event_handler("session_start", lambda _: self.ready.set())

    def pubsub(self, kind, namespace=PUBSUB, target=None):
        iq = self.Iq()
        iq["type"] = kind
        if target is not None:
            iq["to"] = target
        return iq, child(iq.xml, namespace, "pubsub")


async def create_node(owner):
    iq, pubsub = owner.pubsub("set")
    child(pubsub, PUBSUB, "create", node=NODE)
    configure = child(pubsub, PUBSUB, "configure")
    form = child(configure, FORM, "x", type="submit")
    options = {
        "FORM_TYPE": PUBSUB + "#node_config",
        "pubsub#access_model": "whitelist",
        "pubsub#persist_items": "1",
        "pubsub#max_items": str(PAGE_SIZE + 1),
    }
    for name, value in options.items():
        child(child(form, FORM, "field", var=name), FORM, "value", value)
    await iq.send(timeout=8)


async def set_affiliation(owner, reader, affiliation):
    iq, pubsub = owner.pubsub("set", OWNER)
    affiliations = child(pubsub, OWNER, "affiliations", node=NODE)
    child(affiliations, OWNER, "affiliation", jid=reader.address, affiliation=affiliation)
    await iq.send(timeout=8)


async def publish(owner, number):
    iq, pubsub = owner.pubsub("set")
    operation = child(pubsub, PUBSUB, "publish", node=NODE)
    item = child(operation, PUBSUB, "item", id=f"post+{number:02d}")
    entry = child(item, ATOM, "entry")
    child(entry, ATOM, "id", f"urn:tatrak:fixture:atom-{number:02d}")
    child(entry, ATOM, "title", f"Fixture post {number}")
    child(entry, ATOM, "content", "Synthetic blog text", type="text")
    child(entry, ATOM, "updated", "2026-12-21T12:00:00Z")
    await iq.send(timeout=8)


async def read_page(reader, owner):
    iq, pubsub = reader.pubsub("get", target=owner.address)
    child(pubsub, PUBSUB, "items", node=NODE, max_items=str(PAGE_SIZE))
    pagination = child(pubsub, RSM, "set")
    child(pagination, RSM, "max", str(PAGE_SIZE))
    child(pagination, RSM, "before")
    try:
        result = await iq.send(timeout=8)
    except IqError as exc:
        condition = str(exc.iq["error"]["condition"])
        closed_node = exc.iq.xml.find(f"{{jabber:client}}error/{{{ERRORS}}}closed-node")
        if condition == "not-allowed" and closed_node is not None:
            condition = "closed-node"
        return condition, []
    assert str(result["from"]) == owner.address
    wrapper = result.xml.find(f"{{{PUBSUB}}}pubsub/{{{PUBSUB}}}items")
    assert wrapper is not None and wrapper.get("node") == NODE
    return "readable", [item.get("id") for item in wrapper.findall(f"{{{PUBSUB}}}item")]


async def check(domain, port):
    owner, member, outsider = (Session(user, domain) for user in ("tester", "friend", "stranger"))
    sessions = (owner, member, outsider)
    created = False
    try:
        for session in sessions:
            session.connect(host="127.0.0.1", port=port)
        await asyncio.wait_for(asyncio.gather(*(session.ready.wait() for session in sessions)), 12)
        assert await read_page(member, owner) == ("item-not-found", []), "Expected an unused microblog node"
        await create_node(owner)
        created = True
        await set_affiliation(owner, member, "member")
        assert await read_page(member, owner) == ("readable", [])
        print("Missing node and authorized empty blog are distinct.")

        for number in range(1, PAGE_SIZE + 2):
            await publish(owner, number)
            await asyncio.sleep(0.025)
        outcome, ids = await read_page(member, owner)
        expected = {f"post+{number:02d}" for number in range(2, PAGE_SIZE + 2)}
        assert outcome == "readable" and len(ids) == PAGE_SIZE and set(ids) == expected
        print(f"Authorized page contains {len(ids)} recent posts without a subscription.")

        denial, items = await read_page(outsider, owner)
        assert denial in {"forbidden", "closed-node"} and not items
        await set_affiliation(owner, member, "none")
        assert await read_page(member, owner) == (denial, [])
        print(f"Unrelated and revoked accounts receive {denial}.")
    finally:
        try:
            if created:
                iq, pubsub = owner.pubsub("set", OWNER)
                child(pubsub, OWNER, "delete", node=NODE)
                await iq.send(timeout=8)
        finally:
            for session in sessions:
                if session.transport:
                    session.disconnect()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("domain", choices=("10.0.2.2", "localhost"))
    parser.add_argument("port", type=int)
    args = parser.parse_args()
    asyncio.run(check(args.domain, args.port))
