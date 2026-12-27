// ExtraLife — biblioteca de fotos del panel: buscar, ordenar, ver, editar (siempre sobre una copia),
// exportar, marcar favoritas y eliminar (a la Papelera de reciclaje de Windows).
'use strict';

const LIB_PAGE = 200;
const lib = {
  f: { deviceId: '', folder: '', type: '', q: '', favorite: false, people: '', sort: 'taken', order: 'desc' },
  size: Number(localStorage.getItem('lib.size') || 170),
  items: [], total: 0, totalBytes: 0, loading: false, done: false, gen: 0,
  sel: new Set(), last: -1, devices: {}, folders: [], viewer: null,
  person: null // persona abierta en «Personas» (usa esta misma cuadrícula)
};
try { Object.assign(lib.f, JSON.parse(sessionStorage.getItem('lib.f') || '{}')); } catch (e) { /* filtros por defecto */ }

const SORTS = [['taken', 'Fecha de captura'], ['archived', 'Fecha de archivado'], ['name', 'Nombre'],
  ['size', 'Tamaño'], ['folder', 'Carpeta'], ['type', 'Tipo de archivo']];

function adminPost(path, body) { return api(path, { method: 'POST', body: body || {} }); }
function ext(name) { const i = (name || '').lastIndexOf('.'); return i > 0 ? name.slice(i + 1).toUpperCase() : ''; }
function fmtDate(ms) { return ms ? new Date(ms).toLocaleString(I18N.lang, { dateStyle: 'medium', timeStyle: 'short' }) : '—'; }
function monthKey(a) {
  const ms = lib.f.sort === 'archived' ? Date.parse(a.archivedAt) : a.dateTaken;
  if (!ms) return t('Sin fecha');
  const s = new Date(ms).toLocaleDateString(I18N.lang, { month: 'long', year: 'numeric' });
  return s.charAt(0).toUpperCase() + s.slice(1);
}
function groupOf(a) {
  if (lib.f.sort === 'taken' || lib.f.sort === 'archived') return monthKey(a);
  if (lib.f.sort === 'folder') return a.originalRelativePath || '/';
  return null;
}

