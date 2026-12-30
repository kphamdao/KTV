#!/usr/bin/env python3
"""Checks where the usual streaming sites live now, and prepares an updated usual-sites list.

Run:  python3 tools/sitecheck/sitecheck.py              (checks the list the TVs read: list_url in sitecheck.json)
      python3 tools/sitecheck/sitecheck.py --out ~/kbrowser-sitecheck --commit     (as the daily run does)

Where the list lives is set in sitecheck.json, next to this file:
  name        what to call the place the list is published (in reports)
  list_url    the list as the TVs read it (a raw file on GitHub)
  repo_read   the git repo holding that list (https), repo_push the address to push it with (empty: no publishing)
  list_path   the list's path in that repo; bundled: this repo's own copy, used when list_url can't be read
  also_publish  other copies of the list that take the same moves (each: name, list_url, repo_read, repo_push,
              list_path), e.g. a public repo's list
  email       the address the checker's commits carry (default: this repo's git user.email)

For each site in the list it opens the address as a browser would and decides:
  ok          the address still serves the real site
  moved       the real site is now somewhere else, and that somewhere was checked to be the real site:
              the address redirects there, or the page says so ("the new site is X"), or a backup address
              ("also") or one the site names works while the address doesn't
  maybe       a possible new address that couldn't be checked (a bot check, or only a guess): never applied
  trouble     it failed this run only (sites have bad days): it's called down after two runs in a row
  down        the address and every alternative failed, and nothing better was found
  unchecked   a bot check (Cloudflare) answered instead of the site, so nothing can be said

"The real site" means the page names the site (its name in the title or the page's main words) and isn't a
parked or for-sale domain. Lookalike addresses are never trusted without that check. A site whose page is built by
script, with no words of its own (PPV), is known instead by a mark of its own in the page (SIGNS); its name alone
doesn't count there ("PPV" is in many sites' words).

--write updates the list file (address = the new place; the old address is kept in "also" only if it still
serves the real site itself).

A move counts once the same one was found on two checks in a row (sites have bad days). Then:

--commit asks a person: LATEST.md, next to this file, says what moved, which files to change and what to put in them,
under "Waiting for your OK"; it's committed and pushed to the repo this file is in, and taken back once the lists have
the new address, or the site works at its old one again. No list is touched.

--publish puts it straight into the list the TVs read (list_path in repo_read), but only when all of these hold:
  - only addresses change: the same sites, ids and names, in the same order, at most 2 sites moving at once, and each
    new address a plain https address;
  - the published list is still the one that was checked (nobody changed it in between).
Otherwise nothing is published and the report says why. --dry-run shows what would be published, pushing nothing.
Publishing uses its own copy of that repo (read over https, pushed to repo_push, e.g. with a deploy key) and changes
nothing but that one file.
Exit code: 0 nothing changed, 1 a site moved (list updated with --write), 2 something needs a look (maybe/down).
"""
import argparse
import copy
import html
import http.cookiejar
import json
import os
import re
import socket
import subprocess
import ssl
import sys
import urllib.error
import urllib.parse
import urllib.request

UA = ('Mozilla/5.0 (Linux; Android 14; Google TV Streamer) AppleWebKit/537.36 (KHTML, like Gecko) '
      'Chrome/157.0.0.0 Mobile Safari/537.36')
PARKED = re.compile(r'domain (?:name )?(?:is |may be )?for sale|buy this domain|this domain (?:has expired|is parked)|'
                    r'parked (?:free|domain)|sedoparking|afternic|hugedomains|dan\.com|domain (?:has been )?suspended|'
                    r'account (?:has been )?suspended|godaddy\.com/domainsearch', re.I)
CHALLENGE = re.compile(r'cf-chl|challenge-platform|just a moment\.\.\.|performing security verification|'
                       r'attention required! \| cloudflare|ddos-guard|checking your browser', re.I)
# "The new site is CrackStreams.sc", "moved to flixtor.id", "new domain: example.cc", "our new address is ..."
MOVED_TEXT = re.compile(r'(?:new (?:site|domain|address|link|url|home|mirror)|moved (?:to|over to)|'
                        r'(?:now|we are) (?:at|on)|visit us at|official (?:site|domain) is)'
                        r'[\s:"\'\-–—]*(?:is[\s:]*|at[\s:]*)?(?:<[^>]+>\s*)*(?:https?://)?'
                        r'((?:[a-z0-9-]+\.)+[a-z]{2,})', re.I)


