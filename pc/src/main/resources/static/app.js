// ExtraLife — panel local. JavaScript sin dependencias; enrutado por hash.
'use strict';

const $view = document.getElementById('view');
const ADMIN_HEADERS = { 'X-ExtraLife-Admin': '1', 'Content-Type': 'application/json' };
let timers = [];

async function api(path, opts = {}) {
  const res = await fetch('/admin/api' + path, {
    method: opts.method || 'GET',
    headers: opts.method && opts.method !== 'GET' ? ADMIN_HEADERS : {},
    body: opts.body ? JSON.stringify(opts.body) : undefined
  });
  const type = res.headers.get('content-type') || '';
  const data = type.includes('json') ? await res.json() : null;
  if (!res.ok) throw new Error((data && data.message) || res.statusText);
  return data;
}

function esc(s) {
  return String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}
function bytes(n) {
  if (n == null) return '—';
  const u = ['B', 'KB', 'MB', 'GB', 'TB']; let i = 0; let v = n;
  while (v >= 1024 && i < u.length - 1) { v /= 1024; i++; }
  return v.toLocaleString(I18N.lang, { maximumFractionDigits: i ? 1 : 0 }) + ' ' + u[i];
}
function date(s) {
  if (!s) return '—';
  const d = typeof s === 'number' ? new Date(s) : new Date(s);
  return d.toLocaleString(I18N.lang, { dateStyle: 'medium', timeStyle: 'short' });
}
function toast(msg, error) {
  const el = document.getElementById('toast');
  el.textContent = msg; el.className = 'toast show' + (error ? ' error' : '');
  clearTimeout(el._t); el._t = setTimeout(() => el.className = 'toast', 4500);
}
function every(ms, fn) { timers.push(setInterval(fn, ms)); }
async function guard(fn) { try { await fn(); } catch (e) { toast(e.message, true); } }

// ------------------------------------------------------------------ Vistas

