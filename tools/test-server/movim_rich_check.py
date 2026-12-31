"""Probe how Movim v0.35.5 reads and rewrites XEP-0277 posts (rich post plan, P1-P4).

Runs as the entry point of movim.Containerfile with --network none: it starts Prosody,
PostgreSQL, Movim and an HTTPS server for generated media inside the container, logs Movim
in over its websocket, publishes Atom entries with Slixmpp and prints what Movim stored,
rendered, put into its editor and republished. It prints behaviour and judges nothing,
except that the titled control post must arrive. See knowledge/ops/test-environment.md.
"""

import asyncio
import json
import os
import re
import ssl
import struct
import subprocess
import sys
import threading
import time
import urllib.parse
import urllib.request
import zlib
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from functools import partial
from xml.etree import ElementTree as ET

import slixmpp
import websockets

HOST = "xmpp.test"
JID = "tester@" + HOST
PASSWORD = "secret123"  # Disposable account inside this container.
NODE = "urn:xmpp:microblog:0"
PUBSUB = "http://jabber.org/protocol/pubsub"
ATOM = "http://www.w3.org/2005/Atom"
BLOG = "https://cyberhayq.am/ns/tatrak-blog/0"
WEB = f"http://{HOST}:8081/"
MEDIA = f"https://{HOST}:8443/"
UPDATED = "2026-12-25T10:00:00Z"


def sh(*command, **kwargs):
    return subprocess.run(command, check=True, capture_output=True, text=True, timeout=120, **kwargs).stdout


def spawn(name, *command, **kwargs):
    log = open(f"/tmp/{name}.log", "w")
    return subprocess.Popen(command, stdout=log, stderr=log, **kwargs)


def certificates():
    os.chdir("/tmp")
    sh("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "2", "-subj", "/CN=Probe CA",
       "-keyout", "ca.key", "-out", "ca.crt", "-addext", "basicConstraints=critical,CA:TRUE")
    with open("ext", "w") as ext:
        ext.write(f"subjectAltName=DNS:{HOST}\nbasicConstraints=CA:FALSE\n")
    sh("openssl", "req", "-newkey", "rsa:2048", "-nodes", "-subj", f"/CN={HOST}", "-keyout", "x.key", "-out", "x.csr")
    sh("openssl", "x509", "-req", "-days", "2", "-in", "x.csr", "-CA", "ca.crt", "-CAkey", "ca.key",
       "-CAcreateserial", "-extfile", "ext", "-out", "x.crt")
    sh("cp", "ca.crt", "/usr/local/share/ca-certificates/probe.crt")
    sh("update-ca-certificates")
    sh("chmod", "644", "x.key", "x.crt")


def media():
    os.makedirs("/tmp/media", exist_ok=True)

    def png(colour):
        def chunk(kind, data):
            return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
        rows = (b"\0" + bytes(colour) * 16) * 16
        return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 16, 16, 8, 2, 0, 0, 0))
                + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))

    files = {"a.png": png((200, 0, 0)), "b.png": png((0, 0, 200)),
             # Movim never decodes these two: a type header is enough.
             "clip.mp4": b"\0\0\0\x18ftypisom\0\0\2\0isomiso2",
             "doc.pdf": b"%PDF-1.4\n1 0 obj<</Type/Catalog>>endobj\ntrailer<</Root 1 0 R>>\n%%EOF\n"}
    for name, data in files.items():
        with open("/tmp/media/" + name, "wb") as out:
            out.write(data)
    server = ThreadingHTTPServer((HOST, 8443), partial(SimpleHTTPRequestHandler, directory="/tmp/media"))
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.minimum_version = ssl.TLSVersion.TLSv1_2
    context.load_cert_chain("/tmp/x.crt", "/tmp/x.key")
    server.socket = context.wrap_socket(server.socket, server_side=True)
    server.log_message = lambda *args: None
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return {name: len(data) for name, data in files.items()}