# Sites known by a mark in their page rather than by their name (their pages have no words until a script runs).
# PPV (ppv.st, 2026-12-15): its pages load from static.ppvservices.st and name its own API ("apiBase").
SIGNS = {
    'ppv': re.compile(r'ppvservices\.st|apiBase:\s*"https://api\.ppv', re.I),
}
# Where a site lists its other working addresses in its own page: PPV's "apiDomains" (ppv.tj, ppvs.pk, ppv.rw...,
# each one serving the same site on 2026-12-15); FlixTor's page offers its second address to a browser that has trouble
# with the first ("Open flixtor.li to continue", 2026-12-22); Miruro's says "miruro.moe redirects to a working domain".
# Remembered as places to try if its address stops working.
HOMES = {
    'ppv': re.compile(r'apiDomains:\s*\[([^\]]{0,600})\]'),
    'miruro': re.compile(r'(miruro\.[a-z]{2,})(?:</[a-z]+>)?\s*redirects to a working', re.I),
    'flixtor': re.compile(r'(?:\bOpen|\bFavorites to) (flixtor\.[a-z]{2,})\b', re.I),
}


class Page:
    def __init__(self, url):
        self.url = url              # where it ended (after redirects)
        self.chain = [url]          # every address on the way
        self.status = 0
        self.title = ''
        self.text = ''              # the page's words, roughly
        self.raw = ''
        self.error = ''


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def fetch(url, tries=3):
    """fetch_once, again after a pause when the name lookup or the connection fails (home DNS has blips)."""
    import time
    for n in range(tries):
        page = fetch_once(url)
        if not page.error or n == tries - 1:
            return page
        time.sleep(3 * (n + 1))
    return page


def fetch_once(url, hops=8, timeout=20):
    """Opens url, following redirects by hand (to see each one); also follows <meta http-equiv=refresh>."""
    page = Page(url)
    # With cookies, as a browser: some sites (a single sign-on hand-off) send a visitor without cookies round
    # in circles ("too many redirects") and so looked "down" when they weren't.
    opener = urllib.request.build_opener(NoRedirect, urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()),
                                         urllib.request.HTTPSHandler(context=ssl.create_default_context()))
    for _ in range(hops):
        req = urllib.request.Request(page.url, headers={'User-Agent': UA, 'Accept': 'text/html,*/*;q=0.8',
                                                        'Accept-Language': 'en-US,en;q=0.9'})
        try:
            r = opener.open(req, timeout=timeout)
            status, headers, body = r.status, r.headers, r.read(600000)
        except urllib.error.HTTPError as e:
            status, headers = e.code, e.headers
            body = e.read(600000) if hasattr(e, 'read') else b''
        except (urllib.error.URLError, socket.timeout, ConnectionError, ssl.SSLError, OSError) as e:
            page.error = str(getattr(e, 'reason', e))[:120]
            return page
        page.status = status
        if status in (301, 302, 303, 307, 308) and headers.get('Location'):
            nxt = urllib.parse.urljoin(page.url, headers.get('Location'))
            page.url = nxt
            page.chain.append(nxt)
            continue
        raw = body.decode('utf-8', 'replace')
        refresh = re.search(r'<meta[^>]+http-equiv=["\']?refresh["\']?[^>]+content=["\']?\s*\d+\s*;\s*url=([^"\'>\s]+)', raw, re.I)
        if refresh and len(raw) < 20000:
            nxt = urllib.parse.urljoin(page.url, html.unescape(refresh.group(1)))
            if nxt != page.url:
                page.url = nxt
                page.chain.append(nxt)
                continue
        page.raw = raw
        t = re.search(r'<title[^>]*>(.*?)</title>', raw, re.I | re.S)
        page.title = html.unescape(re.sub(r'\s+', ' ', t.group(1))).strip() if t else ''
        words = re.sub(r'<(script|style)[^>]*>.*?</\1>', ' ', raw, flags=re.I | re.S)
        words = re.sub(r'<[^>]+>', ' ', words)
        page.text = re.sub(r'\s+', ' ', html.unescape(words)).strip()
        return page
    page.error = 'too many redirects'
    return page


def host(url):
    h = urllib.parse.urlsplit(url if '//' in url else 'https://' + url).hostname or ''
    return h.lower()


def site_of(h):
    """crackstreams.sc for www.crackstreams.sc (good enough: these sites use plain two-part names)."""
    parts = h.split('.')
    return '.'.join(parts[-2:]) if len(parts) >= 2 else h


def challenged(page):
    return page.status in (403, 429, 503) and bool(CHALLENGE.search(page.raw[:20000])) or bool(CHALLENGE.search(page.title))