views['/archivo'] = async function () {
  if (lib.person) { // se viene de «Personas»: vuelven los filtros propios del archivo
    lib.person = null;
    lib.f = Object.assign({ deviceId: '', folder: '', type: '', q: '', favorite: false, people: '', sort: 'taken', order: 'desc' },
      JSON.parse(sessionStorage.getItem('lib.f') || '{}'));
  }
  const [devs, folders, ppls] = await Promise.all([api('/devices'), api('/folders'), api('/people')]);
  const named = ppls.people.filter(p => p.name);
  if (!named.some(p => String(p.id) === lib.f.people)) lib.f.people = '';
  lib.devices = Object.fromEntries(devs.map(d => [d.id, d.name]));
  lib.folders = folders;
  const multiDev = devs.length > 1;
  const folderOpts = folders.filter(x => !lib.f.deviceId || x.deviceId === lib.f.deviceId)
    .map(x => `<option value="${esc(x.folder)}" ${x.folder === lib.f.folder ? 'selected' : ''}>${esc(x.folder)} (${x.count})</option>`).join('');
  $view.innerHTML = `
    <div class="lib-head">
      <h1 style="margin:0">${t('Archivo')}</h1>
      <span class="muted" id="libCount"></span>
    </div>
    <div class="lib-toolbar">
      <input type="search" id="libQ" placeholder="${t('Buscar por nombre o carpeta')}" value="${esc(lib.f.q)}">
      ${multiDev ? `<select id="libDev"><option value="">${t('Todos los dispositivos')}</option>${devs.map(d => `<option value="${esc(d.id)}" ${d.id === lib.f.deviceId ? 'selected' : ''}>${esc(d.name)}</option>`).join('')}</select>` : ''}
      <select id="libFolder"><option value="">${t('Todas las carpetas')}</option>${folderOpts}</select>
      <select id="libType">
        <option value="">${t('Fotos y vídeos')}</option>
        <option value="image" ${lib.f.type === 'image' ? 'selected' : ''}>${t('Solo fotos')}</option>
        <option value="video" ${lib.f.type === 'video' ? 'selected' : ''}>${t('Solo vídeos')}</option>
      </select>
      ${named.length ? `<select id="libPerson"><option value="">${t('Todas las personas')}</option>${named.map(p => `<option value="${p.id}" ${String(p.id) === lib.f.people ? 'selected' : ''}>${esc(p.name)} (${p.photos})</option>`).join('')}</select>` : ''}
      <button id="libFav" class="${lib.f.favorite ? 'on' : ''}" title="${t('Solo favoritas')}">★ ${t('Favoritas')}</button>
      <span class="lib-sort">
        <select id="libSort">${SORTS.map(([k, l]) => `<option value="${k}" ${k === lib.f.sort ? 'selected' : ''}>${t(l)}</option>`).join('')}</select>
        <button id="libOrder" title="${t('Invertir el orden')}">${lib.f.order === 'desc' ? '↓' : '↑'}</button>
      </span>
      <input type="range" id="libSize" min="100" max="320" step="10" value="${lib.size}" title="${t('Tamaño de las miniaturas')}">
      <button id="libEdits" title="${t('Abrir la carpeta de copias editadas')}">🎨 ${t('Ediciones')}</button>
    </div>
    <div class="lib-selbar" id="libSel"></div>
    <div id="libGrid" class="lib-grid" style="--tile:${lib.size}px"></div>
    <div id="libMore" class="muted lib-more"></div>
    <div id="libMenu" class="lib-menu" hidden></div>`;

  const refilter = () => { sessionStorage.setItem('lib.f', JSON.stringify(lib.f)); reload(); };
  let qTimer;
  document.getElementById('libQ').oninput = (e) => { clearTimeout(qTimer); qTimer = setTimeout(() => { lib.f.q = e.target.value.trim(); refilter(); }, 300); };
  const dev = document.getElementById('libDev');
  if (dev) dev.onchange = (e) => { lib.f.deviceId = e.target.value; lib.f.folder = ''; sessionStorage.setItem('lib.f', JSON.stringify(lib.f)); route(true); };
  document.getElementById('libFolder').onchange = (e) => { lib.f.folder = e.target.value; refilter(); };
  document.getElementById('libType').onchange = (e) => { lib.f.type = e.target.value; refilter(); };
  const per = document.getElementById('libPerson');
  if (per) per.onchange = (e) => { lib.f.people = e.target.value; refilter(); };
  document.getElementById('libFav').onclick = (e) => { lib.f.favorite = !lib.f.favorite; e.currentTarget.classList.toggle('on', lib.f.favorite); refilter(); };
  document.getElementById('libSort').onchange = (e) => {
    lib.f.sort = e.target.value;
    lib.f.order = (lib.f.sort === 'name' || lib.f.sort === 'folder' || lib.f.sort === 'type') ? 'asc' : 'desc';
    document.getElementById('libOrder').textContent = lib.f.order === 'desc' ? '↓' : '↑';
    refilter();
  };
  document.getElementById('libOrder').onclick = (e) => { lib.f.order = lib.f.order === 'desc' ? 'asc' : 'desc'; e.currentTarget.textContent = lib.f.order === 'desc' ? '↓' : '↑'; refilter(); };
  document.getElementById('libSize').oninput = (e) => { lib.size = Number(e.target.value); localStorage.setItem('lib.size', lib.size); document.getElementById('libGrid').style.setProperty('--tile', lib.size + 'px'); };
  document.getElementById('libEdits').onclick = () => guard(() => adminPost('/library/edits/open'));
  if (!lib.menuHook) { document.addEventListener('click', hideMenu); lib.menuHook = true; }
  reload();
};

// ------------------------------------------------------------------ Carga por páginas

function reload() {
  lib.items = []; lib.total = 0; lib.done = false; lib.loading = false; lib.sel.clear(); lib.last = -1; lib.gen++;
  const grid = document.getElementById('libGrid');
  if (!grid) return;
  grid.innerHTML = '';
  grid._group = null;
  renderSelBar();
  loadMore();
}

async function loadMore() {
  if (lib.loading || lib.done) return;
  lib.loading = true;
  const gen = lib.gen;
  const more = document.getElementById('libMore');
  if (more) more.textContent = t('Cargando…');
  try {
    const p = new URLSearchParams({ sort: lib.f.sort, order: lib.f.order, offset: lib.items.length, limit: LIB_PAGE });
    for (const k of ['deviceId', 'folder', 'type', 'q', 'people']) if (lib.f[k]) p.set(k, lib.f[k]);
    if (lib.f.favorite) p.set('favorite', 'true');
    const page = await api('/library?' + p);
    if (gen !== lib.gen) return;
    const start = lib.items.length;
    lib.items.push(...page.items);
    lib.total = page.total; lib.totalBytes = page.totalBytes;
    lib.done = lib.items.length >= page.total || page.items.length === 0;
    appendTiles(page.items, start);
    const c = document.getElementById('libCount');
    if (c) c.textContent = `${page.total.toLocaleString(I18N.lang)} ${t('elementos')} · ${bytes(page.totalBytes)}`;
    if (more) more.innerHTML = lib.done ? (lib.items.length ? '' : `<div class="card">${t('No hay nada con estos filtros')}</div>`) : '';
    if (!lib.done) observeSentinel();
  } catch (e) { toast(e.message, true); }
  finally { if (gen === lib.gen) lib.loading = false; }
}

