'use strict';

/* ======================= basics ======================= */
const $ = (id) => document.getElementById(id);
const audio = $('audio');
const SVGNS = 'http://www.w3.org/2000/svg';

/** localStorage that never throws (private windows, blocked storage, full quota). */
const store = {
  get(key, fallback) {
    try { const v = localStorage.getItem(key); return v == null ? fallback : JSON.parse(v); }
    catch { return fallback; }
  },
  set(key, value) { try { localStorage.setItem(key, JSON.stringify(value)); } catch {} },
  del(key) { try { localStorage.removeItem(key); } catch {} }
};

function h(tag, props, ...kids) {
  const e = document.createElement(tag);
  if (props) {
    for (const [k, v] of Object.entries(props)) {
      if (v == null || v === false) continue;
      if (k === 'class') e.className = v;
      else if (k === 'text') e.textContent = v;
      else if (k === 'dataset') Object.assign(e.dataset, v);
      else if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
      else e.setAttribute(k, v === true ? '' : v);
    }
  }
  for (const kid of kids.flat()) {
    if (kid == null || kid === false) continue;
    e.append(kid.nodeType ? kid : String(kid));
  }
  return e;
}

function icon(name, cls = 'i') {
  const s = document.createElementNS(SVGNS, 'svg');
  s.setAttribute('class', cls);
  s.setAttribute('aria-hidden', 'true');
  const u = document.createElementNS(SVGNS, 'use');
  u.setAttribute('href', '#i-' + name);
  s.appendChild(u);
  return s;
}

function iconBtn(name, label, onclick, cls = 'icon-btn sm') {
  return h('button', {
    class: cls, title: label, 'aria-label': label,
    onclick: (e) => { e.stopPropagation(); onclick(e); }
  }, icon(name));
}

function fmt(sec) {
  if (!sec || sec <= 0 || !isFinite(sec)) return '';
  sec = Math.floor(sec);
  const hh = Math.floor(sec / 3600), m = Math.floor((sec % 3600) / 60), s = sec % 60;
  return hh > 0 ? `${hh}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}` : `${m}:${String(s).padStart(2, '0')}`;
}

function fmtLong(sec) {
  const m = Math.round(sec / 60);
  if (m < 60) return `${m} min`;
  return `${Math.floor(m / 60)} hr ${m % 60} min`;
}

function fmtBytes(n) {
  if (n == null || isNaN(n)) return '';
  const u = ['B', 'KB', 'MB', 'GB'];
  let i = 0;
  while (n >= 1024 && i < u.length - 1) { n /= 1024; i++; }
  return (i === 0 ? n : n.toFixed(n < 10 ? 1 : 0)) + ' ' + u[i];
}

const artistOf = (t) => (t.uploader || '').replace(/ - Topic$/, '');

const YT_IMG = /^https:\/\/i\.ytimg\.com\/vi(?:_webp)?\/([^/]+)\//;
const SIZED = /=(?:w\d+-h\d+|s\d+)[^/]*$/;
/** Picks a thumbnail size to match where it is shown. */
function art(t, size = 'md') {
  const u = (t && t.thumbUrl) || '';
  const m = u.match(YT_IMG);
  if (m) return `https://i.ytimg.com/vi/${m[1]}/${size === 'sm' ? 'mqdefault' : 'hqdefault'}.jpg`;
  if (u.includes('googleusercontent.com') && SIZED.test(u)) {
    const px = size === 'sm' ? 120 : size === 'lg' ? 544 : 300;
    return u.replace(SIZED, `=w${px}-h${px}-l90-rj`);
  }
  if (!u && t && t.videoId && /^[\w-]{11}$/.test(t.videoId)) return `https://i.ytimg.com/vi/${t.videoId}/hqdefault.jpg`;
  return u || '/icon-192.png';
}

async function api(path, opts) {
  const r = await fetch(path, opts);
  if (!r.ok) {
    const text = (await r.text().catch(() => '')).trim();
    throw new Error(text && text.length < 300 ? text : `Request failed (${r.status})`);
  }
  return r.json();
}

function toast(msg, { error = false, ms = 3200 } = {}) {
  const t = h('div', { class: 'toast' + (error ? ' err' : '') }, error ? icon('alert') : null, msg);
  $('toasts').appendChild(t);
  setTimeout(() => { t.classList.add('out'); setTimeout(() => t.remove(), 300); }, ms);
}

function setRangeFill(input) {
  const pct = ((input.value - input.min) / (input.max - input.min)) * 100;
  input.style.setProperty('--fill', pct + '%');
}

/* ======================= config / theme ======================= */
let config = { clientId: '', ffmpeg: false, ytdlp: false, desktop: false, version: '' };
const THEME_KEY = 'muzice_theme';

function initialTheme() {
  try {
    const raw = localStorage.getItem(THEME_KEY);
    if (raw === 'light' || raw === 'dark') return raw;
  } catch {}
  return matchMedia('(prefers-color-scheme: light)').matches ? 'light' : 'dark';
}