def real(page, site):
    """Is this page the real site? Its name shows in the title or near the top of its words; not parked."""
    if page.error or page.status >= 400 or not page.raw:
        return False
    if PARKED.search(page.title + ' ' + page.text[:3000]):
        return False
    if site['id'] in SIGNS:
        return bool(SIGNS[site['id']].search(page.raw[:400000]))
    names = {site['name'].lower(), site['id'].lower()}
    head = (page.title + ' ' + page.text[:2000]).lower().replace(' ', '')
    return any(n.replace(' ', '') in head for n in names)


def other_homes(page, site):
    """The other addresses the site lists in its own page (HOMES), not counting where it is now."""
    sign = HOMES.get(site['id'])
    m = sign.search(page.raw[:400000]) if sign and page.raw else None
    if not m:
        return []
    here, label, out = site_of(host(page.url)), site['id'].lower(), []
    for h in re.findall(r'(?<![a-z0-9.-])((?:[a-z0-9-]+\.)+[a-z]{2,})(?![a-z0-9.-])', m.group(1).lower()):
        if site_of(h) != here and label in h.replace('-', '') and h not in out:
            out.append(h)
    return out


SCRIPT_GO = re.compile(r'(?:window\.|document\.|top\.)?location(?:\.href)?\s*(?:=|\.replace\(|\.assign\()\s*["\'](https?://[^"\']+)', re.I)


def moved_mentions(page, site):
    """Addresses the site may have moved to: the page sends visitors there by script, or says so in words
    (crackstreams.mx: "The new site is CrackStreams.sc"). Only names sharing a word with the site's count."""
    out, here = [], site_of(host(page.url))
    found = [host(u) for u in SCRIPT_GO.findall(page.raw[:200000])] + [m.group(1).lower().rstrip('.') for m in MOVED_TEXT.finditer(page.text[:20000])]
    label = site['id'].lower()
    for h in found:
        if h and site_of(h) != here and h not in out and (label in h.replace('-', '') or site['name'].lower().replace(' ', '') in h):
            out.append(h)
    return out


ENDINGS = ['sc', 'ms', 'mx', 'to', 'cc', 'io', 'tv', 'me', 'ws', 'ac', 'gs', 'is', 'su', 'co', 'la', 'id', 'li', 'ch',
           'net', 'org', 'com', 'live', 'site', 'online', 'top', 'xyz', 'ru', 'nu', 'pe', 'ph', 'ly', 'vc', 'lc', 'ga', 'ml']


def guesses(site):
    """The site's name under other endings (crackstreams.mx down: crackstreams.sc, .ms...) that serve the real
    site. Only a guess: lookalike copies of these sites exist, so someone has to look before it's used."""
    label = site_of(host(site['address'])).split('.')[0]
    out = []
    for end in ENDINGS:
        h = label + '.' + end
        if site_of(h) == site_of(host(site['address'])):
            continue
        try:
            socket.getaddrinfo(h, 443)
        except OSError:
            continue
        page = fetch_once('https://' + h, timeout=12)
        if real(page, site) and host(page.url) not in out:
            out.append(host(page.url))
    return out