let sentinelObs;
function observeSentinel() {
  const more = document.getElementById('libMore');
  if (!more) return;
  if (sentinelObs) sentinelObs.disconnect();
  sentinelObs = new IntersectionObserver((es) => { if (es.some(e => e.isIntersecting)) loadMore(); }, { rootMargin: '800px' });
  sentinelObs.observe(more);
}

// Miniaturas de vídeo: el PC no puede decodificar vídeo, así que la primera vez el panel captura un fotograma
// con el propio navegador y lo guarda en el PC; después se sirve como cualquier miniatura.
const frameQueue = [];
let frameBusy = 0;
function captureFrame(fig, a) {
  frameQueue.push([fig, a]);
  pumpFrames();
}
function pumpFrames() {
  while (frameBusy < 2 && frameQueue.length) {
    const [fig, a] = frameQueue.shift();
    frameBusy++;
    const v = document.createElement('video');
    v.muted = true; v.preload = 'metadata'; v.crossOrigin = 'anonymous';
    let finished = false;
    const done = (ok) => {
      if (finished) return; finished = true;
      frameBusy--; v.removeAttribute('src'); v.load();
      if (!ok) fig.classList.add('noimg');
      pumpFrames();
    };
    v.onloadedmetadata = () => { v.currentTime = Math.min(1, (v.duration || 2) / 3); };
    v.onseeked = () => {
      try {
        const k = Math.min(1, 480 / Math.max(v.videoWidth, v.videoHeight));
        const c = document.createElement('canvas');
        c.width = Math.max(1, Math.round(v.videoWidth * k)); c.height = Math.max(1, Math.round(v.videoHeight * k));
        c.getContext('2d').drawImage(v, 0, 0, c.width, c.height);
        const img = fig.querySelector('img');
        img.src = c.toDataURL('image/jpeg', .82);
        fig.classList.remove('noimg');
        c.toBlob(b => { if (b) fetch(`/admin/api/library/${a.id}/thumbnail`, { method: 'POST', headers: { 'X-ExtraLife-Admin': '1', 'Content-Type': 'image/jpeg' }, body: b }).catch(() => {}); }, 'image/jpeg', .82);
        done(true);
      } catch (e) { done(false); }
    };
    v.onerror = () => done(false);
    setTimeout(() => done(false), 15000);
    v.src = `/admin/api/assets/${a.id}/content`;
  }
}

function appendTiles(items, start) {
  const grid = document.getElementById('libGrid');
  if (!grid) return;
  const frag = document.createDocumentFragment();
  items.forEach((a, k) => {
    const idx = start + k;
    const g = groupOf(a);
    if (g !== null && g !== grid._group) {
      grid._group = g;
      const h = document.createElement('div');
      h.className = 'lib-group'; h.textContent = g;
      frag.appendChild(h);
    }
    const fig = document.createElement('figure');
    fig.className = 'lib-tile'; fig.dataset.idx = idx; fig.dataset.id = a.id;
    fig.title = `${a.originalName}\n${fmtDate(a.dateTaken)} · ${bytes(a.size)}`;
    const media = `<img loading="lazy" decoding="async" alt="" src="/admin/api/library/${a.id}/thumbnail">` +
      (a.mediaType === 'video' ? `<span class="lib-badge">▶ ${esc(ext(a.originalName))}</span>` : '');
    fig.innerHTML = `${media}<span class="lib-ph">${esc(ext(a.originalName) || '?')}</span>
      <button class="lib-check" aria-label="${t('Seleccionar')}">✓</button>
      ${a.favorite ? '<span class="lib-star">★</span>' : ''}
      <figcaption>${esc(a.originalName)}</figcaption>`;
    const img = fig.querySelector('img');
    let tried = false;
    // Sin miniatura guardada: en vídeos se captura un fotograma (una vez); en lo demás, marcador con la extensión
    img.onerror = () => {
      if (a.mediaType === 'video' && !tried) { tried = true; captureFrame(fig, a); }
      else fig.classList.add('noimg');
    };
    fig.querySelector('.lib-check').onclick = (e) => { e.stopPropagation(); toggleSel(idx, e.shiftKey); };
    fig.onclick = (e) => {
      if (e.ctrlKey || e.metaKey || lib.sel.size) toggleSel(idx, e.shiftKey);
      else if (e.shiftKey) toggleSel(idx, true);
      else openViewer(idx);
    };
    fig.ondblclick = (e) => { e.preventDefault(); guard(() => adminPost(`/library/${a.id}/open`)); };
    fig.oncontextmenu = (e) => { e.preventDefault(); showMenu(e.clientX, e.clientY, idx); };
    if (lib.sel.has(a.id)) fig.classList.add('sel');
    frag.appendChild(fig);
  });
  grid.appendChild(frag);
}

// ------------------------------------------------------------------ Selección

