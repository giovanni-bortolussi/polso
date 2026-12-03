"""Small helpers for the smoke test: look at what is on the emulator's screen and tap things by their words.

  ui.py dump              print every text and description on screen
  ui.py has TEXT          exit 0 if something on screen contains TEXT
  ui.py wait TEXT SECS    wait until something on screen contains TEXT
  ui.py tap TEXT          tap the first thing whose text contains TEXT
  ui.py tapdesc TEXT      tap the first thing whose description contains TEXT
  ui.py tapfield          tap the first text field on screen
"""
import re, subprocess, sys, time, xml.etree.ElementTree as ET


def nodes():
    for _ in range(5):
        subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml"], capture_output=True)
        xml = subprocess.run(["adb", "exec-out", "cat", "/sdcard/ui.xml"], capture_output=True).stdout.decode("utf-8", "replace")
        try:
            return list(ET.fromstring(xml).iter("node"))
        except ET.ParseError:
            time.sleep(1)
    return []


def find(text, key=None):
    for n in nodes():
        for k in ([key] if key else ["text", "content-desc"]):
            if text.lower() in n.get(k, "").lower():
                return n
    return None


def tap(n):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
    subprocess.run(["adb", "shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)])


def main():
    cmd, args = sys.argv[1], sys.argv[2:]
    if cmd == "dump":
        for n in nodes():
            t, d = n.get("text", ""), n.get("content-desc", "")
            if t or d:
                print(f"{n.get('bounds')} text={t!r} desc={d!r}")
        return 0
    if cmd == "has":
        return 0 if find(args[0]) is not None else 1
    if cmd == "wait":
        end = time.time() + float(args[1])
        while time.time() < end:
            if find(args[0]) is not None:
                return 0
            time.sleep(2)
        print(f"waited {args[1]}s, never saw: {args[0]}")
        return 1
    if cmd == "tapfield":
        for n in nodes():
            if n.get("class", "").endswith("EditText"):
                tap(n)
                return 0
        print("no text field on screen")
        return 1
    if cmd in ("tap", "tapdesc"):
        n = find(args[0], "content-desc" if cmd == "tapdesc" else "text")
        if n is None:
            print(f"nothing to tap: {args[0]}")
            return 1
        tap(n)
        return 0
    return 2


sys.exit(main())