const views = {
  async '/'() {
    const [s, usb] = await Promise.all([api('/status'), api('/usb')]);
    const used = s.diskTotal ? (1 - s.diskFree / s.diskTotal) : 0;
    const level = s.diskFree < s.minFreeBytes * 2 ? 'danger' : used > .85 ? 'warn' : '';
    const devs = s.devices.filter(d => d.hasToken && !d.revoked);
    $view.innerHTML = `
      <h1>${t('Inicio')}</h1>
      <div class="grid">
        <div class="card"><h3>${t('Espacio en disco')}</h3>
          <div class="kpi">${bytes(s.diskFree)}</div>
          <div class="muted">${t('libres de')} ${bytes(s.diskTotal)}</div>
          <div class="bar ${level}"><span style="width:${(used * 100).toFixed(1)}%"></span></div>
          ${level === 'danger' ? `<p class="badge danger">Poco espacio: el PC rechazará archivados que no quepan</p>` : ''}
        </div>
        <div class="card"><h3>${t('Archivado')}</h3>
          <div class="kpi">${bytes(s.archiveBytes)}</div>
          <div class="muted">${s.archiveCount.toLocaleString(I18N.lang)} ${t('archivos')}</div>
        </div>
        ${backupUsageCard(s.storage, s)}
        <div class="card"><h3>${t('Estado')}</h3>
          <div class="kpi">${s.receivingPaused ? t('En pausa') : t('Recibiendo')}</div>
          <div class="muted">${s.activeUploads} subidas en curso</div>
          <div class="actions" style="margin-top:10px">
            <button id="pause">${s.receivingPaused ? 'Reanudar recepción' : 'Pausar recepción'}</button>
          </div>
        </div>
        <div class="card"><h3>${t('Cable USB')}</h3>
          <div class="kpi">${usb.phones.filter(p => p.bridged).length ? t('Conectado') : '—'}</div>
          <div class="muted">${usb.phones.filter(p => p.bridged).map(p => esc(p.model || p.serial)).join(', ') || (usb.adbFound ? 'Ningún móvil por cable' : 'adb no encontrado')}</div>
          <div class="actions" style="margin-top:10px"><a href="#/usb"><button>Ver</button></a></div>
        </div>
        <div class="card"><h3>${t('Dispositivos vinculados')}</h3>
          <div class="kpi">${devs.length}</div>
          <div class="muted">${devs.filter(d => d.online).length} ${t('En línea').toLowerCase()}</div>
        </div>
      </div>
      <h2>${t('Directorio raíz')}</h2>
      <div class="card row"><div><div>${esc(s.root)}</div>
        <div class="muted">${s.rootExists ? 'Organizado por dispositivo; cada carpeta replica las del móvil' : 'Se creará al recibir la primera foto'}</div></div>
        <button id="openRoot">${t('Abrir en el Explorador')}</button></div>
      <h2>${t('Dispositivos vinculados')}</h2>
      ${devs.length ? devs.map(deviceCard).join('') : `<div class="card row"><div>${t('Ninguno todavía')}</div><a class="btn primary" href="#/vincular"><button class="primary">${t('Vincular móvil')}</button></a></div>`}
      <h2>${t('Actividad reciente')}</h2>
      <div class="card" id="act">…</div>`;
    document.getElementById('openRoot').onclick = () => guard(() => api('/open-folder', { method: 'POST', body: {} }));
    document.getElementById('pause').onclick = () => guard(async () => {
      await api('/settings', { method: 'PUT', body: { 'upload.paused': String(!s.receivingPaused) } });
      route();
    });
    renderActivity(document.getElementById('act'), 8);
    bindUsageRefresh();
    every(10000, () => { if (location.hash === '' || location.hash === '#/') route(true); });
  },

  async '/vincular'() {
    $view.innerHTML = `<h1>${t('Vincular móvil')}</h1>
      <div class="card stack">
        <p>1. Instala la app <b>ExtraLife</b> en el móvil y pulsa <b>Vincular con el PC</b>.<br>
           2. Genera el código y escanéalo. Caduca a los 5 minutos y solo sirve una vez.<br>
           3. Para usarlo fuera de casa, instala Tailscale en el móvil con la misma cuenta, o activa Funnel en <a href="#/remoto">Acceso remoto</a>.</p>
        <div id="pairBox" class="actions"><button class="primary" id="gen">${t('Generar código QR')}</button></div>
      </div>`;
    const box = document.getElementById('pairBox');
    const show = (p) => {
      if (!p.open) { box.innerHTML = `<button class="primary" id="gen">${t('Generar código QR')}</button>`; document.getElementById('gen').onclick = open; return; }
      const left = () => Math.max(0, Math.round((new Date(p.expiresAt) - Date.now()) / 1000));
      box.innerHTML = `<div class="stack">
          <img class="qr" alt="Código QR de emparejamiento" src="/admin/api/pairing/qr.png?ts=${Date.now()}">
          <div>${t('Escanea este código con la app ExtraLife del móvil')} · ${t('Caduca en')} <b id="left">${left()}</b> s</div>
          <div class="muted">Direcciones incluidas: ${p.endpoints.map(e => `<span class="badge">${esc(e.t)}: ${esc(e.u)}</span>`).join(' ')}</div>
          <div class="actions"><button id="cancel">${t('Cancelar')}</button></div></div>`;
      document.getElementById('cancel').onclick = () => guard(async () => { await api('/pairing', { method: 'DELETE' }); show({ open: false }); });
      every(1000, () => { const el = document.getElementById('left'); if (el) el.textContent = left(); });
    };
    const open = () => guard(async () => show(await api('/pairing', { method: 'POST' })));
    document.getElementById('gen').onclick = open;
    const cur = await api('/pairing'); if (cur.open) show(cur);
    const before = (await api('/devices')).length;
    every(2000, async () => {
      if (location.hash !== '#/vincular') return;
      const list = await api('/devices');
      if (list.length > before) { toast('Móvil vinculado: ' + list[list.length - 1].name); location.hash = '#/dispositivos'; }
    });
  },

  async '/dispositivos'() {
    const list = await api('/devices');
    $view.innerHTML = `<h1>${t('Dispositivos')}</h1>
      ${list.length ? list.map(deviceCard).join('') : `<div class="card">${t('Ninguno todavía')}</div>`}
      <p class="muted">Cada dispositivo guarda sus fotos en su propia carpeta dentro del directorio raíz.
      Revocar el acceso no borra ninguna foto del PC.</p>`;
    $view.querySelectorAll('[data-revoke]').forEach(b => b.onclick = () => guard(async () => {
      if (!confirm('¿Revocar el acceso de este dispositivo? Tendrás que volver a vincularlo.')) return;
      await api(`/devices/${b.dataset.revoke}/revoke`, { method: 'POST' }); route();
    }));
    $view.querySelectorAll('[data-rename]').forEach(b => b.onclick = () => guard(async () => {
      const name = prompt('Nuevo nombre del dispositivo'); if (!name) return;
      await api(`/devices/${b.dataset.rename}/name`, { method: 'PUT', body: { name } }); route();
    }));
  },

  // '/archivo' (biblioteca de fotos) está en library.js

  async '/integridad'() {
    const [st, set] = await Promise.all([api('/status'), api('/settings')]);
    const i = st.integrity, b = st.backup;
    $view.innerHTML = `<h1>${t('Integridad y copia')}</h1>
      <h2>Verificación de integridad</h2>
      <div class="card stack">
        <p class="muted">Recalcula el SHA-256 de cada archivo y lo compara con el registrado al archivarlo.
        Última ejecución: ${date(st.integrityLastRun)}</p>
        <div>${i.running ? `En curso: ${i.checked} / ${i.total}` : i.finishedAt ? `Resultado: <span class="badge ok">${i.ok} correctos</span> <span class="badge ${i.missing ? 'danger' : ''}">${i.missing} ausentes</span> <span class="badge ${i.corrupt ? 'danger' : ''}">${i.corrupt} dañados</span>` : ''}</div>
        ${i.problems && i.problems.length ? `<pre>${esc(i.problems.join('\n'))}</pre>` : ''}
        <div class="actions"><button class="primary" id="verify" ${i.running ? 'disabled' : ''}>${t('Verificar ahora')}</button>
        <button id="rebuild">${t('Reconstruir índice')}</button></div>
        <p class="muted">«Reconstruir índice» vuelve a leer todos los manifiestos del directorio raíz. Úsalo tras mover o restaurar el archivo.</p>
      </div>
      <h2>Copia de seguridad secundaria</h2>
      <div class="card stack">
        <p class="muted">Copia incremental del archivo completo (fotos y manifiestos) a un disco externo o carpeta. Nunca borra nada en el destino.
        Se comprueba el espacio antes de copiar.</p>
        <div class="setting"><div>Carpeta de destino<div class="muted">p. ej. E:\\ExtraLife-Copia</div></div><input type="text" id="bkTarget" value="${esc(set['backup.target'])}"></div>
        <div class="setting"><div>Copia automática diaria</div><label class="switch"><input type="checkbox" id="bkOn" ${set['backup.enabled'] === 'true' ? 'checked' : ''}><span></span></label></div>
        <div class="setting"><div>Hora de la copia</div><input type="number" min="0" max="23" id="bkHour" value="${esc(set['backup.hour'])}"></div>
        ${st.storage && st.storage.backup ? `<div>${t('Ocupa ahora')}: <b>${bytes(st.storage.backup.bytes)}</b> (${st.storage.backup.files.toLocaleString(I18N.lang)} ${t('archivos')})${st.storage.backup.diskTotal ? ` · ${t('Destino')}: ${bytes(st.storage.backup.diskFree)} ${t('libres de')} ${bytes(st.storage.backup.diskTotal)}` : ''}${st.storage.backupSameDisk ? ' <span class="badge warn">' + t('Está en el mismo disco que el archivo: no protege si falla el disco') + '</span>' : ''}</div>` : ''}
        <div>${b.running ? `Copiando ${b.filesCopied} / ${b.filesToCopy} (${bytes(b.bytesCopied)} de ${bytes(b.bytesToCopy)})` : b.error ? `<span class="badge danger">${esc(b.error)}</span>` : b.finishedAt ? `Última copia: ${date(b.finishedAt)} — ${b.filesCopied} archivos` : ''}</div>
        <div class="actions"><button id="bkSave">${t('Guardar')}</button><button class="primary" id="bkRun">${t('Copiar ahora')}</button></div>
      </div>`;
    document.getElementById('verify').onclick = () => guard(async () => { await api('/integrity/run', { method: 'POST' }); toast('Verificación iniciada'); setTimeout(route, 800); });
    document.getElementById('rebuild').onclick = () => guard(async () => {
      const r = await api('/index/rebuild', { method: 'POST' });
      toast(`Índice reconstruido: ${r.assets} archivos de ${r.devices} dispositivos`); route();
    });
    document.getElementById('bkSave').onclick = () => guard(async () => {
      await api('/settings', { method: 'PUT', body: { 'backup.target': val('bkTarget'), 'backup.enabled': String(chk('bkOn')), 'backup.hour': val('bkHour') } });
      toast(t('Guardado'));
    });
    document.getElementById('bkRun').onclick = () => guard(async () => { await api('/backup/run', { method: 'POST' }); toast('Copia iniciada'); setTimeout(route, 800); });
    if (i.running || b.running) every(2000, () => { if (location.hash === '#/integridad') route(true); });
  },

  async '/remoto'() {
    const n = await api('/network');
    const ts = n.tailscale;
    $view.innerHTML = `<h1>${t('Acceso remoto')}</h1>
      <div class="card stack"><h3>Tailscale (recomendado)</h3>
        <div><span class="dot ${ts.running ? 'on' : ''}"></span>${ts.installed ? (ts.running ? 'Conectado' : 'Instalado, no conectado (' + esc(ts.backendState) + ')') : 'No instalado'}</div>
        ${ts.running ? `<div class="muted">IP: ${esc((ts.ips || []).join(', '))} · Nombre: ${esc(ts.dnsName || '—')}</div>` : ''}
        <p class="muted">Funciona con DS-Lite y sin abrir puertos: los dispositivos se conectan directamente (o mediante relés DERP) por un túnel WireGuard cifrado.
        Instala Tailscale en el móvil con la misma cuenta y vuelve a generar el QR: incluirá la dirección 100.x del PC.</p>
      </div>
      <h2>Tailscale Funnel (opcional)</h2>
      <div class="card stack">
        <p class="muted">Publica <b>solo la API</b> del móvil (no este panel) en <code>https://${esc(ts.dnsName || 'tu-pc.tu-tailnet.ts.net')}</code>, con un certificado público válido,
        para que el móvil pueda conectar <b>sin</b> instalar Tailscale. Todas las peticiones exigen el token del dispositivo. Las fotos siguen guardándose solo en tu PC.
        Requisitos (una vez): en el panel de administración de Tailscale activa <b>HTTPS</b> y permite el atributo <b>funnel</b> en tu política.</p>
        <div><span class="dot ${n.funnelEnabled ? 'on' : ''}"></span>${n.funnelEnabled ? 'Activo: ' + esc(n.funnelUrl) : 'Desactivado'}</div>
        <div class="actions">${n.funnelEnabled ? `<button class="danger" id="fOff">${t('Desactivar Funnel')}</button>` : `<button class="primary" id="fOn" ${ts.running ? '' : 'disabled'}>${t('Activar Funnel')}</button>`}
          <button id="fStatus">Ver estado</button></div>
        <pre id="fOut" style="display:none"></pre>
      </div>
      <h2>Direcciones que recibirá el móvil</h2>
      <div class="card"><table><thead><tr><th>Tipo</th><th>Dirección</th><th>Certificado</th></tr></thead><tbody>
        ${n.endpoints.map(e => `<tr><td>${esc(e.type)}</td><td>${esc(e.url)}</td><td>${e.pinned ? 'Propio (huella fijada)' : 'Público (Let\'s Encrypt)'}</td></tr>`).join('')}
      </tbody></table><p class="muted">El móvil prueba en este orden y usa la primera que responda.</p></div>`;
    const out = (r) => { const el = document.getElementById('fOut'); el.style.display = 'block'; el.textContent = r.output || (r.ok ? 'OK' : 'Error'); };
    const on = document.getElementById('fOn'), off = document.getElementById('fOff');
    if (on) on.onclick = () => guard(async () => { const r = await api('/funnel', { method: 'POST', body: { enabled: true } }); out(r); if (r.ok) { toast('Funnel activado'); setTimeout(route, 1500); } });
    if (off) off.onclick = () => guard(async () => { out(await api('/funnel', { method: 'POST', body: { enabled: false } })); route(); });
    document.getElementById('fStatus').onclick = () => guard(async () => out(await api('/funnel')));
  },

  async '/usb'() {
    const [u, set] = await Promise.all([api('/usb'), api('/settings')]);
    const phones = u.phones || [];
    $view.innerHTML = `<h1>${t('Cable USB')}</h1>
      <div class="card stack">
        <p>Transfiere las fotos por el cable, <b>sin Wi-Fi ni datos móviles</b>. ExtraLife detecta el móvil conectado y abre solo
        un túnel <code>adb reverse</code> al puerto ${u.port}; el tráfico sigue cifrado con el certificado de este PC.</p>
        <div><span class="dot ${u.enabled && u.adbFound ? 'on' : ''}"></span>${!u.enabled ? 'Desactivado'
          : u.adbFound ? 'Buscando móviles por USB cada 4 s' : 'No se encuentra adb.exe'}</div>
        ${u.adbPath ? `<div class="muted">adb: ${esc(u.adbPath)}</div>` : ''}
        ${u.error ? `<span class="badge danger">${esc(u.error)}</span>` : ''}
      </div>
      <h2>Móviles conectados</h2>
      <div class="card">${phones.length ? `<table><thead><tr><th>Móvil</th><th>Número de serie</th><th>Estado</th></tr></thead><tbody>
        ${phones.map(p => `<tr><td><span class="dot ${p.bridged ? 'on' : ''}"></span>${esc(p.model || '—')}</td><td class="muted">${esc(p.serial)}</td>
          <td>${p.bridged ? '<span class="badge ok">Listo: conexión por cable</span>' : `<span class="badge warn">${esc(p.error || p.state)}</span>`}</td></tr>`).join('')}
        </tbody></table>` : `<span class="muted">Ningún móvil conectado por USB con la depuración activada</span>`}
        <div class="actions" style="margin-top:12px"><button id="usbRefresh">Buscar ahora</button></div></div>
      <h2>Cómo usarlo</h2>
      <div class="card stack"><ol style="margin:0;padding-left:20px;line-height:1.7">
        <li>En el móvil activa las <b>Opciones para desarrolladores</b> (Ajustes → Información del teléfono → toca 7 veces «Número de compilación»).</li>
        <li>En Ajustes → Sistema → Opciones para desarrolladores, activa <b>Depuración USB</b>.</li>
        <li>Conecta el cable y acepta en el móvil «¿Permitir depuración USB?» (marca «Permitir siempre desde este ordenador»).</li>
        <li>En la app ExtraLife del móvil: Ajustes → Conexión con el PC → <b>Cable USB</b>. Con «Automática» también se usa el cable si está conectado.</li>
      </ol><p class="muted">No uses a la vez apps de anclaje inverso como Gnirehtet si quieres Tailscale: Android solo admite una VPN activa. El cable no necesita ninguna.</p></div>
      <h2>Opciones</h2>
      <div class="card">
        <div class="setting"><div>Conexión por cable<div class="muted">Detecta móviles y abre el túnel automáticamente</div></div>
          <label class="switch"><input type="checkbox" id="usbOn" ${set['usb.enabled'] === 'true' ? 'checked' : ''}><span></span></label></div>
        <div class="setting"><div>Ruta de adb.exe<div class="muted">Vacío = buscar en el SDK de Android, junto a la aplicación y en el PATH.
          Se descarga con «Android SDK Platform-Tools» de developer.android.com.</div></div>
          <input type="text" id="adbPath" placeholder="C:\platform-tools\adb.exe" value="${esc(set['usb.adbPath'])}"></div>
        <div class="actions" style="margin-top:12px"><button class="primary" id="usbSave">${t('Guardar')}</button></div>
      </div>`;
    document.getElementById('usbRefresh').onclick = () => guard(async () => { await api('/usb/refresh', { method: 'POST' }); route(true); });
    document.getElementById('usbSave').onclick = () => guard(async () => {
      await api('/settings', { method: 'PUT', body: { 'usb.enabled': String(chk('usbOn')), 'usb.adbPath': val('adbPath') } });
      await api('/usb/refresh', { method: 'POST' }); toast(t('Guardado')); route(true);
    });
    every(4000, () => { if (location.hash === '#/usb' && !document.activeElement.matches('input')) route(true); });
  },

  async '/reels'() {
    const r = await api('/reels');
    const st = r.status || {};
    const years = r.years.length ? r.years : [new Date().getFullYear()];
    const keep = window._reelForm || { year: years[0], seconds: 30, prompt: '', useAi: r.hasAiKey, music: !!r.music };
    $view.innerHTML = `
      <h1>Reels del año</h1>
      <p class="muted">Un vídeo vertical (9:16, como los reels de Instagram) con lo mejor del año: sobre todo fragmentos de vídeo,
        tus favoritos, personas y lugares distintos, con tarjetas de título y de estación creadas en el PC.
        Todo se elige y se monta en este ordenador; la IA es opcional y solo recibe unas palabras por momento, nunca fotos.</p>
      <div class="card stack">
        <div class="setting"><div>Año</div>
          <select id="rYear">${years.map(y => `<option ${y == keep.year ? 'selected' : ''}>${y}</option>`).join('')}</select></div>
        <div class="setting"><div>Duración</div>
          <div class="actions">${[15, 30, 60, 90].map(s => `<label class="chip"><input type="radio" name="rSec" value="${s}" ${s == keep.seconds ? 'checked' : ''}> ${s} s</label>`).join('')}</div></div>
        <div class="setting"><div>Indicación (opcional)<div class="muted">Por ejemplo: «solo viajes y playa», «momentos con amigos», «tono nostálgico».
          Sin indicación se usa la versión por defecto: lo mejor y más variado del año.</div></div>
          <textarea id="rPrompt" rows="2" style="min-width:320px" placeholder="Lo mejor del año">${esc(keep.prompt)}</textarea></div>
        <div class="setting"><div>Guion con IA<div class="muted">${r.hasAiKey ? `Modelo ${esc(r.aiModel)}. Elige y titula los momentos con unos cientos de tokens.` : 'Añade una clave abajo para activarlo.'}</div></div>
          <label class="switch"><input type="checkbox" id="rAi" ${keep.useAi && r.hasAiKey ? 'checked' : ''}><span></span></label></div>
        <div class="setting"><div>Música<div class="muted">${r.music ? esc(r.music) : 'Sin música: se oye el sonido de los vídeos. Elige un archivo abajo.'}</div></div>
          <label class="switch"><input type="checkbox" id="rMusic" ${keep.music && r.music ? 'checked' : ''} ${r.music ? '' : 'disabled'}><span></span></label></div>
        <div class="actions"><button class="primary" id="rGo" ${st.running ? 'disabled' : ''}>🎬 Crear reel</button></div>
        <div id="rStatus">${reelStatus(st)}</div>
      </div>
      <h2>Reels creados</h2>
      <div class="card">${r.files.length ? `<div class="grid">${r.files.map(f => `
        <div class="stack"><video src="/admin/api/reels/file/${encodeURIComponent(f.name)}" controls preload="metadata"
          style="width:100%;max-width:270px;aspect-ratio:9/16;background:#000;border-radius:12px"></video>
          <div>${esc(f.name)}</div><div class="muted">${bytes(f.size)} · ${date(f.modified)}</div>
          <div class="actions"><button data-reveal="${esc(f.name)}">Mostrar en la carpeta</button></div></div>`).join('')}</div>`
        : `<span class="muted">Todavía no hay reels. Se guardan en ${esc(r.folder)}</span>`}</div>
      <h2>Ajustes</h2>
      <div class="card">
        <div class="setting"><div>Clave de la API de Claude (Anthropic)<div class="muted">Opcional. Se guarda solo en este PC y nunca se muestra.
          ${r.hasAiKey ? '<span class="badge ok">Guardada</span>' : ''}</div></div>
          <input type="password" id="rKey" placeholder="${r.hasAiKey ? '••••••••' : 'sk-ant-…'}" autocomplete="off"></div>
        <div class="setting"><div>Modelo</div><input type="text" id="rModel" value="${esc(r.aiModel)}"></div>
        <div class="setting"><div>Archivo de música (MP3, M4A…)<div class="muted">Ruta completa de una canción tuya con derechos para publicarla.</div></div>
          <input type="text" id="rMusicPath" value="${esc(r.music || '')}" placeholder="C:\\Users\\…\\Música\\cancion.mp3"></div>
        <div class="actions" style="margin-top:12px"><button class="primary" id="rSave">${t('Guardar')}</button>
          ${r.hasAiKey ? '<button id="rClear">Borrar la clave</button>' : ''}</div>
      </div>`;
    const form = () => ({ year: +val('rYear'), seconds: +document.querySelector('input[name=rSec]:checked').value,
      prompt: val('rPrompt'), useAi: chk('rAi'), music: chk('rMusic') });
    document.getElementById('rGo').onclick = () => guard(async () => {
      window._reelForm = form(); await api('/reels', { method: 'POST', body: window._reelForm }); route(true);
    });
    const save = () => guard(async () => {
      const res = await api('/reels/settings', { method: 'PUT', body: { aiKey: val('rKey'), aiModel: val('rModel'), music: val('rMusicPath') } });
      toast(res.hasAiKey ? 'Guardado: guion con IA disponible' : t('Guardado'));
      window._reelForm = { ...form(), useAi: res.hasAiKey }; route(true);
    });
    document.getElementById('rSave').onclick = save;
    document.getElementById('rKey').onkeydown = e => { if (e.key === 'Enter') save(); };
    // Sin clave: activar el interruptor lleva al campo de la clave (y se guarda si ya está escrita)
    document.getElementById('rAi').onchange = e => {
      if (!e.target.checked || r.hasAiKey) return;
      if (val('rKey')) { save(); return; }
      e.target.checked = false; toast('Pega primero la clave de la API en Ajustes y pulsa Guardar');
      document.getElementById('rKey').focus();
    };
    const clr = document.getElementById('rClear');
    if (clr) clr.onclick = () => guard(async () => { await api('/reels/settings', { method: 'PUT', body: { clearKey: true } }); route(true); });
    document.querySelectorAll('[data-reveal]').forEach(b => b.onclick = () => guard(() =>
      api(`/reels/file/${encodeURIComponent(b.dataset.reveal)}/reveal`, { method: 'POST' })));
    // Mientras se monta: solo se actualiza el progreso (no se pierde lo que estés escribiendo)
    if (st.running) every(2000, async () => {
      if (location.hash !== '#/reels') return;
      const now = (await api('/reels')).status;
      document.getElementById('rStatus').innerHTML = reelStatus(now);
      if (!now.running) {
        document.getElementById('rGo').disabled = false;
        timers.forEach(clearInterval); timers = [];
        const typing = val('rKey') || val('rModel') !== r.aiModel || val('rMusicPath') !== (r.music || '');
        if (!typing) { window._reelForm = form(); route(true); }
      }
    });
  },

  async '/actividad'() {
    $view.innerHTML = `<h1>${t('Actividad')}</h1>
      <div class="actions" style="margin-bottom:12px"><a href="/admin/api/logs/export"><button>${t('Exportar registros')}</button></a></div>
      <div class="card" id="act">…</div>`;
    renderActivity(document.getElementById('act'), 300);
  },

  async '/ajustes'() {
    const s = await api('/settings');
    const openGroup = sessionStorage.getItem('settingsGroup') || 'storage';
    const group = (id, icon, title, summary, body) => `<details class="group" data-group="${id}" ${openGroup === id ? 'open' : ''}>
        <summary><span class="ico">${icon}</span><span class="gt"><b>${t(title)}</b><span class="muted">${summary}</span></span></summary>
        <div class="gbody">${body}</div></details>`;
    $view.innerHTML = `<h1>${t('Ajustes')}</h1>
      ${group('storage', '💾', 'Almacenamiento', esc(s['archive.root']), `
        <div class="setting"><div>${t('Directorio raíz')}<div class="muted">Dónde se guardan las fotos. Si apuntas a un archivo de ExtraLife ya existente, se reconstruye el índice.</div></div>
          <input type="text" id="root" value="${esc(s['archive.root'])}"></div>
        <div class="setting"><div>Espacio mínimo libre que se respeta (GB)<div class="muted">El PC rechaza archivados que lo invadan</div></div><input type="number" step="0.5" min="0" id="minFree" value="${(Number(s['space.minFreeBytes']) / 1073741824).toFixed(1)}"></div>
        <div class="setting"><div>Margen adicional (% de la selección)<div class="muted">Espacio extra exigido sobre lo que ocupa cada envío</div></div><input type="number" min="0" max="100" id="margin" value="${esc(s['space.marginPercent'])}"></div>`)}
      ${group('general', '🖥️', 'General', esc(s['server.name']) + (s.autostart ? ' · arranca con Windows' : ''), `
        <div class="setting"><div>${t('Nombre del PC')}<div class="muted">Se muestra en el móvil</div></div><input type="text" id="name" value="${esc(s['server.name'])}"></div>
        <div class="setting"><div>${t('Arrancar con Windows')}<div class="muted">Se inicia minimizado en la bandeja del sistema</div></div>
          <label class="switch"><input type="checkbox" id="auto" ${s.autostart ? 'checked' : ''} ${s.autostartSupported ? '' : 'disabled'}><span></span></label></div>
        <div class="setting"><div>${t('Idioma')}</div><select id="lang"><option value="es">Español</option><option value="en">English</option></select></div>`)}
      ${group('transfer', '⇅', 'Transferencias', s['upload.paused'] === 'true' ? 'Recepción en pausa' : 'Recibiendo · trozos de ' + Number(s['upload.chunkSize']) / 1048576 + ' MB', `
        <div class="setting"><div>Recibir fotos del móvil<div class="muted">Desactívalo para pausar todos los envíos (se reanudan solos)</div></div>
          <label class="switch"><input type="checkbox" id="recv" ${s['upload.paused'] === 'true' ? '' : 'checked'}><span></span></label></div>
        <div class="setting"><div>Tamaño de trozo de subida (MB)<div class="muted">Cada trozo se verifica con SHA-256; si se corta, se reanuda desde el último</div></div><input type="number" min="1" max="16" id="chunk" value="${Number(s['upload.chunkSize']) / 1048576}"></div>
        <div class="setting"><div>Conexión por cable USB</div><div><a href="#/usb">Opciones del cable USB →</a></div></div>`)}
      ${group('integrity', '🛡️', 'Integridad', s['integrity.enabled'] === 'true' ? 'Cada ' + esc(s['integrity.intervalDays']) + ' días' : 'Desactivada', `
        <div class="setting"><div>Verificación periódica de integridad<div class="muted">Recalcula el SHA-256 de todo el archivo</div></div><label class="switch"><input type="checkbox" id="intOn" ${s['integrity.enabled'] === 'true' ? 'checked' : ''}><span></span></label></div>
        <div class="setting"><div>Intervalo de verificación (días)</div><input type="number" min="1" id="intDays" value="${esc(s['integrity.intervalDays'])}"></div>`)}
      ${group('system', 'ℹ️', 'Sistema', 'Datos de la aplicación y API', `
        <div class="setting"><div>Directorio de datos de la aplicación<div class="muted">Base de datos, certificado y registros (no contiene fotos)</div></div><div class="muted">${esc(s.dataDir)}</div></div>
        <div class="setting"><div>Registros</div><div><a href="/admin/api/logs/export">${t('Exportar registros')}</a></div></div>
        <div class="setting"><div>Documentación de la API</div><div><a href="/swagger-ui.html" target="_blank">Swagger UI</a> · <a href="/v3/api-docs/v1-movil" target="_blank">OpenAPI JSON</a></div></div>`)}
      <div class="actions" style="margin-top:16px"><button class="primary" id="save">${t('Guardar')}</button></div>`;
    document.getElementById('lang').value = s['ui.language'] || 'es';
    $view.querySelectorAll('details.group').forEach(d => d.addEventListener('toggle', () => {
      if (d.open) {
        sessionStorage.setItem('settingsGroup', d.dataset.group);
        $view.querySelectorAll('details.group').forEach(o => { if (o !== d) o.open = false; });
      }
    }));
    document.getElementById('auto').onchange = (e) => guard(async () => {
      await api('/autostart', { method: 'PUT', body: { enabled: e.target.checked } }); toast(t('Guardado'));
    });
    document.getElementById('save').onclick = () => guard(async () => {
      const root = val('root');
      if (root !== s['archive.root'] && !confirm('¿Cambiar el directorio raíz a ' + root + '? Las fotos ya archivadas NO se mueven automáticamente.')) return;
      await api('/settings', { method: 'PUT', body: {
        'archive.root': root, 'server.name': val('name'), 'ui.language': val('lang'),
        'integrity.enabled': String(chk('intOn')), 'integrity.intervalDays': val('intDays'),
        'space.minFreeBytes': String(Math.round(Number(val('minFree')) * 1073741824)),
        'space.marginPercent': val('margin'), 'upload.chunkSize': String(Math.round(Number(val('chunk')) * 1048576)),
        'upload.paused': String(!chk('recv'))
      } });
      I18N.lang = val('lang'); toast(t('Guardado')); applyNav(); route();
    });
  }
};

