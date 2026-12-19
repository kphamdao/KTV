// Signed in or out? Called as (function)(command).
//   'state'  -> JSON {signedIn, signedOut, href}: href is the page's sign-in link, if it has one
//   'open'   -> presses the page's own "Sign in" button (one that opens a sign-in box) -> JSON {opened}
//   'submit' -> presses the button of the visible sign-in form -> JSON {submitted}
// "Signed in" means a sign-out / log-out button or link exists (menus count, even closed).
(function (command) {
  var IN = /\b(sign|log)\s?-?in\b/i, OUT = /\b(sign|log)\s?-?(out|off)\b/i;
  var OTHER = /sign\s?-?up|register|create|passkey|with (google|apple|facebook|microsoft|x|twitter)/i;
  var words = function (e) { return String(e.innerText || e.textContent || e.value || e.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim(); };
  var shown = function (e) { var r = e.getBoundingClientRect(), s = getComputedStyle(e); return r.width > 4 && r.height > 4 && s.visibility !== 'hidden' && s.display !== 'none'; };

  if (command === 'submit') {
    var p = [].filter.call(document.querySelectorAll('input[type=password]'), shown)[0];
    if (!p) return JSON.stringify({ submitted: false });
    var room = p.form || document;
    // Never press with empty boxes: many sites then just say "please fill in" and send nothing.
    var name = [].filter.call(room.querySelectorAll('input[type=email],input[type=text],input:not([type])'), shown)[0];
    if (!p.value || (name && !name.value)) return JSON.stringify({ submitted: false, empty: true });
    var b = [].filter.call(room.querySelectorAll('button,input[type=submit],[role=button]'), function (x) {
      var t = words(x);
      return shown(x) && !x.disabled && !OTHER.test(t) && (x.type === 'submit' || IN.test(t));
    })[0];
    if (b) b.click();
    else if (p.form && p.form.requestSubmit) p.form.requestSubmit();
    else if (p.form) p.form.submit();
    else return JSON.stringify({ submitted: false });
    return JSON.stringify({ submitted: true });
  }

  if (command === 'open') {
    // A sign-in form already showing? Then pressing again could close it (many are toggles).
    if ([].some.call(document.querySelectorAll('input[type=password]'), shown)) return JSON.stringify({ opened: true });
    // Not the button inside a sign-in form (that one sends the form): the one that opens it.
    var opener = [].filter.call(document.querySelectorAll('a,button,[role=button],[data-href],[data-toggle],[data-target]'), function (e) {
      var t = words(e), f = e.closest('form');
      return t.length <= 30 && IN.test(t) && !OTHER.test(t) && !(f && f.querySelector('input[type=password]'));
    })[0];
    if (!opener) return JSON.stringify({ opened: false });
    opener.click();
    return JSON.stringify({ opened: true });
  }

  var signedIn = false, hasIn = false, href = '';
  document.querySelectorAll('a,button,input[type=submit],input[type=button],[role=button],[data-href]').forEach(function (e) {
    var t = words(e), h = e.getAttribute('href') || e.getAttribute('data-href') || '';
    if (t.length > 30) return;
    if (OUT.test(t) || /(log|sign)-?(out|off)\b/i.test(h)) { signedIn = true; return; }
    if (!IN.test(t) || OTHER.test(t)) return;
    hasIn = true;
    if (!href && e.tagName === 'A' && h && !/^(#|javascript:)/i.test(h)) {
      try { var u = new URL(h, location.href); if (/^https?:$/.test(u.protocol) && u.hostname === location.hostname) href = u.href; } catch (x) { /* not an address */ }
    }
  });
  return JSON.stringify({ signedIn: signedIn, signedOut: hasIn && !signedIn, href: href });
})
