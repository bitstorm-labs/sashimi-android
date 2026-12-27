"""A made-up Jellyfin for check.py: invented titles, generated pictures and video, this machine only."""
import hashlib, json, os, re, socket, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs
HERE = os.path.dirname(os.path.abspath(__file__))
TICKS = 10_000_000
RUN = 180 * TICKS
VIDEO = open(os.path.join(HERE, 'media/video.mp4'), 'rb').read()
TILES = open(os.path.join(HERE, 'media/tiles.jpg'), 'rb').read()
state = {'approved': False, 'asked': 0}
user = {}
PLOTS = ["The overnight host of a small coastal station starts taking calls from listeners who describe tomorrow's news. The town wants the show off the air.",
         "A glassblower inherits a hillside of trees that bear hollow fruit, each one holding a few seconds of someone else's afternoon."]
MOVIES = ["A Map of Embers", "Ashgrove", "Below the Salt", "Borrowed Weather", "Cinder Season", "Copper Hollow", "Distant Machinery", "Eleven Lanterns", "Far From Harbour", "The Glass Orchard", "Hollow Tide", "Iron Meadow", "Juniper Road", "Kestrel Point", "Last Ferry North", "Lowlight", "Midnight Cartography", "Moss and Iron", "Northbound Static", "Paper Comets", "Salt and Thunder", "Tin Moon Mile", "Velvet Meridian"]
MOVIES += [f"{a} {b}" for a in ["Amber", "Broken", "Crooked", "Dusty", "Early", "Falling", "Gilded", "Hidden", "Idle", "Jagged"] for b in ["Compass", "Harvest", "Lantern", "Orchard", "Railway"]]
SHOWS = ["Marrow Bay Radio", "Night Desk", "Harbour Nine", "Kettle & Crow", "Half Acre", "Outer Post", "The Long Shoulder", "Juniper Lane"]
items, seasons, episodes = {}, {}, {}

def slug(s): return hashlib.md5(s.encode()).hexdigest()
def sort_name(n): return re.sub(r'^(the|a|an) ', '', n.lower())
STREAMS = [{"Type": "Video", "Codec": "h264", "Width": 1280, "Height": 720, "Index": 0, "VideoRange": "SDR", "BitRate": 900000},
           {"Type": "Audio", "Codec": "aac", "Channels": 2, "Index": 1, "Language": "eng", "DisplayTitle": "English - AAC - Stereo", "IsDefault": True},
           {"Type": "Audio", "Codec": "aac", "Channels": 2, "Index": 2, "Language": "spa", "DisplayTitle": "Spanish - AAC - Stereo"},
           {"Type": "Subtitle", "Codec": "subrip", "Index": 3, "Language": "eng", "DisplayTitle": "English - SUBRIP", "IsExternal": True}]
PEOPLE = [{"Id": slug(n), "Name": n, "Role": r, "Type": t, "PrimaryImageTag": "p"} for n, r, t in [("Ines Calder", "June Marrow", "Actor"), ("Tobias Wren", "Eli Voss", "Actor"), ("Maya Okoro", "Sheriff Dane", "Actor"), ("Per Lindqvist", "The Caller", "Actor"), ("Ada Fenwick", None, "Director")]]

def playable(i):
    i.update(RunTimeTicks=RUN, MediaType="Video", MediaStreams=STREAMS,
             Trickplay={i["Id"]: {"320": {"Width": 320, "Height": 180, "TileWidth": 10, "TileHeight": 10, "ThumbnailCount": 90, "Interval": 2000, "Bandwidth": 1000}}})
    return i
for n, name in enumerate(MOVIES):
    i = playable({"Id": slug(name), "Name": name, "SortName": sort_name(name), "Type": "Movie", "ProductionYear": 2015 + n % 11, "CommunityRating": round(6 + n % 30 / 10, 1), "CriticRating": 60 + n % 40, "OfficialRating": "PG-13", "Genres": [["Drama", "Mystery"], ["Adventure"], ["Comedy", "Drama"]][n % 3], "Overview": PLOTS[1], "People": PEOPLE, "ParentId": "movies", "ImageTags": {"Primary": "a"}, "BackdropImageTags": ["b"], "CanDelete": True})
    items[i["Id"]] = i
