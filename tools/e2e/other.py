"""The second person of a talk: a colleague at the public demo, signed in as its visitors are, by one click and without a password."""
import http.cookiejar, json, os, re, time, urllib.error, urllib.parse, urllib.request, uuid

# The public demo. When it moves, this is the one line.
HOST = "demo-cs.savy.im"
SITE = f"https://{HOST}"
# It opens from a link, which is a secret of the runner: it never stands in a file, a picture or a log that leaves the machine.
LINK = os.environ.get("CRM_DEMO_LINK", "").strip()


def clean(text): return text.replace(LINK, "<link>").replace(LINK.split("=", 1)[-1], "<link>") if LINK else text


class Other:
    def __init__(self, role="manager"):
        self.jar = http.cookiejar.CookieJar(); self.open = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar)); self.open.addheaders = [("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) Chrome/140 Safari/537.36")]
        assert LINK.startswith(SITE + "/"), "CRM_DEMO_LINK is not there, or leads elsewhere"
        self.open.open(LINK, timeout=30).read()
        page = self.open.open(f"{SITE}/sign-in/", timeout=30).read().decode()
        form = next(f for f in re.findall(r"<form.*?</form>", page, re.S) if f'name="role" value="{role}"' in f)
        fields = dict(re.findall(r'<input type="hidden" name="([^"]+)" value="([^"]*)"', form)); action = re.search(r'action="([^"]+)"', form).group(1).replace("&amp;", "&").replace("&#038;", "&")
        self.open.open(urllib.parse.urljoin(SITE, action), urllib.parse.urlencode(fields).encode(), timeout=30).read()
        self.word = self.ask("POST", "session/refresh", {}, word=False)["session"]

    def ask(self, how, path, body=None, word=True):
        q = urllib.request.Request(f"{SITE}/crm-api/crm/v1/{path}", None if body is None else json.dumps(body).encode(), {"Content-Type": "application/json", "Origin": SITE} | ({"X-CRM-Session": self.word} if word else {}), method=how)
        for again in range(20):
            try: return json.loads(self.open.open(q, timeout=30).read()).get("data")
            except urllib.error.HTTPError as e:
                # Thirty messages a minute a person: a talker waits.
                if e.code != 429 or again == 19: raise AssertionError(f"{how} {path}: {e.code} {e.read()[:300]!r}")
                time.sleep(5)

    def room(self, name, people): return self.ask("POST", "rooms", {"name": name, "topic": "", "open": False, "project_id": 0, "people": people, "message": None})["id"]
    def say(self, room, text, root=0, files=()): return self.ask("POST", f"rooms/{room}/messages", {"text": text, "files": list(files), "root": root, "in_room": False, "client_key": str(uuid.uuid4())})["id"]
    def read(self, room): return self.ask("GET", f"rooms/{room}/messages?md=1&limit=50")["messages"]
    def upload(self, name, mime, data):
        edge = uuid.uuid4().hex; body = f'--{edge}\r\nContent-Disposition: form-data; name="file"; filename="{name}"\r\nContent-Type: {mime}\r\n\r\n'.encode() + data + f"\r\n--{edge}--\r\n".encode()
        q = urllib.request.Request(f"{SITE}/crm-api/crm/v1/rooms/files", body, {"Content-Type": f"multipart/form-data; boundary={edge}", "Origin": SITE, "X-CRM-Session": self.word})
        return json.loads(self.open.open(q, timeout=60).read())["data"]["id"]

    def person(self, name): return next(p["id"] for p in self.ask("GET", "rooms")["people"].values() if p["name"] == name)

    def waits_for(self, room, text, seconds=30):
        """Every message of these words, once at least one is there."""
        end = time.time() + seconds
        while True:
            got = [m for m in self.read(room) if m.get("md") == text]
            if got or time.time() > end: return got
            time.sleep(1)