def check(site, memory=None):
    """What became of one site. memory (kept between runs, per site): 'pointers' = addresses the live site named
    as its new or other home (tried first if it later dies), 'fails' = runs in a row it couldn't be reached."""
    memory = memory if memory is not None else {}
    addr = site['address']
    result = {'id': site['id'], 'name': site['name'], 'address': addr, 'state': '', 'new': '', 'why': '', 'notes': []}
    page = fetch(addr)
    final = host(page.url)
    if challenged(page):
        result['state'], result['why'] = 'unchecked', 'a bot check (Cloudflare) answered instead of the site'
        return result
    if real(page, site):
        memory['fails'] = 0
        mentions = moved_mentions(page, site)
        homes = [h for h in other_homes(page, site) if h not in mentions]
        memory['pointers'] = (mentions + homes + [p for p in memory.get('pointers', []) if p not in mentions + homes])[:10]
        if site_of(final) != site_of(host(addr)):
            result.update(state='moved', new='https://' + final, why='%s now sends visitors to %s' % (host(addr), final))
            return result
        # The real site, still here; does it say it moved?
        for h in mentions:
            other = fetch('https://' + h)
            if real(other, site):
                result.update(state='moved', new='https://' + host(other.url),
                              why='%s says the new site is %s, and %s is the real site' % (host(addr), h, host(other.url)))
                return result
            result['notes'].append('it mentions %s, which did not check out' % h)
        result['state'] = 'ok'
        return result
    # Not the real site here (down, parked, an error page): is it somewhere else?
    why_here = page.error or ('parked or for sale' if PARKED.search(page.title + ' ' + page.text[:3000])
                              else 'HTTP %d' % page.status if page.status >= 400 else 'not the real site (%s)' % (page.title[:60] or 'no title'))
    here_names = moved_mentions(page, site) if page.raw else []
    for h in here_names + [p for p in memory.get('pointers', []) if p not in here_names]:
        other = fetch('https://' + h)
        if real(other, site):
            said = 'says' if h in here_names else 'said earlier'
            result.update(state='moved', new='https://' + host(other.url),
                          why='%s (%s) %s the new site is %s, which works' % (host(addr), why_here, said, host(other.url)))
            memory['fails'] = 0
            return result
    for alt in site.get('also', []) + site.get('hints', []):
        other = fetch(alt)
        if challenged(other):
            result['notes'].append('%s: a bot check answered' % host(alt))
            continue
        if real(other, site):
            result.update(state='moved', new='https://' + host(other.url),
                          why='%s fails (%s); %s works' % (host(addr), why_here, host(other.url)))
            memory['fails'] = 0
            return result
        for h in moved_mentions(other, site) if other.raw else []:
            third = fetch('https://' + h)
            if real(third, site):
                result.update(state='moved', new='https://' + host(third.url),
                              why='%s fails (%s); %s names %s, which works' % (host(addr), why_here, host(alt), host(third.url)))
                memory['fails'] = 0
                return result
    # Sites have bad days: only the second failing run in a row counts.
    memory['fails'] = memory.get('fails', 0) + 1
    if memory['fails'] < 2:
        result.update(state='trouble', why='%s fails (%s); checking again next run before calling it down' % (host(addr), why_here))
        return result
    found = guesses(site)
    if found:
        result.update(state='maybe', new='https://' + found[0],
                      why='%s fails (%s); it could be at %s (the real site\'s name shows there), but that is only a guess: please check it before using it' % (
                          host(addr), why_here, ', '.join(found[:3])))
        return result
    result.update(state='down', why='%s fails (%s), and no working alternative was found' % (host(addr), why_here))
    return result


def apply(sites, results):
    """The list with the moves applied; the old address stays in "also" only if it still serves the site itself."""
    changed = False
    for s in sites:
        r = next((x for x in results if x['id'] == s['id']), None)
        if not r or r['state'] != 'moved' or not r['new']:
            continue
        old = s['address']
        s['address'] = r['new']
        also = [a for a in s.get('also', []) if site_of(host(a)) != site_of(host(r['new']))]
        old_page = fetch(old)
        if real(old_page, s) and site_of(host(old_page.url)) == site_of(host(old)):
            also.insert(0, old)
        if also:
            s['also'] = also
        else:
            s.pop('also', None)
        changed = True
    return changed


HERE = os.path.dirname(os.path.abspath(__file__))
CONFIG = {'name': 'the published list', 'list_url': '', 'repo_read': '', 'repo_push': '', 'list_path': 'sites.json',
          'bundled': 'sites.json'}
try:
    with open(os.path.join(HERE, 'sitecheck.json')) as _f:
        CONFIG.update(json.load(_f))
except (OSError, ValueError):
    pass
FROM_PUBLISHED = '%s (the list the TVs read)' % CONFIG['name']


def read_list(place):
    """A list as it is published (its list_url), or None."""
    page = fetch(place['list_url']) if place.get('list_url') else None
    try:
        data = json.loads(page.raw) if page and page.status == 200 else None
    except ValueError:
        return None
    return data if isinstance(data, dict) and isinstance(data.get('sites'), list) else None


def load_list(path):
    """The list the TVs read (list_url), else this repo's own copy (bundled). (data, where it came from)"""
    if path:
        with open(path) as f:
            return json.load(f), path
    data = read_list(CONFIG)
    if data:
        return data, FROM_PUBLISHED
    with open(os.path.join(HERE, '..', '..', CONFIG['bundled'])) as f:
        return json.load(f), '%s (the published list could not be read)' % CONFIG['bundled']


def report_text(results, source):
    import time
    lines = ['Usual sites checked %s, from %s:' % (time.strftime('%Y-%m-%d %H:%M'), source), '']
    for r in results:
        line = '%-13s %-9s %s' % (r['name'], r['state'], r['address'])
        if r['new']:
            line += '  ->  ' + r['new']
        lines.append(line)
        if r['why'] and r['state'] != 'ok':
            lines.append('              ' + r['why'])
        for n in r['notes']:
            lines.append('              (' + n + ')')
    return '\n'.join(lines).replace('`', "'") + '\n'        # (a page's own title can be in it)