function toggleSel(idx, range) {
  const ids = [];
  if (range && lib.last >= 0) {
    const [a, b] = [Math.min(lib.last, idx), Math.max(lib.last, idx)];
    for (let i = a; i <= b; i++) ids.push(lib.items[i].id);
    ids.forEach(id => lib.sel.add(id));
  } else {
    const id = lib.items[idx].id;
    lib.sel.has(id) ? lib.sel.delete(id) : lib.sel.add(id);
    lib.last = idx;
  }
  paintSel();
}
function paintSel() {
  document.querySelectorAll('.lib-tile').forEach(f => f.classList.toggle('sel', lib.sel.has(Number(f.dataset.id))));
  renderSelBar();
}
function selItems() { return lib.items.filter(a => lib.sel.has(a.id)); }

function renderSelBar() {
  const bar = document.getElementById('libSel');
  if (!bar) return;
  if (!lib.sel.size) { bar.classList.remove('on'); bar.innerHTML = ''; return; }
  const list = selItems();
  const one = list.length === 1 ? list[0] : null;
  const allFav = list.every(a => a.favorite);
  bar.classList.add('on');
  bar.innerHTML = `<b>${lib.sel.size.toLocaleString(I18N.lang)} ${t('seleccionados')}</b>
    <span class="muted">${bytes(list.reduce((s, a) => s + a.size, 0))}</span>
    <span class="lib-sel-actions">
      ${one ? `<button data-act="open">${t('Abrir')}</button><button data-act="reveal">${t('Mostrar en la carpeta')}</button>` : ''}
      <button data-act="fav">${allFav ? '☆ ' + t('Quitar de favoritas') : '★ ' + t('Favorita')}</button>
      ${lib.person ? `<button data-act="notperson">🚫 ${lib.person.name ? 'No es ' + esc(lib.person.name) : 'No es de este grupo'}</button>` : ''}
      <button data-act="export">⤓ ${t('Exportar')}</button>
      <button data-act="delete" class="danger">🗑 ${t('Eliminar')}</button>
      <button data-act="all">${t('Seleccionar todo')}</button>
      <button data-act="none">${t('Quitar selección')}</button>
    </span>`;
  bar.querySelectorAll('button[data-act]').forEach(b => b.onclick = () => selAction(b.dataset.act));
}

async function selAction(act) {
  const ids = [...lib.sel];
  const list = selItems();
  switch (act) {
    case 'open': return guard(() => adminPost(`/library/${ids[0]}/open`));
    case 'reveal': return guard(() => adminPost(`/library/${ids[0]}/reveal`));
    case 'fav': return setFav(list, !list.every(a => a.favorite));
    case 'export': return exportIds(ids);
    case 'notperson': return notThisPerson(ids);
    case 'delete': return deleteIds(ids);
    case 'all':
      // Selecciona todo lo que cumple los filtros (carga lo que falte).
      while (!lib.done) { await loadMore(); if (lib.loading) await new Promise(r => setTimeout(r, 100)); }
      lib.items.forEach(a => lib.sel.add(a.id)); return paintSel();
    case 'none': lib.sel.clear(); return paintSel();
  }
}

async function setFav(list, fav) {
  await guard(async () => {
    await adminPost('/library/favorite', { ids: list.map(a => a.id), favorite: fav });
    list.forEach(a => {
      a.favorite = fav;
      const f = document.querySelector(`.lib-tile[data-id="${a.id}"]`);
      if (f) {
        const s = f.querySelector('.lib-star');
        if (fav && !s) f.insertAdjacentHTML('beforeend', '<span class="lib-star">★</span>');
        if (!fav && s) s.remove();
      }
    });
    toast(fav ? t('Marcadas como favoritas') : t('Quitadas de favoritas'));
    renderSelBar();
    if (lib.viewer) renderViewerInfo();
  });
}

async function exportIds(ids) {
  const target = prompt(t('Carpeta de destino (déjalo vacío para Imágenes\\ExtraLife exportadas)'), '');
  if (target === null) return;
  await guard(async () => {
    const r = await adminPost('/library/export', { ids, target });
    toast(`${r.ok} ${t('archivos exportados a')} ${r.folder}` + (r.failed && r.failed.length ? ` · ${r.failed.length} ${t('con error')}` : ''), r.failed && r.failed.length);
  });
}