function reelStatus(st) {
  return `${st.running ? `<div><b>${esc(st.step || '')}</b><div class="bar"><span style="width:${(st.progress * 100).toFixed(0)}%"></span></div></div>` : ''}
    ${st.error ? `<span class="badge danger">${esc(st.error)}</span>` : ''}
    ${!st.running && st.output ? `<span class="badge ok">Listo: ${esc(st.output)}</span>` : ''}
    ${st.aiNote ? `<div class="muted">${esc(st.aiNote)}</div>` : ''}`;
}
function val(id) { return document.getElementById(id).value.trim(); }
function chk(id) { return document.getElementById(id).checked; }

// Indicador de cuánto ocupan las copias (archivo principal, miniaturas y copia secundaria).
function pct(part, total) { return total > 0 ? Math.max(0, Math.min(100, part * 100 / total)) : 0; }
function usageBar(segs, total) {
  return `<div class="bar stacked" role="img" aria-label="${esc(segs.map(x => x.label + ': ' + bytes(x.bytes)).join(', '))}">
      ${segs.filter(x => x.bytes > 0).map(x => `<span class="${x.cls}" style="width:${pct(x.bytes, total).toFixed(2)}%" title="${esc(x.label)}: ${bytes(x.bytes)}"></span>`).join('')}</div>
    <div class="legend">${segs.map(x => `<span><i class="${x.cls}"></i>${esc(x.label)} · ${bytes(x.bytes)}</span>`).join('')}</div>`;
}
function backupUsageCard(u, s) {
  if (!u || !u.archive) {
    return `<div class="card wide"><h3>${t('Espacio de las copias de seguridad')}</h3>
      <div class="muted">${u && u.error ? esc(u.error) : t('Calculando…')}</div></div>`;
  }
  const a = u.archive, b = u.backup;
  const diskTotal = a.diskTotal || s.diskTotal;
  const extra = u.metadataBytes + u.tempBytes + u.thumbCacheBytes;
  const ours = a.bytes + u.thumbCacheBytes + (u.backupSameDisk && b ? b.bytes : 0);
  const otherUsed = Math.max(0, diskTotal - a.diskFree - ours);
  const segs = [
    { cls: 'seg-photo', label: t('Fotos'), bytes: u.photoBytes },
    { cls: 'seg-video', label: t('Vídeos'), bytes: u.videoBytes },
    { cls: 'seg-meta', label: t('Manifiestos y miniaturas'), bytes: extra },
  ];
  if (u.backupSameDisk && b) segs.push({ cls: 'seg-backup', label: t('Copia secundaria'), bytes: b.bytes });
  segs.push({ cls: 'seg-other', label: t('Otros archivos del disco'), bytes: otherUsed });
  const share = pct(ours, diskTotal);
  return `<div class="card wide"><div class="row" style="display:flex;justify-content:space-between;align-items:baseline;gap:12px">
      <h3 style="margin:0">${t('Espacio de las copias de seguridad')}</h3>
      <span class="muted" style="font-size:12px">${u.computing ? t('Calculando…') : t('Calculado') + ' ' + date(u.computedAt)}
        <button id="usageRefresh" style="margin-left:8px;min-height:26px;padding:2px 10px" ${u.computing ? 'disabled' : ''}>${t('Recalcular')}</button></span></div>
    <div class="kpi">${bytes(u.totalBytes)}</div>
    <div class="muted">${t('ocupan en total las copias de ExtraLife')} · ${share.toLocaleString(I18N.lang, { maximumFractionDigits: 1 })} % ${t('del disco del archivo')} (${esc(a.diskName || '')})</div>
    ${usageBar(segs, diskTotal)}
    <div class="usage-rows">
      <span>🗂️</span><span>${t('Archivo principal')}<div class="muted" style="font-size:12px">${esc(a.path)} · ${a.files.toLocaleString(I18N.lang)} ${t('archivos')}</div></span><b class="num">${bytes(a.bytes)}</b>
      <span>🖼️</span><span>${t('Miniaturas del PC (caché)')}<div class="muted" style="font-size:12px">${t('Se pueden regenerar; no son copias')}</div></span><b class="num">${bytes(u.thumbCacheBytes)}</b>
      <span>💽</span><span>${t('Copia secundaria')}<div class="muted" style="font-size:12px">${b ? (b.exists ? esc(b.path) + ' · ' + b.files.toLocaleString(I18N.lang) + ' ' + t('archivos') + (b.diskTotal ? ' · ' + bytes(b.diskFree) + ' ' + t('libres de') + ' ' + bytes(b.diskTotal) : '') : esc(b.path) + ' · ' + t('no disponible (¿disco desconectado?)')) : `<a href="#/integridad">${t('Sin configurar')}</a>`}</div></span><b class="num">${b ? bytes(b.bytes) : '—'}</b>
    </div>
    ${u.error ? `<p class="badge danger">${esc(u.error)}</p>` : ''}</div>`;
}
function bindUsageRefresh() {
  const btn = document.getElementById('usageRefresh');
  if (btn) btn.onclick = () => guard(async () => { await api('/storage/refresh', { method: 'POST' }); toast(t('Calculando…')); setTimeout(() => route(true), 1500); });
}

