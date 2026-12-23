#!/usr/bin/env bash
# Checks that need no Android SDK:
#   1. the Java core compiles
#   2. the MP4 tagger produces a valid, correctly tagged, bit-identical-audio file (needs ffmpeg + ffprobe)
set -eu
cd "$(dirname "$0")/.."
JAVAC="javac"; command -v javac >/dev/null 2>&1 || JAVAC="java -m jdk.compiler/com.sun.tools.javac.Main"
OUT=$(mktemp -d); WORK=$(mktemp -d)

echo "### 1. Java core compiles"
$JAVAC -encoding UTF-8 -d "$OUT" app/src/main/java/com/relay/pacompanion/core/*.java tests/Mp4TaggerCli.java tests/RecommenderTest.java 2>&1 | grep -v JAVA_TOOL || true
test -f "$OUT/com/relay/pacompanion/core/Mp4Tagger.class" && echo "ok"

echo; echo "### 2. Recommender (scoring, decay, exclusions, variety)"
java -cp "$OUT" RecommenderTest

echo; echo "### 3. MP4 tagger on a YouTube-style fragmented m4a"
if ! command -v ffmpeg >/dev/null || ! command -v ffprobe >/dev/null; then echo "skipped: ffmpeg/ffprobe not installed"; exit 0; fi
cd "$WORK"
ffmpeg -v error -y -f lavfi -i "sine=frequency=440:duration=30" -c:a aac -b:a 128k \
  -movflags +frag_keyframe+empty_moov+default_base_moof+global_sidx -frag_duration 2000000 src.m4a
ffmpeg -v error -y -f lavfi -i "color=c=orange:s=500x500:d=1" -frames:v 1 cover.jpg
java -cp "$OUT" Mp4TaggerCli src.m4a tagged.m4a cover.jpg

fail=0
check() { if echo "$PROBE" | grep -qF "$1"; then echo "  ok   $1"; else echo "  FAIL $1"; fail=1; fi; }
PROBE=$(ffprobe -v error -show_entries format_tags:stream=codec_name,codec_type -of default=nw=0 tagged.m4a)
check "TAG:title=Test Title"
check "TAG:artist=Test Artist"
check "TAG:album_artist=Test Artist"
check "TAG:album=Test Album"
check "TAG:genre=Pop"
check "[00:01.00]first line"
check "codec_name=mjpeg"   # cover art stream
a=$(ffmpeg -v error -i src.m4a -map 0:a -f md5 -)
b=$(ffmpeg -v error -i tagged.m4a -map 0:a -f md5 -)
if [ "$a" = "$b" ]; then echo "  ok   audio identical ($a)"; else echo "  FAIL audio differs"; fail=1; fi
ffmpeg -v error -i tagged.m4a -f null - && echo "  ok   full decode" || fail=1
d1=$(ffprobe -v error -show_entries format=duration -of csv=p=0 src.m4a)
d2=$(ffprobe -v error -show_entries format=duration -of csv=p=0 tagged.m4a)
[ "$d1" = "$d2" ] && echo "  ok   duration unchanged ($d1 s)" || { echo "  FAIL duration $d1 vs $d2"; fail=1; }
exit $fail
