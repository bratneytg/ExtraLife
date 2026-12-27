// ExtraLife — Personas: rostros detectados en este PC, agrupados y con nombre.
// La cuadrícula de fotos de cada persona es la de la biblioteca (library.js) filtrada por persona.
'use strict';

const ppl = { min: Number(localStorage.getItem('ppl.min') || 3), shown: 60, hidden: false, sel: new Set(), names: [] };

function photosLabel(n) { return `${n.toLocaleString(I18N.lang)} ${n === 1 ? 'foto' : 'fotos'}`; }
function faceImg(id, size) {
  return `<img class="face" loading="lazy" alt="" width="${size}" height="${size}" src="/admin/api/people/${id}/face">`;
}
function namesList() { return `<datalist id="pplNames">${ppl.names.map(n => `<option value="${esc(n)}">`).join('')}</datalist>`; }

/** Pregunta un nombre con las personas ya conocidas como sugerencias. Devuelve null si se cancela. */
function askName(title, current, removable) {
  return new Promise(resolve => {
    const d = document.createElement('dialog');
    d.className = 'ppl-dialog';
    d.innerHTML = `<form method="dialog" class="stack"><h3>${esc(title)}</h3>
      <input type="text" id="pplAsk" maxlength="60" list="pplAskNames" autocomplete="off" placeholder="Nombre" value="${esc(current || '')}">
      <datalist id="pplAskNames">${ppl.names.map(n => `<option value="${esc(n)}">`).join('')}</datalist>
      <div class="actions"><button class="primary" value="ok">Guardar</button>
        ${removable ? '<button value="remove" formnovalidate>No es esta persona</button>' : ''}
        <button value="" type="button" data-x>Cancelar</button></div></form>`;
    document.body.appendChild(d);
    const input = d.querySelector('input');
    d.querySelector('[data-x]').onclick = () => d.close('');
    // Las teclas del visor (F, E, Supr, flechas) no deben actuar mientras se escribe
    d.onkeydown = e => e.stopPropagation();
    d.onclose = () => {
      const v = input.value.trim(), r = d.returnValue;
      d.remove();
      resolve(r === 'remove' ? '' : r === 'ok' && v ? v : null);
    };
    d.showModal(); input.select();
  });
}

function pplStatus(s) {
  if (s.error) return `<span class="badge danger">${esc(s.error)}</span>`;
  if (!s.enabled) return `<span class="badge warn">En pausa</span> <span class="muted">Las fotos nuevas no se analizan.</span>`;
  if (s.downloading) return `<b>Descargando los modelos de rostros… ${s.downloadPercent} %</b><div class="bar"><span style="width:${s.downloadPercent}%"></span></div>`;
  const pend = s.total - s.scanned;
  const bad = s.unreadable ? ` · ${s.unreadable.toLocaleString(I18N.lang)} en formatos que el PC no puede leer` : '';
  if (s.indexing) return `<b>Analizando fotos: ${s.scanned.toLocaleString(I18N.lang)} de ${s.total.toLocaleString(I18N.lang)}</b>
    <div class="bar"><span style="width:${pct(s.scanned, s.total).toFixed(1)}%"></span></div>
    <div class="muted">Puedes ir poniendo nombres mientras tanto. ${s.faces.toLocaleString(I18N.lang)} rostros${bad}</div>`;
  return `<span class="muted">${s.scanned.toLocaleString(I18N.lang)} fotos analizadas · ${s.faces.toLocaleString(I18N.lang)} rostros${bad}${pend > 0 ? ` · ${pend.toLocaleString(I18N.lang)} pendientes (vídeos sin miniatura o archivos no disponibles)` : ''}</span>`;
}

