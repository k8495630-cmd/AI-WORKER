/*
 * AI Worker v3 – browser automation bridge.
 * window.__aiw.snapshot() -> page ke dikhne wale interactive elements ko number (id) deta hai.
 * click/type/select/scroll id se. Password ki value kabhi nahi padhta, password/OTP mein kabhi nahi likhta.
 * Har function JSON string lautata hai.
 */
(function () {
  if (window.__aiw && window.__aiw.v === 3) return;
  var MAX_EL = 70;
  var SENS = /otp|one.?time|captcha|password|passwd|passcode|\bpin\b(?!\s*-?\s*code)|mpin|cvv|cvc|security code|verification code|card number|ओटीपी|कैप्चा|पासवर्ड/i;
  var map = {};

  function txt(s, n) {
    s = String(s == null ? '' : s).replace(/\s+/g, ' ').trim();
    return s.length > n ? s.slice(0, n) + '…' : s;
  }
  function visible(el) {
    var r = el.getBoundingClientRect();
    if (r.width < 2 || r.height < 2) return false;
    var st = window.getComputedStyle(el);
    if (st.visibility === 'hidden' || st.display === 'none' || parseFloat(st.opacity) === 0) return false;
    return true;
  }
  function labelFor(el) {
    var l = '';
    try {
      if (el.id) {
        var lab = document.querySelector('label[for="' + (window.CSS && CSS.escape ? CSS.escape(el.id) : el.id) + '"]');
        if (lab) l = lab.innerText;
      }
    } catch (e) {}
    if (!l) { var p = el.closest && el.closest('label'); if (p && p !== el) l = p.innerText; }
    if (!l) l = el.getAttribute('aria-label') || '';
    if (!l) {
      var lb = el.getAttribute('aria-labelledby');
      if (lb) { var e2 = document.getElementById(lb.split(' ')[0]); if (e2) l = e2.innerText; }
    }
    if (!l) l = el.getAttribute('title') || '';
    return txt(l, 60);
  }
  function typeOf(el) { return (el.getAttribute('type') || '').toLowerCase(); }
  function roleOf(el) {
    var r = el.getAttribute('role'); if (r) return r;
    var t = el.tagName.toLowerCase(), ty = typeOf(el);
    if (t === 'a') return 'link';
    if (t === 'button' || t === 'summary') return 'button';
    if (t === 'select') return 'combobox';
    if (t === 'textarea') return 'textbox';
    if (t === 'input') {
      if (ty === 'submit' || ty === 'button' || ty === 'reset' || ty === 'image') return 'button';
      if (ty === 'checkbox') return 'checkbox';
      if (ty === 'radio') return 'radio';
      if (ty === 'search') return 'searchbox';
      return 'textbox';
    }
    if (el.isContentEditable) return 'textbox';
    return 'button';
  }
  function isSubmit(el) {
    var t = el.tagName.toLowerCase(), ty = typeOf(el);
    if (t === 'input' && (ty === 'submit' || ty === 'image')) return true;
    if (t === 'button' && el.form && (ty === '' || ty === 'submit')) return true;
    return false;
  }
  function isSensitive(el) {
    var ty = typeOf(el);
    if (ty === 'password') return true;
    if ((el.getAttribute('autocomplete') || '').indexOf('one-time-code') >= 0) return true;
    if ((el.getAttribute('autocomplete') || '').indexOf('cc-') === 0) return true;
    var s = [el.name, el.id, el.getAttribute('placeholder'), el.getAttribute('aria-label'), labelFor(el)].join(' ');
    var t = el.tagName.toLowerCase();
    if (t !== 'input' && t !== 'textarea' && !el.isContentEditable) return false;
    return SENS.test(s);
  }
  function find(id) {
    var el = map[id];
    if (!el || !document.contains(el)) el = document.querySelector('[data-aiw-id="' + id + '"]');
    return el;
  }
  function out(o) { return JSON.stringify(o); }

  function snapshot() {
    var sel = 'a[href],button,input,select,textarea,summary,[role=button],[role=link],[role=checkbox],[role=radio],' +
      '[role=tab],[role=menuitem],[role=option],[role=switch],[role=combobox],[role=searchbox],[role=textbox],' +
      '[onclick],[contenteditable=true],[contenteditable=""]';
    var all = document.querySelectorAll(sel);
    var vh = window.innerHeight || document.documentElement.clientHeight;
    var inV = [], outV = [];
    var old = document.querySelectorAll('[data-aiw-id]');
    for (var k = 0; k < old.length; k++) old[k].removeAttribute('data-aiw-id');
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (el.disabled) continue;
      if (el.tagName === 'INPUT' && typeOf(el) === 'hidden') continue;
      if (!visible(el)) continue;
      var r = el.getBoundingClientRect();
      (r.bottom > 0 && r.top < vh ? inV : outV).push(el);
    }
    var list = inV.concat(outV).slice(0, MAX_EL);
    map = {};
    var els = [];
    for (var j = 0; j < list.length; j++) {
      var e = list[j], id = j + 1;
      map[id] = e;
      e.setAttribute('data-aiw-id', String(id));
      var tag = e.tagName.toLowerCase(), ty = typeOf(e), role = roleOf(e);
      var rr = e.getBoundingClientRect();
      var sens = isSensitive(e);
      var text = '';
      if (tag === 'input' && (ty === 'submit' || ty === 'button' || ty === 'reset')) text = e.value;
      else if (tag !== 'input' && tag !== 'select' && tag !== 'textarea') text = e.innerText || e.textContent || '';
      if (!text && tag === 'input' && ty === 'image') text = e.getAttribute('alt') || '';
      if (!text) { var img = e.querySelector && e.querySelector('img[alt]'); if (img) text = img.getAttribute('alt'); }
      var o = {
        id: id, tag: tag, role: role, type: ty, text: txt(text, 80), label: labelFor(e),
        placeholder: txt(e.getAttribute('placeholder') || '', 50), name: txt(e.getAttribute('name') || '', 40),
        submit: isSubmit(e), inForm: !!(e.form || (e.closest && e.closest('form'))), sensitive: sens,
        inViewport: rr.bottom > 0 && rr.top < vh
      };
      if (tag === 'a') o.href = txt(e.getAttribute('href') || '', 120);
      if ((tag === 'input' || tag === 'textarea') && !sens && ty !== 'password' && ty !== 'submit' && ty !== 'button') o.value = txt(e.value, 40);
      if (ty === 'checkbox' || ty === 'radio') o.checked = !!e.checked;
      if (tag === 'select') {
        var opts = [];
        for (var q = 0; q < e.options.length && q < 20; q++) opts.push(txt(e.options[q].text, 30));
        o.options = opts;
        if (e.selectedIndex >= 0 && e.options[e.selectedIndex]) o.value = txt(e.options[e.selectedIndex].text, 40);
      }
      els.push(o);
    }
    var body = document.body ? (document.body.innerText || '') : '';
    return out({
      url: location.href, title: document.title, text: txt(body, 4000), elements: els,
      scrollY: Math.round(window.scrollY || 0),
      scrollHeight: Math.round(document.documentElement.scrollHeight || 0),
      viewportHeight: Math.round(vh || 0)
    });
  }

  function click(id) {
    var el = find(id);
    if (!el) return out({ ok: false, msg: 'Element #' + id + ' nahi mila (page badal gaya hoga)' });
    try { el.scrollIntoView({ block: 'center' }); } catch (e) {}
    try { if (el.focus) el.focus(); } catch (e) {}
    if (el.tagName === 'A' && el.getAttribute('target') === '_blank') el.setAttribute('target', '_self');
    var r = el.getBoundingClientRect();
    var opts = { bubbles: true, cancelable: true, view: window, clientX: r.left + r.width / 2, clientY: r.top + r.height / 2 };
    try {
      el.dispatchEvent(new MouseEvent('mousedown', opts));
      el.dispatchEvent(new MouseEvent('mouseup', opts));
    } catch (e) {}
    el.click();
    return out({ ok: true, msg: 'Click kiya: ' + txt(el.innerText || el.value || el.getAttribute('aria-label') || el.tagName, 60) });
  }

  function setVal(el, v) {
    var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    var desc = Object.getOwnPropertyDescriptor(proto, 'value');
    if (desc && desc.set) desc.set.call(el, v); else el.value = v;
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }

  function type(id, text, submit) {
    var el = find(id);
    if (!el) return out({ ok: false, msg: 'Element #' + id + ' nahi mila' });
    if (isSensitive(el)) return out({ ok: false, msg: 'Ye password/OTP/CAPTCHA khaana hai, isme AI nahi likhta' });
    try { el.scrollIntoView({ block: 'center' }); } catch (e) {}
    if (el.focus) el.focus();
    if (el.isContentEditable) {
      try { document.execCommand('selectAll', false, null); document.execCommand('insertText', false, text); }
      catch (e) { el.textContent = text; }
      el.dispatchEvent(new Event('input', { bubbles: true }));
    } else if (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA') {
      setVal(el, text);
    } else {
      return out({ ok: false, msg: 'Is element mein likha nahi ja sakta' });
    }
    if (submit) {
      var kd = { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true };
      var ev = new KeyboardEvent('keydown', kd);
      var notCancelled = el.dispatchEvent(ev);
      el.dispatchEvent(new KeyboardEvent('keypress', kd));
      el.dispatchEvent(new KeyboardEvent('keyup', kd));
      var f = el.form || (el.closest && el.closest('form'));
      if (f && notCancelled) {
        try { if (f.requestSubmit) f.requestSubmit(); else f.submit(); } catch (e) { try { f.submit(); } catch (e2) {} }
      }
    }
    return out({ ok: true, msg: 'Likha: ' + txt(text, 40) + (submit ? ' + Enter' : '') });
  }

  function select(id, value) {
    var el = find(id);
    if (!el) return out({ ok: false, msg: 'Element #' + id + ' nahi mila' });
    if (el.tagName !== 'SELECT') { el.click(); return out({ ok: true, msg: 'Dropdown khola, ab option par click karein' }); }
    var v = String(value).toLowerCase().trim(), best = -1;
    for (var i = 0; i < el.options.length; i++) {
      var t = el.options[i].text.toLowerCase().trim(), ov = String(el.options[i].value).toLowerCase();
      if (t === v || ov === v) { best = i; break; }
      if (best < 0 && (t.indexOf(v) >= 0 || (v && v.indexOf(t) >= 0 && t.length > 1))) best = i;
    }
    if (best < 0) return out({ ok: false, msg: 'Option "' + value + '" nahi mila' });
    el.selectedIndex = best;
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
    return out({ ok: true, msg: 'Chuna: ' + el.options[best].text });
  }

  function scroll(dir) {
    var vh = window.innerHeight || 600;
    if (dir === 'top') window.scrollTo(0, 0);
    else if (dir === 'bottom') window.scrollTo(0, document.documentElement.scrollHeight);
    else window.scrollBy(0, dir === 'up' ? -vh * 0.8 : vh * 0.8);
    return out({ ok: true, msg: 'Scroll: ' + dir + ' (y=' + Math.round(window.scrollY) + ')' });
  }

  function extract() {
    var res = { title: document.title, url: location.href, headings: [], tables: [], prices: [], lists: [] };
    var hs = document.querySelectorAll('h1,h2,h3');
    for (var i = 0; i < hs.length && res.headings.length < 15; i++) { var h = txt(hs[i].innerText, 100); if (h) res.headings.push(h); }
    var ts = document.querySelectorAll('table');
    for (var t = 0; t < ts.length && res.tables.length < 5; t++) {
      if (!visible(ts[t])) continue;
      var rows = [], trs = ts[t].querySelectorAll('tr');
      for (var r = 0; r < trs.length && rows.length < 25; r++) {
        var cells = [], cs = trs[r].querySelectorAll('th,td');
        for (var c = 0; c < cs.length && c < 10; c++) cells.push(txt(cs[c].innerText, 40));
        if (cells.join('').length) rows.push(cells);
      }
      if (rows.length) res.tables.push(rows);
    }
    var body = document.body ? document.body.innerText : '';
    var re = /(₹|rs\.?|inr|\$|usd|€)\s?\d[\d,]*(\.\d+)?/gi, m, seen = {};
    while ((m = re.exec(body)) && res.prices.length < 30) {
      var ctx = txt(body.slice(Math.max(0, m.index - 60), m.index + m[0].length + 10), 90);
      if (!seen[ctx]) { seen[ctx] = 1; res.prices.push(ctx); }
    }
    var lis = document.querySelectorAll('main li, article li, [role=main] li');
    for (var l = 0; l < lis.length && res.lists.length < 20; l++) { var li = txt(lis[l].innerText, 100); if (li) res.lists.push(li); }
    return out({ ok: true, msg: 'Data nikala: ' + res.tables.length + ' table, ' + res.prices.length + ' price', data: JSON.stringify(res) });
  }

  // DOM badalne ki khabar app ko (page "stable" hua ya nahi samajhne ke liye)
  try {
    var timer = null;
    new MutationObserver(function () {
      if (timer) return;
      timer = setTimeout(function () { timer = null; try { AiwBridge.domChanged(); } catch (e) {} }, 150);
    }).observe(document.documentElement, { childList: true, subtree: true, attributes: false });
  } catch (e) {}

  window.__aiw = { v: 3, snapshot: snapshot, click: click, type: type, select: select, scroll: scroll, extract: extract };
})();
