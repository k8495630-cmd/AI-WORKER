/*
 * AI Worker – form auto-fill (v2)
 * Saved "Meri jankari" se khaali khaane bharta hai. Kabhi submit nahi karta,
 * OTP / CAPTCHA / password ko kabhi nahi chhoota.
 * window.__aiwFill(rules) -> JSON string {filled:[...], empty:[...], filledCount, emptyCount}
 */
window.__aiwFill = function (rules) {
  var SKIP_TYPES = ['hidden', 'password', 'submit', 'button', 'checkbox', 'file', 'image', 'reset', 'range', 'color', 'search'];
  var SENSITIVE = /otp|one time|captcha|password|passwd|pass word|cvv|security code|verification code|verify code|security answer|mpin|ओटीपी|कैप्चा|पासवर्ड|सत्यापन कोड/;

  function norm(s) {
    return String(s || '')
      .replace(/([a-z])([A-Z])/g, '$1 $2')
      .replace(/[_\-\.\[\]:*()#"']+/g, ' ')
      .toLowerCase()
      .replace(/\s+/g, ' ')
      .trim();
  }
  function esc(s) { return s.replace(/[.*+?^${}()|[\]\\\/]/g, '\\$&'); }
  function compile(kw) {
    var whole = kw.charAt(0) === '=';
    var k = norm(whole ? kw.slice(1) : kw);
    if (!k) return null;
    if (whole) {
      var re = new RegExp('(^|[^a-z0-9\\u0900-\\u097F])' + esc(k) + '(?=$|[^a-z0-9\\u0900-\\u097F])');
      return function (t) { return re.test(t); };
    }
    return function (t) { return t.indexOf(k) >= 0; };
  }
  function compileList(list) {
    var fns = [];
    list.forEach(function (k) { var f = compile(k); if (f) fns.push(f); });
    return function (t) { for (var i = 0; i < fns.length; i++) if (fns[i](t)) return true; return false; };
  }

  // Kram: specific pehle, phir address, aakhir mein general naam.
  var ordered = rules.filter(function (r) { return r.key !== 'fullName' && r.key !== 'address'; })
    .concat(rules.filter(function (r) { return r.key === 'address'; }))
    .concat(rules.filter(function (r) { return r.key === 'fullName'; }));
  ordered.forEach(function (r) {
    r.hit = compileList(r.kw);
    r.miss = r.avoid ? compileList(r.avoid.split('|')) : function () { return false; };
  });

  function textOf(node) { return node ? (node.innerText || node.textContent || '') : ''; }

  function ownText(el, doc) {
    var t = [el.name, el.id, el.placeholder, el.getAttribute('aria-label'), el.title,
      el.getAttribute('autocomplete'), el.getAttribute('data-label'), el.getAttribute('formcontrolname'),
      el.getAttribute('ng-model'), el.getAttribute('v-model')];
    if (el.id) {
      try {
        var l = doc.querySelector('label[for="' + el.id.replace(/"/g, '\\"') + '"]');
        if (l) t.push(textOf(l));
      } catch (e) {}
    }
    var pl = el.closest && el.closest('label'); if (pl) t.push(textOf(pl));
    var lb = el.getAttribute('aria-labelledby');
    if (lb) lb.split(/\s+/).forEach(function (id) { var n = doc.getElementById(id); if (n) t.push(textOf(n)); });
    return norm(t.filter(Boolean).join(' '));
  }

  function nearText(el) {
    var t = [];
    var prev = el.previousElementSibling;
    if (prev && textOf(prev).length < 80) t.push(textOf(prev));
    var td = el.closest && el.closest('td,th');
    if (td) {
      var ptd = td.previousElementSibling;
      if (ptd && textOf(ptd).length < 100) t.push(textOf(ptd));
    }
    var p = el.parentElement;
    for (var depth = 0; p && depth < 3; depth++, p = p.parentElement) {
      var pt = textOf(p);
      var inputs = p.querySelectorAll ? p.querySelectorAll('input,select,textarea').length : 1;
      if (pt && pt.length < 100 && inputs <= 1) { t.push(pt); break; }
    }
    return norm(t.join(' '));
  }

  function visible(el) {
    if (el.type === 'hidden') return false;
    var st = el.ownerDocument.defaultView.getComputedStyle(el);
    if (st && (st.display === 'none' || st.visibility === 'hidden')) return false;
    if (el.getClientRects && el.getClientRects().length === 0 && el.offsetParent === null) {
      // jsdom/kuch pages: rects nahi milte; style se hi maan lo
      return !(st && st.display === 'none');
    }
    return true;
  }

  function isEmpty(el) {
    if (el.tagName === 'SELECT') {
      if (el.selectedIndex < 0) return true;
      var o = el.options[el.selectedIndex];
      var v = (o.value || '').trim();
      var tx = norm(o.text);
      return v === '' || v === '0' || v === '-1' || /select|chun|choose|चुन|--/.test(tx) && el.selectedIndex === 0;
    }
    return !el.value || el.value.trim() === '';
  }

  function fire(el) {
    ['focus', 'input', 'change', 'keyup', 'blur'].forEach(function (n) {
      var ev;
      try { ev = new Event(n, { bubbles: true }); } catch (e) { ev = el.ownerDocument.createEvent('Event'); ev.initEvent(n, true, true); }
      el.dispatchEvent(ev);
    });
  }

  function setNative(el, v) {
    var win = el.ownerDocument.defaultView;
    var proto = el.tagName === 'TEXTAREA' ? win.HTMLTextAreaElement.prototype
      : el.tagName === 'SELECT' ? win.HTMLSelectElement.prototype : win.HTMLInputElement.prototype;
    var d = Object.getOwnPropertyDescriptor(proto, 'value');
    if (d && d.set) d.set.call(el, v); else el.value = v;
    fire(el);
  }

  function genderClass(s) {
    s = norm(s);
    if (/female|mahila|stri|महिला|स्त्री|औरत|^f$|^w$|woman/.test(s)) return 'F';
    if (/^m$|male|purush|पुरुष|आदमी|^man$/.test(s)) return 'M';
    if (/other|transgender|third|anya|अन्य|ट्रांसजेंडर|^t$/.test(s)) return 'O';
    return '';
  }

  function digits(s) { return String(s).replace(/\D/g, ''); }

  function prepValue(r, el) {
    var v = String(r.value).trim();
    var type = (el.type || '').toLowerCase();
    var ph = norm(el.placeholder);
    if (r.key === 'mobile') { v = digits(v); if (v.length > 10) v = v.slice(-10); }
    if (r.key === 'aadhaar' || r.key === 'pincode' || r.key === 'bankAccount') {
      var dg = digits(v); if (dg.length >= 6) v = dg;
    }
    if (r.key === 'ifsc') v = v.toUpperCase().replace(/\s/g, '');
    if (r.key === 'dob') {
      var m = v.match(/^(\d{1,2})[\/\-. ](\d{1,2})[\/\-. ](\d{4})$/);
      if (m) {
        var dd = ('0' + m[1]).slice(-2), mm = ('0' + m[2]).slice(-2), yy = m[3];
        if (type === 'date' || /yyyy mm dd/.test(ph)) v = yy + '-' + mm + '-' + dd;
        else if (/dd mm yyyy/.test(ph) && /-/.test(el.placeholder || '')) v = dd + '-' + mm + '-' + yy;
        else v = dd + '/' + mm + '/' + yy;
      }
    }
    var ml = el.maxLength;
    if (ml && ml > 0 && v.length > ml) v = v.slice(0, ml);
    return v;
  }

  function pickOption(sel, r) {
    var opts = Array.prototype.slice.call(sel.options).filter(function (o) {
      var v = (o.value || '').trim();
      return !o.disabled && v !== '' && v !== '0' && v !== '-1';
    });
    if (r.key === 'gender') {
      var gc = genderClass(r.value);
      return opts.find(function (o) { return gc && (genderClass(o.text) === gc || genderClass(o.value) === gc); });
    }
    var val = norm(r.value);
    if (!val) return null;
    return opts.find(function (o) { return norm(o.text) === val; })
      || opts.find(function (o) { return norm(o.value) === val; })
      || opts.find(function (o) { return norm(o.text).indexOf(val) === 0; })
      || (val.length >= 3 ? opts.find(function (o) { return norm(o.text).indexOf(val) >= 0; }) : null)
      || opts.find(function (o) { var t = norm(o.text); return t.length >= 3 && val.indexOf(t) >= 0; });
  }

  function findRule(own, near) {
    // 1) Specific jankari (pita, zila, mobile...) pehle apne label mein, phir aas-paas ke text mein.
    var texts = [own, near], i, ti, r;
    for (ti = 0; ti < texts.length; ti++) {
      if (!texts[ti]) continue;
      for (i = 0; i < ordered.length; i++) {
        r = ordered[i];
        if (r.key === 'fullName') continue;
        if (r.hit(texts[ti]) && !r.miss(texts[ti])) return r;
      }
    }
    // 2) General "naam" sirf tab, jab label mein pita/bank/gaon jaisa kuch na ho.
    var all = own + ' ' + near;
    for (i = 0; i < ordered.length; i++) {
      r = ordered[i];
      if (r.key !== 'fullName') continue;
      if ((r.hit(own) || r.hit(near)) && !r.miss(all)) return r;
    }
    return null;
  }

  function displayName(el, own, near) {
    var doc = el.ownerDocument;
    var lab = '';
    if (el.id) { try { var l = doc.querySelector('label[for="' + el.id + '"]'); if (l) lab = textOf(l); } catch (e) {} }
    lab = lab || el.getAttribute('aria-label') || el.placeholder || near || el.name || el.id || own || 'field';
    return String(lab).replace(/\s+/g, ' ').replace(/\*/g, '').trim().slice(0, 40);
  }

  function mark(el, ok) {
    try {
      el.style.outline = ok ? '2px solid #2e7d32' : '3px solid #e65100';
      el.style.outlineOffset = '1px';
      el.style.backgroundColor = ok ? '#e8f5e9' : '#fff3e0';
    } catch (e) {}
  }

  var docs = [document];
  try {
    Array.prototype.forEach.call(document.querySelectorAll('iframe,frame'), function (f) {
      try { if (f.contentDocument) docs.push(f.contentDocument); } catch (e) {}
    });
  } catch (e) {}

  var filled = [], empty = [], seenRadio = {};

  docs.forEach(function (doc) {
    var els = doc.querySelectorAll('input, textarea, select');
    Array.prototype.forEach.call(els, function (el) {
      var type = (el.type || '').toLowerCase();
      if (el.disabled || el.readOnly) return;
      if (type === 'radio') return;
      if (SKIP_TYPES.indexOf(type) >= 0) return;
      if (!visible(el)) return;
      var own = ownText(el, doc), near = nearText(el);
      if (SENSITIVE.test(own) || SENSITIVE.test(near)) return; // OTP/CAPTCHA/password: kabhi nahi
      if (!isEmpty(el)) return; // pehle se bhara hai: chhod do
      var r = findRule(own, near);
      var done = false;
      if (r) {
        if (el.tagName === 'SELECT') {
          var opt = pickOption(el, r);
          if (opt) { setNative(el, opt.value); done = true; }
        } else {
          var v = prepValue(r, el);
          if (v) { setNative(el, v); done = !isEmpty(el); }
        }
      }
      if (done) { mark(el, true); filled.push(r.label); }
      else { mark(el, false); empty.push(displayName(el, own, near)); }
    });

    // Gender radio buttons (Male/Female)
    var gRule = ordered.find(function (r) { return r.key === 'gender'; });
    Array.prototype.forEach.call(doc.querySelectorAll('input[type=radio]'), function (rb) {
      var name = rb.name || rb.id;
      if (!name || seenRadio[name] || rb.disabled || !visible(rb)) return;
      seenRadio[name] = true;
      var group = Array.prototype.filter.call(doc.querySelectorAll('input[type=radio]'), function (x) { return (x.name || x.id) === name; });
      var fs = rb.closest && rb.closest('fieldset');
      var gText = norm(name + ' ' + (fs ? textOf(fs.querySelector('legend')) : '') + ' ' + nearText(rb.parentElement || rb));
      var options = group.map(function (x) { return { el: x, t: ownText(x, doc) + ' ' + norm(x.value) + ' ' + norm(x.nextSibling ? x.nextSibling.textContent : '') }; });
      var classes = {};
      options.forEach(function (o) { o.t.split(' ').forEach(function (w) { var c = genderClass(w); if (c) classes[c] = true; }); });
      var looksGender = /gender|sex|लिंग|(^| )ling( |$)/.test(gText) || (classes.M && classes.F);
      if (!looksGender) return;
      if (group.some(function (x) { return x.checked; })) return;
      var gc = gRule ? genderClass(gRule.value) : '';
      var hit = gc && options.find(function (o) {
        var words = o.t.split(' ');
        for (var i = 0; i < words.length; i++) if (genderClass(words[i]) === gc) return true;
        return false;
      });
      if (hit) {
        hit.el.click();
        if (!hit.el.checked) { hit.el.checked = true; fire(hit.el); }
        mark(hit.el, true); filled.push(gRule.label);
      } else {
        group.forEach(function (x) { mark(x, false); });
        empty.push('Gender / लिंग');
      }
    });
  });

  return JSON.stringify({ filled: filled, empty: empty.slice(0, 20), filledCount: filled.length, emptyCount: empty.length });
};