views['/personas'] = async function (id) {
  if (id) return personView(Number(id));
  const [r, hid] = await Promise.all([api('/people'), api('/people?hidden=true')]);
  const s = r.status;
  const named = r.people.filter(p => p.name), groups = r.people.filter(p => !p.name);
  ppl.names = named.map(p => p.name);
  ppl.sel.clear();

  if (!s.enabled && !s.faces) {
    $view.innerHTML = `<h1>${t('Personas')}</h1>
      <div class="card stack">
        <p style="margin:0">ExtraLife puede reconocer los rostros de tus fotos y agruparlos por persona. Tú pones el nombre una vez
          y después encuentras todas sus fotos aquí, en el buscador y en el móvil.</p>
        <ul class="muted" style="margin:0;line-height:1.7">
          <li>Todo se analiza en este PC: no se envía ninguna foto ni ningún rostro a internet.</li>
          <li>La primera vez se descargan los modelos (39 MB) de huggingface.co.</li>
          <li>Puedes pausarlo o borrar todos los datos de rostros cuando quieras. Los originales no se modifican.</li>
        </ul>
        <div class="actions"><button class="primary" id="pplOn">Activar</button></div>
        ${s.error ? pplStatus(s) : ''}
      </div>`;
    document.getElementById('pplOn').onclick = () => guard(async () => {
      await api('/people/enabled', { method: 'PUT', body: { enabled: true } }); route(true);
    });
    return;
  }

  const big = groups.filter(p => p.photos >= ppl.min);
  const card = p => `<a class="ppl-card" href="#/personas/${p.id}">${faceImg(p.id, 112)}<b>${esc(p.name || 'Sin nombre')}</b><span class="muted">${photosLabel(p.photos)}</span></a>`;
  $view.innerHTML = `
    <div class="lib-head"><h1 style="margin:0">${t('Personas')}</h1></div>
    <div class="card" id="pplStatus" style="margin-bottom:16px">${pplStatus(s)}</div>
    ${named.length ? `<div class="ppl-grid">${named.map(card).join('')}</div>` : ''}
    <div class="ppl-head"><h2>¿Quién es?</h2>
      <label class="muted">Mostrar a quien sale en
        <select id="pplMin">${[1, 2, 3, 5, 10].map(n => `<option value="${n}" ${n === ppl.min ? 'selected' : ''}>${n === 1 ? '1 foto o más' : n + ' fotos o más'}</option>`).join('')}</select></label></div>
    <p class="muted" style="margin-top:0">Escribe el nombre y pulsa Intro. Si pones el mismo nombre a dos grupos, se unen.</p>
    <div class="lib-selbar" id="pplSel"></div>
    ${big.length ? `<div class="ppl-grid">${big.slice(0, ppl.shown).map(p => `
      <div class="ppl-card" data-id="${p.id}">
        <button class="lib-check" aria-label="Seleccionar para unir" title="Seleccionar para unir">✓</button>
        <button class="ppl-hide" aria-label="Ocultar" title="No me interesa: ocultar">✕</button>
        <a href="#/personas/${p.id}" title="Ver sus fotos">${faceImg(p.id, 112)}</a>
        <input type="text" maxlength="60" list="pplNames" autocomplete="off" placeholder="¿Quién es?" aria-label="Nombre">
        <span class="muted">${photosLabel(p.photos)}</span></div>`).join('')}</div>
      ${big.length > ppl.shown ? `<div class="actions" style="margin-top:12px"><button id="pplMore">Mostrar más (${big.length - ppl.shown})</button></div>` : ''}`
      : `<div class="card muted">${s.indexing || s.downloading ? 'Los grupos irán apareciendo según avance el análisis.' : groups.length ? 'No hay más grupos con tantas fotos. Baja el mínimo para ver el resto.' : 'No queda nadie sin nombre.'}</div>`}
    ${ppl.hidden && hid.people.length ? `<h2>Ocultas</h2><div class="ppl-grid">${hid.people.map(p => `<div class="ppl-card">${faceImg(p.id, 112)}
      <b>${esc(p.name || 'Sin nombre')}</b><span class="muted">${photosLabel(p.photos)}</span><button data-show="${p.id}">Volver a mostrar</button></div>`).join('')}</div>` : ''}
    <h2>Opciones</h2>
    <div class="card"><div class="actions">
      <button id="pplToggle">${s.enabled ? 'Pausar el análisis' : 'Reanudar el análisis'}</button>
      ${hid.people.length ? `<button id="pplHidden">${ppl.hidden ? 'No mostrar' : 'Mostrar'} ocultas (${hid.people.length})</button>` : ''}
      <button class="danger" id="pplWipe">Borrar todos los datos de rostros</button></div></div>
    ${namesList()}`;

  document.getElementById('pplMin').onchange = e => { ppl.min = Number(e.target.value); ppl.shown = 60; localStorage.setItem('ppl.min', ppl.min); route(true); };
  const more = document.getElementById('pplMore');
  if (more) more.onclick = () => { ppl.shown += 120; route(true); };
  document.getElementById('pplToggle').onclick = () => guard(async () => { await api('/people/enabled', { method: 'PUT', body: { enabled: !s.enabled } }); route(true); });
  const ph = document.getElementById('pplHidden');
  if (ph) ph.onclick = () => { ppl.hidden = !ppl.hidden; route(true); };
  document.getElementById('pplWipe').onclick = () => guard(async () => {
    if (!confirm('Se borrarán todos los rostros, los grupos y los nombres, también los guardados junto a cada foto, y se desactivará el análisis. Las fotos no se tocan.\n\n¿Continuar?')) return;
    await api('/people', { method: 'DELETE' }); toast('Datos de rostros borrados'); route(true);
  });
  $view.querySelectorAll('[data-show]').forEach(b => b.onclick = () => guard(async () => {
    await api('/people/' + b.dataset.show, { method: 'PUT', body: { hidden: false } }); route(true);
  }));
  $view.querySelectorAll('.ppl-card[data-id]').forEach(c => {
    const pid = Number(c.dataset.id), input = c.querySelector('input');
    input.onkeydown = e => {
      if (e.key !== 'Enter' || !input.value.trim()) return;
      e.preventDefault();
      guard(async () => {
        // El siguiente grupo queda listo para escribir, sin volver a cargar la página
        const next = c.nextElementSibling;
        const p = await api('/people/' + pid, { method: 'PUT', body: { name: input.value } });
        toast(`${p.name}: ${photosLabel(p.photos)}`);
        if (!ppl.names.includes(p.name)) {
          ppl.names.push(p.name);
          document.getElementById('pplNames').insertAdjacentHTML('beforeend', `<option value="${esc(p.name)}">`);
        }
        ppl.sel.delete(pid); c.remove(); paintPplSel();
        if (next && next.querySelector('input')) next.querySelector('input').focus(); else route(true);
      });
    };
    c.querySelector('.ppl-hide').onclick = () => guard(async () => {
      await api('/people/' + pid, { method: 'PUT', body: { hidden: true } });
      ppl.sel.delete(pid); c.remove(); paintPplSel(); toast('Grupo oculto');
    });
    c.querySelector('.lib-check').onclick = () => { ppl.sel.has(pid) ? ppl.sel.delete(pid) : ppl.sel.add(pid); paintPplSel(); };
  });

  let last = s;
  every(4000, async () => {
    if (location.hash !== '#/personas') return;
    const now = await api('/people/status').catch(() => null);
    const box = document.getElementById('pplStatus');
    if (!now || !box) return;
    box.innerHTML = pplStatus(now);
    // Se recargan los grupos solo si no estás escribiendo ni eligiendo, para no perder nada
    const busy = ppl.sel.size || [...$view.querySelectorAll('.ppl-card input')].some(i => i.value || i === document.activeElement);
    const step = now.indexing ? 200 : 1;
    if (!busy && (now.faces - last.faces >= step || last.indexing !== now.indexing || last.downloading !== now.downloading)) { last = now; route(true); }
  });
};

