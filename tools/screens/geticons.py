import os, re, sys, io, urllib.request, urllib.parse
from PIL import Image
UA = 'Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/157.0.0.0 Mobile Safari/537.36'
def get(u):
    r = urllib.request.urlopen(urllib.request.Request(u, headers={'User-Agent': UA}), timeout=15)
    return r.geturl(), r.read()
for host, page in [('crackstreams.sc','https://crackstreams.sc/'),('flixtor.to','https://flixtor.to/'),('kisskh.co','https://kisskh.co/'),('ppv.st','https://ppv.st/'),('mybuffstreams.plus','https://mybuffstreams.plus/'),('www.miruro.tv','https://www.miruro.tv/')]:
    cands = []
    try:
        base, html = get(page); html = html.decode('utf8','replace')
        for tag in re.findall(r'<link\b[^>]*>', html, re.I):
            rel = (re.search(r'rel\s*=\s*["\']?([^"\'>]*)', tag, re.I) or [None,''])[1].lower()
            href = (re.search(r'href\s*=\s*["\']?([^"\'\s>]*)', tag, re.I) or [None,''])[1]
            if 'icon' in rel and href and not href.startswith('data:') and '.svg' not in href:
                cands.append((0 if 'apple' in rel else 1, urllib.parse.urljoin(base, href)))
    except Exception as e: print(host, 'page', e); base = page
    cands = [u for _, u in sorted(cands)] + [urllib.parse.urljoin(base, '/apple-touch-icon.png'), urllib.parse.urljoin(base, '/favicon.ico')]
    best = None
    for u in cands:
        try:
            _, data = get(u); im = Image.open(io.BytesIO(data)); im.load()
            if best is None or im.size[0] > best.size[0]: best = im.convert('RGBA')
            if best.size[0] >= 120: break
        except Exception: pass
    if best:
        best.thumbnail((192,192)); best.save(os.path.join(sys.argv[1], '%s.png' % host)); print(host, best.size)
    else: print(host, 'none')
