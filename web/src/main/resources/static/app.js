const $ = (id) => document.getElementById(id);
const audio = $('audio');

let config = { clientId: '', ffmpeg: false };
let account = null;
let currentTrack = null;
let searchFilter = 'songs';
let submittedQuery = '';
let lastResults = { tracks: [], playlists: [] };
let playlistDetail = null;
let dlTrack = null;
let dlFormat = 'mp3';
let dlQuality = '320';

const HISTORY_KEY = () => 'muzice_history_' + (account ? account.sub : 'guest');
const THEME_KEY = 'muzice_theme';
const ACCOUNT_KEY = 'muzice_account';
const DL_KEY = 'muzice_download_prefs';

function loadDlPrefs() {
  try {
    const p = JSON.parse(localStorage.getItem(DL_KEY) || '{}');
    if (p.format) dlFormat = p.format;
    if (p.q) dlQuality = p.q;
  } catch {}
}

function saveDlPrefs() {
  localStorage.setItem(DL_KEY, JSON.stringify({ format: dlFormat, q: dlQuality }));
}

/* thumbnails: request the size that matches the display */
function thumbFor(t) {
  const m = (t.thumbUrl || '').match(/^(https:\/\/i\.ytimg\.com\/vi\/[^/]+\/)[^/?]+(\?.*)?$/);
  return m ? m[1] + 'mqdefault.jpg' : (t.thumbUrl || '/wordmark.png');
}
function artFor(t) {
  const m = (t.thumbUrl || '').match(/^(https:\/\/i\.ytimg\.com\/vi\/[^/]+\/)[^/?]+(\?.*)?$/);
  return m ? m[1] + 'hqdefault.jpg' : (t.thumbUrl || '/wordmark.png');
}

function fmt(sec) {
  if (!sec || sec <= 0) return '--:--';
  const h = Math.floor(sec / 3600), m = Math.floor((sec % 3600) / 60), s = Math.floor(sec % 60);
  return h > 0 ? `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}` : `${m}:${String(s).padStart(2, '0')}`;
}

async function api(path) {
  const r = await fetch(path);
  if (!r.ok) throw new Error(`${r.status} ${await r.text()}`);
  return r.json();
}

function toast(msg, ms = 3200) {
  const el = document.createElement('div');
  el.className = 'toast';
  el.textContent = msg;
  document.body.appendChild(el);
  setTimeout(() => el.remove(), ms);
}

function el(tag, cls, text) {
  const e = document.createElement(tag);
  if (cls) e.className = cls;
  if (text !== undefined) e.textContent = text;
  return e;
}