def services():
    with open("/tmp/prosody.cfg.lua", "w") as config:
        config.write(f'''
pidfile = "/tmp/prosody.pid"
data_path = "/tmp/prosody-data"
modules_enabled = {{ "roster", "saslauth", "tls", "disco", "pep", "private", "vcard4", "vcard_legacy",
                    "ping", "carbons", "blocklist", "bookmarks", "smacks" }}
c2s_require_encryption = true
authentication = "internal_plain"
log = {{ warn = "*console" }}
run_as_root = true
VirtualHost "{HOST}"
    ssl = {{ key = "/tmp/x.key", certificate = "/tmp/x.crt" }}
''')
    os.makedirs("/tmp/prosody-data", exist_ok=True)
    sh("prosodyctl", "--root", "--config", "/tmp/prosody.cfg.lua", "register", "tester", HOST, PASSWORD)
    spawn("prosody", "prosody", "--root", "--config", "/tmp/prosody.cfg.lua", "-F")
    version = sorted(os.listdir("/etc/postgresql"))[0]
    sh("pg_ctlcluster", version, "main", "start")
    sh("su", "postgres", "-c", "psql -c \"CREATE USER movim PASSWORD 'movim' CREATEDB\" "
       "-c 'CREATE DATABASE movim OWNER movim'")
    with open("/movim/.env", "w") as env:
        env.write("DB_DRIVER=pgsql\nDB_HOST=localhost\nDB_PORT=5432\nDB_DATABASE=movim\nDB_USERNAME=movim\n"
                  f"DB_PASSWORD=movim\nDAEMON_URL={WEB}\nDAEMON_PORT=8080\nDAEMON_INTERFACE=127.0.0.1\n")
    sh("vendor/bin/phinx", "migrate", cwd="/movim")
    spawn("daemon", "php", "daemon.php", "start", cwd="/movim")
    time.sleep(6)
    spawn("web", "php", "-S", f"{HOST}:8081", "-t", "public", cwd="/movim",
          env={**os.environ, "PHP_CLI_SERVER_WORKERS": "4"})
    time.sleep(2)


def db(query):
    out = sh("psql", "-h", "localhost", "-U", "movim", "-d", "movim", "-At", "-c",
             f"SELECT coalesce(json_agg(q), '[]') FROM ({query}) q", env={**os.environ, "PGPASSWORD": "movim"})
    return json.loads(out)


class Movim:
    """The browser's part of the protocol: a cookie, then JSON calls on the websocket."""

    async def login(self):
        with urllib.request.urlopen(WEB, timeout=30) as page:
            cookies = page.headers.get_all("Set-Cookie")
        self.session = re.findall(r"MOVIM_SESSION_ID=(\w+)", " ".join(cookies))[-1]
        self.cookie = "MOVIM_SESSION_ID=" + self.session
        self.socket = await websockets.connect("ws://127.0.0.1:8080/", origin=f"http://{HOST}",
                                               additional_headers={"Cookie": self.cookie}, max_size=None)
        self.seen = []
        self.reader = asyncio.create_task(self.read())
        await asyncio.sleep(2)
        await self.socket.send(json.dumps({"func": "register", "host": HOST}))
        await self.wait("registered")
        form = {"username": {"value": JID}, "password": {"value": PASSWORD}}
        await self.call("Login", "ajaxLogin", form, self.session, "UTC")
        await self.wait("MovimUtils.reloadThis")
        await asyncio.sleep(5)

    async def read(self):
        async for message in self.socket:
            self.seen.append(message)

    async def wait(self, text):
        for _ in range(100):
            if any(f'"{text}"' in message for message in self.seen):
                return
            await asyncio.sleep(0.2)
        raise RuntimeError(f"no {text!r} from Movim; last: {[m[:200] for m in self.seen[-5:]]}")

    async def call(self, widget, function, *params):
        await self.socket.send(json.dumps({"func": "message", "b": {"w": widget, "f": function, "p": params}}))

    async def page(self, item_id):
        """The post page's body; Movim fills it over the websocket, not in the HTTP response."""
        self.seen.clear()
        await self.call("Post", "ajaxGetPost", JID, NODE, item_id)
        for _ in range(50):
            await asyncio.sleep(0.2)
            for message in map(json.loads, self.seen):
                if message.get("func") == "MovimTpl.fill" and message["p"][0].startswith("#post_widget"):
                    return message["p"][1]
        return ""


class Publisher(slixmpp.ClientXMPP):
    def __init__(self):
        super().__init__(JID + "/probe", PASSWORD)
        self.ready = asyncio.Event()
        self.add_event_handler("session_start", self.start)

    async def start(self, _):
        self.send_presence()
        self.ready.set()

    async def publish(self, item_id, entry):
        iq = self.Iq()
        iq["type"] = "set"
        pubsub = ET.SubElement(iq.xml, f"{{{PUBSUB}}}pubsub")
        publish = ET.SubElement(pubsub, f"{{{PUBSUB}}}publish", node=NODE)
        item = ET.SubElement(publish, f"{{{PUBSUB}}}item", id=item_id)
        item.append(ET.fromstring(entry))
        await iq.send(timeout=10)

    async def raw(self, item_id):
        iq = self.Iq()
        iq["type"] = "get"
        pubsub = ET.SubElement(iq.xml, f"{{{PUBSUB}}}pubsub")
        items = ET.SubElement(pubsub, f"{{{PUBSUB}}}items", node=NODE)
        ET.SubElement(items, f"{{{PUBSUB}}}item", id=item_id)
        result = await iq.send(timeout=10)
        ET.register_namespace("", ATOM)
        return ET.tostring(result.xml.find(f".//{{{PUBSUB}}}item/{{{ATOM}}}entry"), encoding="unicode").strip()