function setTheme(t, persist) {
  document.documentElement.dataset.theme = t;
  $('theme-icon').setAttribute('href', t === 'dark' ? '#i-sun' : '#i-moon');
  document.querySelector('meta[name="theme-color"]').content = t === 'dark' ? '#09090b' : '#f5f6f3';
  if (persist) { try { localStorage.setItem(THEME_KEY, t); } catch {} }
}
setTheme(initialTheme(), false);
$('theme-toggle').onclick = () =>
  setTheme(document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark', true);

/* ======================= account / history ======================= */
const ACCOUNT_KEY = 'muzice_account';
let account = store.get(ACCOUNT_KEY, null);
const historyKey = () => 'muzice_history_' + (account ? account.sub : 'guest');
const getHistory = () => store.get(historyKey(), []).filter((t) => t && t.url);

function recordHistory(track) {
  const slim = {
    videoId: track.videoId, url: track.url, title: track.title,
    uploader: track.uploader, durationSec: track.durationSec || 0, thumbUrl: track.thumbUrl || ''
  };
  store.set(historyKey(), [slim, ...getHistory().filter((t) => t.videoId !== track.videoId)].slice(0, 200));
}

const SAVED_KEY = 'muzice_saved_playlists';
const getSaved = () => store.get(SAVED_KEY, []);
const isSaved = (url) => getSaved().some((p) => p.url === url);
function toggleSaved(pl) {
  const list = getSaved();
  if (list.some((p) => p.url === pl.url)) {
    store.set(SAVED_KEY, list.filter((p) => p.url !== pl.url));
    toast('Removed from your library');
    return false;
  }
  store.set(SAVED_KEY, [pl, ...list].slice(0, 100));
  toast('Saved to your library');
  return true;
}

function decodeJwt(token) {
  try {
    const payload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    return JSON.parse(decodeURIComponent(atob(payload).split('').map((c) =>
      '%' + ('00' + c.charCodeAt(0).toString(16)).slice(-2)).join('')));
  } catch { return null; }
}

function renderAuth() {
  const area = $('auth-area');
  area.replaceChildren();
  if (account) {
    area.appendChild(h('div', { class: 'account', title: account.email },
      account.picture ? h('img', { src: account.picture, alt: '', referrerpolicy: 'no-referrer' }) : null,
      h('button', {
        text: 'Sign out', onclick: () => {
          account = null;
          store.del(ACCOUNT_KEY);
          if (window.google?.accounts?.id) google.accounts.id.disableAutoSelect();
          renderAuth();
          render();
        }
      })));
  } else if (config.clientId && window.google?.accounts?.id) {
    const btn = h('div');
    area.appendChild(btn);
    google.accounts.id.renderButton(btn, { theme: 'filled_black', size: 'medium', shape: 'pill', type: 'icon' });
  }
}

function initAuth() {
  if (!config.clientId) { renderAuth(); return; }
  const s = h('script', { src: 'https://accounts.google.com/gsi/client', async: true });
  s.onload = () => {
    google.accounts.id.initialize({
      client_id: config.clientId,
      callback: (resp) => {
        const p = decodeJwt(resp.credential);
        if (!p) return;
        account = { sub: p.sub, name: p.name || '', email: p.email || '', picture: p.picture || '' };
        store.set(ACCOUNT_KEY, account);
        renderAuth();
        render();
        toast(`Welcome, ${account.name || account.email}`);
      }
    });
    renderAuth();
  };
  document.head.appendChild(s);
}

/* ======================= router ======================= */
let routeToken = 0;
let currentKey = '';
const scrollPos = new Map();

function parseRoute() {
  const raw = location.hash.replace(/^#/, '') || '/';
  const [path, qs] = raw.split('?');
  return { path: path || '/', params: new URLSearchParams(qs || '') };
}

function go(path, params, replace = false) {
  const qs = params ? '?' + new URLSearchParams(params).toString() : '';
  const hash = '#' + path + qs;
  if (location.hash === hash) { render(); return; }
  if (replace) location.replace(hash); else location.hash = hash;
}

function restoreScroll(token) {
  if (token !== routeToken) return;
  window.scrollTo(0, scrollPos.get(currentKey) || 0);
}

function render() {
  if (currentKey) scrollPos.set(currentKey, window.scrollY);
  currentKey = location.hash || '#/';
  const { path, params } = parseRoute();
  const token = ++routeToken;

  const tab = path === '/' ? 'home' : path.slice(1).split('/')[0];
  document.querySelectorAll('.tab').forEach((t) => t.classList.toggle('active', t.dataset.tab === tab));
  if (path === '/search') $('search-input').value = params.get('q') || '';
  else if (path !== '/playlist') $('search-input').value = '';
  hideSuggestions();
  syncSearchClear();

  const view = $('view');
  view.replaceChildren();
  view.style.animation = 'none';
  void view.offsetWidth;
  view.style.animation = '';

  if (path === '/search') renderSearch(view, params, token);
  else if (path === '/playlist') renderPlaylist(view, params, token);
  else if (path === '/library') renderLibrary(view, params, token);
  else if (path === '/import') renderImport(view, params, token);
  else renderHome(view, token);
  restoreScroll(token);
}
window.addEventListener('hashchange', render);

/* ======================= shared renderers ======================= */
const eqBars = () => h('span', { class: 'eq' }, h('i'), h('i'), h('i'));

function trackRow(t, i, list) {
  const row = h('div', {
    class: 'row', tabindex: '0', role: 'button', dataset: { video: t.videoId },
    onclick: () => playList(list, i),
    onkeydown: (e) => { if (e.key === 'Enter') playList(list, i); },
    onpointerenter: () => warm(t)
  },
    h('div', { class: 'idx' }, h('span', { class: 'n', text: i + 1 }), icon('play'), eqBars()),
    h('img', { class: 'thumb', src: art(t, 'sm'), loading: 'lazy', alt: '' }),
    h('div', { class: 'meta' },
      h('div', { class: 'r-title', text: t.title, title: t.title }),
      h('div', { class: 'r-sub', text: artistOf(t) })),
    h('div', { class: 'r-actions' },
      iconBtn('queue-add', 'Add to queue', () => addToQueue(t)),
      iconBtn('download', 'Download', () => openDownload({ tracks: [t] }))),
    h('div', { class: 'dur', text: fmt(t.durationSec) }));
  return row;
}

function trackList(list) {
  return h('div', { class: 'tracklist' }, list.map((t, i) => trackRow(t, i, list)));
}

function trackCard(t, i, list) {
  const sub = [artistOf(t), fmt(t.durationSec)].filter(Boolean).join(' · ');
  return h('div', {
    class: 'card', dataset: { video: t.videoId }, tabindex: '0', role: 'button',
    onclick: () => playList(list, i),
    onkeydown: (e) => { if (e.key === 'Enter') playList(list, i); },
    onpointerenter: () => warm(t)
  },
    h('div', { class: 'art' },
      h('img', { src: art(t, 'md'), loading: 'lazy', alt: '' }),
      h('span', { class: 'play-fab' }, icon('play'))),
    h('div', { class: 'c-actions' },
      iconBtn('queue-add', 'Add to queue', () => addToQueue(t), 'icon-btn'),
      iconBtn('download', 'Download', () => openDownload({ tracks: [t] }), 'icon-btn')),
    h('div', { class: 'c-title', text: t.title, title: t.title }),
    h('div', { class: 'c-sub ellipsis', text: sub }));
}

function playlistCard(pl) {
  const count = pl.trackCount > 0 ? `${pl.trackCount} tracks` : (pl.count > 0 ? `${pl.count} tracks` : '');
  const params = { url: pl.url, title: pl.name || pl.title || '', thumb: pl.thumbUrl || pl.thumb || '' };
  return h('a', { class: 'card', href: '#/playlist?' + new URLSearchParams(params) },
    h('div', { class: 'art' }, h('img', { src: art({ thumbUrl: params.thumb }, 'md'), loading: 'lazy', alt: '' })),
    h('div', { class: 'c-title', text: params.title, title: params.title }),
    h('div', { class: 'c-sub ellipsis', text: [pl.uploader, count].filter(Boolean).join(' · ') }));
}

function skeletonCards(n) {
  return h('div', { class: 'grid' }, Array.from({ length: n }, () =>
    h('div', { class: 'sk-card' }, h('div', { class: 'sk sk-art' }), h('div', { class: 'sk sk-line' }), h('div', { class: 'sk sk-line short' }))));
}

function skeletonRows(n) {
  return h('div', {}, Array.from({ length: n }, () =>
    h('div', { class: 'sk-row' }, h('span'), h('div', { class: 'sk sk-thumb' }),
      h('div', {}, h('div', { class: 'sk sk-line', style: 'margin-top:0;width:45%' }), h('div', { class: 'sk sk-line short', style: 'width:25%' })))));
}

function emptyState(iconName, title, text, action) {
  return h('div', { class: 'empty' }, icon(iconName), h('b', { text: title }), text ? h('span', { text }) : null, action || null);
}

function errorNotice(msg, retry) {
  return h('div', { class: 'notice' }, icon('alert'),
    h('div', {}, h('div', { text: msg }),
      retry ? h('button', { class: 'btn sm', style: 'margin-top:10px', onclick: retry }, icon('retry'), 'Try again') : null));
}

function section(title, sub, body, extra) {
  return h('section', { class: 'section' },
    h('div', { class: 'section-head' },
      h('div', {}, h('h2', { text: title }), sub ? h('div', { class: 'sub', text: sub }) : null), extra || null),
    body);
}

function markPlaying() {
  const id = currentTrack?.videoId;
  document.querySelectorAll('[data-video]').forEach((n) => n.classList.toggle('playing', !!id && n.dataset.video === id));
}

/* ======================= views ======================= */
let recommended = null;

function greeting() {
  const hr = new Date().getHours();
  return hr < 5 ? 'Late night listening' : hr < 12 ? 'Good morning' : hr < 18 ? 'Good afternoon' : 'Good evening';
}

async function renderHome(view, token) {
  view.appendChild(h('section', { class: 'hero' },
    h('div', {},
      h('h1', { text: greeting() }),
      h('p', { text: 'Search anything on YouTube Music. Play it right here, or save it as MP3, M4A, OPUS or WAV — with cover art and tags.' })),
    h('img', { class: 'hero-logo', src: '/wordmark.png', alt: '' })));

  const recent = getHistory().slice(0, 14);
  if (recent.length) {
    view.appendChild(section('Recently played', null,
      h('div', { class: 'shelf' }, recent.map((t, i) => trackCard(t, i, recent))),
      h('a', { class: 'btn ghost sm', href: '#/library', text: 'See all' })));
  }
  const saved = getSaved();
  if (saved.length) {
    view.appendChild(section('Your playlists', null, h('div', { class: 'shelf' }, saved.map(playlistCard))));
  }

  const body = h('div', {}, recommended ? null : skeletonCards(12));
  view.appendChild(section('Recommended', 'Popular right now', body));
  const fill = (tracks) => {
    body.replaceChildren(tracks.length
      ? h('div', { class: 'grid' }, tracks.map((t, i) => trackCard(t, i, tracks)))
      : emptyState('note', 'Nothing to recommend right now', 'Try searching for an artist instead.'));
    markPlaying();
  };
  if (recommended) { fill(recommended); return; }
  try {
    const r = await api('/api/trending');
    recommended = r.tracks || [];
    if (token === routeToken) fill(recommended);
  } catch (e) {
    if (token === routeToken) body.replaceChildren(errorNotice('Couldn’t load recommendations: ' + e.message, render));
  }
  markPlaying();
}

const searchCache = new Map();
const FILTERS = [['songs', 'Songs'], ['videos', 'Videos'], ['playlists', 'Playlists']];

async function renderSearch(view, params, token) {
  const q = (params.get('q') || '').trim();
  const f = FILTERS.some(([id]) => id === params.get('f')) ? params.get('f') : 'songs';
  if (!q) { go('/', null, true); return; }

  view.appendChild(h('h1', { class: 'page-title', text: `“${q}”` }));
  view.appendChild(h('div', { class: 'chips', style: 'margin-bottom:22px' },
    FILTERS.map(([id, label]) => h('button', {
      class: 'chip' + (id === f ? ' active' : ''), text: label,
      onclick: () => go('/search', { q, f: id }, true)
    }))));
  const body = h('div', {}, f === 'songs' ? skeletonRows(10) : skeletonCards(12));
  view.appendChild(body);

  const key = f + '|' + q.toLowerCase();
  try {
    let r = searchCache.get(key);
    if (!r) {
      r = await api(`/api/search?q=${encodeURIComponent(q)}&filter=${f}`);
      searchCache.set(key, r);
      if (searchCache.size > 30) searchCache.delete(searchCache.keys().next().value);
    }
    if (token !== routeToken) return;
    if (f === 'playlists') {
      body.replaceChildren(r.playlists.length
        ? h('div', { class: 'grid' }, r.playlists.map(playlistCard))
        : emptyState('search', 'No playlists found', 'Try different words.'));
    } else if (!r.tracks.length) {
      body.replaceChildren(emptyState('search', 'No results', 'Check the spelling or try another search.'));
    } else if (f === 'videos') {
      body.replaceChildren(h('div', { class: 'grid wide' }, r.tracks.map((t, i) => trackCard(t, i, r.tracks))));
    } else {
      body.replaceChildren(trackList(r.tracks));
    }
    markPlaying();
    restoreScroll(token);
  } catch (e) {
    if (token === routeToken) body.replaceChildren(errorNotice('Search failed: ' + e.message, render));
  }
}

const playlistCache = new Map();

async function renderPlaylist(view, params, token) {
  const url = params.get('url') || '';
  const hintTitle = params.get('title') || '';
  const hintThumb = params.get('thumb') || '';
  view.appendChild(h('a', {
    class: 'back-link', href: '#/',
    onclick: (e) => { if (history.length > 1) { e.preventDefault(); history.back(); } }
  }, icon('back'), 'Back'));

  const head = h('div', { class: 'collection-head' },
    h('div', { class: 'cover sk' }),
    h('div', {}, h('div', { class: 'kicker', text: 'Playlist' }), h('h1', { text: hintTitle || 'Loading…' }),
      h('div', { class: 'facts', text: 'Fetching tracks…' })));
  const body = h('div', {}, skeletonRows(8));
  view.append(head, body);

  let pl = playlistCache.get(url);
  try {
    if (!pl) {
      pl = await api('/api/playlist?url=' + encodeURIComponent(url));
      playlistCache.set(url, pl);
    }
  } catch (e) {
    if (token !== routeToken) return;
    head.remove();
    body.replaceChildren(errorNotice('Couldn’t open this playlist: ' + e.message, render));
    return;
  }
  if (token !== routeToken) return;

  const tracks = pl.tracks || [];
  const total = tracks.reduce((s, t) => s + (t.durationSec > 0 ? t.durationSec : 0), 0);
  const cover = hintThumb || (tracks[0] ? art(tracks[0], 'lg') : '/icon-192.png');
  const title = pl.title || hintTitle || 'Playlist';
  const savedEntry = { url, title, name: title, uploader: pl.uploader, thumb: cover, thumbUrl: cover, count: tracks.length };

  head.replaceChildren(
    h('img', { class: 'cover', src: art({ thumbUrl: cover }, 'lg'), alt: '' }),
    h('div', {},
      h('div', { class: 'kicker', text: 'Playlist' }),
      h('h1', { text: title, title }),
      h('div', { class: 'facts', text: [pl.uploader, `${tracks.length} tracks`, total ? fmtLong(total) : ''].filter(Boolean).join(' · ') })));

  const saveBtn = iconBtn('heart', 'Save to library', () => {
    saveBtn.classList.toggle('saved', toggleSaved(savedEntry));
  }, 'icon-btn' + (isSaved(url) ? ' saved' : ''));

  body.replaceChildren(
    h('div', { class: 'action-bar' },
      h('button', { class: 'play-big', title: 'Play', 'aria-label': 'Play', onclick: () => playList(tracks, 0) }, icon('play')),
      h('button', { class: 'btn', onclick: () => playList(shuffled(tracks), 0) }, icon('shuffle'), 'Shuffle'),
      h('button', { class: 'btn', onclick: () => openDownload({ tracks, title, thumb: cover }) }, icon('download'), 'Download'),
      saveBtn),
    tracks.length ? trackList(tracks) : emptyState('note', 'This playlist is empty', null));
  markPlaying();
  restoreScroll(token);
}

function renderImport(view) {
  const input = h('input', {
    class: 'text-input', type: 'url', placeholder: 'https://www.youtube.com/playlist?list=…',
    autocomplete: 'off', spellcheck: 'false'
  });
  const error = h('div', { class: 'import-error' });
  const result = h('div', { style: 'margin-top:18px' });
  const submit = async () => {
    error.textContent = '';
    result.replaceChildren();
    const link = input.value.trim();
    if (!link) { input.focus(); return; }
    if (/[?&]list=/.test(link)) { go('/playlist', { url: link }); return; }
    if (/youtu\.?be|youtube\.com/.test(link)) {
      result.replaceChildren(skeletonRows(1));
      try {
        const r = await api('/api/resolve?url=' + encodeURIComponent(link));
        result.replaceChildren(trackList([r.track]));
        markPlaying();
      } catch (e) {
        result.replaceChildren();
        error.textContent = 'Couldn’t open that link: ' + e.message;
      }
      return;
    }
    error.textContent = 'Paste a YouTube or YouTube Music link — a playlist, or a single song.';
  };
  input.addEventListener('keydown', (e) => { if (e.key === 'Enter') submit(); });

  view.appendChild(h('div', { class: 'import-card' },
    h('h1', { text: 'Import from a link' }),
    h('p', { text: 'Paste a YouTube or YouTube Music playlist to play it or download every track — as one ZIP or as separate files. A single song link works too.' }),
    h('div', { class: 'import-row' }, input, h('button', { class: 'btn primary lg', onclick: submit }, icon('link'), 'Open')),
    error, result,
    h('div', { class: 'steps' },
      h('div', { class: 'step' }, h('b', { text: '1 · Copy the link' }), 'Share → Copy link in YouTube or YouTube Music.'),
      h('div', { class: 'step' }, h('b', { text: '2 · Open it here' }), 'Every track is listed, ready to play.'),
      h('div', { class: 'step' }, h('b', { text: '3 · Download' }), 'Pick a format and quality, then save.'))));
  setTimeout(() => input.focus(), 50);
}

function renderLibrary(view, params) {
  const tab = params.get('tab') === 'playlists' ? 'playlists' : 'history';
  view.appendChild(h('h1', { class: 'page-title', text: 'Library' }));
  view.appendChild(h('div', { class: 'chips lib-tabs' },
    [['history', 'History'], ['playlists', 'Saved playlists']].map(([id, label]) =>
      h('button', { class: 'chip' + (id === tab ? ' active' : ''), text: label, onclick: () => go('/library', { tab: id }, true) }))));

  if (tab === 'playlists') {
    const saved = getSaved();
    view.appendChild(saved.length
      ? h('div', { class: 'grid' }, saved.map(playlistCard))
      : emptyState('heart', 'No saved playlists yet', 'Open any playlist and tap the heart to keep it here.',
        h('a', { class: 'btn', href: '#/import' }, icon('link'), 'Import a playlist')));
    return;
  }
  const list = getHistory();
  if (!list.length) {
    view.appendChild(emptyState('note', 'Nothing played yet', 'Songs you play show up here.',
      h('a', { class: 'btn', href: '#/' }, icon('home'), 'Find something')));
    return;
  }
  view.appendChild(h('div', { class: 'action-bar' },
    h('button', { class: 'play-big', title: 'Play all', 'aria-label': 'Play all', onclick: () => playList(list, 0) }, icon('play')),
    h('button', { class: 'btn', onclick: () => playList(shuffled(list), 0) }, icon('shuffle'), 'Shuffle'),
    h('button', { class: 'btn ghost', onclick: () => { store.set(historyKey(), []); render(); } }, icon('trash'), 'Clear history')));
  view.appendChild(trackList(list));
  markPlaying();
}

/* ======================= search box ======================= */
const searchInput = $('search-input');
let sugTimer = 0;
let sugItems = [];
let sugActive = -1;

function syncSearchClear() {
  $('search-clear').classList.toggle('hidden', !searchInput.value);
}

function hideSuggestions() {
  $('suggestions').classList.add('hidden');
  sugActive = -1;
}

function submitSearch(q) {
  q = (q || '').trim();
  if (!q) return;
  hideSuggestions();
  searchInput.blur();
  if (/youtu\.?be|youtube\.com/.test(q)) {
    if (/[?&]list=/.test(q)) go('/playlist', { url: q });
    else { go('/import'); setTimeout(() => { const i = document.querySelector('.import-card input'); if (i) { i.value = q; i.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' })); } }, 60); }
    return;
  }
  const f = parseRoute().path === '/search' ? (parseRoute().params.get('f') || 'songs') : 'songs';
  go('/search', { q, f });
}

function renderSuggestions(q) {
  const box = $('suggestions');
  box.replaceChildren();
  if (!sugItems.length || document.activeElement !== searchInput) { hideSuggestions(); return; }
  const lower = q.toLowerCase();
  sugItems.forEach((s, i) => {
    const label = s.toLowerCase().startsWith(lower)
      ? [h('b', { text: s.slice(0, q.length) }), s.slice(q.length)]
      : [s];
    box.appendChild(h('button', {
      class: 'sug' + (i === sugActive ? ' active' : ''), role: 'option',
      onmousedown: (e) => e.preventDefault(),
      onclick: () => { searchInput.value = s; submitSearch(s); }
    }, icon('search'), h('span', { class: 'ellipsis' }, label)));
  });
  box.classList.remove('hidden');
}

searchInput.addEventListener('input', () => {
  syncSearchClear();
  const q = searchInput.value.trim();
  clearTimeout(sugTimer);
  if (q.length < 2 || /^https?:/.test(q)) { sugItems = []; hideSuggestions(); return; }
  sugTimer = setTimeout(async () => {
    try {
      const r = await api('/api/suggestions?q=' + encodeURIComponent(q));
      if (searchInput.value.trim() !== q) return;
      sugItems = (r.items || []).slice(0, 8);
      sugActive = -1;
      renderSuggestions(q);
    } catch {}
  }, 180);
});

searchInput.addEventListener('keydown', (e) => {
  const open = !$('suggestions').classList.contains('hidden');
  if (e.key === 'ArrowDown' && open) {
    e.preventDefault();
    sugActive = Math.min(sugItems.length - 1, sugActive + 1);
    renderSuggestions(searchInput.value.trim());
  } else if (e.key === 'ArrowUp' && open) {
    e.preventDefault();
    sugActive = Math.max(-1, sugActive - 1);
    renderSuggestions(searchInput.value.trim());
  } else if (e.key === 'Enter') {
    const pick = open && sugActive >= 0 ? sugItems[sugActive] : searchInput.value;
    searchInput.value = pick;
    submitSearch(pick);
  } else if (e.key === 'Escape') {
    if (open) hideSuggestions(); else searchInput.blur();
  }
});
searchInput.addEventListener('focus', () => { if (sugItems.length && searchInput.value.trim().length >= 2) renderSuggestions(searchInput.value.trim()); });
searchInput.addEventListener('blur', () => setTimeout(hideSuggestions, 120));
$('search-clear').onclick = () => {
  searchInput.value = '';
  sugItems = [];
  syncSearchClear();
  searchInput.focus();
};

/* ======================= player ======================= */
let currentTrack = null;
const player = { queue: [], index: -1, original: null, shuffle: store.get('muzice_shuffle', false), repeat: store.get('muzice_repeat', 'off') };
let loadToken = 0;
let seeking = false;

const streamUrl = (t) => '/api/stream?key=' + encodeURIComponent(t.url);

function shuffled(list) {
  const a = list.slice();
  for (let i = a.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [a[i], a[j]] = [a[j], a[i]];
  }
  return a;
}

function playList(list, start) {
  const tracks = list.filter((t) => t && t.url);
  if (!tracks.length) return;
  const startTrack = list[start];
  player.queue = tracks;
  player.index = Math.max(0, tracks.indexOf(startTrack));
  player.original = null;
  if (player.shuffle) applyShuffle();
  loadCurrent(true);
}

function addToQueue(t) {
  if (!currentTrack) { playList([t], 0); return; }
  player.queue.push(t);
  if (player.original) player.original.push(t);
  renderQueue();
  updateNavButtons();
  toast(`Added to queue: ${t.title}`);
}

/** Shuffles everything after the current track, remembering the original order. */
function applyShuffle() {
  player.original = player.queue.slice();
  const cur = player.queue[player.index];
  const rest = player.queue.filter((_, i) => i !== player.index);
  player.queue = cur ? [cur, ...shuffled(rest)] : shuffled(rest);
  player.index = cur ? 0 : -1;
}

function setShuffle(on) {
  player.shuffle = on;
  store.set('muzice_shuffle', on);
  $('p-shuffle').classList.toggle('on', on);
  if (!player.queue.length) return;
  if (on) applyShuffle();
  else if (player.original) {
    const cur = player.queue[player.index];
    player.queue = player.original;
    player.index = Math.max(0, player.queue.indexOf(cur));
    player.original = null;
  }
  renderQueue();
  updateNavButtons();
}

function setRepeat(mode) {
  player.repeat = mode;
  store.set('muzice_repeat', mode);
  $('p-repeat').classList.toggle('on', mode !== 'off');
  $('p-repeat-icon').setAttribute('href', mode === 'one' ? '#i-repeat-one' : '#i-repeat');
  $('p-repeat').title = mode === 'one' ? 'Repeat one' : mode === 'all' ? 'Repeat all' : 'Repeat';
  updateNavButtons();
}

function updateNavButtons() {
  $('p-next').disabled = !(player.index < player.queue.length - 1 || player.repeat === 'all');
}

function setPlayingUI(playing) {
  $('p-toggle-icon').setAttribute('href', playing ? '#i-pause' : '#i-play');
  $('p-toggle').title = playing ? 'Pause (Space)' : 'Play (Space)';
  document.body.classList.toggle('paused', !playing);
  if ('mediaSession' in navigator) navigator.mediaSession.playbackState = playing ? 'playing' : 'paused';
}

function setLoading(on) { $('p-toggle').classList.toggle('loading', on); }

function loadCurrent(autoplay) {
  const t = player.queue[player.index];
  if (!t) return;
  const token = ++loadToken;
  currentTrack = t;

  $('player').classList.remove('hidden');
  document.body.classList.add('has-player');
  $('p-art').src = art(t, 'lg');
  $('p-title').textContent = t.title;
  $('p-title').title = t.title;
  $('p-artist').textContent = artistOf(t);
  $('p-total').textContent = fmt(t.durationSec) || '0:00';
  $('p-cur').textContent = '0:00';
  $('p-seekbar').value = 0;
  setRangeFill($('p-seekbar'));
  document.title = `${t.title} · Muzice`;
  setMediaSession(t);
  recordHistory(t);
  markPlaying();
  renderQueue();
  updateNavButtons();
  setLoading(true);

  // A dead googlevideo link fails the element; the server drops its cached
  // resolve and fetches a fresh one, so one retry usually recovers the track.
  let retried = false;
  audio.onerror = () => {
    if (token !== loadToken) return;
    if (!retried) {
      retried = true;
      audio.src = streamUrl(t) + '&retry=' + Date.now();
      audio.play().catch(() => {});
      return;
    }
    setLoading(false);
    setPlayingUI(false);
    toast(`Couldn’t play “${t.title}”`, { error: true });
    if (player.index < player.queue.length - 1) setTimeout(() => { if (token === loadToken) next(true); }, 1500);
  };
  audio.src = streamUrl(t);
  if (autoplay) {
    audio.play().catch((err) => {
      if (err && err.name === 'NotAllowedError') { setLoading(false); setPlayingUI(false); }
    });
  }
  const upcoming = player.queue[player.index + 1];
  if (upcoming) setTimeout(() => { if (token === loadToken) warm(upcoming, true); }, 4000);
}

function togglePlay() {
  if (!currentTrack) return;
  if (audio.paused) audio.play().catch(() => {}); else audio.pause();
}

function next(auto = false) {
  if (auto && player.repeat === 'one') { audio.currentTime = 0; audio.play().catch(() => {}); return; }
  if (player.index < player.queue.length - 1) { player.index++; loadCurrent(true); }
  else if (player.repeat === 'all' && player.queue.length) { player.index = 0; loadCurrent(true); }
  else if (auto) { setPlayingUI(false); }
}

function prev() {
  if (audio.currentTime > 3 || player.index <= 0) { audio.currentTime = 0; return; }
  player.index--;
  loadCurrent(true);
}

function setMediaSession(t) {
  if (!('mediaSession' in navigator)) return;
  try {
    navigator.mediaSession.metadata = new MediaMetadata({
      title: t.title, artist: artistOf(t), album: 'Muzice',
      artwork: [{ src: art(t, 'lg'), sizes: '512x512', type: 'image/jpeg' }]
    });
  } catch {}
}

if ('mediaSession' in navigator) {
  const ms = navigator.mediaSession;
  const set = (action, fn) => { try { ms.setActionHandler(action, fn); } catch {} };
  set('play', () => audio.play());
  set('pause', () => audio.pause());
  set('previoustrack', prev);
  set('nexttrack', () => next(false));
  set('seekto', (d) => { audio.currentTime = d.seekTime; });
  set('seekbackward', () => { audio.currentTime = Math.max(0, audio.currentTime - 10); });
  set('seekforward', () => { audio.currentTime = Math.min(audio.duration || 0, audio.currentTime + 10); });
}

audio.addEventListener('play', () => setPlayingUI(true));
audio.addEventListener('playing', () => setLoading(false));
audio.addEventListener('pause', () => setPlayingUI(false));
audio.addEventListener('waiting', () => setLoading(true));
audio.addEventListener('canplay', () => setLoading(false));
audio.addEventListener('ended', () => next(true));
audio.addEventListener('timeupdate', () => {
  const d = audio.duration;
  if (!seeking && d && isFinite(d)) {
    $('p-seekbar').value = Math.round((audio.currentTime / d) * 1000);
    setRangeFill($('p-seekbar'));
    $('p-mini-fill').style.width = (audio.currentTime / d) * 100 + '%';
  }
  if (!seeking) $('p-cur').textContent = fmt(audio.currentTime) || '0:00';
});
audio.addEventListener('durationchange', () => {
  if (audio.duration && isFinite(audio.duration)) {
    $('p-total').textContent = fmt(audio.duration);
    try { navigator.mediaSession?.setPositionState?.({ duration: audio.duration, position: audio.currentTime, playbackRate: 1 }); } catch {}
  }
});

$('p-toggle').onclick = togglePlay;
$('p-next').onclick = () => next(false);
$('p-prev').onclick = prev;
$('p-shuffle').onclick = () => setShuffle(!player.shuffle);
$('p-repeat').onclick = () => setRepeat(player.repeat === 'off' ? 'all' : player.repeat === 'all' ? 'one' : 'off');
$('p-dl').onclick = () => { if (currentTrack) openDownload({ tracks: [currentTrack] }); };
$('p-queue').onclick = () => togglePanel('queue-panel');

const seekbar = $('p-seekbar');
seekbar.addEventListener('input', () => {
  seeking = true;
  setRangeFill(seekbar);
  if (audio.duration) $('p-cur').textContent = fmt((seekbar.value / 1000) * audio.duration) || '0:00';
});
seekbar.addEventListener('change', () => {
  if (audio.duration && isFinite(audio.duration)) audio.currentTime = (seekbar.value / 1000) * audio.duration;
  seeking = false;
});

const volume = $('p-volume');
function applyVolume(v, persist = true) {
  audio.volume = v / 100;
  audio.muted = v === 0;
  volume.value = v;
  setRangeFill(volume);
  $('p-vol-icon').setAttribute('href', v === 0 ? '#i-volume-x' : '#i-volume');
  if (persist && v > 0) store.set('muzice_volume', v);
}
volume.addEventListener('input', () => applyVolume(+volume.value));
$('p-mute').onclick = () => applyVolume(+volume.value === 0 ? store.get('muzice_volume', 80) : 0, false);
applyVolume(store.get('muzice_volume', 100), false);
setShuffle(player.shuffle);
setRepeat(player.repeat);

/* Resolving the stream is the slow part of playback, so start it when the pointer
   lands on a track rather than on click. */
const warmed = new Set();
let warming = 0;
function warm(t, force = false) {
  if (!t || !t.url || warmed.has(t.url) || (!force && warming >= 2)) return;
  warmed.add(t.url);
  warming++;
  fetch('/api/resolve?url=' + encodeURIComponent(t.url)).catch(() => {}).finally(() => { warming--; });
}

/* ======================= queue panel ======================= */
function queueRow(t, i, isCurrent) {
  return h('div', {
    class: 'row' + (isCurrent ? ' playing' : ''), dataset: { video: t.videoId },
    onclick: () => { if (!isCurrent) { player.index = i; loadCurrent(true); } }
  },
    h('img', { class: 'thumb', src: art(t, 'sm'), alt: '' }),
    h('div', { class: 'meta' }, h('div', { class: 'r-title', text: t.title }), h('div', { class: 'r-sub', text: artistOf(t) })),
    h('div', { class: 'r-actions' }, isCurrent ? eqBars() : iconBtn('close', 'Remove from queue', () => {
      player.queue.splice(i, 1);
      if (player.original) player.original = player.original.filter((x) => x !== t);
      renderQueue();
      updateNavButtons();
    })));
}

function renderQueue() {
  const panel = $('queue-panel');
  if (panel.classList.contains('hidden')) return;
  const body = $('queue-body');
  body.replaceChildren();
  const cur = player.queue[player.index];
  if (!cur) { body.appendChild(h('div', { class: 'panel-empty', text: 'Nothing is playing. Pick a song to start a queue.' })); return; }
  body.appendChild(h('div', { class: 'panel-label', text: 'Now playing' }));
  body.appendChild(queueRow(cur, player.index, true));
  const upcoming = player.queue.slice(player.index + 1);
  body.appendChild(h('div', { class: 'panel-label', text: upcoming.length ? `Next up · ${upcoming.length}` : 'Next up' }));
  if (!upcoming.length) body.appendChild(h('div', { class: 'panel-empty', text: player.repeat === 'all' ? 'The queue will start over.' : 'Nothing queued. Use “Add to queue” on any song.' }));
  upcoming.forEach((t, k) => body.appendChild(queueRow(t, player.index + 1 + k, false)));
}

$('queue-clear').onclick = () => {
  player.queue = player.queue.slice(0, player.index + 1);
  player.original = null;
  renderQueue();
  updateNavButtons();
};

/* ======================= panels ======================= */
function togglePanel(id, force) {
  const p = $(id);
  const show = force !== undefined ? force : p.classList.contains('hidden');
  ['queue-panel', 'dl-panel'].forEach((other) => { if (other !== id) $(other).classList.add('hidden'); });
  p.classList.toggle('hidden', !show);
  if (show && id === 'queue-panel') renderQueue();
  if (show && id === 'dl-panel') renderDownloads();
}
document.querySelectorAll('[data-close]').forEach((b) => { b.onclick = () => togglePanel(b.dataset.close, false); });
$('dl-toggle').onclick = () => togglePanel('dl-panel');
document.addEventListener('click', (e) => {
  // Saving a file clicks a hidden link from script; that isn't the user clicking away.
  if (!e.isTrusted || e.target.closest('.panel, #dl-toggle, #p-queue, .modal, .toast')) return;
  ['queue-panel', 'dl-panel'].forEach((id) => $(id).classList.add('hidden'));
});

/* ======================= download dialog ======================= */
const FORMATS = [
  { id: 'mp3', label: 'MP3', ffmpeg: true },
  { id: 'm4a', label: 'M4A', ffmpeg: false },
  { id: 'opus', label: 'OPUS', ffmpeg: false },
  { id: 'wav', label: 'WAV', ffmpeg: true }
];
const QUALITIES = {
  mp3: [['128', '128'], ['192', '192'], ['256', '256'], ['320', '320']],
  m4a: [['', 'Original'], ['128', '128'], ['192', '192'], ['256', '256']],
  opus: [['', 'Original'], ['96', '96'], ['128', '128'], ['160', '160']],
  wav: []
};
const DL_PREFS_KEY = 'muzice_dl_prefs';
const dlPrefs = Object.assign(
  { format: 'mp3', mode: 'zip', q: { mp3: '320', m4a: '', opus: '', wav: '' } },
  store.get(DL_PREFS_KEY, {})
);
let dlRequest = null;

function availableFormats() { return FORMATS.filter((f) => !f.ffmpeg || config.ffmpeg); }
function qualityOptions(format) {
  if (!config.ffmpeg) return format === 'wav' ? [] : [['', 'Original']];
  return QUALITIES[format] || [];
}
function currentQuality() {
  const opts = qualityOptions(dlPrefs.format);
  const q = dlPrefs.q[dlPrefs.format] ?? '';
  return opts.some(([v]) => v === q) ? q : (opts[opts.length - 1] || [''])[0];
}
function formatLabel(format, q) {
  const f = FORMATS.find((x) => x.id === format)?.label || format.toUpperCase();
  return q ? `${f} ${q} kbps` : f;
}

function openDownload(req) {
  dlRequest = req;
  const bulk = req.tracks.length > 1 || !!req.title;
  const first = req.tracks[0];
  $('dl-heading').textContent = bulk ? 'Download playlist' : 'Download';
  $('dl-subject').textContent = bulk
    ? `${req.title || 'Playlist'} · ${req.tracks.length} tracks`
    : `${first.title} · ${artistOf(first)}`;
  $('dl-art').src = req.thumb ? art({ thumbUrl: req.thumb }, 'sm') : art(first, 'sm');
  $('dl-engine').textContent = config.ytdlp ? 'Engine: yt-dlp' : 'Engine: built-in';
  $('dl-mode-field').classList.toggle('hidden', !bulk);
  if (!availableFormats().some((f) => f.id === dlPrefs.format)) dlPrefs.format = 'm4a';
  paintDownloadDialog();
  $('dl-modal').classList.remove('hidden');
  setTimeout(() => $('dl-go').focus(), 30);
}

function paintDownloadDialog() {
  const fmtBox = $('dl-formats');
  fmtBox.replaceChildren(...availableFormats().map((f) => h('button', {
    class: f.id === dlPrefs.format ? 'active' : '', text: f.label,
    onclick: () => { dlPrefs.format = f.id; store.set(DL_PREFS_KEY, dlPrefs); paintDownloadDialog(); }
  })));
  const opts = qualityOptions(dlPrefs.format);
  const q = currentQuality();
  $('dl-q-field').classList.toggle('hidden', opts.length === 0);
  $('dl-quality').replaceChildren(...opts.map(([v, label]) => h('button', {
    class: v === q ? 'active' : '',
    onclick: () => { dlPrefs.q[dlPrefs.format] = v; store.set(DL_PREFS_KEY, dlPrefs); paintDownloadDialog(); }
  }, label, v ? h('small', { text: 'kbps' }) : null)));
  document.querySelectorAll('#dl-mode-field .mode').forEach((m) => {
    m.classList.toggle('active', m.dataset.mode === dlPrefs.mode);
    m.onclick = () => { dlPrefs.mode = m.dataset.mode; store.set(DL_PREFS_KEY, dlPrefs); paintDownloadDialog(); };
  });
  const hints = {
    mp3: 'Plays everywhere. 320 kbps is the best MP3 quality.',
    m4a: q ? 'AAC re-encoded to the chosen bitrate.' : 'The original AAC stream from YouTube — no re-encode, so no quality loss.',
    opus: q ? 'Opus re-encoded to the chosen bitrate.' : 'The original Opus stream — usually the best quality YouTube offers.',
    wav: 'Uncompressed — about 10 MB per minute. Quality is the same as the source.'
  };
  let hint = hints[dlPrefs.format] || '';
  if (!config.ffmpeg) hint = 'FFmpeg isn’t installed, so MP3/WAV and bitrate choices are unavailable. Put ffmpeg.exe in tools/ffmpeg/ to enable them.';
  $('dl-hint').textContent = hint;
}

function closeDownload() { $('dl-modal').classList.add('hidden'); dlRequest = null; }
$('dl-close').onclick = closeDownload;
$('dl-cancel').onclick = closeDownload;
$('dl-modal').addEventListener('click', (e) => { if (e.target === $('dl-modal')) closeDownload(); });
$('dl-go').onclick = () => {
  const req = dlRequest;
  if (!req) return;
  const format = dlPrefs.format;
  const q = currentQuality();
  const bulk = req.tracks.length > 1 || !!req.title;
  closeDownload();
  if (bulk && dlPrefs.mode === 'zip') {
    startZip(req.title || 'Muzice playlist', req.tracks, format, q, req.thumb);
  } else {
    req.tracks.forEach((t) => queueTrack(t, format, q));
    toast(req.tracks.length > 1 ? `Downloading ${req.tracks.length} tracks as ${formatLabel(format, q)}` : `Downloading “${req.tracks[0].title}”`);
  }
};

/* ======================= download manager ======================= */
const DL_STORE = 'muzice_downloads';
const MAX_ACTIVE = 3;
const downloads = [];
let dlActive = 0;
let dlSeq = 0;

function safeName(name, fallback) {
  return (name || '').replace(/[\\/:*?"<>|\u0000-\u001f]/g, '_').trim().slice(0, 120) || fallback;
}

function filenameFrom(resp) {
  const cd = resp.headers.get('Content-Disposition') || '';
  const star = cd.match(/filename\*=UTF-8''([^;]+)/i);
  if (star) { try { return decodeURIComponent(star[1]); } catch {} }
  const plain = cd.match(/filename="?([^";]+)"?/i);
  return plain ? plain[1] : null;
}

async function assertOk(resp) {
  if (resp.ok) return;
  const text = (await resp.text().catch(() => '')).trim();
  throw new Error(text && text.length < 300 ? text : `Server error ${resp.status}`);
}

function enqueue(job) {
  Object.assign(job, { id: ++dlSeq, status: 'pending', received: 0, total: null, size: null, error: null, ctrl: null, at: Date.now() });
  downloads.unshift(job);
  pumpQueue();
  return job;
}

function queueTrack(t, format, q) {
  return enqueue({
    kind: 'track', title: t.title, thumb: art(t, 'sm'),
    meta: [formatLabel(format, q), artistOf(t)].filter(Boolean).join(' · '),
    filename: safeName(t.title, 'track'),
    start: async (signal, job) => {
      const resp = await fetch(`/api/download?url=${encodeURIComponent(t.url)}&format=${format}&q=${q}`, { signal });
      await assertOk(resp);
      job.filename = filenameFrom(resp) || job.filename;
      job.total = parseInt(resp.headers.get('Content-Length') || '', 10) || null;
      const blob = await readBody(resp, job);
      if (!blob.size) throw new Error('The server sent an empty file');
      job.size = blob.size;
      job.blobUrl = URL.createObjectURL(blob);
      saveBlob(job);
      // Keep "Save again" available for a while without holding audio in memory forever.
      setTimeout(() => { if (job.blobUrl) { URL.revokeObjectURL(job.blobUrl); job.blobUrl = null; paintJobs(); } }, 15 * 60_000);
    }
  });
}

/** Big playlist ZIPs go straight to disk: through the File System Access API when the
 *  browser has it (with progress), otherwise as a native browser download. */
async function startZip(title, tracks, format, q, thumb) {
  const filename = safeName(title, 'playlist') + '.zip';
  const body = JSON.stringify({ title, format, q, tracks });
  const meta = `ZIP · ${tracks.length} tracks · ${formatLabel(format, q)}`;
  if (window.showSaveFilePicker) {
    let handle;
    try {
      handle = await window.showSaveFilePicker({ suggestedName: filename, types: [{ description: 'ZIP archive', accept: { 'application/zip': ['.zip'] } }] });
    } catch (e) {
      if (e && e.name === 'AbortError') return;   // the user closed the picker
      handle = null;
    }
    if (handle) {
      enqueue({
        kind: 'zip', title, meta, thumb, filename,
        start: async (signal, job) => {
          const resp = await fetch('/api/playlist/zip', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body, signal });
          await assertOk(resp);
          const writable = await handle.createWritable();
          try {
            const reader = resp.body.getReader();
            for (;;) {
              const { done, value } = await reader.read();
              if (done) break;
              await writable.write(value);
              job.received += value.length;
              paintProgress(job);
            }
            await writable.close();
          } catch (e) {
            await writable.abort().catch(() => {});
            throw e;
          }
          job.size = job.received;
        }
      });
      toast(`Saving ${tracks.length} tracks to ${filename}`);
      return;
    }
  }
  try {
    const { id } = await api('/api/playlist/zip-job', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body });
    const a = h('a', { href: '/api/playlist/zip?id=' + encodeURIComponent(id), download: filename });
    document.body.appendChild(a);
    a.click();
    a.remove();
    const job = { kind: 'zip', title, meta, thumb, filename, id: ++dlSeq, status: 'browser', at: Date.now() };
    downloads.unshift(job);
    renderDownloads();
    toast('The ZIP is downloading in your browser — tracks are converted as it goes.');
  } catch (e) {
    toast('Couldn’t start the ZIP: ' + e.message, { error: true });
  }
}

async function readBody(resp, job) {
  if (!resp.body || !resp.body.getReader) {
    const blob = await resp.blob();
    job.received = blob.size;
    return blob;
  }
  const reader = resp.body.getReader();
  const chunks = [];
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    chunks.push(value);
    job.received += value.length;
    paintProgress(job);
  }
  return new Blob(chunks, { type: (resp.headers.get('Content-Type') || 'application/octet-stream').split(';')[0] });
}

function saveBlob(job) {
  if (!job.blobUrl) return;
  const a = h('a', { href: job.blobUrl, download: job.filename || 'muzice-audio' });
  document.body.appendChild(a);
  a.click();
  a.remove();
}

function pumpQueue() {
  while (dlActive < MAX_ACTIVE) {
    const job = downloads.slice().reverse().find((d) => d.status === 'pending');
    if (!job) break;
    dlActive++;
    runJob(job).finally(() => { dlActive--; pumpQueue(); });
  }
  renderDownloads();
}

async function runJob(job) {
  job.status = 'active';
  job.error = null;
  job.received = 0;
  job.total = null;
  job.ctrl = new AbortController();
  renderDownloads();
  try {
    await job.start(job.ctrl.signal, job);
    job.status = 'done';
  } catch (e) {
    job.status = 'error';
    job.error = job.ctrl?.signal.aborted ? 'Cancelled' : (e && e.message ? e.message : String(e)).slice(0, 200);
  } finally {
    job.ctrl = null;
    renderDownloads();
    persistDownloads();
  }
}

function cancelJob(job) {
  if (job.ctrl) job.ctrl.abort();
  if (job.status === 'pending') { job.status = 'error'; job.error = 'Cancelled'; }
  renderDownloads();
}

function retryJob(job) {
  job.status = 'pending';
  job.error = null;
  pumpQueue();
}

function removeJob(job) {
  if (job.blobUrl) URL.revokeObjectURL(job.blobUrl);
  const i = downloads.indexOf(job);
  if (i >= 0) downloads.splice(i, 1);
  renderDownloads();
  persistDownloads();
}

$('dl-clear').onclick = () => {
  for (let i = downloads.length - 1; i >= 0; i--) {
    const d = downloads[i];
    if (d.status !== 'pending' && d.status !== 'active') {
      if (d.blobUrl) URL.revokeObjectURL(d.blobUrl);
      downloads.splice(i, 1);
    }
  }
  renderDownloads();
  persistDownloads();
};

function persistDownloads() {
  store.set(DL_STORE, downloads
    .filter((d) => d.status === 'done' || d.status === 'error' || d.status === 'browser')
    .slice(0, 60)
    .map((d) => ({ title: d.title, meta: d.meta, filename: d.filename, size: d.size, status: d.status, error: d.error, at: d.at, thumb: d.thumb })));
}

function restoreDownloads() {
  const raw = store.get(DL_STORE, []);
  if (!Array.isArray(raw)) return;
  raw.forEach((r) => {
    if (!r || !r.title) return;
    downloads.push({ ...r, id: ++dlSeq, status: r.status === 'error' ? 'error' : 'done', restored: true, received: 0 });
  });
}

let dlNodes = new Map();
let paintQueued = false;

function paintProgress(job) {
  if (paintQueued) return;
  paintQueued = true;
  requestAnimationFrame(() => {
    paintQueued = false;
    downloads.filter((d) => d.status === 'active').forEach((d) => {
      const n = dlNodes.get(d.id);
      if (!n) return;
      if (d.received === 0) return;
      if (d.total) {
        n.bar.classList.remove('indet');
        n.fill.style.width = Math.min(100, (d.received / d.total) * 100) + '%';
        n.sub.textContent = `${fmtBytes(d.received)} of ${fmtBytes(d.total)}`;
      } else {
        n.sub.textContent = `${fmtBytes(d.received)} · ${d.kind === 'zip' ? 'converting tracks as it goes' : 'downloading'}`;
      }
    });
  });
}

function jobView(job) {
  const iconName = job.status === 'done' || job.status === 'browser' ? 'check' : job.status === 'error' ? 'alert' : job.kind === 'zip' ? 'archive' : 'note';
  const sub = h('div', { class: 'j-sub' });
  const main = h('div', {}, h('div', { class: 'j-title', text: job.title, title: job.title }), h('div', { class: 'j-sub', text: job.meta }), sub);
  const actions = h('div', { class: 'j-actions' });
  const btn = (label, fn) => h('button', { class: 'btn sm', text: label, onclick: (e) => { e.stopPropagation(); fn(); } });

  if (job.status === 'pending' || job.status === 'active') {
    sub.textContent = job.status === 'pending' ? 'Waiting…' : 'Preparing — fetching and converting…';
    const fill = h('i');
    const bar = h('div', { class: 'bar indet' }, fill);
    main.appendChild(bar);
    actions.appendChild(btn('Cancel', () => cancelJob(job)));
    dlNodes.set(job.id, { sub, bar, fill });
  } else if (job.status === 'done') {
    sub.textContent = [fmtBytes(job.size), job.restored ? 'Saved earlier' : 'Saved'].filter(Boolean).join(' · ');
    if (job.blobUrl) actions.appendChild(btn('Save again', () => saveBlob(job)));
    actions.appendChild(btn('Remove', () => removeJob(job)));
  } else if (job.status === 'browser') {
    sub.textContent = 'Downloading in your browser (Ctrl+J shows progress)';
    actions.appendChild(btn('Remove', () => removeJob(job)));
  } else {
    sub.textContent = job.error || 'Failed';
    if (job.start) actions.appendChild(btn('Retry', () => retryJob(job)));
    actions.appendChild(btn('Remove', () => removeJob(job)));
  }
  main.appendChild(actions);
  return h('div', { class: 'job ' + job.status }, h('div', { class: 'j-icon' }, icon(iconName)), main);
}

function renderDownloads() {
  const pending = downloads.filter((d) => d.status === 'pending' || d.status === 'active');
  const badge = $('dl-badge');
  badge.textContent = pending.length;
  badge.classList.toggle('hidden', pending.length === 0);
  paintJobs();
}

function paintJobs() {
  if ($('dl-panel').classList.contains('hidden')) return;
  const body = $('dl-body');
  dlNodes = new Map();
  body.replaceChildren();
  if (!downloads.length) {
    body.appendChild(h('div', { class: 'panel-empty', text: 'No downloads yet. Use the download button on any song or playlist.' }));
    return;
  }
  const pending = downloads.filter((d) => d.status === 'pending' || d.status === 'active');
  const finished = downloads.filter((d) => !pending.includes(d));
  if (pending.length) {
    body.appendChild(h('div', { class: 'panel-label', text: `In progress · ${pending.length}` }));
    pending.forEach((j) => body.appendChild(jobView(j)));
  }
  if (finished.length) {
    body.appendChild(h('div', { class: 'panel-label', text: 'Finished' }));
    finished.forEach((j) => body.appendChild(jobView(j)));
  }
  paintProgress();
}

window.addEventListener('beforeunload', (e) => {
  if (downloads.some((d) => d.status === 'active' || d.status === 'pending')) {
    e.preventDefault();
    e.returnValue = '';
  }
});

/* ======================= keyboard ======================= */
document.addEventListener('keydown', (e) => {
  const typing = e.target.closest('input, textarea, select, [contenteditable="true"]');
  if (e.key === 'Escape') {
    if (!$('dl-modal').classList.contains('hidden')) { closeDownload(); return; }
    ['queue-panel', 'dl-panel'].forEach((id) => $(id).classList.add('hidden'));
  }
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') { e.preventDefault(); searchInput.focus(); searchInput.select(); return; }
  if (typing || e.ctrlKey || e.metaKey || e.altKey) return;
  if (e.key === '/') { e.preventDefault(); searchInput.focus(); return; }
  if (!currentTrack) return;
  if (e.code === 'Space' && !e.target.closest('button, a, [role="button"]')) { e.preventDefault(); togglePlay(); }
  else if (e.key === 'ArrowRight' && e.shiftKey) next(false);
  else if (e.key === 'ArrowLeft' && e.shiftKey) prev();
  else if (e.key === 'ArrowRight') audio.currentTime = Math.min(audio.duration || 0, audio.currentTime + 5);
  else if (e.key === 'ArrowLeft') audio.currentTime = Math.max(0, audio.currentTime - 5);
  else if (e.key.toLowerCase() === 'm') $('p-mute').click();
});

/* ======================= desktop shell ======================= */
/* The Windows app quits when its last window closes. Each page pings with its own
   id and says goodbye on unload; the server waits a few seconds before quitting so
   a reload doesn't count as closing. */
function startDesktopHeartbeat() {
  const id = (crypto.randomUUID ? crypto.randomUUID() : String(Math.random()).slice(2));
  const ping = () => fetch('/api/desktop/ping?id=' + id, { method: 'POST', keepalive: true }).catch(() => {});
  ping();
  setInterval(ping, 20_000);
  document.addEventListener('visibilitychange', () => { if (!document.hidden) ping(); });
  window.addEventListener('pagehide', () => navigator.sendBeacon('/api/desktop/closed?id=' + id));
}

/* ======================= boot ======================= */
(async function boot() {
  try { config = await api('/api/config'); } catch {}
  restoreDownloads();
  renderDownloads();
  initAuth();
  if (config.desktop) startDesktopHeartbeat();
  render();
})();
