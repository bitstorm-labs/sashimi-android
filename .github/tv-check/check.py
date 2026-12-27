"""Uses the app on an Android TV with nothing but the remote's keys and the TV's own keyboard.

check.py <folder for pictures>
The server is server.py beside this: invented titles, an invented login, local only.
"""
import hashlib
import os
import re
import subprocess
import sys
import time
import urllib.request
import xml.etree.ElementTree as ElementTree

APP = "dev.bitstorm.sashimi"
ADB = [os.path.join(os.environ["ANDROID_HOME"], "platform-tools/adb")]
SERVER = "http://127.0.0.1:18197"
ADDRESS = "http://10.0.2.2:18197"  # the same server, from inside the emulator
USER, PASSWORD = "alice", "made-up"
HOME, BACK, UP, DOWN, LEFT, RIGHT, OK, DELETE, PLAY = 3, 4, 19, 20, 21, 22, 23, 67, 126

pictures = sys.argv[1]


def say(text):
    print(text, flush=True)


def adb(*args):
    return subprocess.run(ADB + list(args), capture_output=True, timeout=90).stdout


def shell(command):
    return adb("shell", command).decode(errors="replace")


def picture(label):
    with open(os.path.join(pictures, f"{label}.png"), "wb") as file:
        file.write(adb("exec-out", "screencap", "-p"))


def fail(why):
    picture("failed")
    for line in trouble():
        say(line)
    say(f"On screen: {[label for label, _, _ in screen() if label][:40]}")
    raise SystemExit(f"FAILED: {why}")


class Log:
    """The TV's whole log, read as it is written: what the TV itself keeps loses its oldest lines."""

    def __init__(self):
        self.path = os.path.join(pictures, "log.txt")
        adb("logcat", "-c")
        with open(self.path, "wb") as file:
            self.reader = subprocess.Popen(ADB + ["logcat", "-b", "main,system,crash"], stdout=file, stderr=subprocess.STDOUT)
        self.mark("begins")

    def mark(self, word):
        """Writes a line on the TV and waits for it here, so an empty or broken log can't pass for a clean one."""
        shell(f"log -t tv-check {word}")
        end = time.time() + 30
        while time.time() < end:
            if any("tv-check" in line and line.endswith(word) for line in self.lines()):
                return
            time.sleep(1)
        fail(f"no log to look for crashes in: it never shows that the check {word}, and has {len(self.lines())} lines")

    def lines(self):
        with open(self.path, errors="replace") as file:
            return file.read().splitlines()

    def close(self):
        self.mark("ends")
        if self.reader.poll() is not None:
            fail(f"the log stopped early (adb: {self.reader.returncode})")
        self.reader.kill()


log = None


def trouble():
    """The app's own crashes and freezes. A TV has others, which are not ours to fail on."""
    return app_trouble(log.lines()) if log else []


def app_trouble(lines):
    ours = rf"{re.escape(APP)}(?![\w.])"
    found = []
    for at, line in enumerate(lines):
        if "FATAL EXCEPTION" in line:
            # The next line says whose it is.
            if any(re.search(rf"Process: {ours}", after) for after in lines[at + 1:at + 6]):
                found += lines[at:at + 12]
        elif native := re.search(r"Fatal signal .*, pid \d+ \((.+?)\)", line):
            # Linux keeps only the last 15 letters of an app's name.
            if native[1] == APP[-15:]:
                found.append(line)
        elif re.search(rf">>> {ours}|ANR in {ours}", line):
            found.append(line)
    return found


def nodes():
    shell("rm -f /sdcard/window.xml; uiautomator dump /sdcard/window.xml")
    try:
        return list(ElementTree.fromstring(adb("exec-out", "cat", "/sdcard/window.xml")).iter("node"))
    except ElementTree.ParseError:
        return []  # It gives up on a screen that never rests.


def screen():
    """What shows, in order: (label, bounds, focused)."""
    found = []
    for node in nodes():
        focused = node.get("focused") == "true"
        words = [n.get("content-desc") or n.get("text") for n in (node.iter("node") if focused else [node])]
        found.append((" ".join(w for w in words if w), [int(n) for n in re.findall(r"\d+", node.get("bounds"))], focused))
    return found


