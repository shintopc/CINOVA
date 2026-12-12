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
    activeLinksContext: null,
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
      case 'search': renderSearchPage(); break;
      case 'watchlist': loadWatchlist(); break;
      case 'history': loadHistory(); break;
      case 'library': loadLibrary(); break;
      case 'extensions': loadExtensions(); break;
      case 'profiles': loadProfiles(); break;
      case 'settings': loadSettings(); break;
      default: loadHome();
    }
  }

  function renderPosterCard(item, opts = {}) {
    const progress = opts.fraction > 0 ? `<div class="progress-bar"><div class="progress-fill" style="width:${Math.min(100, Math.round(opts.fraction * 100))}%"></div></div>` : '';
    const sub = opts.sub || [item.type, item.quality, item.api].filter(Boolean).join(' · ');
    const poster = item.posterUrl ? `<img class="card-poster ${opts.wide ? 'card-poster-wide' : ''}" src="${esc(item.posterUrl)}" alt="${esc(item.name)}" loading="lazy" />`
      : `<div class="card-poster ${opts.wide ? 'card-poster-wide' : ''}"></div>`;
    return `
      <button class="card" data-api="${esc(item.api)}" data-url="${esc(item.url)}" data-name="${esc(item.name)}">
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

  async function loadHome(refresh = false) {
    const main = $('main-content');
    const fetchSeq = (state.homeFetchSeq = (state.homeFetchSeq || 0) + 1);
    window.__cinovaPerf.home = { start: performance.now(), firstContentMs: 0, fullMs: 0 };
    if (!main.querySelector('#home-rows-container')) {
      main.innerHTML = `<p class="muted">Loading CINOVA home…</p>`;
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

      let html = '';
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

      if (data.continueWatching?.length) {
        html += `<div class="section-header"><h2 class="section-title">Continue Watching</h2></div><div class="row-strip">`;
        for (const e of data.continueWatching) {
          html += renderPosterCard(e, { fraction: e.fraction, sub: e.episodeLabel || e.api });
        }
        html += `</div>`;
      }

      if (data.watchlist?.length) {
        html += `<div class="section-header"><h2 class="section-title">Watchlist</h2></div><div class="row-strip">`;
        for (const b of data.watchlist) {
          html += renderPosterCard(b, { sub: b.statusLabel || b.api });
        }
        html += `</div>`;
      }

      html += `<div id="home-loading-status" class="muted" style="margin:8px 0;">${data.loading ? `Loading ${esc(state.activeProvider)} rows…` : ''}</div>`;
      html += `<div id="home-rows-container"></div>`;

      main.innerHTML = html;
      bindPosterClicks(main);
      if (data.rows?.length) {
        renderHomeRows(data.rows);
      }
      if (!data.loading) {
        window.__cinovaPerf.home.fullMs = Math.round(performance.now() - window.__cinovaPerf.home.start);
      }

      main.querySelectorAll('#provider-chips .chip[data-provider]').forEach((c) => {
        c.addEventListener('click', () => {
          state.activeProvider = c.dataset.provider;
          loadHome(false);
        });
      });
      $('home-refresh-btn')?.addEventListener('click', () => loadHome(true));
    } catch (e) {
      if (fetchSeq === state.homeFetchSeq) {
        main.innerHTML = `<div class="alert alert-error">${esc(e.message)}</div>`;
      }
    }
  }

  function renderSearchPage() {
    const main = $('main-content');
    main.innerHTML = `
      <div class="section-header"><h2 class="section-title">Search</h2><span id="search-status" class="muted"></span></div>
      <form id="page-search-form" class="topbar-search" style="max-width:640px;margin-bottom:18px;">
        <input id="page-search-input" type="search" value="${esc(state.searchQuery)}" placeholder="Search movies, series, anime…" />
        <button type="submit" class="btn btn-primary">Search</button>
      </form>
      <div id="search-results" class="poster-grid"></div>
    `;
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