function paintPplSel() {
  const bar = document.getElementById('pplSel');
  if (!bar) return;
  document.querySelectorAll('.ppl-card[data-id]').forEach(c => c.classList.toggle('sel', ppl.sel.has(Number(c.dataset.id))));
  bar.classList.toggle('on', ppl.sel.size > 0);
  bar.innerHTML = `<b>${ppl.sel.size} ${ppl.sel.size === 1 ? 'grupo' : 'grupos'}</b><span class="lib-sel-actions">
    <button class="primary" id="pplJoin">Son la misma persona…</button><button id="pplHideSel">Ocultar</button><button id="pplNone">Quitar selección</button></span>`;
  document.getElementById('pplNone').onclick = () => { ppl.sel.clear(); paintPplSel(); };
  document.getElementById('pplHideSel').onclick = () => guard(async () => {
    for (const id of ppl.sel) await api('/people/' + id, { method: 'PUT', body: { hidden: true } });
    route(true);
  });
  document.getElementById('pplJoin').onclick = () => guard(async () => {
    const name = await askName('¿Quién es?', '');
    if (!name) return;
    const [first, ...rest] = [...ppl.sel];
    if (rest.length) await api('/people/merge', { method: 'POST', body: { ids: rest, into: first } });
    const p = await api('/people/' + first, { method: 'PUT', body: { name } });
    toast(`${p.name}: ${photosLabel(p.photos)}`); route(true);
  });
}

