#!/bin/bash
# Checks KTV on this computer, no TV needed: runs the app checks (AppTests.java: the real app starting, My Websites,
# the usual sites, hiding, Settings, updates, carrying on, a frozen video) and draws its screens (Shots.java: My
# Websites, Settings, the bar, the sky) to PNG pictures. Robolectric runs the app's real code, in a throwaway copy of
# the project, so the app itself stays free of libraries. Pages don't load here: page scripts are checked in Firefox
# (tools/firefox). Usage: tools/screens/run.sh [folder for the pictures]   (default /tmp/ktv-screens)
# The results: printed at the end (passed/failed, with the reasons).
# Notes: the four usual sites' icons are fetched from the sites each time (geticons.py); nothing has the real focus,
# so a chosen look is shown by marking a view selected (Shots.pick); the TV's own pictures may differ slightly.
set -e
HERE=$(cd "$(dirname "$0")" && pwd)
REPO=$(cd "$HERE/../.." && pwd)
OUT=${1:-/tmp/ktv-screens}
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
rsync -a --exclude build --exclude .gradle --exclude '*.apk' --exclude 'appletv/*' "$REPO/" "$WORK/proj/"
mkdir -p "$WORK/proj/appletv" "$WORK/icons" "$OUT"
[ -f "$REPO/appletv/kbrowser-sites.json" ] && cp "$REPO/appletv/kbrowser-sites.json" "$WORK/proj/appletv/"
python3 -I "$HERE/geticons.py" "$WORK/icons" || echo "(no icons: letters instead)"
cat >> "$WORK/proj/app/build.gradle" <<'G'

android { testOptions { unitTests { includeAndroidResources = true } } }
dependencies {
    testImplementation 'junit:junit:4.13.2'
    testImplementation 'org.robolectric:robolectric:4.18.1'
}
G
mkdir -p "$WORK/proj/app/src/test/java/com/familybrowser/tv"
sed "s#@OUT@#$OUT#; s#@ICONS@#$WORK/icons#" "$HERE/Shots.java" > "$WORK/proj/app/src/test/java/com/familybrowser/tv/Shots.java"
cp "$HERE/AppTests.java" "$WORK/proj/app/src/test/java/com/familybrowser/tv/"
export JAVA_HOME=${JAVA_HOME:-$(ls -d /usr/lib/jvm/temurin-21* | head -1)}
# A check that hangs is stopped after LIMIT (default 40 minutes) and reported, instead of running for ever.
rc=0
(cd "$WORK/proj" && timeout -k 30 "${LIMIT:-40m}" ./gradlew -q --no-daemon testDebugUnitTest ${ONLY:+--tests "$ONLY"} \
    > "$WORK/gradle.log" 2>&1) || rc=$?
if [ $rc -ge 124 ]; then echo "STOPPED: a check was still running after ${LIMIT:-40m} (it hung?)"; fi
pkill -f -- "$WORK/proj/" 2>/dev/null || true   # anything of this run's own throwaway copy still going
python3 - "$WORK/proj/app/build/test-results/testDebugUnitTest" "$WORK/gradle.log" <<'PY'
import glob, re, sys
passed = failed = 0
for f in sorted(glob.glob(sys.argv[1] + '/*.xml')):
    s = open(f).read()
    for m in re.finditer(r'<testcase name="([^"]+)" classname="([^"]+)"[^>]*?(/>|>(.*?)</testcase>)', s, re.S):
        name, cls, body = m.group(1), m.group(2).split('.')[-1], m.group(4) or ''
        fail = re.search(r'<failure message="([^"]*)"', body)
        if fail:
            failed += 1
            print('FAIL', cls + '.' + name, '-', fail.group(1).replace('&quot;', '"').replace('&lt;', '<').replace('&gt;', '>')[:400])
        else:
            passed += 1
print('%d passed, %d failed' % (passed, failed))
if passed + failed == 0:                        # it didn't build: say why
    print(''.join([l for l in open(sys.argv[2]) if 'error' in l.lower() or 'symbol' in l][:20]))
PY
ls "$OUT"