/* ---------- theme ---------- */
function setTheme(t) {
  document.documentElement.dataset.theme = t;
  localStorage.setItem(THEME_KEY, t);
}
setTheme(localStorage.getItem(THEME_KEY) || 'dark');
$('theme-toggle').onclick = () =>
  setTheme(document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark');

/* ---------- auth ---------- */
function decodeJwt(token) {
  try {
    const payload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    return JSON.parse(decodeURIComponent(atob(payload).split('').map(c =>
      '%' + ('00' + c.charCodeAt(0).toString(16)).slice(-2)).join('')));
  } catch { return null; }
}

function renderAuth() {
  const area = $('auth-area');
  area.innerHTML = '';
  if (account) {
    const wrap = el('div', 'account');
    const img = document.createElement('img');
    img.src = account.picture || '';
    const name = el('span', 'n muted', account.name || account.email);
    const out = el('button', 'btn subtle', 'Sign out');
    out.onclick = () => {
      account = null;
      localStorage.removeItem(ACCOUNT_KEY);
      if (window.google?.accounts?.id) google.accounts.id.disableAutoSelect();
      renderAuth();
      renderHistory();
    };
    wrap.append(img, name, out);
    area.appendChild(wrap);
  } else if (config.clientId) {
    const btn = el('div');
    btn.id = 'gsi-btn';
    area.appendChild(btn);
    window.google?.accounts?.id?.renderButton(btn, { theme: 'filled_black', size: 'medium', shape: 'pill' });
  }
}

function initAuth() {
  const saved = localStorage.getItem(ACCOUNT_KEY);
  if (saved) { try { account = JSON.parse(saved); } catch {} }
  if (!config.clientId) { renderAuth(); return; }
  const s = document.createElement('script');
  s.src = 'https://accounts.google.com/gsi/client';
  s.async = true;
  s.onload = () => {
    google.accounts.id.initialize({
      client_id: config.clientId,
      callback: (resp) => {
        const p = decodeJwt(resp.credential);
        if (p) {
          account = { sub: p.sub, name: p.name || '', email: p.email || '', picture: p.picture || '' };
          localStorage.setItem(ACCOUNT_KEY, JSON.stringify(account));
          renderAuth();
          renderHistory();
          toast(`Welcome, ${account.name || account.email}`);
        }
      }
    });
    renderAuth();
  };
  document.head.appendChild(s);
}

/* ---------- history ---------- */
function getHistory() {
  try { return JSON.parse(localStorage.getItem(HISTORY_KEY()) || '[]'); } catch { return []; }
}

function recordHistory(track) {
  const list = [track, ...getHistory().filter(t => t.videoId !== track.videoId)].slice(0, 200);
  localStorage.setItem(HISTORY_KEY(), JSON.stringify(list));
}

function renderHistory() {
  const box = $('history-list');
  box.innerHTML = '';
  const list = getHistory();
  if (!list.length) {
    box.appendChild(el('div', 'status muted', 'Nothing here yet — play something.'));
    return;
  }
  list.forEach(t => box.appendChild(trackRow(t)));
}

/* ---------- playback ---------- */
async function playTrack(track) {
  try {
    const res = await api('/api/resolve?url=' + encodeURIComponent(track.url));
    currentTrack = res.track;
    audio.src = res.proxyUrl;
    audio.play().catch(() => toast('Tap play to start audio'));
    $('player').classList.remove('hidden');
    $('player-art').src = artFor(res.track);
    $('player-title').textContent = res.track.title;
    $('player-artist').textContent = res.track.uploader;
    $('player-toggle').textContent = '❚❚';
    recordHistory(res.track);
    if (document.getElementById('view-library').offsetParent !== null) renderHistory();
    markPlaying();
  } catch (e) {
    toast('Playback failed: ' + e.message);
  }
}

function markPlaying() {
  document.querySelectorAll('[data-video]').forEach(n => {
    n.classList.toggle('playing', n.dataset.video === currentTrack?.videoId);
  });
}

$('player-toggle').onclick = () => {
  if (audio.paused) { audio.play(); $('player-toggle').textContent = '❚❚'; }
  else { audio.pause(); $('player-toggle').textContent = '▶'; }
};
audio.onended = () => { $('player-toggle').textContent = '▶'; };
audio.ontimeupdate = () => {
  if (audio.duration) $('seek').value = (audio.currentTime / audio.duration) * 1000;
  $('time-cur').textContent = fmt(audio.currentTime);
  $('time-total').textContent = fmt(audio.duration);
};
$('seek').oninput = () => { if (audio.duration) audio.currentTime = ($('seek').value / 1000) * audio.duration; };
$('volume').oninput = () => { audio.volume = $('volume').value / 100; };
$('player-dl').onclick = () => { if (currentTrack) openDlModal(currentTrack); };

/* ---------- download dialog ---------- */
const DL_FORMATS = [
  { id: 'mp3', label: 'MP3', needsFfmpeg: true },
  { id: 'm4a', label: 'M4A (AAC)', needsFfmpeg: false },
  { id: 'opus', label: 'OPUS', needsFfmpeg: false },
  { id: 'wav', label: 'WAV', needsFfmpeg: true }
];
const DL_QUALITIES = ['128', '192', '320'];

function openDlModal(track) {
  dlTrack = track;
  $('dl-title').textContent = track.title;
  const fmtBox = $('dl-formats');
  fmtBox.innerHTML = '';
  DL_FORMATS.forEach(f => {
    if (f.needsFfmpeg && !config.ffmpeg) return;
    const b = el('button', 'chip' + (dlFormat === f.id ? ' active' : ''), f.label);
    b.onclick = () => {
      dlFormat = f.id;
      saveDlPrefs();
      fmtBox.querySelectorAll('.chip').forEach(c => c.classList.remove('active'));
      b.classList.add('active');
      updateQVisibility();
    };
    fmtBox.appendChild(b);
  });
  if (!DL_FORMATS.some(f => f.id === dlFormat && (!f.needsFfmpeg || config.ffmpeg))) {
    dlFormat = 'm4a';
    fmtBox.querySelector('.chip')?.classList.add('active');
  }
  const qBox = $('dl-quality');
  qBox.innerHTML = '';
  DL_QUALITIES.forEach(q => {
    const b = el('button', 'chip' + (dlQuality === q ? ' active' : ''), q + ' kbps');
    b.onclick = () => {
      dlQuality = q;
      saveDlPrefs();
      qBox.querySelectorAll('.chip').forEach(c => c.classList.remove('active'));
      b.classList.add('active');
    };
    qBox.appendChild(b);
  });
  updateQVisibility();
  $('dl-modal').classList.remove('hidden');
}

function updateQVisibility() {
  $('dl-q-group').style.display = dlFormat === 'mp3' ? '' : 'none';
}

$('dl-cancel').onclick = () => $('dl-modal').classList.add('hidden');
$('dl-modal').addEventListener('click', (ev) => {
  if (ev.target === $('dl-modal')) $('dl-modal').classList.add('hidden');
});
$('dl-go').onclick = () => {
  if (!dlTrack) return;
  triggerDownload(dlTrack, dlFormat, dlQuality);
  $('dl-modal').classList.add('hidden');
};

function triggerDownload(track, format, q) {
  const a = document.createElement('a');
  a.href = `/api/download?url=${encodeURIComponent(track.url)}&format=${format}&q=${q}`;
  a.download = '';
  document.body.appendChild(a);
  a.click();
  a.remove();
}

function download(track) {
  triggerDownload(track, dlFormat, dlQuality);
  toast(`Downloading (${dlFormat.toUpperCase()}${dlFormat === 'mp3' ? ' ' + dlQuality + 'k' : ''}): ${track.title}`);
}

/* ---------- rendering ---------- */
function trackCard(track) {
  const card = el('div', 'track-card glass');
  card.dataset.video = track.videoId;
  const img = document.createElement('img');
  img.src = thumbFor(track); img.loading = 'lazy';
  const t = el('div', 't', track.title);
  const row2 = el('div', 'row2');
  const a = el('div', 'a', `${track.uploader} · ${fmt(track.durationSec)}`);
  const dl = el('button', 'dl', '↓');
  dl.title = 'Download';
  dl.onclick = (ev) => { ev.stopPropagation(); openDlModal(track); };
  row2.append(a, dl);
  card.append(img, t, row2);
  card.onclick = () => playTrack(track);
  return card;
}

function trackRow(track) {
  const row = el('div', 'track-row');
  row.dataset.video = track.videoId;
  const img = document.createElement('img');
  img.src = thumbFor(track); img.loading = 'lazy';
  const meta = el('div', 'meta');
  meta.append(el('div', 't', track.title), el('div', 'a', `${track.uploader} · ${fmt(track.durationSec)}`));
  const dl = el('button', 'dl', '↓');
  dl.title = 'Download';
  dl.onclick = (ev) => { ev.stopPropagation(); openDlModal(track); };
  row.append(img, meta, dl);
  row.onclick = () => playTrack(track);
  return row;
}

function playlistRow(pl) {
  const row = el('div', 'track-row playlist-row');
  const img = document.createElement('img');
  img.src = thumbFor(pl); img.loading = 'lazy';
  const meta = el('div', 'meta');
  meta.append(el('div', 't', pl.name), el('div', 'a', `${pl.uploader} · ${pl.trackCount} tracks`));
  row.append(img, meta);
  row.onclick = () => openPlaylist(pl);
  return row;
}

function showStatus(msg) {
  const s = $('status');
  if (!msg) { s.classList.add('hidden'); return; }
  s.innerHTML = '';
  s.classList.remove('hidden');
  if (msg === 'loading') s.appendChild(el('span', 'spin'));
  else s.textContent = msg;
}

/* ---------- search ---------- */
let sugTimer = null;
$('search-input').addEventListener('input', () => {
  const q = $('search-input').value.trim();
  $('search-clear').classList.toggle('hidden', !q);
  $('chips').classList.toggle('hidden', q.length < 2);
  clearTimeout(sugTimer);
  if (q.length < 2) { $('suggestions').classList.add('hidden'); return; }
  sugTimer = setTimeout(async () => {
    try {
      const r = await api('/api/suggestions?q=' + encodeURIComponent(q));
      renderSuggestions(r.items);
    } catch {}
  }, 250);
});

$('search-input').addEventListener('keydown', (ev) => {
  if (ev.key === 'Enter') runSearch($('search-input').value.trim());
});

$('search-clear').onclick = () => {
  $('search-input').value = '';
  $('search-clear').classList.add('hidden');
  $('suggestions').classList.add('hidden');
  $('chips').classList.add('hidden');
  submittedQuery = '';
  $('home-title').textContent = 'Recommended';
  const grid = $('grid');
  grid.innerHTML = '';
  lastTrending.forEach(t => grid.appendChild(trackCard(t)));
  showStatus(null);
};

function renderSuggestions(items) {
  const box = $('suggestions');
  box.innerHTML = '';
  if (!items.length || $('search-input').value.trim() === submittedQuery) {
    box.classList.add('hidden');
    return;
  }
  items.slice(0, 7).forEach(s => {
    const row = el('div', 'sug-item');
    row.append(el('span', 's', '⌕'), el('span', '', s));
    row.onclick = () => { $('search-input').value = s; runSearch(s); };
    box.appendChild(row);
  });
  box.classList.remove('hidden');
}

document.addEventListener('click', (ev) => {
  if (!ev.target.closest('.searchwrap')) $('suggestions').classList.add('hidden');
});

document.querySelectorAll('.chip').forEach(chip => {
  chip.onclick = () => {
    document.querySelectorAll('.chip').forEach(c => c.classList.remove('active'));
    chip.classList.add('active');
    searchFilter = chip.dataset.filter;
    if (submittedQuery) runSearch(submittedQuery);
  };
});

async function runSearch(q) {
  if (q.length < 2) return;
  submittedQuery = q;
  $('suggestions').classList.add('hidden');
  $('playlist-detail').classList.add('hidden');
  $('home-title').textContent = `Results for “${q}”`;
  showStatus('loading');
  try {
    const r = await api(`/api/search?q=${encodeURIComponent(q)}&filter=${searchFilter}`);
    lastResults = r;
    const grid = $('grid');
    grid.innerHTML = '';
    if (searchFilter === 'playlists') {
      if (!r.playlists.length) showStatus('No playlists found.');
      r.playlists.forEach(pl => {
        const card = trackCard({ videoId: 'pl:' + pl.url, url: '', title: pl.name, uploader: `${pl.uploader} · ${pl.trackCount} tracks`, durationSec: 0, thumbUrl: pl.thumbUrl });
        card.onclick = () => openPlaylist(pl);
        grid.appendChild(card);
      });
    } else {
      if (!r.tracks.length) showStatus('No results found.');
      r.tracks.forEach(t => grid.appendChild(trackCard(t)));
    }
    markPlaying();
  } catch (e) {
    showStatus('Search failed: ' + e.message);
  }
}

/* ---------- playlist detail ---------- */
async function openPlaylist(pl) {
  showStatus('loading');
  try {
    playlistDetail = await api('/api/playlist?url=' + encodeURIComponent(pl.url));
    renderDetail();
  } catch (e) {
    showStatus('Couldn\'t load playlist: ' + e.message);
  }
}

async function openPlaylistUrl(url) {
  showStatus('loading');
  try {
    playlistDetail = await api('/api/playlist?url=' + encodeURIComponent(url));
    renderDetail();
  } catch (e) {
    showStatus('Couldn\'t load playlist: ' + e.message);
  }
}

function renderDetail() {
  showStatus(null);
  const d = playlistDetail;
  $('home-title').classList.add('hidden');
  $('grid').innerHTML = '';
  $('playlist-detail').classList.remove('hidden');
  $('detail-title').textContent = d.title;
  $('detail-sub').textContent = `${d.tracks.length} tracks · ${d.uploader}`;
  const list = $('detail-list');
  list.innerHTML = '';
  d.tracks.forEach(t => list.appendChild(trackRow(t)));
  markPlaying();
}

$('detail-back').onclick = () => {
  $('playlist-detail').classList.add('hidden');
  $('home-title').classList.remove('hidden');
  playlistDetail = null;
};
$('detail-playall').onclick = () => { if (playlistDetail?.tracks.length) playTrack(playlistDetail.tracks[0]); };
$('detail-dlall').onclick = () => {
  if (!playlistDetail) return;
  toast(`Downloading ${playlistDetail.tracks.length} tracks…`);
  playlistDetail.tracks.forEach((t, i) => setTimeout(() => download(t), i * 2000));
};

/* ---------- playlist page history ---------- */
$('history-clear').onclick = () => {
  localStorage.removeItem(HISTORY_KEY());
  renderHistory();
};

/* ---------- views ---------- */
let lastTrending = [];
const VIEWS = ['home', 'playlists'];
document.querySelectorAll('.navlink').forEach(btn => {
  btn.onclick = () => {
    document.querySelectorAll('.navlink').forEach(b => b.classList.remove('active'));
    btn.classList.add('active');
    const view = btn.dataset.view;
    VIEWS.forEach(v => $('view-' + v).classList.toggle('hidden', v !== view));
    if (view === 'playlists') renderHistory();
    if (view !== 'home') $('suggestions').classList.add('hidden');
  };
});

$('brand-home').onclick = () => document.querySelector('.navlink[data-view="home"]').click();

/* ---------- playlist page ---------- */
let pl2 = null;
let pl2Url = '';

function renderBulkChips() {
  const fmtBox = $('pl2-formats');
  fmtBox.innerHTML = '';
  DL_FORMATS.forEach(f => {
    if (f.needsFfmpeg && !config.ffmpeg) return;
    const b = el('button', 'chip' + (dlFormat === f.id ? ' active' : ''), f.label);
    b.onclick = () => {
      dlFormat = f.id;
      saveDlPrefs();
      renderBulkChips();
    };
    fmtBox.appendChild(b);
  });
  const qBox = $('pl2-quality');
  qBox.innerHTML = '';
  DL_QUALITIES.forEach(q => {
    const b = el('button', 'chip' + (dlQuality === q ? ' active' : ''), q + ' kbps');
    b.onclick = () => {
      dlQuality = q;
      saveDlPrefs();
      renderBulkChips();
    };
    qBox.appendChild(b);
  });
  $('pl2-q-group').style.display = dlFormat === 'mp3' ? '' : 'none';
  updateDlOptionDescs();
}

$('pl2-load').onclick = async () => {
  const url = $('pl2-input').value.trim();
  if (!url) return;
  $('pl2-result').textContent = 'Loading playlist…';
  $('pl2-box').classList.add('hidden');
  try {
    pl2 = await api('/api/playlist?url=' + encodeURIComponent(url));
    pl2Url = url;
    $('pl2-result').textContent = '';
    $('pl2-title').textContent = pl2.title;
    $('pl2-sub').textContent = `${pl2.tracks.length} tracks · ${pl2.uploader}`;
    const list = $('pl2-list');
    list.innerHTML = '';
    pl2.tracks.forEach(t => list.appendChild(trackRow(t)));
    $('pl2-box').classList.remove('hidden');
    renderBulkChips();
  } catch (e) {
    $('pl2-result').textContent = 'Failed: ' + e.message;
  }
};
$('pl2-input').addEventListener('keydown', (ev) => { if (ev.key === 'Enter') $('pl2-load').click(); });

$('pl2-zip').onclick = async () => {
  if (!pl2) return;
  const fmtLabel = dlFormat.toUpperCase() + (dlFormat === 'mp3' ? ' ' + dlQuality + 'k' : '');
  toast(`Building ZIP of ${pl2.tracks.length} tracks as ${fmtLabel} — this can take a while…`, 8000);
  try {
    const resp = await fetch('/api/playlist/zip', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        title: pl2.title || 'Muzice Playlist',
        format: dlFormat,
        q: dlQuality,
        tracks: pl2.tracks
      })
    });
    if (!resp.ok) {
      const errText = await resp.text();
      toast('ZIP failed: ' + errText.slice(0, 140), 6000);
      return;
    }
    const blob = await resp.blob();
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = (pl2.title || 'playlist').replace(/[\\/:*?"<>|]/g, '_').slice(0, 100) + '.zip';
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(a.href), 60000);
    toast('ZIP downloaded!');
  } catch (e) {
    toast('ZIP failed: ' + e.message, 6000);
  }
};