def entry(item_id, parts, title="<title type='text'>{}</title>"):
    title = title.format(item_id) if title else ""
    return (f"<entry xmlns='{ATOM}'><id>{item_id}</id>{title}"
            f"<author><uri>xmpp:{JID}</uri></author>{parts}"
            f"<published>{UPDATED}</published><updated>{UPDATED}</updated></entry>")


def text(body):
    return "<content type='text'>" + body.replace("&", "&amp;").replace("<", "&lt;") + "</content>"


def xhtml(body):
    return f"<content type='xhtml'><div xmlns='http://www.w3.org/1999/xhtml'>{body}</div></content>"


RICH_XHTML = ("<h1><span>Heading</span></h1><p><span>Text with </span><strong><span>bold</span></strong>"
              "<span> and a </span><a href='https://example.org/a'><span>link</span></a>"
              "<span> and an escaped * star.</span></p><ul><li><span>one</span></li><li><span>two</span></li></ul>"
              "<pre><code><span>code line</span></code></pre>")
RICH_MARKDOWN = ("# Heading\n\nText with **bold** and a [link](https://example.org/a) and an escaped \\* star.\n\n"
                 "- one\n- two\n\n```\ncode line\n```")


def row(item_id):
    rows = db("SELECT id, title, content, contentraw, length(contentcleaned) AS cleaned_length, contentcleaned "
              f"FROM posts WHERE nodeid = '{item_id}'")
    return rows[0] if rows else None


def attachments(post):
    return db("SELECT rel, category, type, title, href FROM attachments "
              f"WHERE post_id = {post['id']} ORDER BY id")


def block(label, value):
    print(f"  {label}:")
    for line in str(value).splitlines() or [""]:
        print("    " + line)


def sections(article):
    header = article.split("<section", 1)[0]
    body = re.search(r"<section.*?</section>", article, re.S)
    return re.sub(r"\n\s*\n+", "\n", header), re.sub(r"\n\s*\n+", "\n", body.group(0) if body else "")


def media_order(html):
    """Media URLs in document order; the /picture proxy URL is decoded back to its target."""
    decoded = urllib.parse.unquote(html)
    return re.findall(r"<(img|a|li|video|source|iframe|div|span)\b[^>]*?" + re.escape(MEDIA) + r"([\w.]+)", decoded)


async def show(movim, publisher, item_id, xml, *, label, render=True):
    print(f"\n== {label} [{item_id}]")
    block("published", xml)
    await publisher.publish(item_id, xml)
    # Movim asks for no microblog +notify; a post arrives when a feed page fetches the node.
    await movim.call("CommunityPosts", "ajaxGetItems", JID, NODE)
    post = None
    for _ in range(25):
        await asyncio.sleep(0.2)
        post = row(item_id)
        if post:
            break
    if not post:
        print("  posts table: NO ROW")
    else:
        for key in ("title", "content", "contentraw", "cleaned_length"):
            block(key, json.dumps(post[key]))
        for attachment in attachments(post):
            print("  attachment:", json.dumps(attachment))
    article = await movim.page(item_id) if post else ""
    if not article:
        print("  post page: not shown")
    elif render:
        header, body = sections(article)
        block("page heading lines", "\n".join(re.findall(r"<p class=\"(?:all|brief all)\"[^>]*>.*?</p>", header, re.S)))
        block("page section", body)
    return post


async def edit(movim, publisher, item_id):
    print(f"\n== Movim edit of [{item_id}]: open the editor, publish unchanged")
    await movim.call("Publish", "ajaxHttpGet", "article", JID, NODE, item_id)
    draft = None
    for _ in range(25):
        await asyncio.sleep(0.2)
        rows = db(f"SELECT id, title, content FROM drafts WHERE nodeid = '{item_id}'")
        if rows:
            draft = rows[0]
            break
    if not draft:
        print("  editor: NO DRAFT")
        return
    block("editor title", json.dumps(draft["title"]))
    block("editor content", json.dumps(draft["content"]))
    print("  editor embeds:", json.dumps([e["url"] for e in db(
        f"SELECT url FROM embeds WHERE draft_id = {draft['id']} ORDER BY id")]))
    before = await publisher.raw(item_id)
    await movim.call("Publish", "ajaxPublish", draft["id"])
    for _ in range(50):
        await asyncio.sleep(0.2)
        after = await publisher.raw(item_id)
        if after != before:
            break
    else:
        print("  item unchanged after publish")
    block("raw item after Movim's publish", after)