// ------------------------------------------------------------------ Una persona

async function personView(id) {
  const [d, all, devs] = await Promise.all([api('/people/' + id), api('/people'), api('/devices')]);
  const p = d.person, name = p.name || 'Sin nombre';
  ppl.names = all.people.filter(x => x.name).map(x => x.name);
  lib.devices = Object.fromEntries(devs.map(x => [x.id, x.name]));
  const same = lib.person && lib.person.id === id;
  lib.person = { id, name: p.name, together: same ? lib.person.together : '' };
  lib.f = { deviceId: '', folder: '', type: '', q: '', favorite: false, sort: 'taken', order: 'desc', people: '' };
  const setFilter = () => { lib.f.people = [id, lib.person.together].filter(Boolean).join(','); };
  setFilter();
  $view.innerHTML = `
    <p style="margin:0 0 12px"><a href="#/personas">← ${t('Personas')}</a></p>
    <div class="ppl-title">${faceImg(id, 88)}
      <div><h1 style="margin:0">${esc(name)}</h1><span class="muted" id="libCount">${photosLabel(p.photos)}</span></div>
      <div class="actions" style="margin-left:auto">
        <button class="${p.name ? '' : 'primary'}" id="pName">${p.name ? 'Cambiar nombre' : 'Poner nombre'}</button>
        <button id="pHide">${p.hidden ? 'Volver a mostrar' : 'Ocultar'}</button></div></div>
    ${d.suggestions.length ? `<div class="card" id="pSug" style="margin-bottom:12px"><h3>¿También es ${esc(p.name || 'esta persona')}?</h3>
      <div class="ppl-grid small">${d.suggestions.map(x => `<div class="ppl-card" data-sug="${x.id}">
        <a href="#/personas/${x.id}">${faceImg(x.id, 72)}</a><span class="muted">${photosLabel(x.photos)}</span>
        <div class="actions"><button data-yes class="primary">Sí</button><button data-no>No</button></div></div>`).join('')}</div></div>` : ''}
    ${d.together.length ? `<div class="actions" style="margin-bottom:12px"><span class="muted" style="align-self:center">Fotos juntos:</span>
      ${d.together.map(x => `<button class="ppl-chip ${String(x.id) === lib.person.together ? 'on' : ''}" data-with="${x.id}">${esc(x.name)} · ${x.photos}</button>`).join('')}</div>` : ''}
    <div class="lib-selbar" id="libSel"></div>
    <div id="libGrid" class="lib-grid" style="--tile:${lib.size}px"></div>
    <div id="libMore" class="muted lib-more"></div>
    <div id="libMenu" class="lib-menu" hidden></div>`;
  document.getElementById('pName').onclick = () => guard(async () => {
    const n = await askName(p.name ? 'Cambiar nombre' : '¿Quién es?', p.name || '');
    if (!n) return;
    const other = all.people.find(x => x.id !== id && x.name && x.name.toLowerCase() === n.toLowerCase());
    if (other && p.name && !confirm(`Ya existe «${other.name}». ¿Unir las dos personas? No se puede deshacer de una vez.`)) return;
    const r = await api('/people/' + id, { method: 'PUT', body: { name: n } });
    toast(`${r.name}: ${photosLabel(r.photos)}`);
    if (r.id !== id) location.hash = '#/personas/' + r.id; else route(true);
  });
  document.getElementById('pHide').onclick = () => guard(async () => {
    await api('/people/' + id, { method: 'PUT', body: { hidden: !p.hidden } }); location.hash = '#/personas';
  });
  $view.querySelectorAll('[data-sug]').forEach(c => {
    const other = Number(c.dataset.sug);
    const done = () => { c.remove(); if (!document.querySelector('[data-sug]')) route(true); };
    c.querySelector('[data-yes]').onclick = () => guard(async () => {
      const r = await api('/people/merge', { method: 'POST', body: { ids: [other], into: id } });
      done(); reload(); toast(`${name}: ${photosLabel(r.photos)}`);
    });
    c.querySelector('[data-no]').onclick = () => guard(async () => {
      await api(`/people/${id}/distinct`, { method: 'POST', body: { id: other } }); done();
    });
  });
  $view.querySelectorAll('[data-with]').forEach(b => b.onclick = () => {
    lib.person.together = lib.person.together === b.dataset.with ? '' : b.dataset.with;
    $view.querySelectorAll('[data-with]').forEach(x => x.classList.toggle('on', x.dataset.with === lib.person.together));
    setFilter(); reload();
  });
  if (!lib.menuHook) { document.addEventListener('click', hideMenu); lib.menuHook = true; }
  reload();
}