def shows(*texts):
    labels = [label for label, _, _ in screen()]
    return any(text in label for text in texts for label in labels)


def focus():
    return next(((label, bounds) for label, bounds, focused in screen() if focused), ("", None))


def wait(what, condition, seconds=60):
    end = time.time() + seconds
    while time.time() < end:
        if condition():
            return
        time.sleep(1)
    fail(f"no {what} after {seconds} seconds")


def press(*keys):
    for key in keys:
        shell(f"input keyevent {key}")
        time.sleep(0.6)


def expect_focus(text, after):
    for _ in range(5):
        label, _ = focus()
        if text in label:
            return
        time.sleep(1)
    fail(f"after {after}, the focus is on {label!r} and not {text!r}")


def still_answers():
    """Before the app is stopped: a freeze is only logged after five seconds, and never once it's gone."""
    wait("focus", lambda: focus()[1], 20)
    before = focus()
    press(RIGHT)
    wait("move of the focus after Right", lambda: focus()[1] and focus() != before, 20)


def leave_player(what, condition):
    """Back hides what is over the picture first, and leaves after that."""
    for _ in range(3):
        press(BACK)
        end = time.time() + 8
        while time.time() < end:
            if condition():
                still_answers()
                return
            time.sleep(1)
    fail(f"Back doesn't leave the player for {what}")