for n, name in enumerate(SHOWS):
    sid = slug(name)
    count = 20 if name == "The Long Shoulder" else 3
    items[sid] = {"Id": sid, "Name": name, "SortName": sort_name(name), "Type": "Series", "ProductionYear": 2023, "CommunityRating": 8.1, "CriticRating": 94, "OfficialRating": "TV-14", "Genres": ["Mystery", "Drama"], "Overview": PLOTS[0], "People": PEOPLE, "Status": "Continuing", "ParentId": "shows", "ChildCount": count, "ImageTags": {"Primary": "a"}, "BackdropImageTags": ["b"]}
    seasons[sid], episodes[sid] = [], []
    for s in range(1, count + 1):
        sea = {"Id": slug(f"{name} s{s}"), "Name": f"Season {s}", "Type": "Season", "IndexNumber": s, "SeriesId": sid, "SeriesName": name, "ProductionYear": 2022 + s % 4, "ImageTags": {"Primary": "a"}, "ParentBackdropImageTags": ["b"]}
        seasons[sid].append(sea); items[sea["Id"]] = sea
        for e, title in enumerate(["The Night Shift", "Caller on Line Two", "Salt on the Wire", "Dead Air After Midnight", "The Keeper's Frequency", "Static Weather"], 1):
            ep = playable({"Id": slug(f"{name} s{s}e{e}"), "Name": title, "Type": "Episode", "IndexNumber": e, "ParentIndexNumber": s, "SeriesId": sid, "SeriesName": name, "SeasonId": sea["Id"], "Overview": PLOTS[0], "People": PEOPLE, "PremiereDate": f"2025-10-{10 + e}T00:00:00Z", "ProductionYear": 2025, "CommunityRating": 7.9, "ImageTags": {"Primary": "a"}, "ParentBackdropImageTags": ["b"], "SeriesPrimaryImageTag": "a"})
            episodes[sid].append(ep); items[ep["Id"]] = ep

def data(i):
    d = user.setdefault(i["Id"], {"Played": False, "PlaybackPositionTicks": 0, "IsFavorite": False})
    out = dict(d)
    if i["Type"] in ("Series", "Season"):
        eps = episodes[i["Id"]] if i["Type"] == "Series" else [e for e in episodes[i["SeriesId"]] if e["SeasonId"] == i["Id"]]
        left = sum(not user.get(e["Id"], {}).get("Played") for e in eps)
        out.update(Played=left == 0, UnplayedItemCount=left)
    if i.get("RunTimeTicks"): out["PlayedPercentage"] = 100 * d["PlaybackPositionTicks"] / i["RunTimeTicks"]
    return out
def full(i): return {**i, "UserData": data(i)}
def page(rows, q=None):
    q = q or {}
    start = int(q.get("StartIndex", q.get("startIndex", 0)) or 0); limit = q.get("Limit", q.get("limit"))
    cut = rows[start:] if limit is None else rows[start:start + int(limit)]
    return {"Items": [full(r) for r in cut], "TotalRecordCount": len(rows), "StartIndex": start}
def next_up(sid):
    for e in episodes[sid]:
        if not data(e)["Played"]: return e
for e in episodes[slug("Marrow Bay Radio")][:9]: user[e["Id"]] = {"Played": True, "PlaybackPositionTicks": 0, "IsFavorite": False}
user[slug("Marrow Bay Radio s2e4")] = {"Played": False, "PlaybackPositionTicks": 70 * TICKS, "IsFavorite": False}
user[slug("Salt and Thunder")] = {"Played": False, "PlaybackPositionTicks": 50 * TICKS, "IsFavorite": True}
for e in episodes[slug("The Long Shoulder")][:14 * 6]: user[e["Id"]] = {"Played": True, "PlaybackPositionTicks": 0, "IsFavorite": False}
for e in episodes[slug("Half Acre")]: user[e["Id"]] = {"Played": True, "PlaybackPositionTicks": 0, "IsFavorite": False}

del items[slug('Salt and Thunder')]['BackdropImageTags']  # only a poster: the case that is blurred