async function deleteIds(ids) {
  const s = await api('/library/summary', { method: 'POST', body: { ids } });
  const msg = `${t('Se moverán')} ${s.count} ${t('archivos')} (${bytes(s.bytes)}) ${t('a la Papelera de reciclaje de Windows.')}\n\n`
    + t('Si ya los liberaste del móvil, el móvil no podrá recuperar esos originales mientras estén en la Papelera.') + '\n'
    + t('Para deshacerlo: restáuralos desde la Papelera (foto y su .json) y pulsa «Reconstruir índice».') + '\n\n'
    + t('¿Continuar?');
  if (!confirm(msg)) return false;
  let ok = false;
  await guard(async () => {
    const r = await adminPost('/library/delete', { ids });
    const gone = new Set(ids);
    if (r.failed && r.failed.length) {
      toast(`${r.ok} ${t('eliminados')}, ${r.failed.length} ${t('con error')}: ${r.failed[0]}`, true);
    } else toast(`${r.ok} ${t('archivos movidos a la Papelera')}`);
    // Quita de la vista los eliminados (si falló alguno, se recarga para ver el estado real).
    if (r.failed && r.failed.length) { reload(); ok = true; return; }
    lib.items = lib.items.filter(a => !gone.has(a.id));
    lib.total -= r.ok;
    lib.sel.clear();
    const grid = document.getElementById('libGrid');
    grid.innerHTML = ''; grid._group = null;
    appendTiles(lib.items, 0);
    renderSelBar();
    const c = document.getElementById('libCount');
    if (c) c.textContent = `${lib.total.toLocaleString(I18N.lang)} ${t('elementos')}`;
    ok = true;
  });
  return ok;
}

// ------------------------------------------------------------------ Menú contextual

function showMenu(x, y, idx) {
  const a = lib.items[idx];
  const m = document.getElementById('libMenu');
  if (!m) return;
  const img = a.mediaType !== 'video';
  m.innerHTML = [
    ['view', '👁 ' + t('Ver')],
    ['open', '↗ ' + t('Abrir con la aplicación de Windows')],
    ['reveal', '📁 ' + t('Mostrar en la carpeta')],
    img ? ['edit', '🎨 ' + t('Editar aquí (guarda una copia)')] : null,
    ['editext', '✏️ ' + t('Editar con otra aplicación (copia)')],
    ['fav', a.favorite ? '☆ ' + t('Quitar de favoritas') : '★ ' + t('Marcar como favorita')],
    ['copy', '📋 ' + t('Copiar la ruta')],
    ['export', '⤓ ' + t('Exportar…')],
    ['sel', lib.sel.has(a.id) ? t('Quitar de la selección') : t('Seleccionar')],
    ['delete', '🗑 ' + t('Eliminar')]
  ].filter(Boolean).map(([k, l]) => `<button data-k="${k}" class="${k === 'delete' ? 'danger' : ''}">${l}</button>`).join('');
  m.hidden = false;
  const r = m.getBoundingClientRect();
  m.style.left = Math.min(x, innerWidth - r.width - 8) + 'px';
  m.style.top = Math.min(y, innerHeight - r.height - 8) + 'px';
  m.querySelectorAll('button').forEach(b => b.onclick = (e) => { e.stopPropagation(); hideMenu(); itemAction(b.dataset.k, idx); });
}
function hideMenu() { const m = document.getElementById('libMenu'); if (m) m.hidden = true; }

async function itemAction(k, idx) {
  const a = lib.items[idx];
  switch (k) {
    case 'view': return openViewer(idx);
    case 'open': return guard(() => adminPost(`/library/${a.id}/open`));
    case 'reveal': return guard(() => adminPost(`/library/${a.id}/reveal`));
    case 'edit': openViewer(idx); return openEditor();
    case 'editext': return guard(async () => { const r = await adminPost(`/library/${a.id}/edit-external`); toast(t('Se abrió una copia para editar') + ': ' + r.path); });
    case 'fav': return setFav([a], !a.favorite);
    case 'copy': return guard(async () => { const d = await api(`/library/${a.id}`); await navigator.clipboard.writeText(d.path); toast(t('Ruta copiada')); });
    case 'export': return exportIds([a.id]);
    case 'sel': return toggleSel(idx, false);
    case 'delete': return deleteIds([a.id]).then(ok => { if (ok && lib.viewer) closeViewer(); });
  }
}

// ------------------------------------------------------------------ Visor