def go_to(text):
    """Moves the focus to [text] as somebody would, one arrow at a time."""
    before = None
    for _ in range(40):
        now = screen()
        label, here = next(((l, b) for l, b, focused in now if focused), ("", None))
        if here is None:
            press(DOWN)
            continue
        if text == label or text in label.split(" ") or (len(text) > 1 and text in label):
            return
        there = next((b for l, b, _ in now if l == text), None)
        if there is None:
            fail(f"{text!r} isn't on screen")
        across, down = ((there[i] + there[i + 2] - here[i] - here[i + 2]) // 2 for i in (0, 1))
        sideways = RIGHT if across > 0 else LEFT
        first = abs(down) > max(20, (here[3] - here[1]) // 2)
        # Up from the top row goes nowhere: sideways first, then.
        press((DOWN if down > 0 else UP) if first and here != before else sideways)
        before = here if first and here != before else None
    fail(f"the arrows don't get to {text!r}")


def keyboard_shows():
    return "mInputShown=true" in shell("dumpsys input_method")


# Google's keyboard for TVs at 1080p. G is Go, or Next, and two keys wide.
KEYS = ["qwertyuiop", "asdfghjkl,", "^zxcvbnm.<", "?[]   -_GG"]
missed = 0


def open_keyboard():
    if not keyboard_shows():
        press(OK)
    wait("keyboard", keyboard_shows, 15)
    time.sleep(2)


def lit_key():
    """(row, column) of the white key. Only a picture shows it: the keyboard describes itself to nobody."""
    shot = adb("exec-out", "screencap")
    width = int.from_bytes(shot[:4], "little")
    for row, keys in enumerate(KEYS):
        for column in range(len(keys)):
            # Left of the letter on it.
            at = 16 + 4 * ((755 + 86 * row) * width + 578 + 79 * column)
            if len(shot) > at + 3 and min(shot[at:at + 3]) > 225:
                return row, KEYS[row].index("G") if KEYS[row][column] == "G" else column
    return None


def move_to(key):
    """
    To a key with the arrows, looking where they got to as a person does. The emulator's
    keyboard now and then misses one: up to two in the whole check are made again.
    """
    global missed
    row = next(at for at, keys in enumerate(KEYS) if key in keys)
    there = row, KEYS[row].index(key)
    for attempt in range(4):
        end = time.time() + 5
        while (here := lit_key()) != there and time.time() < end and (attempt or not here):
            time.sleep(0.5)
        if here == there:
            return
        if not here:
            break
        if attempt:
            missed += 1
            say(f"  (on the way to {key!r} the keyboard only got to {here}: missed {missed} so far)")
            if missed > 2:
                break
        press(*[DOWN if row > here[0] else UP] * abs(row - here[0]))
        # The space bar is one key, whatever its width.
        between = KEYS[row][min(here[1], there[1]):max(here[1], there[1]) + 1]
        press(*[RIGHT if there[1] > here[1] else LEFT] * (len(set(between)) - 1))
    fail(f"the arrows don't get to {key!r} on the keyboard")


def type_with_remote(text):
    for letter in text:
        move_to(letter)
        press(OK)
    typed = [node.get("text") for node in nodes() if node.get("focused") == "true"]
    if typed != [text]:
        fail(f"typing {text!r} with the arrows and OK gave {typed}")


def submit(submits_to):
    """The keyboard's own Go or Next. Nothing else will do: it's all a remote has."""
    move_to("G")
    press(OK)
    wait("answer to the keyboard's Go", submits_to, 30)


def type_in(text, submits_to, clear=0):
    """For what is long or has other signs in it, typed at once. The keyboard's own key still submits."""
    open_keyboard()
    press(*[DELETE] * clear)
    shell(f"input text {text}")
    time.sleep(1)
    submit(submits_to)


def session():
    found = re.search(
        rf"package={re.escape(APP)}[\s\S]*?state=PlaybackState \{{state=(?:\w+\()?(\d+)\)?, position=(\d+)",
        shell("dumpsys media_session"),
    )
    return (int(found[1]), int(found[2])) if found else (0, 0)


def start(fresh=False):
    shell(f"am force-stop {APP}")
    if fresh:
        shell(f"pm clear {APP}")
    # Asked for as the TV's home screen does, so the app has to be listed there.
    entry = "-a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER"
    listed = shell(f"cmd package resolve-activity --brief {entry} -p {APP}").split()
    if not listed or not listed[-1].startswith(f"{APP}/"):
        fail(f"a TV's home screen doesn't list it: {listed}")
    shell(f"am start {entry} -n {listed[-1]}")


def connect(finds=False):
    """To the server, by typing its address or by finding it on the network."""
    start(fresh=True)
    wait("choice between Jellyfin and Plex", lambda: shows("Sign in with Jellyfin") and shows("Sign in with Plex"), 90)
    time.sleep(2)
    expect_focus("Sign in with Jellyfin", "opening the app for the first time")
    press(OK)
    wait("address page", lambda: shows("Enter your Jellyfin server address"))
    time.sleep(2)
    if finds:
        find_server()
    else:
        type_address()
    wait("Quick Connect code", lambda: shows("4 8 2 9 1 5"))
    time.sleep(2)


def type_address():
    press(OK)
    wait("keyboard", keyboard_shows, 15)
    press(BACK)
    wait("keyboard to close with Back", lambda: not keyboard_shows(), 10)
    expect_focus("Server URL", "closing the keyboard")
    type_in(ADDRESS, lambda: shows("Sign in to"))


def find_server():
    press(DOWN, DOWN)
    expect_focus("Find Servers on Network", "Down twice on the address page")
    press(OK)
    wait("server on the network", lambda: shows("Lantern House"), 20)
    wait("end of the search", lambda: shows("Find Servers on Network"), 20)
    press(DOWN)
    expect_focus(f"Lantern House {ADDRESS.split('//')[1]}", "finding the server, Down")
    picture("found-server")
    press(OK)
    expect_focus("Connect", "picking the server")
    if not shows(ADDRESS):
        fail("the address of the server picked isn't on screen")
    press(OK)
    wait("sign-in after picking the server", lambda: shows("Sign in to"), 30)
    say("Found the server on the network and picked it")


def at_home():
    return shows("Continue Watching")


def passwords_sent():
    return int(urllib.request.urlopen(f"{SERVER}/__asked").read())


def next_twice():
    """The second press lands on the password's own Go, with nothing typed yet."""
    press(BACK)
    wait("keyboard to close with Back", lambda: not keyboard_shows(), 10)
    press(UP)
    expect_focus("Username", "closing the password's keyboard, Up")
    open_keyboard()
    move_to("G")
    shell(f"(input keyevent {OK} & sleep 0.3; input keyevent {OK}; wait)")
    expect_focus("Password", "OK twice on Next")
    time.sleep(3)
    if passwords_sent():
        fail("OK twice on Next signs in without a password")
    if not keyboard_shows():
        fail("the keyboard isn't up for the password after OK twice on Next")
    say("OK twice on Next doesn't sign in")


def sign_in():
    connect()
    expect_focus("Use Username and Password", "the address")
    press(RIGHT)
    expect_focus("Use Different Server", "the address, Right")
    press(LEFT)
    expect_focus("Use Username and Password", "the address, Right, Left")
    press(OK)
    wait("password form after one OK", lambda: shows("Username"), 10)
    say("The arrows and OK work after typing the address")

    expect_focus("Username", "opening the form")
    open_keyboard()
    type_with_remote(USER)
    submit(lambda: "Password" in focus()[0])
    say("Typed the name with the arrows and OK")
    # Before anything presses OK, which would open one that is missing. It could come up and close again.
    time.sleep(3)
    if not keyboard_shows():
        fail("the keyboard doesn't come up by itself for the password after Next")
    next_twice()
    type_in("wrong", lambda: shows("Wrong username or password."))
    if passwords_sent() != 1:
        fail(f"a wrong password sent once reached the server {passwords_sent()} times")
    if keyboard_shows():
        fail("the keyboard covers what went wrong")
    say("A wrong password is turned down in so many words")

    press(DOWN)
    expect_focus("Sign In", "a wrong password, Down")
    press(UP)
    expect_focus("Password", "a wrong password, Up")
    type_in(PASSWORD, at_home, clear=len("wrong"))
    say("Signed in with a password")
    still_answers()

    connect(finds=True)
    urllib.request.urlopen(f"{SERVER}/__approve").read()
    wait("Home after approving the code", at_home)
    say("Signed in with Quick Connect")


def search_and_play():
    go_to("Search")
    press(OK)
    wait("search page", lambda: shows("Search your library"))
    for letter in "ASHG":
        go_to(letter)
        press(OK)
    wait("result for ASHG", lambda: shows("Ashgrove"))
    press(*[RIGHT] * 6)
    expect_focus("Ashgrove", "typing with the arrows, then Right")
    press(OK)
    wait("title page", lambda: shows("Play"))
    say("Found a film with the arrows and opened it")
    time.sleep(3)
    expect_focus("Play", "opening a title")
    press(OK)
    wait("playing", lambda: session()[0] == 3)
    _, before = session()
    press(RIGHT, RIGHT, RIGHT)
    wait("position to move on", lambda: session()[1] > before + 5_000)
    say("It plays")
    # Its story: the player shows the title too, and has a Play button of its own.
    leave_player("the title page", lambda: shows("A glassblower inherits"))
    say("Back leaves the player, and the title page answers")


def open_link():
    """As a link in another app does. Only the phone's entry takes links, and hands them to the TV's."""
    shell(f"am force-stop {APP}")
    shell(f"am start -a android.intent.action.VIEW -d sashimi://item/{hashlib.md5(b'Ashgrove').hexdigest()}")
    wait("the page a link leads to", lambda: shows("A glassblower inherits"), 90)
    # It was played a moment ago.
    expect_focus("Resume", "opening a link")
    still_answers()
    press(BACK)
    wait("Home behind a link's page", at_home)
    say("A link opens its page, and Back leads to Home")


def restart_home():
    start()
    wait("Home", at_home)
    time.sleep(8)  # the pictures fade in


def go_to_card(title):
    for _ in range(6):
        if title in focus()[0]:
            return
        press(RIGHT)
    fail(f"no card for {title!r}")


def take_pictures():
    restart_home()
    picture("home")
    go_to_card("Salt and Thunder")
    press(OK)
    wait("title page", lambda: shows("Resume"))
    time.sleep(4)
    picture("title")
    still_answers()
    restart_home()
    go_to_card("Marrow Bay Radio")
    press(PLAY)
    wait("playing", lambda: session()[0] == 3)
    end = time.time() + 240
    while time.time() < end:
        if shows("UP NEXT"):
            picture("up-next")
            say("Took the pictures")
            leave_player("Home", at_home)
            return
        press(RIGHT, RIGHT, RIGHT)
    fail("no Up Next")


if __name__ == "__main__":
    os.makedirs(pictures, exist_ok=True)
    log = Log()
    sign_in()
    search_and_play()
    open_link()
    take_pictures()
    log.close()
    if trouble():
        fail("the app crashed or froze")
    say("PASSED")