def query(q):
    if q.get("Ids"): return page([items[i] for i in q["Ids"].split(",") if i in items], q)
    rows = list(items.values()); kinds = q.get("IncludeItemTypes", "")
    parent = q.get("ParentId")
    if parent: rows = [r for r in rows if r.get("ParentId") == parent or r.get("SeriesId") == parent or r.get("SeasonId") == parent or (parent == "shows" and r["Type"] == "Episode")]
    if kinds: rows = [r for r in rows if r["Type"] in kinds.split(",")]
    elif parent in ("movies", "shows"): rows = [r for r in rows if r.get("ParentId") == parent]
    term = (q.get("SearchTerm") or q.get("searchTerm") or "").lower()
    if term: rows = [r for r in rows if term in r["Name"].lower() and r["Type"] in ("Movie", "Series", "Episode")][:50]
    if q.get("PersonIds"): rows = [r for r in rows if r["Type"] in ("Movie", "Series")][:12]
    if q.get("Genres"): rows = [r for r in rows if q["Genres"] in r.get("Genres", [])]
    if "IsPlayed" in q: rows = [r for r in rows if data(r)["Played"] == (q["IsPlayed"].lower() == "true")]
    if q.get("IsFavorite", "").lower() == "true": rows = [r for r in rows if data(r)["IsFavorite"]]
    if q.get("NameLessThan"): rows = [r for r in rows if r.get("SortName", "") < q["NameLessThan"].lower()]
    if "Random" in q.get("SortBy", ""):
        import random; random.shuffle(rows)
    else: rows.sort(key=lambda r: r.get("SortName", r["Name"].lower()), reverse=q.get("SortOrder", "").startswith("Desc"))
    return page(rows, q)

def image(item_id, kind, width):
    """A gradient sky, a pale sun and three hills, as a PNG."""
    import struct, zlib
    h = hashlib.md5(item_id.encode()).digest(); known = items.get(item_id)
    w, t = (640, 360) if known and (kind != "Primary" or known["Type"] == "Episode") else (300, 450) if known else (300, 300)
    a, b = [40 + c % 120 for c in h[:3]], [20 + c % 60 for c in h[3:6]]
    r = t // 6; cx, cy = w * (55 + h[6] % 30) // 100, t * (25 + h[7] % 25) // 100
    peaks = [(w * (20 + h[8 + k] % 60) // 100, t * (45 + 12 * k) // 100, t * (66 + 8 * k) // 100) for k in range(3)]
    tops = []
    for x in range(w):
        tops.append([int(low - (low - top) * max(0.0, 1 - abs(x - px) / (w * .55))) for px, top, low in peaks])
    rows = bytearray()
    for y in range(t):
        rows.append(0); sky = bytes(int(a[k] + (b[k] - a[k]) * y / t) for k in range(3)); line = bytearray(sky * w)
        dy = abs(y - cy)
        if dy < r:
            half = int((r * r - dy * dy) ** .5); x0, x1 = max(0, cx - half), min(w, cx + half); line[3 * x0:3 * x1] = bytes((250, 225, 170)) * max(0, x1 - x0)
        for k in range(3):
            c = bytes(max(0, v - 14 * (k + 1)) for v in b)
            if y >= min(row[k] for row in tops[::8]):
                for x in range(w):
                    if y >= tops[x][k]: line[3 * x:3 * x + 3] = c
        rows += line
    def chunk(tag, data): return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data))
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, t, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(bytes(rows), 3)) + chunk(b"IEND", b"")
cache = {}
AUTH = lambda: {"User": {"Id": "u1", "Name": "Alice"}, "AccessToken": "made-up-token-%d" % time.time(), "ServerId": "fake"}

