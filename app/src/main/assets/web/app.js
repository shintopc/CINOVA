(() => {
  'use strict';

  const STORAGE_TOKEN = 'cinova_web_token';
  const STORAGE_TV = 'cinova_web_tv_mode';

  const state = {
    token: sessionStorage.getItem(STORAGE_TOKEN) || localStorage.getItem(STORAGE_TOKEN) || '',
    view: 'home',
    activeProvider: '',
    searchQuery: '',
    searchProvider: '',
    detail: null,
    selectedVersion: '',
    ws: null,
    hls: null,
    serverUrl: window.location.origin,
    playingContext: null,
    progressTimer: null,
    reconnectTimer: null,
    homeRequestId: 0,
    tmdbRequestId: 0,
    activeLinksContext: null,
    activeTmdbSourceContext: null,
    searchTab: 'tmdb',
    genreFilter: { mediaType: 'movie', genre: '', language: 'all', year: '', minRating: '', sortBy: 'popularity.desc', page: 1 },
  };

  window.__cinovaPerf = window.__cinovaPerf || { home: {}, playback: {} };

  const $ = (id) => document.getElementById(id);

  function esc(str) {
    if (str == null) return '';
    return String(str)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  }

  function toast(msg) {
    const el = document.createElement('div');
    el.className = 'toast';
    el.textContent = msg;
    $('toast-container').appendChild(el);
    setTimeout(() => el.remove(), 3200);
  }

  function saveToken(token) {
    state.token = token || '';
    if (token) {
      sessionStorage.setItem(STORAGE_TOKEN, token);
      localStorage.setItem(STORAGE_TOKEN, token);
    } else {
      sessionStorage.removeItem(STORAGE_TOKEN);
      localStorage.removeItem(STORAGE_TOKEN);
    }
  }

  async function api(path, opts = {}) {
    const headers = { ...(opts.headers || {}) };
    if (state.token) headers['Authorization'] = `Bearer ${state.token}`;
    if (opts.body && typeof opts.body === 'object' && !(opts.body instanceof FormData)) {
      headers['Content-Type'] = 'application/json';
      opts.body = JSON.stringify(opts.body);
    }
    let res;
    try {
      res = await fetch(path, { ...opts, headers });
    } catch (e) {
      showOffline('Cannot reach CINOVA Android host.');
      throw new Error('Network unreachable');
    }
    hideOffline();

    let data = {};
    try { data = await res.json(); } catch (_) {}

    if (res.status === 401) {
      if (path !== '/api/v1/auth/login' && path !== '/api/v1/auth/pair') {
        saveToken('');
        showAuth('Your session expired or was revoked. Enter PIN to reconnect.');
      }
      throw new Error(data?.error?.message || 'Unauthorized');
    }
    if (!res.ok) {
      throw new Error(data?.error?.message || `HTTP ${res.status}`);
    }
    return data;
  }

  function showAuth(subtitle) {
    $('app-shell').classList.add('hidden');
    $('auth-screen').classList.remove('hidden');
    if (subtitle) $('auth-subtitle').textContent = subtitle;
    $('auth-error').classList.add('hidden');
    $('pin-input').value = '';
    setTimeout(() => $('pin-input').focus(), 50);
  }

  function showApp() {
    $('auth-screen').classList.add('hidden');
    $('app-shell').classList.remove('hidden');
    connectWebSocket();
    loadProfileChip();
  }

  function showOffline(reason) {
    $('offline-reason').textContent = reason || 'The Android host stopped or Wi-Fi disconnected.';
    $('offline-banner').classList.remove('hidden');
    $('ws-dot').className = 'status-dot status-offline';
    if (!state.reconnectTimer) {
      state.reconnectTimer = setInterval(async () => {
        try {
          const h = await fetch('/api/v1/health');
          if (h.ok) {
            hideOffline();
            if (state.token) connectWebSocket();
          }
        } catch (_) {}
      }, 4000);
    }
  }

  function hideOffline() {
    $('offline-banner').classList.add('hidden');
    if (state.reconnectTimer) {
      clearInterval(state.reconnectTimer);
      state.reconnectTimer = null;
    }
  }

  function connectWebSocket() {
    if (!state.token) return;
    if (state.ws && state.ws.readyState <= 1) return;
    const proto = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
    const ws = new WebSocket(`${proto}//${window.location.host}/api/v1/ws?token=${encodeURIComponent(state.token)}`);
    state.ws = ws;

    ws.onopen = () => {
      $('ws-dot').className = 'status-dot status-online';
      hideOffline();
    };

    ws.onmessage = (ev) => {
      let msg;
      try { msg = JSON.parse(ev.data); } catch (_) { return; }
      if (msg.type === 'connected') {
        $('server-host-label').textContent = msg.payload?.serverUrl?.replace(/^https?:\/\//, '') || 'Connected';
      } else if (msg.type === 'server_stopping') {
        showOffline('CINOVA server was stopped on the Android device.');
      } else if (msg.type === 'session_revoked') {
        saveToken('');
        showAuth('Session disconnected by the Android host.');
      } else if (msg.type === 'search_update' && state.view === 'search') {
        renderSearchResults(msg.payload);
      } else if (msg.type === 'search_done' && state.view === 'search') {
        const status = $('search-status');
        if (status) status.textContent = `Search complete for "${msg.payload?.query || state.searchQuery}"`;
      } else if (msg.type === 'home_rows' && state.view === 'home') {
        const p = msg.payload || {};
        if (p.requestId === state.homeRequestId && p.provider === state.activeProvider) {
          renderHomeRows(p.rows || []);
        }
      } else if (msg.type === 'home_done' && state.view === 'home') {
        const p = msg.payload || {};
        if (p.requestId === state.homeRequestId && p.provider === state.activeProvider) {
          if (p.rows) renderHomeRows(p.rows);
          const status = $('home-loading-status');
          if (status) status.textContent = p.error ? p.error : '';
          window.__cinovaPerf.home.fullMs = Math.round(performance.now() - (window.__cinovaPerf.home.start || performance.now()));
        }
      } else if ((msg.type === 'links_update' || msg.type === 'links_done') && state.view === 'detail') {
        const p = msg.payload || {};
        const ctx = state.activeLinksContext;
        if (ctx && p.api === ctx.detail.api && p.data === ctx.targetData) {
          renderLinksList(ctx.detail, ctx.episode, p, msg.type === 'links_done');
        }
      } else if (msg.type === 'tmdb_section' && state.view === 'home') {
        const p = msg.payload || {};
        if (p.requestId === state.tmdbRequestId && p.key && p.data) {
          renderTmdbSectionRow(p.key, p.data);
        }
      } else if (msg.type === 'tmdb_home_done' && state.view === 'home') {
        const p = msg.payload || {};
        if (p.requestId === state.tmdbRequestId) {
          window.__cinovaPerf.home.fullMs = Math.round(performance.now() - (window.__cinovaPerf.home.start || performance.now()));
        }
      } else if ((msg.type === 'sources_update' || msg.type === 'sources_done') && state.view === 'tmdb_detail') {
        const p = msg.payload || {};
        if (state.activeTmdbSourceContext) {
          renderTmdbSources(state.activeTmdbSourceContext, p, msg.type === 'sources_done');
        }
      }
    };

    ws.onclose = () => {
      $('ws-dot').className = 'status-dot status-offline';
      state.ws = null;
    };
  }

  async function bootstrap() {
    if (localStorage.getItem(STORAGE_TV) === '1' || (window.innerWidth >= 1200 && matchMedia('(pointer: coarse)').matches)) {
      document.body.classList.add('tv-mode');
    }

    const params = new URLSearchParams(window.location.search);
    const pairCode = params.get('pair');
    if (pairCode) {
      window.history.replaceState({}, '', '/');
      try {
        const res = await api('/api/v1/auth/pair', { method: 'POST', body: { code: pairCode } });
        saveToken(res.token);
        showApp();
        navigate('home');
        return;
      } catch (e) {
        showAuth(`QR pairing failed (${e.message}). Enter PIN manually.`);
        return;
      }
    }

    try {
      const health = await fetch('/api/v1/health').then((r) => r.json());
      if (!health.requirePin && !state.token) {
        const res = await api('/api/v1/auth/login', { method: 'POST', body: { pin: '' } });
        saveToken(res.token);
      }
      if (state.token) {
        await api('/api/v1/auth/session');
        showApp();
        navigate('home');
      } else {
        showAuth();
      }
    } catch (_) {
      showAuth();
    }
  }

  async function loadProfileChip() {
    try {
      const data = await api('/api/v1/profiles');
      const cur = data.profiles.find((p) => p.id === data.currentId) || data.profiles[0];
      if (cur) {
        $('profile-initial').textContent = cur.initial || 'C';
        $('profile-name').textContent = cur.name;
      }
    } catch (_) {}
  }

  function navigate(view, push = true) {
    state.view = view;
    document.querySelectorAll('.nav-item').forEach((btn) => {
      btn.classList.toggle('active', btn.dataset.view === view);
    });
    if (push) window.location.hash = `#${view}`;
    switch (view) {
      case 'home': loadHome(); break;
      case 'genres': loadGenresView(); break;
      case 'search': renderSearchPage(); break;
      case 'watchlist': loadWatchlist(); break;
      case 'history': loadHistory(); break;
      case 'library': loadLibrary(); break;
      case 'sources': loadExtensionHome(); break;
      case 'extensions': loadExtensions(); break;
      case 'profiles': loadProfiles(); break;
      case 'settings': loadSettings(); break;
      default: loadHome();
    }
  }

  function renderPosterCard(item, opts = {}) {
    const progress = opts.fraction > 0 ? `<div class="progress-bar"><div class="progress-fill" style="width:${Math.min(100, Math.round(opts.fraction * 100))}%"></div></div>` : '';
    const isTmdb = item.tmdbId != null;
    const sub = opts.sub || (isTmdb
      ? [item.year, item.score ? `★ ${Number(item.score).toFixed(1)}` : null, item.originalLanguage?.toUpperCase()].filter(Boolean).join(' · ')
      : [item.type, item.quality, item.api].filter(Boolean).join(' · '));
    const poster = item.posterUrl ? `<img class="card-poster ${opts.wide ? 'card-poster-wide' : ''}" src="${esc(item.posterUrl)}" alt="${esc(item.name)}" loading="lazy" />`
      : `<div class="card-poster ${opts.wide ? 'card-poster-wide' : ''}" style="display:flex;align-items:center;justify-content:center;color:var(--text-tertiary);font-size:0.75rem;padding:8px;text-align:center;">${esc(item.name)}</div>`;
    const attrs = isTmdb
      ? `data-tmdb-id="${esc(item.tmdbId)}" data-media-type="${esc(item.mediaType || 'movie')}"`
      : `data-api="${esc(item.api)}" data-url="${esc(item.url)}"`;
    return `
      <button class="card" ${attrs} data-name="${esc(item.name)}">
        ${poster}
        <div class="card-body">
          <div class="card-title">${esc(item.name)}</div>
          <div class="card-sub">${esc(sub)}</div>
          ${progress}
        </div>
      </button>
    `;
  }

  function bindPosterClicks(container) {
    container.querySelectorAll('.card[data-api][data-url]').forEach((el) => {
      el.addEventListener('click', () => openDetail(el.dataset.api, el.dataset.url));
    });
    container.querySelectorAll('.card[data-tmdb-id]').forEach((el) => {
      el.addEventListener('click', () => openTmdbDetail(el.dataset.mediaType || 'movie', el.dataset.tmdbId));
    });
  }

  // --- Views ---

  function renderHomeRows(rows) {
    const container = $('home-rows-container');
    if (!container) return;
    if (!rows || !rows.length) return;
    if (!window.__cinovaPerf.home.firstContentMs && window.__cinovaPerf.home.start) {
      window.__cinovaPerf.home.firstContentMs = Math.round(performance.now() - window.__cinovaPerf.home.start);
    }
    let html = '';
    for (const row of rows) {
      html += `<div class="section-header"><h2 class="section-title">${esc(row.title)}</h2>`;
      if (row.hasNext && row.pageData) {
        html += `<button class="btn btn-ghost btn-sm load-more-btn" data-api="${esc(row.api)}" data-pagename="${esc(row.pageName || '')}" data-pagedata="${esc(row.pageData)}" data-page="2">Load more</button>`;
      }
      html += `</div><div class="row-strip">`;
      for (const item of row.items) html += renderPosterCard(item);
      html += `</div>`;
    }
    container.innerHTML = html;
    bindPosterClicks(container);
    container.querySelectorAll('.load-more-btn').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const page = Number(btn.dataset.page || '2');
        btn.disabled = true;
        btn.textContent = 'Loading…';
        try {
          const p = await api(`/api/v1/home/page?api=${encodeURIComponent(btn.dataset.api)}&pageName=${encodeURIComponent(btn.dataset.pagename)}&pageData=${encodeURIComponent(btn.dataset.pagedata)}&page=${page}`);
          const strip = btn.closest('.section-header').nextElementSibling;
          for (const item of p.items) {
            strip.insertAdjacentHTML('beforeend', renderPosterCard(item));
          }
          bindPosterClicks(strip);
          if (p.hasNext) {
            btn.dataset.page = String(page + 1);
            btn.disabled = false;
            btn.textContent = 'Load more';
          } else {
            btn.remove();
          }
        } catch (e) {
          toast(e.message);
          btn.disabled = false;
          btn.textContent = 'Load more';
        }
      });
    });
  }

  function renderTmdbSectionRow(key, data) {
    const slot = document.getElementById(`tmdb-sec-${key}`);
    if (!slot) return;
    const items = data.items || [];
    if (!items.length) {
      slot.innerHTML = '';
      return;
    }
    if (!window.__cinovaPerf.home.firstContentMs && window.__cinovaPerf.home.start) {
      window.__cinovaPerf.home.firstContentMs = Math.round(performance.now() - window.__cinovaPerf.home.start);
    }
    let html = `
      <div class="section-header">
        <h2 class="section-title">${esc(data.title || key)}</h2>
        <button class="btn btn-ghost btn-sm tmdb-view-all-btn" data-key="${esc(key)}" data-title="${esc(data.title || key)}">See More →</button>
      </div>
      <div class="row-strip">
    `;
    for (const item of items) html += renderPosterCard(item);
    html += `</div>`;
    slot.innerHTML = html;
    bindPosterClicks(slot);
    slot.querySelector('.tmdb-view-all-btn')?.addEventListener('click', (e) => {
      openTmdbSection(e.currentTarget.dataset.key, e.currentTarget.dataset.title);
    });
  }

  async function loadHome(refresh = false) {
    const main = $('main-content');
    const fetchSeq = (state.homeFetchSeq = (state.homeFetchSeq || 0) + 1);
    window.__cinovaPerf.home = { start: performance.now(), firstContentMs: 0, fullMs: 0 };
    main.innerHTML = `<p class="muted">Loading CINOVA Discovery…</p>`;

    try {
      const qs = refresh ? '?refresh=true' : '';
      const data = await api(`/api/v1/tmdb/home${qs}`);
      if (fetchSeq !== state.homeFetchSeq) return;

      state.tmdbRequestId = data.requestId || 0;
      let html = `
        <div class="dev-branding-strip" aria-label="Developed by SHINTO PC">
          <span class="dev-branding-label">Developed by</span>
          <img class="dev-branding-logo" src="/shinto_pc_logo.jpg" alt="SHINTO PC" />
          <span class="dev-dust-layer" aria-hidden="true">
            <i class="dev-dust d1"></i><i class="dev-dust d2"></i><i class="dev-dust d3"></i>
            <i class="dev-dust d4"></i><i class="dev-dust d5"></i><i class="dev-dust d6"></i>
          </span>
        </div>
      `;

      if (data.nsfwOnly) {
        html += `
          <div class="panel" style="border-color:var(--gold);">
            <strong>18+ / NSFW-Only Profile Active</strong>
            <div class="muted">Standard TMDB discovery is hidden for this profile. Browse your 18+ / NSFW extensions in Sources.</div>
            <button type="button" class="btn btn-primary" id="goto-sources-btn">Browse 18+ Sources</button>
          </div>
        `;
      } else if (!data.tmdbConfigured) {
        html += `
          <div class="panel" style="border-color:var(--gold);">
            <strong>Enable TMDB Discovery</strong>
            <div class="muted">Enter your TMDB v3 API key or v4 Read Access Token (stored encrypted on your Android device, never exposed to browsers).</div>
            <form id="inline-tmdb-form" style="display:flex;gap:8px;flex-wrap:wrap;">
              <input id="inline-tmdb-key" type="password" placeholder="TMDB API Key or Read Access Token" style="flex:1;min-width:240px;" required />
              <button type="submit" class="btn btn-primary">Save & Load Home</button>
              <button type="button" class="btn btn-secondary" id="goto-sources-btn">Browse Extension Sources</button>
            </form>
          </div>
        `;
      } else {
        html += `<div style="display:flex;justify-content:flex-end;gap:8px;margin-bottom:8px;"><button class="btn btn-ghost btn-sm" id="tmdb-refresh-btn">Refresh Discovery</button></div>`;
      }

      // 1. Continue Watching
      if (data.continueWatching?.length) {
        html += `<div class="section-header"><h2 class="section-title">Continue Watching</h2></div><div class="row-strip">`;
        for (const e of data.continueWatching) {
          html += renderPosterCard(e, { fraction: e.fraction, sub: e.episodeLabel || e.api });
        }
        html += `</div>`;
      }

      // 2. Watchlist
      if (data.watchlist?.length) {
        html += `<div class="section-header"><h2 class="section-title">Watchlist</h2></div><div class="row-strip">`;
        for (const b of data.watchlist) {
          html += renderPosterCard(b, { sub: b.statusLabel || b.api });
        }
        html += `</div>`;
      }

      // 3..14 TMDB Sections in exact order
      for (const sec of (data.sections || [])) {
        html += `<div id="tmdb-sec-${esc(sec.key)}">`;
        if (data.tmdbConfigured && !data.cachedSections?.[sec.key]) {
          html += `<div class="section-header"><h2 class="section-title">${esc(sec.title)}</h2></div><div class="skeleton-row"><div class="skeleton-card"></div><div class="skeleton-card"></div><div class="skeleton-card"></div><div class="skeleton-card"></div></div>`;
        }
        html += `</div>`;
      }

      // 15. Browse by Genre
      html += `<div class="section-header"><h2 class="section-title">Browse by Genre</h2><button class="btn btn-ghost btn-sm" id="open-genres-btn">All Filters →</button></div><div id="home-genres-grid" class="genre-grid"></div>`;

      main.innerHTML = html;
      bindPosterClicks(main);

      if (data.cachedSections) {
        for (const [k, v] of Object.entries(data.cachedSections)) {
          renderTmdbSectionRow(k, v);
        }
      }

      $('inline-tmdb-form')?.addEventListener('submit', async (e) => {
        e.preventDefault();
        const key = $('inline-tmdb-key').value.trim();
        if (!key) return;
        await api('/api/v1/settings', { method: 'PATCH', body: { tmdbKey: key } });
        toast('TMDB key saved');
        loadHome(true);
      });
      $('goto-sources-btn')?.addEventListener('click', () => navigate('sources'));
      $('tmdb-refresh-btn')?.addEventListener('click', () => loadHome(true));
      $('open-genres-btn')?.addEventListener('click', () => navigate('genres'));

      if (data.tmdbConfigured) {
        api('/api/v1/tmdb/genres?mediaType=movie').then((gRes) => {
          const grid = $('home-genres-grid');
          if (!grid) return;
          grid.innerHTML = (gRes.genres || []).map((g) => `<button class="genre-card" data-gid="${g.id}">${esc(g.name)}</button>`).join('');
          grid.querySelectorAll('.genre-card').forEach((btn) => {
            btn.addEventListener('click', () => {
              state.genreFilter = { ...state.genreFilter, mediaType: 'movie', genre: btn.dataset.gid, page: 1 };
              navigate('genres');
            });
          });
        }).catch(() => {});

        // Fallback if WebSocket isn't connected: fetch sections via REST sequentially
        if (!state.ws || state.ws.readyState !== 1) {
          for (const sec of (data.sections || [])) {
            if (fetchSeq !== state.homeFetchSeq) break;
            if (data.cachedSections?.[sec.key]) continue;
            try {
              const secData = await api(`/api/v1/tmdb/section?key=${encodeURIComponent(sec.key)}&page=1`);
              if (fetchSeq === state.homeFetchSeq) renderTmdbSectionRow(sec.key, secData);
            } catch (_) {}
          }
        }
      }
    } catch (e) {
      if (fetchSeq === state.homeFetchSeq) {
        main.innerHTML = `<div class="alert alert-error">${esc(e.message)}</div>`;
      }
    }
  }

  async function openTmdbSection(key, title, page = 1) {
    state.view = 'tmdb_section';
    const main = $('main-content');
    main.innerHTML = `<p class="muted">Loading ${esc(title)}…</p>`;
    try {
      const data = await api(`/api/v1/tmdb/section?key=${encodeURIComponent(key)}&page=${page}`);
      let html = `
        <div class="section-header">
          <div style="display:flex;align-items:center;gap:12px;">
            <button class="btn btn-ghost btn-sm" id="sec-back-btn">← Home</button>
            <h2 class="section-title">${esc(data.title || title)} (Page ${data.page})</h2>
          </div>
          <div style="display:flex;gap:8px;">
            ${data.page > 1 ? `<button class="btn btn-secondary btn-sm" id="sec-prev-btn">Previous</button>` : ''}
            ${data.hasNext ? `<button class="btn btn-primary btn-sm" id="sec-next-btn">Next Page</button>` : ''}
          </div>
        </div>
        <div class="poster-grid">${(data.items || []).map((i) => renderPosterCard(i)).join('')}</div>
      `;
      main.innerHTML = html;
      bindPosterClicks(main);
      $('sec-back-btn').addEventListener('click', () => navigate('home'));
      $('sec-prev-btn')?.addEventListener('click', () => openTmdbSection(key, title, page - 1));
      $('sec-next-btn')?.addEventListener('click', () => openTmdbSection(key, title, page + 1));
    } catch (e) {
      main.innerHTML = `<div class="alert alert-error">${esc(e.message)}</div>`;
    }
  }

  async function loadGenresView() {
    const main = $('main-content');
    const f = state.genreFilter;
    main.innerHTML = `<p class="muted">Loading genres & discovery…</p>`;
    try {
      const gRes = await api(`/api/v1/tmdb/genres?mediaType=${encodeURIComponent(f.mediaType)}`);
      const genres = gRes.genres || [];
      const qs = new URLSearchParams({
        mediaType: f.mediaType,
        sortBy: f.sortBy,
        page: String(f.page),
      });
      if (f.genre) qs.set('genre', f.genre);
      if (f.language && f.language !== 'all') qs.set('language', f.language);
      if (f.year) qs.set('year', f.year);
      if (f.minRating) qs.set('minRating', f.minRating);

      const disc = await api(`/api/v1/tmdb/discover?${qs.toString()}`);

      let html = `
        <div class="section-header"><h2 class="section-title">Browse by Genre</h2></div>
        <div class="filter-bar">
          <select id="gf-media">
            <option value="movie" ${f.mediaType === 'movie' ? 'selected' : ''}>Movies</option>
            <option value="tv" ${f.mediaType === 'tv' ? 'selected' : ''}>TV Shows</option>
          </select>
          <select id="gf-genre">
            <option value="">All Genres</option>
            ${genres.map((g) => `<option value="${g.id}" ${String(f.genre) === String(g.id) ? 'selected' : ''}>${esc(g.name)}</option>`).join('')}
          </select>
          <select id="gf-lang">
            <option value="all" ${f.language === 'all' ? 'selected' : ''}>All Languages</option>
            <option value="en" ${f.language === 'en' ? 'selected' : ''}>English</option>
            <option value="hi" ${f.language === 'hi' ? 'selected' : ''}>Hindi</option>
            <option value="ml" ${f.language === 'ml' ? 'selected' : ''}>Malayalam</option>
            <option value="ta" ${f.language === 'ta' ? 'selected' : ''}>Tamil</option>
          </select>
          <input id="gf-year" type="text" inputmode="numeric" placeholder="Year (e.g. 2025)" value="${esc(f.year)}" style="width:130px;" />
          <select id="gf-rating">
            <option value="" ${!f.minRating ? 'selected' : ''}>Any Rating</option>
            <option value="6" ${f.minRating === '6' ? 'selected' : ''}>6.0+</option>
            <option value="7" ${f.minRating === '7' ? 'selected' : ''}>7.0+</option>
            <option value="8" ${f.minRating === '8' ? 'selected' : ''}>8.0+</option>
          </select>
          <select id="gf-sort">
            <option value="popularity.desc" ${f.sortBy === 'popularity.desc' ? 'selected' : ''}>Popularity</option>
            <option value="vote_average.desc" ${f.sortBy === 'vote_average.desc' ? 'selected' : ''}>Top Rated</option>
            <option value="release_date" ${f.sortBy === 'release_date' ? 'selected' : ''}>Release Date</option>
          </select>
          <button id="gf-apply" class="btn btn-primary btn-sm">Apply</button>
        </div>
        <div class="poster-grid">${(disc.items || []).map((i) => renderPosterCard(i)).join('')}</div>
        <div style="display:flex;justify-content:center;gap:12px;margin-top:20px;">
          ${disc.page > 1 ? `<button class="btn btn-secondary" id="gf-prev">Previous</button>` : ''}
          ${disc.hasNext ? `<button class="btn btn-primary" id="gf-next">Next Page</button>` : ''}
        </div>
      `;
      main.innerHTML = html;
      bindPosterClicks(main);

      const applyFilters = (nextPage = 1) => {
        state.genreFilter = {
          mediaType: $('gf-media').value,
          genre: $('gf-genre').value,
          language: $('gf-lang').value,
          year: $('gf-year').value.trim(),
          minRating: $('gf-rating').value,
          sortBy: $('gf-sort').value,
          page: nextPage,
        };
        loadGenresView();
      };
      $('gf-apply').addEventListener('click', () => applyFilters(1));
      $('gf-media').addEventListener('change', () => { state.genreFilter.genre = ''; applyFilters(1); });
      $('gf-prev')?.addEventListener('click', () => applyFilters(f.page - 1));
      $('gf-next')?.addEventListener('click', () => applyFilters(f.page + 1));
    } catch (e) {
      main.innerHTML = `<div class="alert alert-error">${esc(e.message)}</div>`;
    }
  }

  async function openTmdbDetail(mediaType, id) {
    state.view = 'tmdb_detail';
    state.activeTmdbSourceContext = null;
    const main = $('main-content');
    main.innerHTML = `<p class="muted">Loading title details…</p>`;
    try {
      const d = await api(`/api/v1/tmdb/detail?mediaType=${encodeURIComponent(mediaType)}&id=${encodeURIComponent(id)}`);
      const pills = [
        mediaType === 'tv' ? 'TV Series' : 'Movie',
        d.releaseDate,
        d.runtimeMin ? `${d.runtimeMin} min` : null,
        d.score ? `★ ${Number(d.score).toFixed(1)}` : null,
        d.originalLanguage?.toUpperCase(),
      ].filter(Boolean).map((p) => `<span class="meta-pill">${esc(p)}</span>`).join('');
      const genres = (d.genres || []).map((g) => `<span class="meta-pill">${esc(g)}</span>`).join('');
      const seasons = d.seasons || [];

      let html = `
        <div style="margin-bottom:14px;"><button class="btn btn-ghost btn-sm" id="tmdb-back-btn">← Back</button></div>
        <div class="detail-hero">
          ${d.posterUrl ? `<img class="detail-poster" src="${esc(d.posterUrl)}" alt="${esc(d.name)}" />` : ''}
          <div class="detail-info">
            <h1>${esc(d.name)}</h1>
            <div class="meta-pills">${pills}</div>
            <p>${esc(d.overview || 'No synopsis available.')}</p>
            <div class="meta-pills">${genres}</div>
            <div class="detail-actions">
              ${mediaType === 'movie' ? `<button class="btn btn-primary" id="tmdb-find-sources-btn">▶ Find Sources / Play</button>` : ''}
              <button class="btn btn-secondary" id="tmdb-manual-search-btn">Manual Source Search</button>
            </div>
          </div>
        </div>
        <div id="tmdb-sources-section"></div>
      `;

      if (mediaType === 'tv' && seasons.length) {
        html += `<div class="section-header"><h2 class="section-title">Seasons</h2></div><div class="chip-row" id="tmdb-season-chips">`;
        seasons.forEach((s, idx) => {
          html += `<button class="chip ${idx === 0 ? 'active' : ''}" data-season="${s.seasonNumber}">${esc(s.name)}</button>`;
        });
        html += `</div><div id="tmdb-episodes-grid" class="episode-grid"></div>`;
      }

      if (d.recommendations?.length) {
        html += `<div class="section-header"><h2 class="section-title">More like this</h2></div><div class="row-strip">${d.recommendations.map((r) => renderPosterCard(r)).join('')}</div>`;
      }

      main.innerHTML = html;
      bindPosterClicks(main);

      $('tmdb-back-btn').addEventListener('click', () => navigate('home'));
      $('tmdb-find-sources-btn')?.addEventListener('click', () => findSourcesForTmdb(d, null));
      $('tmdb-manual-search-btn').addEventListener('click', () => {
        state.searchQuery = d.name;
        state.searchTab = 'sources';
        navigate('search');
      });

      if (mediaType === 'tv' && seasons.length) {
        const loadSeason = async (sNum) => {
          const grid = $('tmdb-episodes-grid');
          grid.innerHTML = `<p class="muted">Loading episodes…</p>`;
          try {
            const sData = await api(`/api/v1/tmdb/season?id=${encodeURIComponent(id)}&season=${sNum}`);
            grid.innerHTML = (sData.episodes || []).map((ep) => `
              <button class="episode-card tmdb-ep-btn" data-season="${ep.season}" data-ep="${ep.episode}" data-label="${esc(ep.label)}">
                <strong>${esc(ep.label)}</strong>
                ${ep.airDate ? `<span class="muted">${esc(ep.airDate)}</span>` : ''}
              </button>
            `).join('');
            grid.querySelectorAll('.tmdb-ep-btn').forEach((btn) => {
              btn.addEventListener('click', () => {
                findSourcesForTmdb(d, {
                  season: Number(btn.dataset.season),
                  episode: Number(btn.dataset.ep),
                  label: btn.dataset.label,
                });
              });
            });
          } catch (err) {
            grid.innerHTML = `<div class="alert alert-error">${esc(err.message)}</div>`;
          }
        };
        loadSeason(seasons[0].seasonNumber);
        main.querySelectorAll('#tmdb-season-chips .chip').forEach((c) => {
          c.addEventListener('click', () => {
            main.querySelectorAll('#tmdb-season-chips .chip').forEach((x) => x.classList.remove('active'));
            c.classList.add('active');
            loadSeason(Number(c.dataset.season));
          });
        });
      }
    } catch (e) {
      main.innerHTML = `<div class="alert alert-error">${esc(e.message)}</div>`;
    }
  }

  function findSourcesForTmdb(detail, episode) {
    const sec = $('tmdb-sources-section');
    state.activeTmdbSourceContext = { detail, episode, stopped: false };
    const label = episode ? `${detail.name} (${episode.label})` : detail.name;
    sec.innerHTML = `<div class="section-header"><h2 class="section-title">Searching CINOVA extensions for "${esc(label)}"…</h2><button class="btn btn-secondary btn-sm" id="tmdb-stop-sources-btn">Stop</button></div>`;
    $('tmdb-stop-sources-btn')?.addEventListener('click', () => {
      if (state.ws?.readyState === 1) state.ws.send(JSON.stringify({ type: 'cancel_sources' }));
      if (state.activeTmdbSourceContext) state.activeTmdbSourceContext.stopped = true;
      renderTmdbSources(state.activeTmdbSourceContext, state.lastTmdbSourcesPayload || { links: [] }, true);
    });
    if (!state.ws || state.ws.readyState !== 1) {
      sec.innerHTML = `<div class="alert alert-error">WebSocket not connected. Use Manual Source Search to browse extension results.</div>`;
      return;
    }
    state.lastTmdbSourcesPayload = { links: [] };
    state.ws.send(JSON.stringify({
      type: 'find_sources',
      title: detail.name,
      originalTitle: detail.originalTitle,
      year: detail.year,
      mediaType: detail.mediaType,
      season: episode?.season || null,
      episode: episode?.episode || null,
      token: state.token,
    }));
  }

  function renderTmdbSources(ctx, payload, done) {
    const sec = $('tmdb-sources-section');
    if (!sec) return;
    if (ctx?.stopped && !done) return;
    state.lastTmdbSourcesPayload = payload;
    const links = payload.links || [];
    const prog = `(${payload.searchedProviders || 0}/${payload.totalProviders || 0} providers)`;
    const stopBtn = !done ? `<button class="btn btn-secondary btn-sm" id="tmdb-stop-sources-btn">Stop</button>` : '';
    if (!links.length) {
      sec.innerHTML = done
        ? `<div class="alert alert-info">No automatic extension match found ${esc(prog)}. Try <strong>Manual Source Search</strong> above.</div>`
        : `<div class="section-header"><h2 class="section-title">Searching CINOVA extensions… ${esc(prog)}</h2>${stopBtn}</div>`;
      $('tmdb-stop-sources-btn')?.addEventListener('click', () => {
        if (state.ws?.readyState === 1) state.ws.send(JSON.stringify({ type: 'cancel_sources' }));
        if (ctx) ctx.stopped = true;
        renderTmdbSources(ctx, payload, true);
      });
      return;
    }
    let html = `<div class="section-header"><h2 class="section-title">Available Sources (${links.length}) ${done ? '' : esc(prog)}</h2>${stopBtn}</div><div class="link-list">`;
    links.forEach((l, i) => {
      html += `
        <div class="link-row">
          <div>
            <strong>${esc(l.name || l.source)}</strong>
            <div class="muted">${esc([l.api, l.qualityLabel, l.formatLabel, l.source].filter(Boolean).join(' · '))}</div>
          </div>
          <button class="btn btn-primary btn-sm tmdb-play-src-btn" data-idx="${i}">Play in Browser</button>
        </div>
      `;
    });
    html += `</div>`;
    sec.innerHTML = html;

    $('tmdb-stop-sources-btn')?.addEventListener('click', () => {
      if (state.ws?.readyState === 1) state.ws.send(JSON.stringify({ type: 'cancel_sources' }));
      if (ctx) ctx.stopped = true;
      renderTmdbSources(ctx, payload, true);
    });

    sec.querySelectorAll('.tmdb-play-src-btn').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const l = links[Number(btn.dataset.idx)];
        btn.disabled = true;
        btn.textContent = 'Starting…';
        try {
          const title = ctx.episode ? `${ctx.detail.name} — ${ctx.episode.label}` : ctx.detail.name;
          const resolved = await api('/api/v1/playback/resolve', {
            method: 'POST',
            body: {
              api: l.api,
              data: l.data,
              title,
              linkIndex: l.index,
              poster: ctx.detail.posterUrl,
            },
          });
          if (!resolved.playable) {
            toast(resolved.unsupportedReason || 'Unsupported stream in browser');
          } else {
            openVideoPlayer({
              title,
              meta: `${l.api} · ${resolved.format.toUpperCase()}`,
              proxyUrl: resolved.proxyUrl,
              format: resolved.format,
              subtitles: resolved.subtitles || payload.subtitles || [],
            });
          }
        } catch (err) {
          toast(err.message);
        } finally {
          btn.disabled = false;
          btn.textContent = 'Play in Browser';
        }
      });
    });
  }

  async function loadExtensionHome(refresh = false) {
    const main = $('main-content');
    const fetchSeq = (state.homeFetchSeq = (state.homeFetchSeq || 0) + 1);
    window.__cinovaPerf.home = { start: performance.now(), firstContentMs: 0, fullMs: 0 };
    if (!main.querySelector('#home-rows-container')) {
      main.innerHTML = `<p class="muted">Loading extension sources…</p>`;
    }
    try {
      const qs = new URLSearchParams();
      qs.set('progressive', 'true');
      if (state.activeProvider) qs.set('provider', state.activeProvider);
      if (refresh) qs.set('refresh', 'true');
      const data = await api(`/api/v1/home?${qs.toString()}`);
      if (fetchSeq !== state.homeFetchSeq) return;

      state.homeRequestId = data.requestId || 0;
      state.activeProvider = data.activeProvider || '';

      let html = `<div class="section-header"><h2 class="section-title">Extension Sources</h2></div>`;
      if (data.providers?.length) {
        html += `<div class="chip-row" id="provider-chips">`;
        for (const p of data.providers) {
          const active = p.name === state.activeProvider ? 'active' : '';
          html += `<button class="chip ${active}" data-provider="${esc(p.name)}">${esc(p.name)}</button>`;
        }
        html += `<button class="chip" id="home-refresh-btn">Refresh</button></div>`;
      } else {
        html += `<div class="alert alert-info">No video extensions enabled yet. Open <strong>Extensions</strong> to enable or sync a repository.</div>`;
      }

      html += `<div id="home-loading-status" class="muted" style="margin:8px 0;">${data.loading ? `Loading ${esc(state.activeProvider)} rows…` : ''}</div>`;
      html += `<div id="home-rows-container"></div>`;

      main.innerHTML = html;
      bindPosterClicks(main);
      if (data.rows?.length) {
        renderHomeRows(data.rows);
      }

      main.querySelectorAll('#provider-chips .chip[data-provider]').forEach((c) => {
        c.addEventListener('click', () => {
          state.activeProvider = c.dataset.provider;
          loadExtensionHome(false);
        });
      });
      $('home-refresh-btn')?.addEventListener('click', () => loadExtensionHome(true));
    } catch (e) {
      if (fetchSeq === state.homeFetchSeq) {
        main.innerHTML = `<div class="alert alert-error">${esc(e.message)}</div>`;
      }
    }
  }

  function renderSearchPage() {
    const main = $('main-content');
    const isTmdb = state.searchTab !== 'sources';
    main.innerHTML = `
      <div class="section-header"><h2 class="section-title">Search</h2><span id="search-status" class="muted"></span></div>
      <div class="tab-row">
        <button class="tab-btn ${isTmdb ? 'active' : ''}" id="tab-search-tmdb">TMDB Discovery</button>
        <button class="tab-btn ${!isTmdb ? 'active' : ''}" id="tab-search-sources">CINOVA Sources</button>
      </div>
      <form id="page-search-form" class="topbar-search" style="max-width:720px;margin-bottom:14px;flex-wrap:wrap;">
        <input id="page-search-input" type="search" value="${esc(state.searchQuery)}" placeholder="${isTmdb ? 'Search TMDB movies & TV shows…' : 'Search installed CINOVA extensions…'}" />
        ${isTmdb ? `
          <select id="search-lang-filter">
            <option value="all">All Languages</option>
            <option value="en">English</option>
            <option value="hi">Hindi</option>
            <option value="ml">Malayalam</option>
            <option value="ta">Tamil</option>
          </select>
        ` : ''}
        <button type="submit" class="btn btn-primary">Search</button>
      </form>
      <div id="search-results" class="poster-grid"></div>
    `;
    $('tab-search-tmdb').addEventListener('click', () => { state.searchTab = 'tmdb'; renderSearchPage(); });
    $('tab-search-sources').addEventListener('click', () => { state.searchTab = 'sources'; renderSearchPage(); });
    $('page-search-form').addEventListener('submit', (e) => {
      e.preventDefault();
      state.searchQuery = $('page-search-input').value.trim();
      executeSearch();
    });
    if (state.searchQuery) executeSearch();
    else $('page-search-input').focus();
  }

  async function executeSearch() {
    const q = state.searchQuery;
    if (!q) return;
    $('search-status').textContent = `Searching "${q}"…`;
    $('search-results').innerHTML = '';

    if (state.searchTab !== 'sources') {
      try {
        const lang = $('search-lang-filter')?.value || 'all';
        const data = await api(`/api/v1/tmdb/search?q=${encodeURIComponent(q)}&language=${encodeURIComponent(lang)}`);
        const items = data.items || [];
        $('search-results').innerHTML = items.length ? items.map((i) => renderPosterCard(i)).join('') : `<p class="muted">No TMDB matches found.</p>`;
        bindPosterClicks($('search-results'));
        $('search-status').textContent = `${items.length} TMDB results for "${q}"`;
      } catch (e) {
        $('search-status').textContent = e.message;
      }
      return;
    }

    if (state.ws && state.ws.readyState === 1) {
      state.ws.send(JSON.stringify({ type: 'search', query: q, api: state.searchProvider, token: state.token }));
      return;
    }

    try {
      const data = await api(`/api/v1/search?q=${encodeURIComponent(q)}`);
      renderSearchResults(data);
      $('search-status').textContent = `${data.items.length} results for "${q}"`;
    } catch (e) {
      $('search-status').textContent = e.message;
    }
  }

  function renderSearchResults(payload) {
    const container = $('search-results');
    if (!container) return;
    const items = payload.items || [];
    if (!items.length) {
      container.innerHTML = `<p class="muted">No results yet…</p>`;
      return;
    }
    container.innerHTML = items.map((r) => renderPosterCard(r.item, { sub: (r.sources || []).join(', ') })).join('');
    bindPosterClicks(container);
    if (payload.api) {
      $('search-status').textContent = `Streaming results (${items.length}) · latest: ${payload.api}`;
    }
  }

  async function openDetail(apiName, url) {
    state.view = 'detail';
    const main = $('main-content');
    main.innerHTML = `<p class="muted">Loading details…</p>`;
    try {
      const d = await api(`/api/v1/detail?api=${encodeURIComponent(apiName)}&url=${encodeURIComponent(url)}`);
      state.detail = d;
      state.selectedVersion = d.versions?.[0]?.name || '';
      renderDetail(d);
    } catch (e) {
      main.innerHTML = `<div class="alert alert-error">${esc(e.message)}</div>`;
    }
  }

  function renderDetail(d) {
    const main = $('main-content');
    const pills = [
      d.type,
      d.year,
      d.durationMin ? `${d.durationMin} min` : null,
      d.score ? `★ ${d.score.toFixed(1)}` : null,
      d.contentRating,
      d.api,
    ].filter(Boolean).map((p) => `<span class="meta-pill">${esc(p)}</span>`).join('');

    const tags = (d.tags || []).slice(0, 8).map((t) => `<span class="meta-pill">${esc(t)}</span>`).join('');
    const bm = d.bookmark || {};
    const versions = d.versions || [];
    const activeVer = versions.find((v) => v.name === state.selectedVersion) || versions[0];
    const episodes = activeVer?.episodes || [];

    let html = `
      <div style="margin-bottom:14px;"><button class="btn btn-ghost btn-sm" id="detail-back-btn">← Back</button></div>
      <div class="detail-hero">
        ${d.posterUrl ? `<img class="detail-poster" src="${esc(d.posterUrl)}" alt="${esc(d.name)}" />` : ''}
        <div class="detail-info">
          <h1>${esc(d.name)}</h1>
          <div class="meta-pills">${pills}</div>
          <p>${esc(d.plot || 'No synopsis available.')}</p>
          <div class="meta-pills">${tags}</div>
          <div class="detail-actions">
            ${d.playData ? `<button class="btn btn-primary" id="play-movie-btn">▶ Play</button>` : ''}
            <button class="btn btn-secondary" id="watchlist-btn">${bm.saved ? '✓ In Watchlist' : '+ Watchlist'}</button>
            <button class="btn btn-secondary" id="fav-btn">${bm.favorite ? '★ Favorited' : '☆ Favorite'}</button>
          </div>
          ${d.unsupportedReason ? `<div class="alert alert-info">${esc(d.unsupportedReason)}</div>` : ''}
        </div>
      </div>
      <div id="links-section"></div>
    `;

    if (versions.length > 1) {
      html += `<div class="section-header"><h2 class="section-title">Versions</h2></div><div class="chip-row">`;
      for (const v of versions) {
        html += `<button class="chip ${v.name === activeVer.name ? 'active' : ''}" data-ver="${esc(v.name)}">${esc(v.name || 'Default')}</button>`;
      }
      html += `</div>`;
    }

    if (episodes.length) {
      html += `<div class="section-header"><h2 class="section-title">Episodes (${episodes.length})</h2></div><div class="episode-grid">`;
      for (const ep of episodes) {
        const pct = ep.progressFraction > 0 ? Math.min(100, Math.round(ep.progressFraction * 100)) : 0;
        html += `
          <button class="episode-card" data-ep-data="${esc(ep.data)}" data-ep-label="${esc(ep.label)}">
            <strong>${esc(ep.label)}</strong>
            ${ep.name && ep.name !== ep.label ? `<span class="muted">${esc(ep.name)}</span>` : ''}
            ${pct > 0 ? `<div class="progress-bar"><div class="progress-fill" style="width:${pct}%"></div></div>` : ''}
          </button>
        `;
      }
      html += `</div>`;
    }

    if (d.recommendations?.length) {
      html += `<div class="section-header"><h2 class="section-title">More like this</h2></div><div class="row-strip">`;
      for (const r of d.recommendations) html += renderPosterCard(r);
      html += `</div>`;
    }

    main.innerHTML = html;
    bindPosterClicks(main);

    $('detail-back-btn').addEventListener('click', () => navigate('home'));
    $('play-movie-btn')?.addEventListener('click', () => loadLinksFor(d, null));
    $('watchlist-btn').addEventListener('click', async () => {
      const res = await api('/api/v1/watchlist/toggle', {
        method: 'POST',
        body: { api: d.api, url: d.url, name: d.name, posterUrl: d.posterUrl, type: d.type, action: 'watchLater' },
      });
      $('watchlist-btn').textContent = res.saved ? '✓ In Watchlist' : '+ Watchlist';
      toast(res.saved ? 'Added to Watchlist' : 'Removed from Watchlist');
    });
    $('fav-btn').addEventListener('click', async () => {
      const res = await api('/api/v1/watchlist/toggle', {
        method: 'POST',
        body: { api: d.api, url: d.url, name: d.name, posterUrl: d.posterUrl, type: d.type, action: 'favorite' },
      });
      $('fav-btn').textContent = res.favorite ? '★ Favorited' : '☆ Favorite';
    });

    main.querySelectorAll('.chip[data-ver]').forEach((c) => {
      c.addEventListener('click', () => {
        state.selectedVersion = c.dataset.ver;
        renderDetail(d);
      });
    });

    main.querySelectorAll('.episode-card').forEach((epBtn) => {
      epBtn.addEventListener('click', () => {
        loadLinksFor(d, { data: epBtn.dataset.epData, label: epBtn.dataset.epLabel });
      });
    });
  }

  async function loadLinksFor(detail, episode) {
    const targetData = episode ? episode.data : detail.playData;
    const sec = $('links-section');
    state.activeLinksContext = { detail, episode, targetData };
    window.__cinovaPerf.playback = { linksStart: performance.now() };
    sec.innerHTML = `<div class="section-header"><h2 class="section-title">Resolving streams…</h2></div>`;

    if (state.ws && state.ws.readyState === 1) {
      state.ws.send(JSON.stringify({ type: 'links', api: detail.api, data: targetData, token: state.token }));
      return;
    }

    try {
      const data = await api(`/api/v1/links?api=${encodeURIComponent(detail.api)}&data=${encodeURIComponent(targetData)}`);
      renderLinksList(detail, episode, data, true);
    } catch (e) {
      sec.innerHTML = `<div class="alert alert-error">${esc(e.message)}</div>`;
    }
  }

  function renderLinksList(detail, episode, data, done) {
    const targetData = episode ? episode.data : detail.playData;
    const sec = $('links-section');
    if (!sec) return;
    if (!data.links?.length) {
      if (done) {
        sec.innerHTML = `<div class="alert alert-error">${esc(data.error || 'No playable streams found from this provider.')}</div>`;
      }
      return;
    }
    if (!window.__cinovaPerf.playback.firstLinkMs && window.__cinovaPerf.playback.linksStart) {
      window.__cinovaPerf.playback.firstLinkMs = Math.round(performance.now() - window.__cinovaPerf.playback.linksStart);
    }
    const statusText = done ? '' : ' <span class="muted">(finding more…)</span>';
    let html = `<div class="section-header"><h2 class="section-title">Available Streams (${data.links.length})${statusText}</h2></div><div class="link-list">`;
    for (const l of data.links) {
      html += `
        <div class="link-row">
          <div>
            <strong>${esc(l.name || l.source)}</strong>
            <div class="muted">${esc([l.qualityLabel, l.formatLabel, l.source].filter(Boolean).join(' · '))}</div>
          </div>
          <button class="btn btn-primary btn-sm play-link-btn" data-index="${l.index}">Play in Browser</button>
        </div>
      `;
    }
    html += `</div>`;
    sec.innerHTML = html;

    $('tmdb-stop-sources-btn')?.addEventListener('click', () => {
      if (state.ws?.readyState === 1) state.ws.send(JSON.stringify({ type: 'cancel_sources' }));
      if (ctx) ctx.stopped = true;
      renderTmdbSources(ctx, payload, true);
    });

    sec.querySelectorAll('.play-link-btn').forEach((btn) => {
      btn.addEventListener('click', async () => {
        btn.disabled = true;
        btn.textContent = 'Starting…';
        const resolveStart = performance.now();
        try {
          const title = episode ? `${detail.name} — ${episode.label}` : detail.name;
          const resolved = await api('/api/v1/playback/resolve', {
            method: 'POST',
            body: {
              api: detail.api,
              data: targetData,
              title,
              linkIndex: Number(btn.dataset.index),
              poster: detail.posterUrl,
            },
          });
          window.__cinovaPerf.playback.resolveMs = Math.round(performance.now() - resolveStart);
          if (!resolved.playable) {
            toast(resolved.unsupportedReason || 'Stream is not supported in browser.');
            sec.insertAdjacentHTML('afterbegin', `<div class="alert alert-error">${esc(resolved.unsupportedReason || 'Unsupported stream')}</div>`);
          } else {
            openVideoPlayer({
              title,
              meta: `${detail.api} · ${resolved.format.toUpperCase()}`,
              proxyUrl: resolved.proxyUrl,
              format: resolved.format,
              subtitles: resolved.subtitles || [],
              detail,
              episode,
              resumeMs: detail.history?.episodeData === targetData ? detail.history.positionMs : 0,
            });
          }
        } catch (e) {
          toast(e.message);
        } finally {
          btn.disabled = false;
          btn.textContent = 'Play in Browser';
        }
      });
    });
  }

  function openVideoPlayer(cfg) {
    const modal = $('player-modal');
    const video = $('video-el');
    const errBox = $('player-error');
    const subSelect = $('player-subs');

    errBox.classList.add('hidden');
    $('player-title').textContent = cfg.title;
    $('player-meta').textContent = cfg.meta || '';
    state.playingContext = cfg;

    if (state.hls) {
      state.hls.destroy();
      state.hls = null;
    }
    video.pause();
    video.removeAttribute('src');
    video.querySelectorAll('track').forEach((t) => t.remove());

    subSelect.innerHTML = `<option value="-1">Subtitles: Off</option>`;
    (cfg.subtitles || []).forEach((s, idx) => {
      const track = document.createElement('track');
      track.kind = 'subtitles';
      track.label = s.language || `Track ${idx + 1}`;
      track.srclang = s.langTag || 'en';
      track.src = s.url;
      video.appendChild(track);
      const opt = document.createElement('option');
      opt.value = String(idx);
      opt.textContent = track.label;
      subSelect.appendChild(opt);
    });

    subSelect.onchange = () => {
      const idx = Number(subSelect.value);
      for (let i = 0; i < video.textTracks.length; i++) {
        video.textTracks[i].mode = i === idx ? 'showing' : 'disabled';
      }
    };

    $('player-speed').onchange = () => {
      video.playbackRate = Number($('player-speed').value || '1');
    };

    const showPlayerError = (msg) => {
      errBox.textContent = msg;
      errBox.classList.remove('hidden');
    };

    video.onerror = () => {
      const code = video.error?.code;
      const msg = code === 4
        ? 'Format or codec not supported by this browser (e.g., HEVC/MKV/AC-3). Try another stream link or play on the Android app.'
        : 'Video playback failed. Try selecting another stream source.';
      showPlayerError(msg);
    };

    const playerStart = performance.now();
    window.__cinovaPerf.playback.playerInitAt = playerStart;
    video.onloadedmetadata = () => {
      window.__cinovaPerf.playback.loadedMetadataMs = Math.round(performance.now() - playerStart);
      if (cfg.resumeMs > 5000) video.currentTime = cfg.resumeMs / 1000;
    };
    video.oncanplay = () => {
      window.__cinovaPerf.playback.canPlayMs = Math.round(performance.now() - playerStart);
    };
    video.onplaying = () => {
      if (!window.__cinovaPerf.playback.playingMs) {
        window.__cinovaPerf.playback.playingMs = Math.round(performance.now() - playerStart);
      }
    };

    if (cfg.format === 'hls' && window.Hls && window.Hls.isSupported()) {
      const hls = new window.Hls({
        enableWorker: true,
        maxBufferLength: 15,
        maxMaxBufferLength: 30,
        startFragPrefetch: true,
      });
      state.hls = hls;
      hls.loadSource(cfg.proxyUrl);
      hls.attachMedia(video);
      hls.on(window.Hls.Events.MANIFEST_PARSED, () => {
        window.__cinovaPerf.playback.manifestParsedMs = Math.round(performance.now() - playerStart);
        video.play().catch(() => {});
      });
      hls.on(window.Hls.Events.ERROR, (_, data) => {
        if (data.fatal) {
          showPlayerError(`HLS playback error (${data.details || data.type}). Try another stream link.`);
        }
      });
    } else {
      video.src = cfg.proxyUrl;
      video.play().catch(() => {});
    }

    modal.classList.remove('hidden');
    clearInterval(state.progressTimer);
    if (cfg.detail) {
      state.progressTimer = setInterval(() => syncProgress(false), 10000);
    }
  }

  async function syncProgress(closing) {
    const ctx = state.playingContext;
    const video = $('video-el');
    if (!ctx?.detail || !video || !video.duration || Number.isNaN(video.duration)) return;
    try {
      await api('/api/v1/history/progress', {
        method: 'POST',
        body: {
          api: ctx.detail.api,
          url: ctx.detail.url,
          name: ctx.detail.name,
          posterUrl: ctx.detail.posterUrl,
          type: ctx.detail.type,
          version: state.selectedVersion,
          episodeData: ctx.episode?.data || null,
          episodeLabel: ctx.episode?.label || null,
          positionMs: Math.round(video.currentTime * 1000),
          durationMs: Math.round(video.duration * 1000),
        },
      });
    } catch (_) {}
    if (closing) state.playingContext = null;
  }

  function closeVideoPlayer() {
    clearInterval(state.progressTimer);
    syncProgress(true);
    const video = $('video-el');
    video.pause();
    if (state.hls) {
      state.hls.destroy();
      state.hls = null;
    }
    video.removeAttribute('src');
    $('player-modal').classList.add('hidden');
  }

  async function loadWatchlist() {
    const main = $('main-content');
    main.innerHTML = `<p class="muted">Loading watchlist…</p>`;
    const data = await api('/api/v1/watchlist');
    const items = data.items || [];
    if (!items.length) {
      main.innerHTML = `<div class="section-header"><h2 class="section-title">Watchlist</h2></div><p class="muted">Your watchlist is empty.</p>`;
      return;
    }
    main.innerHTML = `<div class="section-header"><h2 class="section-title">Watchlist (${items.length})</h2></div><div class="poster-grid">${items.map((b) => renderPosterCard(b, { sub: b.statusLabel })).join('')}</div>`;
    bindPosterClicks(main);
  }

  async function loadHistory() {
    const main = $('main-content');
    main.innerHTML = `<p class="muted">Loading watch history…</p>`;
    const data = await api('/api/v1/history');
    const entries = data.entries || [];
    let html = `<div class="section-header"><h2 class="section-title">Watch History</h2>`;
    if (entries.length) html += `<button class="btn btn-ghost btn-sm" id="clear-history-btn">Clear all</button>`;
    html += `</div>`;
    if (!entries.length) {
      main.innerHTML = `${html}<p class="muted">No watch history yet.</p>`;
      return;
    }
    html += `<div class="poster-grid">${entries.map((e) => renderPosterCard(e, { fraction: e.fraction, sub: e.episodeLabel || e.api })).join('')}</div>`;
    main.innerHTML = html;
    bindPosterClicks(main);
    $('clear-history-btn')?.addEventListener('click', async () => {
      await api('/api/v1/history?all=true', { method: 'DELETE' });
      loadHistory();
    });
  }

  async function loadLibrary() {
    const main = $('main-content');
    main.innerHTML = `<p class="muted">Loading device library…</p>`;
    const data = await api('/api/v1/library');
    if (!data.enabled) {
      main.innerHTML = `<div class="alert alert-info">Local device library sharing is disabled in CINOVA Android Settings → Web server.</div>`;
      return;
    }
    const videos = data.videos || [];
    if (!videos.length) {
      main.innerHTML = `<div class="section-header"><h2 class="section-title">Device Library</h2></div><p class="muted">No local videos found on the Android device.</p>`;
      return;
    }
    let html = `<div class="section-header"><h2 class="section-title">Device Library (${videos.length})</h2></div><div class="poster-grid">`;
    for (const v of videos) {
      html += `
        <button class="card local-video-card" data-stream="${esc(v.streamUrl)}" data-title="${esc(v.title)}" data-meta="${esc(v.resolution)} · ${esc(v.folderName)}">
          <div class="card-poster card-poster-wide" style="display:flex;align-items:center;justify-content:center;color:var(--gold);font-weight:700;">LOCAL VIDEO</div>
          <div class="card-body">
            <div class="card-title">${esc(v.title)}</div>
            <div class="card-sub">${esc(v.resolution)} · ${esc(v.folderName)}</div>
          </div>
        </button>
      `;
    }
    html += `</div>`;
    main.innerHTML = html;
    main.querySelectorAll('.local-video-card').forEach((card) => {
      card.addEventListener('click', () => {
        openVideoPlayer({
          title: card.dataset.title,
          meta: card.dataset.meta,
          proxyUrl: card.dataset.stream,
          format: 'progressive',
          subtitles: [],
        });
      });
    });
  }

  async function loadExtensions() {
    const main = $('main-content');
    main.innerHTML = `<p class="muted">Loading extensions…</p>`;
    const data = await api('/api/v1/extensions');
    let html = `
      <div class="section-header">
        <h2 class="section-title">Extensions (${data.enabledCount} enabled)</h2>
        <button class="btn btn-primary btn-sm" id="sync-ext-btn">Sync Repositories</button>
      </div>
      <div class="alert alert-info" style="margin-bottom:16px;">${esc(data.capabilities?.androidOnlyReason || '')}</div>
      <div class="panel">
        <strong>Add CloudStream Repository</strong>
        <form id="add-repo-form" style="display:flex;gap:8px;flex-wrap:wrap;">
          <input id="repo-url-input" type="url" placeholder="https://example.com/repo.json" style="flex:1;min-width:220px;" required />
          <button type="submit" class="btn btn-secondary">Add Repo</button>
        </form>
      </div>
      <div class="panel">
        <strong>Installed Extensions (${data.installed.length})</strong>
    `;
    for (const ext of data.installed) {
      html += `
        <div class="setting-row">
          <div>
            <strong>${esc(ext.name)}</strong> <span class="muted">v${ext.version} · ${esc(ext.lang || 'all')} · ${esc(ext.repoName)}</span>
            ${ext.error ? `<div class="muted" style="color:#ff8a80;">${esc(ext.error)}</div>` : ''}
          </div>
          <button class="btn btn-sm ${ext.enabled ? 'btn-primary' : 'btn-secondary'} toggle-ext-btn" data-key="${esc(ext.key)}" data-enabled="${ext.enabled}">
            ${ext.enabled ? 'Enabled' : 'Disabled'}
          </button>
        </div>
      `;
    }
    html += `</div>`;
    main.innerHTML = html;

    $('sync-ext-btn').addEventListener('click', async () => {
      toast('Syncing repositories…');
      await api('/api/v1/extensions/sync', { method: 'POST' });
      loadExtensions();
    });
    $('add-repo-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      try {
        await api('/api/v1/extensions/repos', { method: 'POST', body: { url: $('repo-url-input').value.trim() } });
        toast('Repository added');
        loadExtensions();
      } catch (err) { toast(err.message); }
    });
    main.querySelectorAll('.toggle-ext-btn').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const next = btn.dataset.enabled !== 'true';
        await api('/api/v1/extensions/toggle', { method: 'POST', body: { key: btn.dataset.key, enabled: next } });
        loadExtensions();
      });
    });
  }

  async function loadProfiles() {
    const main = $('main-content');
    const data = await api('/api/v1/profiles');
    let html = `<div class="section-header"><h2 class="section-title">Profiles</h2></div><div class="panel">`;
    for (const p of data.profiles) {
      const isCur = p.id === data.currentId;
      html += `
        <div class="setting-row">
          <div style="display:flex;align-items:center;gap:12px;">
            <span class="profile-avatar">${esc(p.initial)}</span>
            <div>
              <strong>${esc(p.name)}</strong>
              <div class="muted">${esc(p.contentMode)} ${p.hasPin ? '· PIN locked' : ''}</div>
            </div>
          </div>
          <button class="btn btn-sm ${isCur ? 'btn-primary' : 'btn-secondary'} select-prof-btn" data-id="${esc(p.id)}" data-pin="${p.hasPin}">
            ${isCur ? 'Active' : 'Switch'}
          </button>
        </div>
      `;
    }
    html += `</div>`;
    main.innerHTML = html;

    main.querySelectorAll('.select-prof-btn').forEach((btn) => {
      btn.addEventListener('click', async () => {
        let pin = '';
        if (btn.dataset.pin === 'true') {
          pin = window.prompt('Enter profile PIN:') || '';
        }
        try {
          await api('/api/v1/profiles/select', { method: 'POST', body: { id: btn.dataset.id, pin } });
          await loadProfileChip();
          loadProfiles();
          toast('Profile switched');
        } catch (err) { toast(err.message); }
      });
    });
  }

  async function loadSettings() {
    const main = $('main-content');
    const data = await api('/api/v1/settings');
    const pb = data.playback || {};
    const srv = data.server || {};
    const tvOn = document.body.classList.contains('tv-mode');

    main.innerHTML = `
      <div class="section-header"><h2 class="section-title">Settings</h2></div>
      <div class="panel">
        <strong>Browser & Playback Preferences</strong>
        <div class="setting-row">
          <div><strong>TV Remote Mode</strong><div class="muted">Larger cards and high-contrast focus rings for Smart TVs</div></div>
          <button class="btn btn-sm ${tvOn ? 'btn-primary' : 'btn-secondary'}" id="set-tv-btn">${tvOn ? 'On' : 'Off'}</button>
        </div>
        <div class="setting-row">
          <div><strong>Skip Intro / Outro</strong><div class="muted">Synced with CINOVA Android settings</div></div>
          <button class="btn btn-sm ${pb.skipIntro ? 'btn-primary' : 'btn-secondary'}" id="set-skip-btn">${pb.skipIntro ? 'On' : 'Off'}</button>
        </div>
        <div class="setting-row">
          <div><strong>Show 18+ Content</strong><div class="muted">Applies to this Android host</div></div>
          <button class="btn btn-sm ${pb.adult ? 'btn-primary' : 'btn-secondary'}" id="set-adult-btn">${pb.adult ? 'On' : 'Off'}</button>
        </div>
      </div>
      <div class="panel">
        <strong>Android Host Information</strong>
        <div class="muted">Host: ${esc(srv.host)}:${esc(srv.port)} · Connected clients: ${srv.activeClients}</div>
        <div class="muted">Android-only features (not available in browsers): ${(data.androidOnlyFeatures || []).map(esc).join(', ')}</div>
        <div><button class="btn btn-secondary btn-sm" id="logout-btn">Disconnect / Log out</button></div>
      </div>
    `;

    $('set-tv-btn').addEventListener('click', () => {
      document.body.classList.toggle('tv-mode');
      localStorage.setItem(STORAGE_TV, document.body.classList.contains('tv-mode') ? '1' : '0');
      loadSettings();
    });
    $('set-skip-btn').addEventListener('click', async () => {
      await api('/api/v1/settings', { method: 'PATCH', body: { skipIntro: !pb.skipIntro } });
      loadSettings();
    });
    $('set-adult-btn').addEventListener('click', async () => {
      await api('/api/v1/settings', { method: 'PATCH', body: { adult: !pb.adult } });
      loadSettings();
    });
    $('logout-btn').addEventListener('click', async () => {
      try { await api('/api/v1/auth/logout', { method: 'POST' }); } catch (_) {}
      saveToken('');
      showAuth('Disconnected. Enter PIN to reconnect.');
    });
  }

  // --- Global Listeners ---

  $('auth-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    $('auth-error').classList.add('hidden');
    try {
      const res = await api('/api/v1/auth/login', { method: 'POST', body: { pin: $('pin-input').value.trim() } });
      saveToken(res.token);
      showApp();
      navigate('home');
    } catch (err) {
      $('auth-error').textContent = err.message;
      $('auth-error').classList.remove('hidden');
    }
  });

  document.querySelectorAll('.nav-item').forEach((btn) => {
    btn.addEventListener('click', () => navigate(btn.dataset.view));
  });

  $('topbar-search-form').addEventListener('submit', (e) => {
    e.preventDefault();
    state.searchQuery = $('topbar-search-input').value.trim();
    navigate('search');
  });

  $('tv-mode-btn').addEventListener('click', () => {
    document.body.classList.toggle('tv-mode');
    localStorage.setItem(STORAGE_TV, document.body.classList.contains('tv-mode') ? '1' : '0');
    toast(document.body.classList.contains('tv-mode') ? 'TV Remote Mode enabled' : 'Desktop Mode enabled');
  });

  $('profile-chip-btn').addEventListener('click', () => navigate('profiles'));
  $('player-close-btn').addEventListener('click', closeVideoPlayer);
  $('retry-connect-btn').addEventListener('click', () => window.location.reload());

  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && !$('player-modal').classList.contains('hidden')) {
      closeVideoPlayer();
    } else if (e.key === '/' && document.activeElement?.tagName !== 'INPUT') {
      e.preventDefault();
      $('topbar-search-input').focus();
    }
  });

  bootstrap();
})();