function deviceCard(d) {
  return `<div class="card row" style="margin-bottom:8px"><div>
      <div><span class="dot ${d.online ? 'on' : ''}"></span><b>${esc(d.name)}</b> <span class="muted">${esc(d.model || '')}</span>
      ${d.revoked || !d.hasToken ? `<span class="badge warn">sin acceso</span>` : ''}</div>
      <div class="muted">${d.assets.toLocaleString(I18N.lang)} ${t('archivos')} · ${bytes(d.bytes)} · Carpeta «${esc(d.folderName)}» · Visto: ${date(d.lastSeenAt)}</div></div>
      <div class="actions"><button data-rename="${esc(d.id)}">${t('Renombrar')}</button>
      ${d.hasToken && !d.revoked ? `<button class="danger" data-revoke="${esc(d.id)}">${t('Revocar acceso')}</button>` : ''}</div></div>`;
}

async function renderActivity(el, limit) {
  const list = await api('/activity?limit=' + limit);
  el.innerHTML = list.length ? `<table><tbody>${list.map(a => `<tr><td class="muted" style="white-space:nowrap">${date(a.ts)}</td>
      <td><span class="badge ${a.level === 'ERROR' ? 'danger' : a.level === 'WARN' ? 'warn' : ''}">${esc(a.type)}</span></td><td>${esc(a.message)}</td></tr>`).join('')}</tbody></table>`
    : `<span class="muted">Sin actividad todavía</span>`;
}

// ------------------------------------------------------------------ Enrutado

function applyNav() {
  document.querySelectorAll('.nav a[data-route]').forEach(a => {
    const lbl = a.querySelector('.lbl');
    if (!a.dataset.es) a.dataset.es = lbl.textContent;
    lbl.textContent = t(a.dataset.es);
    a.title = lbl.textContent;
  });
}

async function route(silent) {
  timers.forEach(clearInterval); timers = [];
  const path = (location.hash.replace(/^#/, '') || '/');
  // «/personas/12» usa la vista «/personas» con el parámetro 12
  const [, base, param] = path.split('/');
  document.querySelectorAll('.nav a').forEach(a => a.classList.toggle('active', a.dataset.route === '/' + base));
  const view = views['/' + base] || views['/'];
  try { await view(param); if (!silent) $view.focus(); } catch (e) { $view.innerHTML = `<h1>Error</h1><div class="card">${esc(e.message)}</div>`; }
}

(async () => {
  try { const s = await api('/settings'); I18N.lang = s['ui.language'] || 'es'; } catch (e) { /* idioma por defecto */ }
  document.documentElement.lang = I18N.lang;
  applyNav();
  window.addEventListener('hashchange', () => route());
  route();
})();