class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def log_message(self, *a): pass
    def out(self, body, code=200, kind="application/json", extra=None):
        if not isinstance(body, bytes): body = json.dumps(body).encode()
        self.send_response(code); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(body)))
        for k, v in (extra or {}).items(): self.send_header(k, v)
        self.end_headers()
        if self.command != "HEAD": self.wfile.write(body)
    def media(self):
        m = re.match(r"bytes=(\d+)-(\d*)", self.headers.get("Range", "")); n = len(VIDEO)
        if not m: return self.out(VIDEO, 200, "video/mp4", {"Accept-Ranges": "bytes"})
        a = int(m[1]); b = min(int(m[2]) if m[2] else n - 1, n - 1)
        if a >= n: return self.out(b"", 416, "video/mp4")
        self.out(VIDEO[a:b + 1], 206, "video/mp4", {"Content-Range": f"bytes {a}-{b}/{n}", "Accept-Ranges": "bytes"})
    def handle_any(self):
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        u = urlparse(self.path); p = u.path.rstrip("/"); q = {k: ",".join(v) for k, v in parse_qs(u.query).items()}
        if p == "/__approve": state["approved"] = True; return self.out({})
        if p == "/__asked": return self.out(state["asked"])
        parts = p.strip("/").split("/")
        if p == "/System/Info/Public": return self.out({"ServerName": "Lantern House", "Version": "10.11.0", "Id": "fake"})
        if p == "/QuickConnect/Enabled": return self.out(True)
        if p == "/QuickConnect/Initiate": state["approved"] = False; return self.out({"Secret": "made-up", "Code": "482915", "Authenticated": False})
        if p == "/QuickConnect/Connect": return self.out({"Secret": "made-up", "Code": "482915", "Authenticated": state["approved"]})
        if p == "/Users/AuthenticateWithQuickConnect": return self.out(AUTH() if state["approved"] else {}, 200 if state["approved"] else 401)
        if p == "/Users/AuthenticateByName":
            state["asked"] += 1
            # As in Jellyfin, the name's capitals don't matter and the password's do.
            who = json.loads(body or b"{}"); ok = who.get("Username", "").lower() == "alice" and who.get("Pw") == "made-up"; return self.out(AUTH() if ok else {}, 200 if ok else 401)
        if p in ("/Users/Me", "/Users/u1"): return self.out({"Id": "u1", "Name": "Alice", "Policy": {"IsAdministrator": False}})
        if p.endswith("/Views") or p == "/UserViews": return self.out({"Items": [{"Id": "movies", "Name": "Movies", "CollectionType": "movies"}, {"Id": "shows", "Name": "TV Shows", "CollectionType": "tvshows"}], "TotalRecordCount": 2})
        m = re.match(r"/(?:Users/u1/)?Items/Latest$", p)
        if m:
            rows = [i for i in items.values() if i.get("ParentId") == q.get("ParentId", q.get("parentId"))]; return self.out([full(r) for r in rows[-16:]])
        if p in ("/Users/u1/Items/Resume", "/UserItems/Resume"): return self.out(page([i for i in items.values() if data(i)["PlaybackPositionTicks"] > 0], q))
        if p == "/Shows/NextUp":
            sid = q.get("SeriesId", q.get("seriesId")); ups = [next_up(s) for s in ([sid] if sid else [slug("Marrow Bay Radio"), slug("The Long Shoulder")])]
            return self.out(page([x for x in ups if x], q))
        if parts[0] == "Shows" and parts[-1] == "Seasons": return self.out(page(seasons.get(parts[1], []), q))
        if parts[0] == "Shows" and parts[-1] == "Episodes":
            s = q.get("SeasonId", q.get("seasonId")); return self.out(page([e for e in episodes.get(parts[1], []) if not s or e["SeasonId"] == s], q))
        if parts[0] in ("Genres",): return self.out({"Items": [{"Id": g, "Name": g} for g in ("Adventure", "Comedy", "Drama", "Mystery")], "TotalRecordCount": 4})
        if p in ("/Users/u1/Items", "/Items") and self.command == "GET": return self.out(query(q))
        if parts[-1] == "Similar": return self.out(page([i for i in items.values() if i["Type"] == items[parts[1]]["Type"] and i["Id"] != parts[1]][:12], {}))
        if parts[-1] == "PlaybackInfo":
            i = parts[1]
            return self.out({"PlaySessionId": "ps-%d" % (time.time() * 1000), "MediaSources": [{"Id": i, "Path": "/made-up/video.mp4", "Container": "mp4", "SupportsDirectPlay": True, "SupportsDirectStream": True, "SupportsTranscoding": True, "Bitrate": 1100000, "Size": len(VIDEO), "RunTimeTicks": RUN, "MediaStreams": STREAMS}]})
        if parts[0] == "MediaSegments":
            i = items.get(parts[1], {}); segs = [] if i.get("Type") != "Episode" else [{"Id": parts[1][:8] + "i", "ItemId": parts[1], "Type": "Intro", "StartTicks": 5 * TICKS, "EndTicks": 35 * TICKS}, {"Id": parts[1][:8] + "o", "ItemId": parts[1], "Type": "Outro", "StartTicks": 160 * TICKS, "EndTicks": 180 * TICKS}]
            return self.out({"Items": segs, "TotalRecordCount": len(segs)})
        if parts[0] == "Videos" and "Trickplay" in parts: return self.out(TILES, 200, "image/jpeg")
        if parts[0] == "Videos" and "Subtitles" in parts:
            return self.out(("WEBVTT\n\n" + "".join(f"00:{t // 60:02}:{t % 60:02}.000 --> 00:{(t + 4) // 60:02}:{(t + 4) % 60:02}.000\nMade-up subtitle at {t} seconds\n\n" for t in range(0, 175, 5))).encode(), 200, "text/vtt")
        if parts[0] == "Videos": return self.media()
        if "Images" in parts:
            k = parts.index("Images"); kind = parts[k + 1]
            if kind == "Logo": return self.out(b"", 404, "text/plain")
            key = (parts[k - 1], kind)
            if key not in cache: cache[key] = image(parts[k - 1], kind, 0)
            return self.out(cache[key], 200, "image/png")
        if parts[0] == "Sessions" and "Playing" in parts:
            try:
                b = json.loads(body or b"{}"); i = b.get("ItemId"); pos = b.get("PositionTicks") or 0
                if i in items and pos:
                    d = user.setdefault(i, {"Played": False, "PlaybackPositionTicks": 0, "IsFavorite": False}); d["PlaybackPositionTicks"] = 0 if pos > RUN * .9 else pos; d["Played"] = d["Played"] or pos > RUN * .9
            except ValueError: pass
            return self.out(b"", 204)
        if "PlayedItems" in parts or "UserPlayedItems" in parts:
            i = items[parts[-1]]; on = self.command == "POST"
            for x in ([i] if i["Type"] in ("Movie", "Episode") else [e for e in episodes[i.get("SeriesId", i["Id"])] if i["Type"] == "Series" or e["SeasonId"] == i["Id"]]): user[x["Id"]] = {"Played": on, "PlaybackPositionTicks": 0, "IsFavorite": False}
            return self.out(data(i))
        if "FavoriteItems" in parts: data(items[parts[-1]]); user[parts[-1]]["IsFavorite"] = self.command == "POST"; return self.out(user[parts[-1]])
        if len(parts) in (2, 4) and parts[-2] == "Items" and parts[-1] in items: return self.out(full(items[parts[-1]]))
        if p == "/Playback/BitrateTest": return self.out(b"0" * min(int(q.get("Size", q.get("size", 1000))), 5_000_000), 200, "application/octet-stream")
        self.out({}, 404)
    def safe(self):
        try: self.handle_any()
        except (BrokenPipeError, ConnectionResetError): pass
    do_GET = do_POST = do_DELETE = do_HEAD = safe
def answer_searches():
    """As Jellyfin does for apps that look for servers. What the emulator's TV broadcasts arrives here, on this machine."""
    udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); udp.bind(("127.0.0.1", 7359))
    while True:
        asked, who = udp.recvfrom(1024)
        if asked == b"Who is JellyfinServer?": udp.sendto(json.dumps({"Address": "http://127.0.0.1:18197", "Id": "fake", "Name": "Lantern House", "EndpointAddress": None}).encode(), who)
if __name__ == "__main__":
    threading.Thread(target=answer_searches, daemon=True).start()
    print("http://127.0.0.1:18197"); ThreadingHTTPServer(("127.0.0.1", 18197), H).serve_forever()
