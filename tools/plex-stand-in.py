#!/usr/bin/env python3
"""A stand-in Plex Media Server for trying the app without one: a few made-up titles over test pictures.

    tools/plex-stand-in.py [port]                # 127.0.0.1 only; needs ffmpeg
    adb reverse tcp:32499 tcp:32499
    adb shell am start -n dev.bitstorm.sashimi/.debug.AddPlexServerActivity --es url http://127.0.0.1:32499

It answers what the app asks for and no more, and wants its token with every request. Each request is
printed with how the token came (header, address or none). Files go to a temporary folder, removed at the end.

  Blue Test       plays as it is, with an intro, credits and scrubbing pictures
  Green Test      is always converted; has a text, a picture and a separate subtitle
  Paywall Test    is refused in Plex's words
  Test Show       two seasons of short episodes, for Up Next and shuffle
"""

import json
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

TOKEN = "stand-in-token"
PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 32499
FILM_SECONDS, EPISODE_SECONDS = 300, 40
WORK = Path(tempfile.mkdtemp(prefix="plex-stand-in-"))
STATE = {}  # by id: viewOffset, viewCount
STORED = {}  # by part: the subtitle stored on the account
PLAYS = {}  # by session: which conversion


def ffmpeg(*args):
    subprocess.run(["ffmpeg", "-v", "error", "-y", *args], check=True, cwd=WORK)


def make_media():
    def source(seconds, hue=None):
        picture = f"testsrc2=size=1280x720:rate=24:duration={seconds}" + (f",hue=h={hue}" if hue else "")
        return ["-f", "lavfi", "-i", picture, "-f", "lavfi", "-i", f"sine=frequency=330:duration={seconds}"]

    h264 = ["-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", "-g", "96", "-c:a", "aac", "-shortest"]
    ffmpeg(*source(FILM_SECONDS), *h264, "-movflags", "+faststart", "film.mp4")
    ffmpeg(*source(EPISODE_SECONDS), *h264, "-movflags", "+faststart", "episode.mp4")
    # The burned-in one is another colour, so that it can be told from the plain one.
    for name, hue in (("plain", 120), ("burned", 240)):
        (WORK / name).mkdir()
        ffmpeg(*source(FILM_SECONDS, hue), *h264, "-f", "hls", "-hls_time", "4", "-hls_playlist_type", "vod",
               "-hls_segment_filename", f"{name}/%03d.ts", f"{name}/main.m3u8")
    cues = [f"{stamp(s)} --> {stamp(s + 4)}\nIn the stream: {s} seconds\n" for s in range(0, FILM_SECONDS, 5)]
    (WORK / "segmented.vtt").write_text("WEBVTT\nX-TIMESTAMP-MAP=MPEGTS:126000,LOCAL:00:00:00.000\n\n" + "\n".join(cues))
    ffmpeg("-f", "lavfi", "-i", "testsrc2=size=320x180:rate=1:duration=30", "scrub%02d.jpg")
    for name, colour in (("101", "navy"), ("102", "darkgreen"), ("103", "maroon"), ("200", "purple")):
        ffmpeg("-f", "lavfi", "-i", f"color={colour}:size=400x600,drawgrid=w=100:h=100:color=white@0.3", "-frames:v", "1",
               f"poster{name}.jpg")


def stamp(s):
    return f"{s // 3600:02d}:{s // 60 % 60:02d}:{s % 60:02d}.000"


def part(id_, episode=False):
    converted = id_ == "102"
    streams = [
        {"id": f"{id_}1", "streamType": 1, "codec": "mpeg2video" if converted else "h264", "width": 1280, "height": 720,
         "frameRate": 24.0, "bitDepth": 8, "default": True},
        {"id": f"{id_}2", "streamType": 2, "codec": "mp2" if converted else "aac", "channels": 2, "language": "English",
         "languageCode": "eng", "selected": True, "default": True},
    ]
    if converted:
        streams += [
            {"id": f"{id_}3", "streamType": 2, "codec": "mp2", "channels": 2, "language": "French", "languageCode": "fra"},
            {"id": f"{id_}4", "streamType": 3, "codec": "srt", "language": "English", "languageCode": "eng"},
            {"id": f"{id_}5", "streamType": 3, "codec": "pgs", "language": "Spanish", "languageCode": "spa"},
            {"id": f"{id_}6", "streamType": 3, "codec": "srt", "language": "German", "languageCode": "deu",
             "key": f"/library/streams/{id_}6"},
        ]
    for s in streams:
        s["displayTitle"] = f"{s.get('language', '720p')} ({s['codec'].upper()})"
        if s["streamType"] == 3 and s["id"] == STORED.get(f"{id_}9"):
            s["selected"] = True
    seconds = EPISODE_SECONDS if episode else FILM_SECONDS
    return {"id": f"{id_}9", "key": f"/library/parts/{id_}9/1/file.{'avi' if converted else 'mp4'}", "duration": seconds * 1000,
            "size": (WORK / ("episode.mp4" if episode else "film.mp4")).stat().st_size, "container": "avi" if converted else "mp4", "indexes": "sd", "Stream": streams}


