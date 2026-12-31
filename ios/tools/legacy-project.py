#!/usr/bin/env python3
"""Writes SevenXLyricsLegacy.xcodeproj: the same project with the app built on its own, without the
tiles extension. The extension needs iOS 17 or newer; the build for TrollStore runs on iOS 15 to 17.0."""
import os, re, shutil, sys

here = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
src = os.path.join(here, "SevenXLyrics.xcodeproj", "project.pbxproj")
out_dir = os.path.join(here, "SevenXLyricsLegacy.xcodeproj")
text = open(src).read()

# The app target no longer waits for the extension, and no longer copies it into the app.
app = re.search(r"/\* SevenXLyrics \*/ = \{\s*isa = PBXNativeTarget;.*?\n\t\t\};", text, re.S)
if not app:
    sys.exit("the app target was not found in the project file")
block = app.group(0)
block = re.sub(r"\n\s*[0-9A-F]{24} /\* Embed Foundation Extensions \*/,", "", block)
block = re.sub(r"dependencies = \(.*?\);", "dependencies = (\n\t\t\t);", block, flags=re.S)
text = text.replace(app.group(0), block)

os.makedirs(out_dir, exist_ok=True)
open(os.path.join(out_dir, "project.pbxproj"), "w").write(text)
print("wrote", os.path.basename(out_dir))
