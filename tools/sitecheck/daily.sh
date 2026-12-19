#!/bin/bash
# Runs the site checker and, if publishing is set up (repo_push in sitecheck.json), puts confirmed moves into
# sites.json on GitHub. For cron, e.g. every 3 hours:
#   23 */3 * * * /path/to/KTV/tools/sitecheck/daily.sh >> $HOME/ktv-sitecheck/cron.log 2>&1
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
DIR="$HOME/ktv-sitecheck"
mkdir -p "$DIR"
echo "=== $(date '+%Y-%m-%d %H:%M')"
/usr/bin/env python3 "$HERE/sitecheck.py" --out "$DIR" --state "$DIR/state" --publish
echo "exit $?"