def titled(id_, type_, title, **more):
    base = {"ratingKey": id_, "key": f"/library/metadata/{id_}", "type": type_, "title": title, "summary": f"{title}, made up.",
            "year": 2020, "addedAt": 1700000000 + int(id_), "updatedAt": 1700000000, "contentRating": "PG", **STATE.get(id_, {})}
    return {**base, **more}


def film(id_, title, full=False):
    more = {"thumb": f"/library/metadata/{id_}/thumb/1", "duration": FILM_SECONDS * 1000, "Genre": [{"tag": "Test"}],
            "Role": [{"id": 7, "tag": "Some Body", "role": "Themselves"}], "librarySectionID": 1,
            "Media": [{"id": f"{id_}8", "duration": FILM_SECONDS * 1000, "bitrate": 3000, "width": 1280, "height": 720,
                       "container": part(id_)["container"], "videoCodec": part(id_)["Stream"][0]["codec"], "Part": [part(id_)]}]}
    if full:
        more["Marker"] = [{"type": "intro", "startTimeOffset": 10000, "endTimeOffset": 30000},
                          {"type": "credits", "startTimeOffset": 270000, "endTimeOffset": 300000, "final": True}]
    return titled(id_, "movie", title, **more)


FILMS = {"101": "Blue Test", "102": "Green Test", "103": "Paywall Test"}
EPISODES = {f"{200 + s * 10 + e}": (s, e) for s in (1, 2) for e in (1, 2, 3)}


def show():
    return titled("200", "show", "Test Show", thumb="/library/metadata/200/thumb/1", childCount=2, leafCount=6,
                  viewedLeafCount=sum(1 for e in EPISODES if STATE.get(e, {}).get("viewCount")), librarySectionID=2)


def season(s):
    mine = [e for e, (n, _) in EPISODES.items() if n == s]
    return titled(f"30{s}", "season", f"Season {s}", index=s, parentRatingKey="200", parentTitle="Test Show",
                  thumb="/library/metadata/200/thumb/1", leafCount=len(mine), librarySectionID=2,
                  viewedLeafCount=sum(1 for e in mine if STATE.get(e, {}).get("viewCount")))


def episode(id_):
    s, e = EPISODES[id_]
    return titled(id_, "episode", f"Part {e}", index=e, parentIndex=s, parentRatingKey=f"30{s}", grandparentRatingKey="200",
                  parentTitle=f"Season {s}", grandparentTitle="Test Show", grandparentThumb="/library/metadata/200/thumb/1",
                  duration=EPISODE_SECONDS * 1000, librarySectionID=2,
                  Media=[{"id": f"{id_}8", "duration": EPISODE_SECONDS * 1000, "bitrate": 3000, "width": 1280, "height": 720,
                          "container": "mp4", "videoCodec": "h264", "Part": [part(id_, True)]}])


def item(id_, full=False):
    if id_ in FILMS:
        return film(id_, FILMS[id_], full)
    if id_ in EPISODES:
        return episode(id_)
    if id_ == "200":
        return show()
    if id_ in ("301", "302"):
        return season(int(id_[-1]))
    return None


def listing(items):
    items = [i for i in items if i]
    return {"MediaContainer": {"size": len(items), "totalSize": len(items), "Metadata": items}}


def all_episodes():
    return [episode(e) for e in EPISODES]