WAITING = 'Waiting for your OK'


def edit_page(place):
    """Where a person changes a list on GitHub, or '' when it isn't there."""
    m = re.fullmatch(r'https://github\.com/([\w.-]+/[\w.-]+?)(?:\.git)?/?', place.get('repo_read') or '')
    return 'https://github.com/%s/edit/main/%s' % (m.group(1), place.get('list_path', 'sites.json')) if m else ''


def ask_note(data, updated, ready, report):
    """LATEST.md for moves that wait for a person: what moved, which files to change, and what to put in them."""
    import time
    lines = ['# %s: %s' % (WAITING, ', '.join(r['name'] + ' moved' for r in ready)), '']
    lines += ['- **%s:** from %s to %s' % (r['name'], r['address'], r['new']) for r in ready]
    lines += ['', 'Found on two checks in a row, the last on %s. Nothing has been changed yet: the TVs go on using the old '
              'address.' % time.strftime('%Y-%m-%d %H:%M'), '']
    ok, why = safe_change(data, updated)
    if not ok:
        lines += ['**Look closely first:** %s.' % why, '']
    lines += ['**To say yes:** open each file below (signed in to GitHub), select all of its text, paste the text under it '
              'instead, and press "Commit changes".', '']
    texts, unread = [], []                     # [[the files], what they should say]: lists that say the same share it
    for place in [CONFIG] + (CONFIG.get('also_publish') or []):
        name, path = place.get('name', 'the list'), place.get('list_path', 'sites.json')
        page = edit_page(place)
        file = '%s, `%s`' % ('[%s](%s)' % (name, page) if page else name, path)
        there = updated if place is CONFIG else read_list(place)
        if there is None:
            unread.append(file)
            continue
        new = there if place is CONFIG else follow_moves(there, data, updated)
        if place is not CONFIG and new == there:
            continue                           # it has them already
        same = [t for t in texts if t[1] == list_text(new)]
        if same:
            same[0][0].append(file)
        else:
            texts.append([[file], list_text(new)])
    for files, text in texts:
        lines += ['- ' + f for f in files] + ['', '```json', text.rstrip('\n'), '```', '']
    lines += ['- %s: it could not be read this time. The same address changes there too.' % f for f in unread] + [''] * bool(unread)
    lines += ['**To say no:** do nothing. This note goes away by itself once the site works at its old address again.', '',
              'What the checker saw:', '', '```', report.rstrip('\n'), '```', '']
    return '\n'.join(lines)


def published_note(report):
    import time
    return ('# A usual site moved: published\n\nThe site checker put the new address on %s (`%s`) by itself on %s. Nothing to '
            'do.\n\n```\n%s```\n' % (CONFIG['name'], CONFIG['list_path'], time.strftime('%Y-%m-%d %H:%M'), report))


def commit_proposal(repo, updated, note, message, again=False):
    """Puts the updated list and the note about it in the repo and pushes; not twice for the same list (again: even so)."""
    where = os.path.join(repo, 'tools', 'sitecheck')
    target = os.path.join(where, 'proposed-kbrowser-sites.json')
    if os.path.exists(target) and open(target).read() == list_text(updated) and not again:
        return 'the same change is already waiting for your OK (tools/sitecheck/LATEST.md)'
    git = lambda *a: subprocess.run(['git', '-C', repo] + list(a), capture_output=True, text=True, timeout=120)
    if git('pull', '-q', '--rebase').returncode != 0:
        git('rebase', '--abort')
        return 'git pull failed; nothing committed'
    with open(target, 'w') as f:
        f.write(list_text(updated))
    with open(os.path.join(where, 'LATEST.md'), 'w') as f:
        f.write(note)
    return commit_report(git, message)


def commit_report(git, message):
    """Commits LATEST.md and the proposed list, and pushes them."""
    git('add', 'tools/sitecheck/proposed-kbrowser-sites.json', 'tools/sitecheck/LATEST.md')
    done = git('commit', '-q', '-m', message)
    if done.returncode != 0:
        return 'git commit failed: ' + done.stderr.strip()[:200]
    for _ in range(3):
        if git('push', '-q', 'origin', 'HEAD').returncode == 0:
            return 'committed and pushed'
    return 'committed, but the push failed (it goes up with the next push)'