function openViewer(idx) {
  closeViewer();
  const el = document.createElement('div');
  el.className = 'lib-viewer'; el.tabIndex = -1;
  el.innerHTML = `
    <div class="lv-stage"><button class="lv-nav prev" aria-label="${t('Anterior')}">‹</button><div class="lv-media"></div><button class="lv-nav next" aria-label="${t('Siguiente')}">›</button></div>
    <aside class="lv-side">
      <div class="lv-top"><b class="lv-title"></b><button class="lv-close" aria-label="${t('Cerrar')}">✕</button></div>
      <div class="lv-actions"></div>
      <div class="lv-info"></div>
    </aside>`;
  document.body.appendChild(el);
  lib.viewer = { el, idx };
  el.querySelector('.lv-close').onclick = closeViewer;
  el.querySelector('.prev').onclick = () => stepViewer(-1);
  el.querySelector('.next').onclick = () => stepViewer(1);
  el.querySelector('.lv-stage').onclick = (e) => { if (e.target.classList.contains('lv-stage')) closeViewer(); };
  renderViewer();
  el.focus();
}
function closeViewer() {
  if (!lib.viewer) return;
  lib.viewer.el.querySelectorAll('video').forEach(v => v.pause());
  lib.viewer.el.remove();
  lib.viewer = null;
  // Si en el visor se corrigió quién sale, la lista de esa persona puede haber cambiado
  if (lib.peopleChanged) { lib.peopleChanged = false; if (lib.person && location.hash === '#/personas/' + lib.person.id) route(true); }
}
async function stepViewer(d) {
  if (!lib.viewer) return;
  let i = lib.viewer.idx + d;
  if (i >= lib.items.length && !lib.done) await loadMore();
  if (i < 0 || i >= lib.items.length) return;
  lib.viewer.idx = i;
  renderViewer();
}
function renderViewer() {
  const v = lib.viewer; if (!v) return;
  const a = lib.items[v.idx];
  if (!a) return closeViewer();
  const media = v.el.querySelector('.lv-media');
  markFace(null);
  media.innerHTML = a.mediaType === 'video'
    ? `<video controls autoplay src="/admin/api/assets/${a.id}/content"></video>`
    : `<img alt="" src="/admin/api/assets/${a.id}/content">`;
  const vid = media.querySelector('video');
  if (vid) vid.onerror = () => { media.innerHTML = `<div class="lv-noprev">${t('El navegador no puede reproducir este vídeo')} (${esc(ext(a.originalName))}).<br><button class="primary" id="lvOpenWin">${t('Abrir con la aplicación de Windows')}</button></div>`; document.getElementById('lvOpenWin').onclick = () => guard(() => adminPost(`/library/${a.id}/open`)); };
  const img = media.querySelector('img');
  if (img) img.onerror = () => { media.innerHTML = `<div class="lv-noprev">${t('El navegador no puede mostrar este formato')} (${esc(ext(a.originalName))}).<br><button class="primary" id="lvOpenWin">${t('Abrir con la aplicación de Windows')}</button></div>`; document.getElementById('lvOpenWin').onclick = () => guard(() => adminPost(`/library/${a.id}/open`)); };
  v.el.querySelector('.prev').disabled = v.idx === 0;
  v.el.querySelector('.next').disabled = v.idx >= lib.items.length - 1 && lib.done;
  v.el.querySelector('.lv-title').textContent = a.originalName;
  const acts = v.el.querySelector('.lv-actions');
  acts.innerHTML = `
    <button data-k="open">↗ ${t('Abrir con Windows')}</button>
    <button data-k="reveal">📁 ${t('Mostrar en la carpeta')}</button>
    ${a.mediaType !== 'video' ? `<button data-k="edit">🎨 ${t('Editar')}</button>` : ''}
    <button data-k="editext">✏️ ${t('Editar con otra app')}</button>
    <button data-k="fav">${a.favorite ? '☆ ' + t('Quitar favorita') : '★ ' + t('Favorita')}</button>
    <button data-k="export">⤓ ${t('Exportar')}</button>
    <button data-k="copy">📋 ${t('Copiar ruta')}</button>
    <button data-k="delete" class="danger">🗑 ${t('Eliminar')}</button>`;
  acts.querySelectorAll('button').forEach(b => b.onclick = () => (b.dataset.k === 'edit' ? openEditor() : itemAction(b.dataset.k, v.idx)));
  renderViewerInfo();
}
async function renderViewerInfo() {
  const v = lib.viewer; if (!v) return;
  const a = lib.items[v.idx];
  const fav = v.el.querySelector('.lv-actions [data-k="fav"]');
  if (fav) fav.textContent = a.favorite ? '☆ ' + t('Quitar favorita') : '★ ' + t('Favorita');
  const box = v.el.querySelector('.lv-info');
  const row = (k, val) => `<div class="lv-row"><span class="muted">${t(k)}</span><span>${val}</span></div>`;
  const base = row('Fecha de captura', esc(fmtDate(a.dateTaken)))
    + row('Archivada', esc(date(a.archivedAt)))
    + row('Carpeta en el móvil', esc(a.originalRelativePath))
    + row('Dispositivo', esc(lib.devices[a.deviceId] || a.deviceId))
    + row('Tamaño', bytes(a.size))
    + (a.width ? row('Dimensiones', `${a.width} × ${a.height}` + (a.width * a.height > 1e6 ? ` (${(a.width * a.height / 1e6).toFixed(1)} MP)` : '')) : '')
    + row('Tipo', esc(a.mimeType || ext(a.originalName)))
    + row('Verificación', a.verifyStatus ? `<span class="badge ${a.verifyStatus === 'OK' ? 'ok' : 'danger'}">${esc(a.verifyStatus)}</span> ${a.lastVerifiedAt ? esc(date(a.lastVerifiedAt)) : ''}` : '—')
    + row('SHA-256', `<code title="${esc(a.sha256)}">${esc(a.sha256.slice(0, 16))}…</code>`);
  box.innerHTML = base + `<div class="muted lv-path">…</div>`
    + `<p class="muted lv-keys">${t('Teclas: ← → navegar · F favorita · E editar · Supr eliminar · Esc cerrar')}</p>`;
  renderViewerFaces(a, box);
  try {
    const d = await api(`/library/${a.id}`);
    const p = box.querySelector('.lv-path');
    if (p) p.innerHTML = `${esc(d.path)}${d.exists ? '' : ` <span class="badge danger">${t('no está en el disco')}</span>`}`;
  } catch (e) { /* sin detalles */ }
}