async def main():
    certificates()
    sizes = media()
    services()
    print("Movim", open("/movim/VERSION").read().strip(), "| Prosody",
          sh("dpkg-query", "-W", "-f=${Version}", "prosody"), "| PHP", sh("php", "-r", "echo PHP_VERSION;"))
    movim = Movim()
    await movim.login()
    publisher = Publisher()
    publisher.ssl_context.check_hostname = False  # Throwaway CA, loopback only.
    publisher.ssl_context.verify_mode = ssl.CERT_NONE
    publisher.connect(HOST, 5222)
    await asyncio.wait_for(publisher.ready.wait(), 15)

    control = await show(movim, publisher, "p1-titled", entry("p1-titled", text("body one")),
                         label="P1 titled (control)")
    assert control, "the titled control post did not reach Movim"
    if sys.argv[1:]:  # Stored entries saved from an app: shown, then republished unchanged by Movim.
        for path in sys.argv[1:]:
            with open(path) as saved:
                xml = re.sub(r"[\w.-]+@[\w.-]+(?=</[\w:]*uri>)", JID, saved.read())  # Movim wants the author to be the publisher.
            item_id = os.path.basename(path).rsplit(".", 1)[0]
            await show(movim, publisher, item_id, xml, label="saved entry")
            await edit(movim, publisher, item_id)
        publisher.disconnect()
        movim.reader.cancel()
        return
    for item_id, title in (("p1-no-title", None), ("p1-empty-text-title", "<title type='text'></title>"),
                           ("p1-empty-title", "<title/>")):
        await show(movim, publisher, item_id, entry(item_id, text("body of " + item_id), title),
                   label="P1 " + item_id[3:])

    for item_id, parts in (("p2-xhtml-first", xhtml(RICH_XHTML) + text(RICH_MARKDOWN)),
                           ("p2-text-first", text(RICH_MARKDOWN) + xhtml(RICH_XHTML))):
        await show(movim, publisher, item_id, entry(item_id, parts), label="P2 " + item_id[3:])
        await edit(movim, publisher, item_id)
        post = row(item_id)
        block("contentcleaned after edit", post and post["contentcleaned"])

    enclosures = "".join(
        f"<link rel='enclosure' href='{MEDIA}{name}' type='{mime}' title='{name}' length='{sizes[name]}'/>"
        for name, mime in (("a.png", "image/png"), ("b.png", "image/png")))
    others = "".join(
        f"<link rel='enclosure' href='{MEDIA}{name}' type='{mime}' title='Title of {name}' length='{sizes[name]}'/>"
        for name, mime in (("clip.mp4", "video/mp4"), ("doc.pdf", "application/pdf")))
    inline = lambda name: f"<p><img src='{MEDIA}{name}' alt='{name}'/></p>"
    for item_id, filler, extra in (("p3-short", 1, ""), ("p3-long", 60, ""),
                                   ("p3-short-files", 1, others), ("p3-long-files", 60, others)):
        words = "Picture post. " * filler
        body = f"<p><span>{words}</span></p>" + inline("a.png") + "<p><span>between</span></p>" + inline("b.png")
        markdown = f"{words}\n\n![a.png]({MEDIA}a.png)\n\nbetween\n\n![b.png]({MEDIA}b.png)"
        xml = entry(item_id, enclosures + extra + xhtml(body) + text(markdown))
        if await show(movim, publisher, item_id, xml, label="P3 " + item_id[3:]):
            article = await movim.page(item_id)
            print("  media in page order (tag, file):", media_order(article))
            block("page footer", re.sub(r"\n\s*\n+", "\n", article.split("</section>", 1)[-1]).strip())
            block("page media lines", "\n".join(
                line.strip() for line in urllib.parse.unquote(article).splitlines() if MEDIA in line))

    blog = f"<blog xmlns='{BLOG}' format='article'/>"
    categories = "<category term='alpha'/><category term='beta'/>"
    xml = entry("p4-extension", xhtml(RICH_XHTML) + text(RICH_MARKDOWN) + categories + blog)
    post = await show(movim, publisher, "p4-extension", xml, label="P4 extension and categories", render=False)
    tags = (f"SELECT t.name FROM tags t JOIN post_tag p ON p.tag_id = t.id "
            f"JOIN posts x ON x.id = p.post_id WHERE x.nodeid = 'p4-extension' ORDER BY t.name")
    print("  Movim tags before edit:", [t["name"] for t in db(tags)])
    block("raw item before edit", await publisher.raw("p4-extension"))
    await edit(movim, publisher, "p4-extension")
    print("  Movim tags after edit:", [t["name"] for t in db(tags)])

    publisher.disconnect()
    movim.reader.cancel()
    print("\nDONE")


if __name__ == "__main__":
    asyncio.run(main())