def clear_proposal(repo, data, results, report):
    """Takes back a move that LATEST.md still asks about, once it's over: the site works at its usual address again (a bad
    day, not a move), or the published list and its other copies have the new address. Returns what happened, or ''."""
    where = os.path.join(repo, 'tools', 'sitecheck')
    target, latest = os.path.join(where, 'proposed-kbrowser-sites.json'), os.path.join(where, 'LATEST.md')
    try:
        with open(latest) as f:
            if WAITING not in f.read():
                return ''
        with open(target) as f:
            offered = {s['id']: s['address'] for s in json.load(f)['sites']}
    except (OSError, ValueError, KeyError):
        return ''
    left = [r for r in results if r['id'] in offered and offered[r['id']] != r['address']]
    if any(r['state'] != 'ok' for r in left):
        return ''   # still in doubt
    if not left:
        for place in CONFIG.get('also_publish') or []:
            there = read_list(place)
            if place.get('list_url') and (not there or any(s.get('address') != offered.get(s.get('id'), s.get('address'))
                                                           for s in there['sites'])):
                return 'still waiting for your OK: %s has the old address, or could not be read' % place.get('name', 'a list')
    git = lambda *a: subprocess.run(['git', '-C', repo] + list(a), capture_output=True, text=True, timeout=120)
    if git('pull', '-q', '--rebase').returncode != 0:
        git('rebase', '--abort')
        return 'git pull failed; the old proposal stays for now'
    said = ', '.join('%s works at %s again' % (r['name'], r['address']) for r in left) or 'the new address is on the list'
    with open(target, 'w') as f:
        f.write(list_text(data))
    with open(latest, 'w') as f:
        f.write('# Nothing to do\n\nThe last move found is over: %s.\n\n```\n' % said + report + '```\n')
    return 'the old proposal is taken back (%s): %s' % (said, commit_report(git, 'Site checker: nothing to do, %s\n\n%s' % (said, report)))


MOST_MOVES_AT_ONCE = 2


def list_text(data):
    """The list written as the published file is: one line per site."""
    def pair(k, v):
        return '%s: %s' % (json.dumps(k), json.dumps(v))
    lines = []
    for site in data['sites']:
        keys = ['id', 'name', 'address'] + [k for k in site if k not in ('id', 'name', 'address')]
        lines.append('    { ' + ', '.join(pair(k, site[k]) for k in keys if k in site) + ' }')
    head = ''.join('  %s,\n' % pair(k, v) for k, v in data.items() if k != 'sites')
    return '{\n' + head + '  "sites": [\n' + ',\n'.join(lines) + '\n  ]\n}\n'


def plain_https(address):
    u = urllib.parse.urlsplit(address or '')
    return (u.scheme == 'https' and not u.username and not u.password and not u.query and not u.fragment and not u.port
            and re.fullmatch(r'(?:[a-z0-9-]+\.)+[a-z]{2,}', u.hostname or '') is not None)


def safe_change(old, new):
    """Only addresses changed, on at most MOST_MOVES_AT_ONCE sites. (True, '') or (False, why not)."""
    if old.get('version') != 1 or new.get('version') != 1:
        return False, 'the list is not version 1'
    a, b = old.get('sites', []), new.get('sites', [])
    if [x.get('id') for x in a] != [y.get('id') for y in b]:
        return False, 'the sites themselves would change'
    moves = 0
    for x, y in zip(a, b):
        if any(x.get(k) != y.get(k) for k in set(x) | set(y) if k not in ('address', 'also')):
            return False, '%s: more than its address would change' % x.get('name')
        if x.get('address') != y.get('address'):
            moves += 1
            if not plain_https(y.get('address')):
                return False, '%s: the new address %r is not a plain https address' % (x.get('name'), y.get('address'))
        if any(not plain_https(z) for z in y.get('also', [])):
            return False, '%s: an "also" address is not a plain https address' % x.get('name')
    if moves == 0:
        return False, 'nothing would change'
    if moves > MOST_MOVES_AT_ONCE:
        return False, '%d sites moving at once: too many to trust, it needs a look' % moves
    return True, ''


def confirmed_moves(results, memory):
    """The moves found on this check and the one before (the same new address): {id: new address}."""
    out = {}
    for r in results:
        m = memory.setdefault(r['id'], {})
        if r['state'] == 'moved' and r['new']:
            m['seen'] = m.get('seen', 0) + 1 if m.get('moving') == r['new'] else 1
            m['moving'] = r['new']
            if m['seen'] >= 2:
                out[r['id']] = r['new']
        else:
            m.pop('moving', None)
            m.pop('seen', None)
    return out


