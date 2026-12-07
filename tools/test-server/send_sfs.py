"""Send one XEP-0447 message (no OOB) with several files, e.g. from the host:
  podman exec tatrak-prosody python3 /send_sfs.py friend tester [--caption "text"] /a.jpg /report.pdf=Q3\\ numbers
Each file is uploaded with XEP-0363; `path=description` adds a <desc>. The body is the URLs
(newline separated) plus the caption, and a XEP-0428 fallback covers the URL part.
--attach sends the Dino shape instead (XEP-0447 example 7): a body-less announce naming each file by
id, then one message per file attached to it (XEP-0367) with its source; --delay N waits N seconds
between the announce and the sources, so the files show as waiting for the sender meanwhile."""
import asyncio, mimetypes, os, sys, uuid
import slixmpp
from xml.etree import ElementTree as ET
from send import Sender  # same folder in the container: reuse its XEP-0363 upload

SFS, META, URLDATA, FALLBACK = "urn:xmpp:sfs:0", "urn:xmpp:file:metadata:0", "http://jabber.org/protocol/url-data", "urn:xmpp:fallback:0"
ATTACH, OOB = "urn:xmpp:message-attaching:1", "jabber:x:oob"


class SfsSender(Sender):
    async def start(self, _):
        self.send_presence()
        caption, files, attach, delay = "", [], False, 0.0
        args = iter(self.items)
        for a in args:
            if a == "--caption":
                caption = next(args)
            elif a == "--attach":
                attach = True
            elif a == "--delay":
                delay = float(next(args))
            else:
                path, _, desc = a.partition("=")
                files.append((path, desc))
        message = self.make_message(mto=self.to, mtype="chat")
        if attach:
            message["id"] = str(uuid.uuid4())
            ET.SubElement(message.xml, "{urn:xmpp:hints}store")
        urls, ids = [], []
        for path, desc in files:
            url = await self.upload(path)
            urls.append(url)
            ids.append(str(uuid.uuid4()))
            share = ET.SubElement(message.xml, f"{{{SFS}}}file-sharing", {"disposition": "inline", **({"id": ids[-1]} if attach else {})})
            file = ET.SubElement(share, f"{{{META}}}file")
            ET.SubElement(file, f"{{{META}}}name").text = os.path.basename(path)
            ET.SubElement(file, f"{{{META}}}size").text = str(os.path.getsize(path))
            ET.SubElement(file, f"{{{META}}}media-type").text = mimetypes.guess_type(path)[0] or "application/octet-stream"
            if desc:
                ET.SubElement(file, f"{{{META}}}desc").text = desc
            if not attach:
                ET.SubElement(ET.SubElement(share, f"{{{SFS}}}sources"), f"{{{URLDATA}}}url-data", {"target": url})
        if attach:
            message.send()
            await asyncio.sleep(delay)
            for url, file_id in zip(urls, ids):
                source = self.make_message(mto=self.to, mtype="chat", mbody=url)
                source["id"] = file_id
                ET.SubElement(source.xml, f"{{{ATTACH}}}attach-to", {"id": message["id"]})
                ET.SubElement(ET.SubElement(source.xml, f"{{{SFS}}}sources", {"id": file_id}), f"{{{URLDATA}}}url-data", {"target": url})
                ET.SubElement(ET.SubElement(source.xml, f"{{{FALLBACK}}}fallback", {"for": SFS}), f"{{{FALLBACK}}}body")
                ET.SubElement(ET.SubElement(source.xml, f"{{{OOB}}}x"), f"{{{OOB}}}url").text = url
                source.send()
            await asyncio.sleep(0.5)
            self.disconnect()
            return
        prefix = "\n".join(urls)
        message["body"] = prefix + (" " + caption if caption else "")
        fallback = ET.SubElement(message.xml, f"{{{FALLBACK}}}fallback", {"for": SFS})
        ET.SubElement(fallback, f"{{{FALLBACK}}}body", {"start": "0", "end": str(len(prefix))})  # str len = code points
        message.send()
        await asyncio.sleep(0.5)
        self.disconnect()


if __name__ == "__main__":
    user, to, *items = sys.argv[1:]
    xmpp = SfsSender(user, to, items)
    xmpp.connect(host="127.0.0.1", port=5222)
    asyncio.get_event_loop().run_until_complete(xmpp.disconnected)
