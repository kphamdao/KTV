# Site checker

Streaming websites often move to new addresses. `sitecheck.py` opens each website in `sites.json` as a browser
would and says, for each: `ok`, `moved` (and where: the address redirects there, the page says so, or one of its
other addresses works while the old one doesn't), `maybe`, `trouble`, `down`, or `unchecked` (a bot check answered).

A website counts as the real one only when its page names it (or, for a page built by script, shows its own mark:
`SIGNS` in `sitecheck.py`) and it isn't a parked or for-sale domain, so lookalike addresses are never trusted.

```
python3 tools/sitecheck/sitecheck.py                       # check the list the TVs read
python3 tools/sitecheck/sitecheck.py --list sites.json --write   # check this file and write the moves into it
python3 tools/sitecheck/sitecheck.py --publish --dry-run   # what it would publish
```

**Publishing by itself** (`--publish`, as `daily.sh` runs it): a move goes straight into `sites.json` on GitHub, so
every TV follows it, but only when the same move was found on two checks in a row, only addresses change (the same
websites, at most 2 moving at once, plain https addresses), and nobody changed the file in between. To set it up:

1. In `sitecheck.json`, set `repo_read` to your repo and `repo_push` to an address you can push to, e.g. with a
   deploy key: make one (`ssh-keygen -t ed25519 -f ~/.ssh/ktv_sites -N ""`), add the `.pub` file in your repo's
   **Settings → Deploy keys** with write access, and in `~/.ssh/config`:

   ```
   Host github-ktv-sites
       HostName github.com
       IdentityFile ~/.ssh/ktv_sites
       IdentitiesOnly yes
   ```

   then `"repo_push": "git@github-ktv-sites:you/KTV.git"`.
2. Run `daily.sh` from cron (see its first lines).

**Asking first** (`--commit` instead of `--publish`): the checker writes `LATEST.md` next to itself ("Waiting for your OK": what
moved, which files to change, the text to paste), commits and pushes it to the repo it runs in, and changes no list. This
repo's own `sites.json` is looked after that way. Your own checker can keep your fork's list
(above), and also other copies of it: `also_publish` in `sitecheck.json` lists them (each: `name`, `list_url`,
`repo_read`, `repo_push`, `list_path`), and `email` sets the address its commits carry.

It never gets past Cloudflare's bot checks: such sites show as `unchecked` and are left alone.