document.addEventListener('keydown', (e) => {
  if (location.hash !== '#/archivo' && !location.hash.startsWith('#/personas/')) return;
  if (e.target.matches && e.target.matches('input, select, textarea')) return;
  if (document.querySelector('.lib-editor')) { if (e.key === 'Escape') closeEditor(); return; }
  if (lib.viewer) {
    const a = lib.items[lib.viewer.idx];
    if (e.key === 'Escape') closeViewer();
    else if (e.key === 'ArrowRight') stepViewer(1);
    else if (e.key === 'ArrowLeft') stepViewer(-1);
    else if (e.key === 'Delete') deleteIds([a.id]).then(ok => { if (ok) { if (lib.viewer && lib.viewer.idx >= lib.items.length) lib.viewer.idx = lib.items.length - 1; lib.items.length ? renderViewer() : closeViewer(); } });
    else if (e.key.toLowerCase() === 'f') setFav([a], !a.favorite);
    else if (e.key.toLowerCase() === 'e' && a.mediaType !== 'video') openEditor();
    else return;
    e.preventDefault();
    return;
  }
  if (e.key === 'Escape' && lib.sel.size) { lib.sel.clear(); paintSel(); }
  else if (e.key === 'Delete' && lib.sel.size) deleteIds([...lib.sel]);
  else if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'a') { e.preventDefault(); lib.items.forEach(x => lib.sel.add(x.id)); paintSel(); }
});

// ------------------------------------------------------------------ Editor (sobre una copia)

const ED = { rot: 0, flipH: false, flipV: false, bright: 100, contrast: 100, sat: 100, warm: 0, crop: '' };
const CROPS = [['', 'Original'], ['1:1', '1:1'], ['4:3', '4:3'], ['3:2', '3:2'], ['16:9', '16:9'], ['3:4', '3:4'], ['9:16', '9:16']];

function openEditor() {
  if (!lib.viewer) return;
  const a = lib.items[lib.viewer.idx];
  const img = new Image();
  img.src = `/admin/api/assets/${a.id}/content`;
  const st = Object.assign({}, ED);
  const el = document.createElement('div');
  el.className = 'lib-editor';
  el.innerHTML = `
    <div class="le-canvas"><canvas></canvas><div class="muted le-loading">${t('Cargando…')}</div></div>
    <aside class="le-side">
      <div class="lv-top"><b>${t('Editar')} · ${esc(a.originalName)}</b><button class="le-close">✕</button></div>
      <p class="muted" style="margin:0">${t('El original archivado no se modifica: se guarda una copia en Imágenes\\ExtraLife ediciones.')}</p>
      <div class="le-group"><span>${t('Girar y voltear')}</span>
        <div class="actions"><button data-op="rl" title="${t('Girar a la izquierda')}">⟲</button><button data-op="rr" title="${t('Girar a la derecha')}">⟳</button>
        <button data-op="fh" title="${t('Voltear en horizontal')}">⇋</button><button data-op="fv" title="${t('Voltear en vertical')}">⇅</button></div></div>
      <div class="le-group"><span>${t('Recortar (centrado)')}</span>
        <div class="actions">${CROPS.map(([k, l]) => `<button data-crop="${k}">${t(l)}</button>`).join('')}</div></div>
      ${[['bright', 'Brillo', 40, 160], ['contrast', 'Contraste', 40, 160], ['sat', 'Saturación', 0, 200], ['warm', 'Calidez', -50, 50]]
        .map(([k, l, mn, mx]) => `<label class="le-slider">${t(l)} <span data-v="${k}"></span><input type="range" min="${mn}" max="${mx}" data-k="${k}"></label>`).join('')}
      <div class="actions" style="margin-top:auto">
        <button data-op="reset">${t('Restablecer')}</button>
        <button class="primary" data-op="save">💾 ${t('Guardar copia')}</button>
      </div>
    </aside>`;
  document.body.appendChild(el);
  const canvas = el.querySelector('canvas');
  const sync = () => {
    el.querySelectorAll('input[data-k]').forEach(i => { i.value = st[i.dataset.k]; });
    el.querySelectorAll('[data-v]').forEach(s => { s.textContent = st[s.dataset.v]; });
    el.querySelectorAll('[data-crop]').forEach(b => b.classList.toggle('on', b.dataset.crop === st.crop));
  };
  const draw = () => {
    if (!img.complete || !img.naturalWidth) return;
    const box = el.querySelector('.le-canvas').getBoundingClientRect();
    const out = render(img, st, Math.min(1, Math.max(box.width - 40, 200) / outW(img, st), Math.max(box.height - 40, 200) / outH(img, st)));
    canvas.width = out.width; canvas.height = out.height;
    canvas.getContext('2d').drawImage(out, 0, 0);
  };
  img.onload = () => { el.querySelector('.le-loading').remove(); draw(); };
  img.onerror = () => { el.querySelector('.le-loading').textContent = t('El navegador no puede editar este formato. Usa «Editar con otra app».'); };
  el.querySelector('.le-close').onclick = closeEditor;
  el.querySelectorAll('input[data-k]').forEach(i => i.oninput = () => { st[i.dataset.k] = Number(i.value); sync(); draw(); });
  el.querySelectorAll('[data-crop]').forEach(b => b.onclick = () => { st.crop = b.dataset.crop; sync(); draw(); });
  el.querySelectorAll('[data-op]').forEach(b => b.onclick = async () => {
    const op = b.dataset.op;
    if (op === 'rl') st.rot = (st.rot + 3) % 4;
    if (op === 'rr') st.rot = (st.rot + 1) % 4;
    if (op === 'fh') st.flipH = !st.flipH;
    if (op === 'fv') st.flipV = !st.flipV;
    if (op === 'reset') Object.assign(st, ED);
    if (op === 'save') return saveEdit(a, img, st, b);
    sync(); draw();
  });
  addEventListener('resize', draw);
  el._cleanup = () => removeEventListener('resize', draw);
  sync();
}
function closeEditor() { const el = document.querySelector('.lib-editor'); if (el) { el._cleanup && el._cleanup(); el.remove(); } }