$('pl2-separate').onclick = () => {
  if (!pl2) return;
  toast(`Downloading ${pl2.tracks.length} tracks as ${dlFormat.toUpperCase()}…`, 5000);
  pl2.tracks.forEach((t, i) => setTimeout(() => triggerDownload(t, dlFormat, dlQuality), i * 2500));
};

function updateDlOptionDescs() {
  if (!pl2) return;
  const fmtLabel = dlFormat.toUpperCase() + (dlFormat === 'mp3' ? ' ' + dlQuality + ' kbps' : '');
  $('pl2-zip-desc').textContent = `All ${pl2.tracks.length} tracks in one .zip file (${fmtLabel})`;
  $('pl2-sep-desc').textContent = `${pl2.tracks.length} individual ${fmtLabel} files, saved one by one`;
}

/* ---------- boot ---------- */
async function loadRecommended() {
  showStatus('loading');
  try {
    const r = await api('/api/trending');
    lastTrending = r.tracks;
    if (!submittedQuery) {
      $('home-title').textContent = 'Recommended';
      const grid = $('grid');
      grid.innerHTML = '';
      r.tracks.forEach(t => grid.appendChild(trackCard(t)));
    }
    showStatus(null);
  } catch (e) {
    showStatus('Failed to load recommended: ' + e.message);
  }
}

(async function boot() {
  try { config = await api('/api/config'); } catch {}
  loadDlPrefs();
  initAuth();
  loadRecommended();
})();