def follow_moves(there, checked, new_data):
    """Another copy of the list (`there`) with the same moves: a site whose address there is still the old one takes
    the new address (and "also") from new_data. Sites, names and the rest stay as they are there."""
    changes = {o.get('id'): (o, n) for o, n in zip(checked.get('sites', []), new_data.get('sites', []))
               if o.get('address') != n.get('address')}
    moved = copy.deepcopy(there)
    for s in moved.get('sites', []):
        c = changes.get(s.get('id'))
        if c and s.get('address') == c[0].get('address'):
            s['address'] = c[1]['address']
            if c[1].get('also'):
                s['also'] = list(c[1]['also'])
            else:
                s.pop('also', None)
    return moved


def publish(checked, new_data, summary, workdir, dry_run=False, target=None):
    """Puts the new list where the TVs read it (see the top). Returns (published?, what happened).
    target: one of sitecheck.json's "also_publish" places (another copy of the list, e.g. a public repo's), which
    takes the same moves for the sites it shares with the checked list; default the list that was checked."""
    follow = target is not None
    target = target or CONFIG
    where, path = target.get('name', 'the list'), target.get('list_path', 'sites.json')
    if not target.get('repo_read') or not target.get('repo_push'):
        return False, 'not published: no repo to publish to (repo_read and repo_push in tools/sitecheck/sitecheck.json)'
    ok, why = safe_change(checked, new_data)
    if not ok:
        return False, 'not published: ' + why
    text = list_text(new_data)
    if json.loads(text) != new_data:
        return False, "not published: the list didn't write out right"
    clone = os.path.join(workdir, 'published-' + re.sub(r'[^a-z0-9]+', '-', where.lower()).strip('-') if follow
                         else 'published-list')
    git = lambda *a: subprocess.run(['git', '-C', clone] + list(a), capture_output=True, text=True, timeout=180)
    if not os.path.isdir(os.path.join(clone, '.git')):
        made = subprocess.run(['git', 'clone', '-q', '--depth', '1', target['repo_read'], clone],
                              capture_output=True, text=True, timeout=300)
        if made.returncode != 0:
            return False, 'not published: could not copy %s (%s)' % (where, made.stderr.strip()[:200])
    git('remote', 'set-url', 'origin', target['repo_read'])
    git('remote', 'set-url', '--push', 'origin', target['repo_push'])
    git('config', 'user.name', 'KTV site checker')
    email = target.get('email') or subprocess.run(['git', 'config', 'user.email'], capture_output=True, text=True,
                                                  cwd=os.path.dirname(os.path.abspath(__file__))).stdout.strip()
    if email:
        git('config', 'user.email', email)
    if git('fetch', '-q', '--depth', '1', 'origin', 'main').returncode != 0 or git('reset', '-q', '--hard', 'origin/main').returncode != 0:
        return False, 'not published: could not read %s' % where
    target = os.path.join(clone, path)
    try:
        there = json.load(open(target))
    except (OSError, ValueError):
        return False, 'not published: %s in %s could not be read' % (path, where)
    if follow:
        moved = follow_moves(there, checked, new_data)
        ok, why = safe_change(there, moved)
        if not ok:
            return False, 'not published to %s: %s' % (where, why)
        text = list_text(moved)
        if json.loads(text) != moved:
            return False, "not published to %s: the list didn't write out right" % where
    elif there != checked:
        return False, 'not published: the list in %s changed since it was checked (the next check sees it)' % where
    if dry_run:
        return False, 'dry run, nothing pushed. It would publish:\n' + text
    with open(target, 'w') as f:
        f.write(text)
    git('add', path)
    done = git('commit', '-q', '-m', 'KTV sites: ' + summary + '\n\nFound by the KTV site checker '
               '(tools/sitecheck), on two checks in a row.')
    if done.returncode != 0:
        return False, 'not published: git commit failed (%s)' % done.stderr.strip()[:200]
    pushed = git('push', '-q', 'origin', 'HEAD:main')
    if pushed.returncode != 0:
        git('reset', '-q', '--hard', 'origin/main')
        err = pushed.stderr.strip()
        hint = (' (has the deploy key been added to %s with write access?)' % where
                if 'denied' in err.lower() or 'publickey' in err.lower() else '')
        return False, 'not published: GitHub refused the push%s: %s' % (hint, err[:200])
    return True, 'published to %s (%s): the TVs pick it up the next time they read the list' % (where, path)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('--list', help='a list file to check (default: the published one, else this repo\'s own copy)')
    ap.add_argument('--write', action='store_true', help='with --list: update that file with the moves found')
    ap.add_argument('--json', action='store_true', help='print the results as JSON')
    ap.add_argument('--state', default=os.path.expanduser('~/.local/state/kbrowser-sitecheck'),
                    help='where what was learned is kept between runs')
    ap.add_argument('--out', help='a folder for report.txt, history.log and (for a sure move) kbrowser-sites.json')
    ap.add_argument('--commit', action='store_true', help='ask a person about moves seen twice in a row (LATEST.md, pushed to this repo)')
    ap.add_argument('--publish', action='store_true', help='put moves seen twice in a row straight into the list the TVs read')
    ap.add_argument('--dry-run', action='store_true', help='with --publish: say what would be published, push nothing')
    args = ap.parse_args()
    data, source = load_list(args.list)
    os.makedirs(args.state, exist_ok=True)
    state_file = os.path.join(args.state, 'state.json')
    try:
        memory = json.load(open(state_file))
    except (OSError, ValueError):
        memory = {}
    memory = {s['id']: memory.get(s['id'], {}) for s in data['sites']}      # (a site taken off the list is forgotten)
    results = [check(s, memory[s['id']]) for s in data['sites']]
    sure = confirmed_moves(results, memory)
    with open(state_file, 'w') as f:
        json.dump(memory, f, indent=1)
    report = report_text(results, source)
    print(json.dumps(results, indent=2) if args.json else report, end='')
    moved = [r for r in results if r['state'] == 'moved']
    ready = [r for r in moved if sure.get(r['id']) == r['new']]          # found on two checks in a row

    def with_moves(which):
        new = copy.deepcopy(data)
        return new if which and apply(new['sites'], which) else None

    updated = with_moves(ready)
    if args.out:
        os.makedirs(args.out, exist_ok=True)
        open(os.path.join(args.out, 'report.txt'), 'w').write(report)
        with open(os.path.join(args.out, 'history.log'), 'a') as f:
            f.write(report.splitlines()[0] + '  ' + ', '.join('%s %s' % (r['id'], r['state']) for r in results) + '\n')
        offered = os.path.join(args.out, 'kbrowser-sites.json')
        if updated:
            open(offered, 'w').write(list_text(updated))
        elif not moved and os.path.exists(offered):
            os.remove(offered)      # from an earlier move: not to be uploaded any more
    if moved and args.write and args.list:
        open(args.list, 'w').write(list_text(with_moves(moved)))
        print('Updated %s: upload it to %s (%s).' % (os.path.relpath(args.list), CONFIG['name'], CONFIG['list_path']))
    published = False
    summary = ', '.join('%s moved to %s' % (r['name'], r['new']) for r in ready)
    if moved and args.publish:
        if source != FROM_PUBLISHED:
            print('Publish: not published: the published list could not be read this time')
        elif not updated:
            print('Publish: not yet: a move is published once it has been found on two checks in a row')
        else:
            published, what = publish(data, updated, summary, args.out or args.state, args.dry_run)
            print('Publish: ' + what)
            for place in CONFIG.get('also_publish') or []:
                done, said = publish(data, updated, summary, args.out or args.state, args.dry_run, place)
                print('Publish (%s): %s' % (place.get('name', 'another list'), said))
                if done and args.out:
                    with open(os.path.join(args.out, 'history.log'), 'a') as f:
                        f.write('  published to %s: %s\n' % (place.get('name'), summary))
            if published and args.out:
                with open(os.path.join(args.out, 'history.log'), 'a') as f:
                    f.write('  published: ' + summary + '\n')
    if args.commit and not args.dry_run and source == FROM_PUBLISHED:
        repo = os.path.abspath(os.path.join(HERE, '..', '..'))
        if published:
            said = commit_proposal(repo, updated, published_note(report), 'Site checker: %s (published to %s)\n\n%s' % (
                summary, CONFIG['name'], report), again=True)
        elif updated:
            said = commit_proposal(repo, updated, ask_note(data, updated, ready, report),
                                   'Site checker: waiting for your OK, %s\n\n%s' % (summary, report))
        elif moved:
            said = 'not yet: you are asked about a move once it has been found on two checks in a row'
        else:
            said = clear_proposal(repo, data, results, report)
        if said:
            print('Repo: ' + said)
    if moved:
        return 1
    return 2 if any(r['state'] in ('maybe', 'down', 'trouble') for r in results) else 0


if __name__ == '__main__':
    sys.exit(main())