/** «No es esta persona» para las fotos seleccionadas. */
async function notThisPerson(ids) {
  await guard(async () => {
    const r = await api(`/people/${lib.person.id}/remove`, { method: 'POST', body: { assetIds: ids } });
    toast(`${photosLabel(r.removed)} ${r.removed === 1 ? 'quitada' : 'quitadas'} de ${lib.person.name || 'este grupo'}`);
    const left = await api('/people/' + lib.person.id).catch(() => null);
    if (left) reload(); else location.hash = '#/personas';
  });
}

// ------------------------------------------------------------------ Quién sale en una foto (visor)

async function renderViewerFaces(a, box) {
  const faces = await api(`/library/${a.id}/faces`).catch(() => []);
  if (!faces.length || !lib.viewer || lib.items[lib.viewer.idx] !== a || !box.isConnected) return;
  if (!ppl.names.length) ppl.names = (await api('/people').catch(() => ({ people: [] }))).people.filter(p => p.name).map(p => p.name);
  box.querySelector('.lv-faces')?.remove();
  const el = document.createElement('div');
  el.className = 'lv-faces';
  el.innerHTML = `<b>${t('Personas')}</b>${faces.map(f => `<div class="lv-face" data-face="${f.id}">
    <img class="face" alt="" width="40" height="40" src="/admin/api/faces/${f.id}">
    <span>${f.name ? `<a href="#/personas/${f.personId}">${esc(f.name)}</a>` : '<span class="muted">Sin nombre</span>'}</span>
    <button data-edit>${f.name ? 'Corregir' : '¿Quién es?'}</button>
    ${f.name ? `<button data-cover title="Usar esta cara como imagen de ${esc(f.name)}">Portada</button>` : ''}</div>`).join('')}`;
  box.prepend(el);
  el.querySelectorAll('.lv-face').forEach((row, i) => {
    const f = faces[i];
    row.onmouseenter = () => markFace(f);
    row.onmouseleave = () => markFace(null);
    const link = row.querySelector('a');
    if (link) link.onclick = () => closeViewer();
    row.querySelector('[data-edit]').onclick = () => guard(async () => {
      const n = await askName('¿Quién es?', f.name, !!f.name);
      if (n === null) return;
      await api('/faces/' + f.id, { method: 'PUT', body: { name: n } });
      if (n && !ppl.names.includes(n)) ppl.names.push(n);
      lib.peopleChanged = true;
      toast('Guardado'); renderViewerFaces(a, box);
    });
    const cover = row.querySelector('[data-cover]');
    if (cover) cover.onclick = () => guard(async () => {
      await api(`/people/${f.personId}/cover`, { method: 'PUT', body: { id: f.id } }); lib.peopleChanged = true; toast('Portada cambiada');
    });
  });
}

/** Recuadro sobre la foto del visor al pasar por encima de cada persona. */
function markFace(f) {
  document.querySelector('.lv-box')?.remove();
  const img = document.querySelector('.lv-media img');
  if (!f || !img || !img.naturalWidth) return;
  const stage = document.querySelector('.lv-stage').getBoundingClientRect(), r = img.getBoundingClientRect();
  // object-fit: contain puede dejar bandas dentro del elemento
  const k = Math.min(r.width / img.naturalWidth, r.height / img.naturalHeight);
  const w = img.naturalWidth * k, h = img.naturalHeight * k;
  const x = r.left - stage.left + (r.width - w) / 2, y = r.top - stage.top + (r.height - h) / 2;
  const b = document.createElement('div');
  b.className = 'lv-box';
  b.style.cssText = `left:${x + f.x * w}px;top:${y + f.y * h}px;width:${f.w * w}px;height:${f.h * h}px`;
  document.querySelector('.lv-stage').appendChild(b);
}
