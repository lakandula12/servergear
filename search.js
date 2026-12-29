/* Wiki search, for GitHub Pages and the Android app (which reads the pages from files, so no fetch: the index is a
   script, search-index.js, loaded the first time the search opens). split_pages.py writes the index: one entry per
   heading (h1-h4) and table row, [page, n, title, place, text], n counting those elements in page order, so a result
   opens page.html#s=n and this script scrolls to that element and lights it up. Typing "/" opens it; Esc closes it.
   In the one-page artifact (art_pages.py) the index comes inline, WIKI_ONEPAGE is set and results stay on the page. */
(function () {
  var IDX = null, box, input, list, status, opened = false, timer = 0;
  var SEL = 'h1,h2,h3,h4,tr';

  function norm(s) { return (s || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/['’]/g, ''); }

  function load(done) {
    if (IDX) return done();
    if (window.WIKI_SEARCH) { prep(); return done(); }
    var s = document.createElement('script');
    s.src = 'search-index.js';
    s.onload = function () { prep(); done(); };
    s.onerror = function () { status.textContent = 'The search could not load. Try again in a moment.'; };
    document.head.appendChild(s);
  }

  function prep() {
    var d = window.WIKI_SEARCH;
    IDX = d.entries.map(function (e) {
      return { page: e[0], n: e[1], title: e[2], place: e[3], text: e[4], nt: norm(e[2]), nx: norm(e[2] + ' ' + e[3] + ' ' + e[4]) };
    });
    IDX.pages = d.pages;
  }

  function esc(s) { return s.replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }

  function mark(s, words) {
    var out = esc(s);
    words.forEach(function (w) {
      if (w.length < 2) return;
      var re = new RegExp('(' + w.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + ')', 'ig');
      out = out.replace(re, '<mark>$1</mark>');
    });
    return out;
  }

  function snippet(text, words) {
    var nt = norm(text), at = -1;
    for (var i = 0; i < words.length && at < 0; i++) at = nt.indexOf(words[i]);
    if (at < 0) return text.slice(0, 140) + (text.length > 140 ? '…' : '');
    var a = Math.max(0, at - 50), b = Math.min(text.length, at + 110);
    return (a > 0 ? '…' : '') + text.slice(a, b) + (b < text.length ? '…' : '');
  }

  function run() {
    var q = norm(input.value.trim());
    list.innerHTML = '';
    if (!q) { status.textContent = 'Type an item, mob, set, ability or command.'; return; }
    var words = q.split(/\s+/).filter(Boolean), hits = [];
    for (var i = 0; i < IDX.length; i++) {
      var e = IDX[i], ok = true;
      for (var j = 0; j < words.length; j++) if (e.nx.indexOf(words[j]) < 0) { ok = false; break; }
      if (!ok) continue;
      var sc = 0;
      if (e.nt === q) sc += 100;
      else if (e.nt.indexOf(q) === 0) sc += 60;
      else if (e.nt.indexOf(q) >= 0) sc += 40;
      for (j = 0; j < words.length; j++) if (e.nt.indexOf(words[j]) >= 0) sc += 10;
      sc -= Math.min(10, e.title.length / 10);
      hits.push([sc, i]);
    }
    hits.sort(function (a, b) { return b[0] - a[0] || a[1] - b[1]; });
    status.textContent = hits.length ? (hits.length > 60 ? 'Top 60 of ' + hits.length + ' results' : hits.length + (hits.length === 1 ? ' result' : ' results'))
                                     : 'Nothing found for “' + input.value.trim() + '”.';
    var html = '';
    hits.slice(0, 60).forEach(function (h) {
      var e = IDX[h[1]];
      html += '<li><a href="' + (window.WIKI_ONEPAGE ? '' : e.page + '.html') + '#s=' + e.n + '"><b>' + mark(e.title, words) + '</b>'
            + '<span class="srwhere">' + esc(IDX.pages[e.page] || e.page) + (e.place && e.place !== e.title ? ' · ' + esc(e.place) : '') + '</span>'
            + (e.text ? '<span class="srtext">' + mark(snippet(e.text, words), words) + '</span>' : '') + '</a></li>';
    });
    list.innerHTML = html;
  }

  function build() {
    box = document.createElement('div');
    box.className = 'srbox'; box.hidden = true;
    box.setAttribute('role', 'dialog'); box.setAttribute('aria-modal', 'true'); box.setAttribute('aria-label', 'Search the wiki');
    box.innerHTML = '<div class="srbar"><input type="search" placeholder="Search the wiki" aria-label="Search the wiki" autocomplete="off" enterkeyhint="search">'
                  + '<button type="button" class="srclose" aria-label="Close the search">✕</button></div>'
                  + '<p class="srstatus" role="status" aria-live="polite"></p><ul class="srlist"></ul>';
    document.body.appendChild(box);
    input = box.querySelector('input'); list = box.querySelector('ul'); status = box.querySelector('.srstatus');
    input.addEventListener('input', function () { clearTimeout(timer); timer = setTimeout(function () { load(run); }, 120); });
    input.addEventListener('keydown', function (ev) {
      if (ev.key === 'Enter') { var a = list.querySelector('a'); if (a) a.click(); }
    });
    box.querySelector('.srclose').addEventListener('click', close);
    list.addEventListener('click', function (ev) {
      var a = ev.target.closest('a'); if (!a) return;
      var here = location.pathname.split('/').pop() || 'index.html', to = a.getAttribute('href').split('#');
      close();
      if (to[0] === here || to[0] === '') { ev.preventDefault(); history.replaceState(null, '', '#' + to[1]); jump(); }
    });
  }

  function open() {
    if (!box) build();
    box.hidden = false; opened = true;
    document.documentElement.classList.add('sropen');
    status.textContent = 'Type an item, mob, set, ability or command.';
    input.focus(); input.select();
    load(function () { if (input.value.trim()) run(); });
  }

  function close() {
    if (!opened) return false;
    box.hidden = true; opened = false;
    document.documentElement.classList.remove('sropen');
    return true;
  }
  window.wikiSearchClose = close;   // the app's back button closes the search first

  /* #s=n: the n-th heading or table row of this page */
  function jump() {
    var m = /^#s=(\d+)$/.exec(location.hash);
    if (!m) return;
    var el = document.querySelectorAll(SEL)[+m[1]];
    if (!el) return;
    var card = el.closest('article, .card, li, tr') || el;
    if (window.wikiRevealPart) window.wikiRevealPart(card);   // a section split into tabs: open the right tab
    if (window.wikiReveal) window.wikiReveal(card);   // the one-page wiki: show the page it is on first
    var details = card.closest('details');
    if (details) details.open = true;
    // instant: the page scrolls smoothly, which would crawl across a long page; again once pictures above it have loaded
    var go = function () { card.scrollIntoView({ block: 'center', behavior: 'instant' }); };
    go(); setTimeout(go, 500); setTimeout(go, 1500);
    card.classList.remove('srhit'); void card.offsetWidth; card.classList.add('srhit');
  }

  document.addEventListener('DOMContentLoaded', function () {
    var nav = document.querySelector('nav[aria-label="Sections"]');
    if (nav) {
      var b = document.createElement('button');
      b.type = 'button'; b.className = 'srbtn'; b.setAttribute('aria-label', 'Search the wiki');
      b.innerHTML = '<svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true"><circle cx="10.5" cy="10.5" r="6.5" fill="none" stroke="currentColor" stroke-width="2.4"/><path d="M15.5 15.5 21 21" stroke="currentColor" stroke-width="2.6" stroke-linecap="round"/></svg><span>Search</span>';
      b.addEventListener('click', open);
      nav.classList.add('srnav');   // beside the scrolling menu, never on top of it
      nav.insertBefore(b, nav.firstChild);
    }
    jump();
  });
  window.addEventListener('hashchange', jump);
  document.addEventListener('keydown', function (ev) {
    if (ev.key === 'Escape' && opened) { close(); return; }
    var t = ev.target.tagName;
    if (ev.key === '/' && !opened && t !== 'INPUT' && t !== 'TEXTAREA') { ev.preventDefault(); open(); }
  });
})();