def continuing():
    return [i for i in map(item, [*FILMS, *EPISODES]) if i.get("viewOffset")]


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *args):
        pass

    def reply(self, body, kind="application/json", code=200, headers=None):
        data = body if isinstance(body, bytes) else (json.dumps(body) if not isinstance(body, str) else body).encode()
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        for k, v in (headers or {}).items():
            self.send_header(k, v)
        self.end_headers()
        try:
            self.wfile.write(data)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def file(self, name, kind):
        data = (WORK / name).read_bytes()
        asked = re.match(r"bytes=(\d+)-(\d*)", self.headers.get("Range") or "")
        if not asked:
            return self.reply(data, kind, headers={"Accept-Ranges": "bytes"})
        start = int(asked[1])
        end = int(asked[2]) if asked[2] else len(data) - 1
        return self.reply(data[start:end + 1], kind, 206, {"Content-Range": f"bytes {start}-{end}/{len(data)}", "Accept-Ranges": "bytes"})

    def do_PUT(self):
        self.do_GET()

    def do_GET(self):
        url = urlsplit(self.path)
        path, query = url.path, {k: v[-1] for k, v in parse_qs(url.query).items()}
        by = "header" if self.headers.get("X-Plex-Token") else "address" if "X-Plex-Token" in query else "none"
        shown = "&".join(f"{k}={v}" for k, v in query.items() if k in (
            "time", "state", "key", "directPlay", "subtitles", "subtitleStreamID", "audioStreamID", "maxVideoBitrate", "videoResolution"))
        print(time.strftime("%H:%M:%S"), by.ljust(7), self.command, path, shown, flush=True)
        segment = re.fullmatch(r"/video/:/transcode/universal/s/(plain|burned)/(\d+\.ts)", path)
        if segment:
            return self.file(f"{segment[1]}/{segment[2]}", "video/mp2t")
        # Anybody may ask this one, and the app does before it sends its token.
        if path == "/identity":
            return self.reply({"MediaContainer": {"machineIdentifier": "stand-in", "version": "1.0"}})
        if (self.headers.get("X-Plex-Token") or query.get("X-Plex-Token")) != TOKEN:
            return self.reply({}, code=401)
        return self.answer(path, query)

    def answer(self, path, query):
        if path == "/library/sections":
            return self.reply({"MediaContainer": {"Directory": [{"key": "1", "type": "movie", "title": "Test Films"},
                                                                {"key": "2", "type": "show", "title": "Test Shows"}]}})
        found = re.fullmatch(r"/library/sections/([12])/(all|recentlyAdded|firstCharacter|genre)", path)
        if found:
            films, what = found[1] == "1", found[2]
            if what == "genre":
                return self.reply({"MediaContainer": {"Directory": [{"title": "Test", "key": "1"}]}})
            if what == "firstCharacter":
                return self.reply({"MediaContainer": {"Directory": [{"title": t, "size": 1} for t in ("BGP" if films else "T")]}})
            if query.get("type") == "4":
                return self.reply(listing(all_episodes()))
            return self.reply(listing([item(f) for f in FILMS] if films else [show()]))
        if path in ("/library/onDeck", "/hubs/continueWatching/items"):
            return self.reply(listing(continuing()))
        if path == "/library/recentlyAdded":
            return self.reply(listing([item(f) for f in FILMS]))
        if path == "/hubs/search":
            hits = [i for i in [*map(item, FILMS), show()] if query.get("query", "").lower() in i["title"].lower()]
            return self.reply({"MediaContainer": {"Hub": [{"type": t, "Metadata": [i for i in hits if i["type"] == t]} for t in ("movie", "show")]}})
        found = re.fullmatch(r"/library/metadata/(\d+)/(?:thumb|art).*", query.get("url", "") if path == "/photo/:/transcode" else path)
        if found:
            return self.file(f"poster{found[1] if found[1] in FILMS else 200}.jpg", "image/jpeg")
        found = re.fullmatch(r"/library/metadata/([\d,]+)(/\w+)?", path)
        if found:
            ids, under = found[1].split(","), found[2]
            if not under:
                items = [i for i in (item(x, full=True) for x in ids) if i]
                return self.reply(listing(items)) if items else self.reply({}, code=404)
            under_show = {"/children": [season(1), season(2)], "/allLeaves": [e for e in all_episodes() if not (
                query.get("unwatched") == "1" and e.get("viewCount"))]}
            if ids[0] == "200" and under in under_show:
                return self.reply(listing(under_show[under]))
            if ids[0] in ("301", "302") and under == "/children":
                return self.reply(listing([e for e in all_episodes() if e["parentRatingKey"] == ids[0]]))
            return self.reply(listing([]))
        found = re.fullmatch(r"/library/parts/(\d+)9(/indexes/sd/(\d+)|/\d+/file\.\w+)?", path)
        if found:
            if self.command == "PUT":
                if "subtitleStreamID" in query:
                    STORED[f"{found[1]}9"] = query["subtitleStreamID"]
                return self.reply("")
            if found[3]:
                return self.file(f"scrub{int(found[3]) // 10000 % 30 + 1:02d}.jpg", "image/jpeg")
            return self.file("episode.mp4" if found[1] in EPISODES else "film.mp4", "video/mp4")
        if path.startswith("/library/streams/"):
            return self.reply("".join(f"{n}\n{stamp(s).replace('.', ',')} --> {stamp(s + 4).replace('.', ',')}\nIts own file: {s}\n\n"
                                      for n, s in enumerate(range(0, FILM_SECONDS, 5), 1)), "text/plain")
        if path == "/:/timeline":
            state = STATE.setdefault(query["ratingKey"], {})
            state["viewOffset"] = int(query.get("time", 0))
            return self.reply({"MediaContainer": {}})
        if path in ("/:/scrobble", "/:/unscrobble"):
            STATE[query["key"]] = {"viewCount": 1} if path == "/:/scrobble" else {}
            return self.reply({})
        if path == "/:/progress":
            STATE.setdefault(query["key"], {})["viewOffset"] = int(query.get("time", 0))
            return self.reply({})
        if path.startswith("/video/:/transcode/universal/"):
            return self.transcode(path.rsplit("/", 1)[1], query)
        return self.reply({}, code=404)

    def transcode(self, what, query):
        id_ = query.get("path", "").rsplit("/", 1)[-1]
        if what == "decision":
            if id_ == "103":
                return self.reply({"MediaContainer": {"generalDecisionCode": 2000, "generalDecisionText":
                                                      "Remote playback requires a Plex Pass or Remote Watch Pass."}})
            direct = query.get("directPlay") == "1"
            made = part(id_, id_ in EPISODES)
            if not direct:
                made = {"decision": "transcode", "container": "mpegts", "Stream": [
                    {"streamType": 1, "codec": "h264", "width": 1280, "height": 720, "decision": "transcode"},
                    {"streamType": 2, "codec": "aac", "channels": 2, "selected": True, "decision": "transcode"}]}
            else:
                made["decision"] = "directplay"
            media = {"selected": True, "bitrate": 3000, "width": 1280, "height": 720, "container": made["container"],
                     "videoCodec": "h264", "audioCodec": "aac", "Part": [{**made, "selected": True}]}
            return self.reply({"MediaContainer": {"generalDecisionCode": 1000 if direct else 1001, "generalDecisionText": "OK",
                                                  "Metadata": [{"ratingKey": id_, "type": "movie", "title": id_, "Media": [media]}]}})
        kind = "application/vnd.apple.mpegurl"
        if what == "start.m3u8":
            burned = query.get("subtitles") == "burn" and STORED.get(f"{id_}9") == f"{id_}5"
            session = query["session"]
            PLAYS[session] = "burned" if burned else "plain"
            text = query.get("subtitles") == "segmented" and STORED.get(f"{id_}9") == f"{id_}4"
            extra = f'#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="s",NAME="English",LANGUAGE="en",DEFAULT=YES,AUTOSELECT=YES,URI="subs.m3u8?X-Plex-Token={TOKEN}"\n'
            return self.reply("#EXTM3U\n" + (extra if text else "") + "#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1280x720"
                              + (',SUBTITLES="s"' if text else "") + f"\nmain.m3u8?session={session}&X-Plex-Token={TOKEN}\n", kind)
        if what == "main.m3u8":
            name = PLAYS.get(query.get("session"), "plain")
            return self.reply(re.sub(r"(?m)^(\d+\.ts)$", rf"s/{name}/\1", (WORK / name / "main.m3u8").read_text()), kind)
        if what == "subs.m3u8":
            return self.reply(f"#EXTM3U\n#EXT-X-TARGETDURATION:{FILM_SECONDS}\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXTINF:{FILM_SECONDS},\n"
                              f"subs.vtt?X-Plex-Token={TOKEN}\n#EXT-X-ENDLIST\n", kind)
        if what == "subs.vtt":
            return self.file("segmented.vtt", "text/vtt")
        if what in ("stop", "ping"):
            PLAYS.pop(query.get("session"), None)
            return self.reply("")
        return self.reply({}, code=404)


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, lambda *_: sys.exit())
    try:
        print("making the test pictures...", flush=True)
        make_media()
        print(f"http://127.0.0.1:{PORT}, token {TOKEN}", flush=True)
        ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        shutil.rmtree(WORK, ignore_errors=True)
