"""Taps the first view of the app's screen whose text or content description is the given one.

Used by the release smoke test on the emulator: python3 tap.py "Cifras"
Exits with 1 when no such view is on the screen.
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET


def dump():
    subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml"], check=True, capture_output=True)
    return subprocess.run(["adb", "shell", "cat", "/sdcard/ui.xml"], check=True, capture_output=True, text=True).stdout


def find(xml, label):
    for node in ET.fromstring(xml).iter("node"):
        if label in (node.get("text"), node.get("content-desc")):
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
            return (x1 + x2) // 2, (y1 + y2) // 2
    return None


def main():
    label = sys.argv[1]
    for _ in range(10):
        point = find(dump(), label)
        if point:
            subprocess.run(["adb", "shell", "input", "tap", str(point[0]), str(point[1])], check=True)
            time.sleep(1.5)
            return
        time.sleep(1)
    print(f"Não achei '{label}' na tela", file=sys.stderr)
    sys.exit(1)


if __name__ == "__main__":
    main()
