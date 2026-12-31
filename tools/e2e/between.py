#!/usr/bin/env python3
"""Stands between the phone and the demo on the runner: all goes on to the demo, but a talk with an AI colleague is held here, by a voice service
that is played. The demo has no AI behind it. Listens on 443 as the demo's host; is led and asked on 127.0.0.1:8090. usage: between.py <cert> <key> [port]"""
import asyncio, json, math, ssl, struct, sys, time
from aiohttp import web, ClientSession, ClientTimeout, WSMsgType
from other import HOST, SITE

RATE = 24000
# As the real one: each call has a number of its own; the talk stays when a call goes on in it.
s = {"talk": 900007, "call": 7, "room": 0, "agent": 0, "name": "Anna", "began": 0, "fell": 0, "ended": "", "frames": 0, "loud": 0, "played": [], "said": [], "lines": 0, "sockets": 0, "rows": []}
line = {"ws": None, "answer": 0}


def meta(d, status=200): return web.json_response({"data": d, "meta": {}}, status=status)
def thread(): return {"call": s["call"], "room": s["room"], "root": 0, "in_room": True, "agent": s["agent"], "name": s["name"], "title": "", "closed": False, "url": SITE}
def ticket(): return meta({"call_id": s["call"], "conversation_id": s["talk"], "thread": thread(), "direct": False, "url": f"wss://{HOST}/played-voice", "ticket": f"played-{time.time()}"}, 201)
def runs(): return bool(s["began"]) and not s["ended"] and (line["ws"] is not None or time.time() - s["fell"] < 30)
def row(kind, text, **more): s["rows"].append({"id": 5000 + len(s["rows"]), "sender_type": kind, "sender_user_id": s["agent"] if kind == "agent" else 0, "content_md": text, "content_json": more, "is_streaming": False, "created_at": time.strftime("%Y-%m-%d %H:%M:%S", time.gmtime()), "updated_at": ""})


async def talks(q):
    """What of a talk is answered here; None = the demo's."""
    p = q.path.split("/crm/v1/")[-1].strip("/")
    if p == "voice/calls" and q.method == "GET": return meta({"offered": True, "busy": False, "sound_kept": False, "first_call": not s["began"], "live": {"call_id": s["call"], "conversation_id": s["talk"]} if runs() else None})
    if p == "voice/calls":
        b = await q.json(); s["agent"] = b.get("agent_user_id") or s["agent"]
        if not runs():
            s.update(began=0, ended="", fell=time.time(), call=s["call"] + 1)
            if not b.get("from_conversation_id"): s["talk"] += 1
        return ticket()
    if p == f"voice/calls/{s['call']}/ticket":
        return ticket() if runs() else web.json_response({"code": "voice_over", "message": "That call is over.", "data": {"status": 410}}, status=410)
    if p == f"rooms/{s['room']}/talks": return meta([{"id": s["talk"], "call": s["call"], "root": 0, "under": 0, "in_room": True, "agent": s["agent"], "name": s["name"], "live": runs(), "seconds": 60}] if s["began"] else [])
    if p.startswith("conversations/9000") and p.endswith("/messages"): return meta([r for r in s["rows"] if r["id"] > int(q.query.get("since", 0) or 0)] if p.split("/")[1] == str(s["talk"]) else [])


async def passes(q):
    here = await talks(q)
    if here is not None: return here
    if q.path == "/played-voice": return await voice(q)
    head = [(k, v) for k, v in q.headers.items() if k.lower() not in ("host", "content-length", "transfer-encoding", "connection", "upgrade")]
    async with q.app["out"].request(q.method, f"{SITE}{q.path_qs}", headers=head, data=await q.read() or None, allow_redirects=False) as a:
        out = web.StreamResponse(status=a.status)
        for k, v in a.headers.items():
            if k.lower() not in ("content-length", "transfer-encoding", "connection"): out.headers.add(k, v)
        await out.prepare(q)
        async for part in a.content.iter_any(): await out.write(part)
        await out.write_eof(); return out


def sound(seconds):
    """A voice of a kind: a tone that rises and falls four times a second."""
    n = int(RATE * seconds); return b"".join(struct.pack("<h", int(9000 * math.sin(2 * math.pi * 220 * i / RATE) * abs(math.sin(math.pi * 2 * i / RATE)))) for i in range(n))