function ratio(s) { if (!s) return 0; const [w, h] = s.split(':').map(Number); return w / h; }
function rotW(img, st) { return st.rot % 2 ? img.naturalHeight : img.naturalWidth; }
function rotH(img, st) { return st.rot % 2 ? img.naturalWidth : img.naturalHeight; }
function cropRect(img, st) {
  const W = rotW(img, st), H = rotH(img, st), r = ratio(st.crop);
  if (!r) return { x: 0, y: 0, w: W, h: H };
  let w = W, h = Math.round(W / r);
  if (h > H) { h = H; w = Math.round(H * r); }
  return { x: Math.round((W - w) / 2), y: Math.round((H - h) / 2), w, h };
}
function outW(img, st) { return cropRect(img, st).w; }
function outH(img, st) { return cropRect(img, st).h; }

/** Dibuja la imagen girada, volteada, recortada y con los ajustes de color, a la escala pedida. */
function render(img, st, scale) {
  const W = rotW(img, st), H = rotH(img, st);
  const c = cropRect(img, st);
  const out = document.createElement('canvas');
  out.width = Math.max(1, Math.round(c.w * scale)); out.height = Math.max(1, Math.round(c.h * scale));
  const g = out.getContext('2d');
  g.imageSmoothingQuality = 'high';
  g.filter = `brightness(${st.bright}%) contrast(${st.contrast}%) saturate(${st.sat}%)`;
  g.scale(scale, scale);
  g.translate(-c.x, -c.y);
  g.translate(W / 2, H / 2);
  g.rotate(st.rot * Math.PI / 2);
  g.scale(st.flipH ? -1 : 1, st.flipV ? -1 : 1);
  g.drawImage(img, -img.naturalWidth / 2, -img.naturalHeight / 2);
  g.setTransform(1, 0, 0, 1, 0, 0);
  g.filter = 'none';
  if (st.warm) {
    g.globalCompositeOperation = 'soft-light';
    g.fillStyle = st.warm > 0 ? `rgba(255,150,40,${st.warm / 100})` : `rgba(40,120,255,${-st.warm / 100})`;
    g.fillRect(0, 0, out.width, out.height);
    g.globalCompositeOperation = 'source-over';
  }
  return out;
}

async function saveEdit(a, img, st, btn) {
  if (!img.naturalWidth) return;
  btn.disabled = true; btn.textContent = t('Guardando…');
  try {
    const full = render(img, st, 1);
    const blob = await new Promise(r => full.toBlob(r, 'image/jpeg', 0.95));
    const res = await fetch(`/admin/api/library/${a.id}/edited`, { method: 'POST', headers: { 'X-ExtraLife-Admin': '1', 'Content-Type': 'image/jpeg' }, body: blob });
    const data = await res.json().catch(() => null);
    if (!res.ok) throw new Error((data && data.message) || res.statusText);
    toast(t('Copia guardada') + ': ' + data.path);
    closeEditor();
  } catch (e) { toast(e.message, true); }
  finally { btn.disabled = false; btn.textContent = '💾 ' + t('Guardar copia'); }
}
