// Finds sign-in boxes. Called as (function)(command, host, user, pass).
//   'look'  -> JSON {form, userOnly, user, pass}   (pass is only what was typed in this page)
//   'fill'  -> fills empty boxes, only on https and only on the expected site
(function (command, host, user, pass) {
  var shown = function (e) { var r = e.getBoundingClientRect(), s = getComputedStyle(e); return r.width > 20 && r.height > 8 && s.visibility !== 'hidden' && s.display !== 'none' && +s.opacity > 0.05 && !e.disabled && !e.readOnly; };
  function all(root, out) {                       // also looks inside web components
    root.querySelectorAll('input').forEach(function (i) { out.push(i); });
    root.querySelectorAll('*').forEach(function (e) { if (e.shadowRoot) all(e.shadowRoot, out); });
    return out;
  }
  var inputs = all(document, []).filter(shown);
  var passes = inputs.filter(function (i) { return i.type === 'password' && !/one-time|otp/.test(i.autocomplete) && i.maxLength !== 1; });
  var isUser = function (i) {
    if (!/^(text|email|tel|)$/.test(i.type)) return false;
    var t = (i.name + ' ' + i.id + ' ' + i.autocomplete + ' ' + i.placeholder + ' ' + (i.getAttribute('aria-label') || '')).toLowerCase();
    return !/search|coupon|promo|zip|postal|newsletter|subscribe|captcha/.test(t) && (i.type === 'email' || /user|login|email|e-mail|account|phone|member|\bid\b/.test(t));
  };
  var p = passes[0] || null, u = null;
  // A second password box in the same form means "create account" or "change password".
  var mine = passes.filter(function (x) { return x.form === p.form; });
  var fresh = !!p && (mine.length > 1 || /new-password/.test(p.autocomplete));
  if (p) {
    var before = inputs.slice(0, inputs.indexOf(p)).filter(function (i) { return /^(text|email|tel|)$/.test(i.type); });
    if (p.form) { var same = before.filter(function (i) { return i.form === p.form; }); if (same.length) before = same; }
    u = before.filter(isUser).pop() || before.pop() || null;
  } else if (/log-?in|sign-?in|auth|account|session/i.test(location.pathname + location.hostname)) {
    u = inputs.filter(function (i) { return isUser(i) && (/username/.test(i.autocomplete) || (i.form && i.form.method === 'post') || i.type === 'email'); })[0] || null;
  }

  function put(i, value) {
    var set = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
    set.call(i, value);                           // works with React and friends
    i.dispatchEvent(new Event('input', { bubbles: true }));
    i.dispatchEvent(new Event('change', { bubbles: true }));
  }
  var filled = false;
  if (command === 'fill' && location.protocol === 'https:' && location.hostname === host && !fresh) {
    if (u && !u.value && user) { put(u, user); filled = true; }
    if (p && !p.value && pass && (!u || u.value === user)) { put(p, pass); filled = true; }
  }
  return JSON.stringify({
    https: location.protocol === 'https:', host: location.hostname,
    form: !!p && !fresh, userOnly: !p && !!u, filled: filled,
    user: command === 'look' && u ? u.value : '',
    pass: command === 'look' && p ? (fresh ? mine[mine.length - 1].value : p.value) : ''
  });
})