async def speaks(seconds, value=""):
    ws = line["ws"]; line["answer"] += 1; me = line["answer"]; words = f"Answer {me} of the played voice."; row("agent", words)
    async def tell(**f): await ws.send_str(json.dumps(f))
    await tell(t="heard", text="A sentence of the phone.", message_id=1); await tell(t="state", s="speaking"); await tell(t="say", id=me, text=words, kind="answer")
    if value: await tell(t="ask", id=me, value=value)
    data = sound(seconds); step = RATE // 5 * 2
    for i in range(0, len(data), step):
        if line["answer"] != me or line["ws"] is not ws: return
        # Four seconds ahead at most, as the real one.
        await ws.send_bytes(struct.pack("<I", me) + data[i:i + step]); await asyncio.sleep(0.05 if i < 4 * RATE * 2 else 0.2)
    await tell(t="said", id=me); await tell(t="state", s="listening")


async def voice(q):
    ws = web.WebSocketResponse(max_msg_size=8192); await ws.prepare(q); s["sockets"] += 1
    async def pings():
        while True: await asyncio.sleep(10); await ws.send_str('{"t":"ping"}')
    beat = asyncio.create_task(pings())
    try:
        async for m in ws:
            if m.type == WSMsgType.BINARY:
                s["frames"] += 1; n = len(m.data) // 2; s["loud"] = max(s["loud"], max(map(abs, struct.unpack(f"<{n}h", m.data[:n * 2])), default=0)); continue
            if m.type != WSMsgType.TEXT: break
            f = json.loads(m.data); s["said"].append([round(time.time() - s["began"], 1) if s["began"] else 0, m.data[:120]] if f["t"] != "played" else ["played", f["id"], f["ms"]]); s["said"] = s["said"][-60:]
            if f["t"] == "hello":
                back = bool(s["began"]); s["began"] = s["began"] or time.time(); line["ws"] = ws; s["lines"] += 1
                if not back: row("system", "Call started", system={"variant": "voice_divider", "words": "Call started at %s", "at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())})
                await ws.send_str(json.dumps({"t": "ready", "call_id": s["call"], "conversation_id": s["talk"], "rate": RATE, "started_at": int(s["began"]), "resumed": back})); await ws.send_str('{"t":"state","s":"listening"}')
            elif f["t"] == "played": s["played"].append([round(time.time(), 2), f["id"], f["ms"]])
            elif f["t"] == "stop":
                cut = line["answer"]; line["answer"] += 1; await ws.send_str(json.dumps({"t": "cut", "id": cut, "heard_text": "Answer", "message_id": s["rows"][-1]["id"]})); await ws.send_str('{"t":"state","s":"listening"}')
            elif f["t"] == "bye": s["ended"] = "bye"; row("system", "Call ended"); await ws.send_str('{"t":"end","why":"bye"}'); break
    finally:
        beat.cancel()
        if line["ws"] is ws: line["ws"] = None; s["fell"] = time.time()
        if not ws.closed: await ws.close()
    return ws


async def led(q):
    what = q.path.strip("/")
    if what == "set": s.update(await q.json())
    elif what == "speak": asyncio.create_task(speaks(float(q.query.get("s", 4)), q.query.get("ask", "")))
    elif what == "count": s.update(frames=0, loud=0, played=[], said=[])
    return web.json_response(s | {"up": line["ws"] is not None, "runs": runs()})


async def main():
    app = web.Application(client_max_size=30 << 20); app["out"] = ClientSession(auto_decompress=False, timeout=ClientTimeout(total=None, sock_connect=20)); app.router.add_route("*", "/{all:.*}", passes)
    tls = ssl.create_default_context(ssl.Purpose.CLIENT_AUTH); tls.load_cert_chain(sys.argv[1], sys.argv[2]); a = web.AppRunner(app); await a.setup(); await web.TCPSite(a, "127.0.0.1", int(sys.argv[3]) if len(sys.argv) > 3 else 443, ssl_context=tls).start()
    lead = web.Application(); lead.router.add_route("*", "/{all:.*}", led); b = web.AppRunner(lead); await b.setup(); await web.TCPSite(b, "127.0.0.1", 8090).start()
    print("between: up", flush=True); await asyncio.Event().wait()
asyncio.run(main())
