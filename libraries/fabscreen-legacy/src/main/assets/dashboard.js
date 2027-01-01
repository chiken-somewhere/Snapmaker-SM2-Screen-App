const $ = id => document.getElementById(id);
const motionEls = document.querySelectorAll('.motion');
const workType = Number(window.SM_WORKTYPE || 0);

let currentStep = 10, encLed = 0, encFan = 0, purOn = false, crosshairOn = false, weakBeamOn = false, safeLaserPower = null, isHighPowerLaser = false;
let manualAuthOpen = false, wasUnauth = false;
let polling = false, addonPolling = false;
const TOOLS = [0, 1, 2, 3];
let secondHead = false, toolValues = null;
let dualExtruder = false, activeTool = 0, isPrinting = false;
let cachedFiles = [], cmdHistory = [], cmdIdx = -1;
const lastCache = {};

$('activeTool').textContent = ['Unknown', '3D Printing (FDM)', 'Laser', 'CNC'][workType] || 'Unknown';
if (workType !== 1) document.body.classList.add('not-fdm');
if (workType === 2) document.body.classList.add('is-laser');

function setTxt(id, val) {
  if (lastCache[id] !== val) {
    lastCache[id] = val;
    $(id).textContent = val;
  }
}

function setGauge(ringId, actId, tgtId, act, tgt, maxVal) {
  const actStr = act.toFixed(1) + ' °C';
  const tgtStr = '/ ' + tgt + ' °C';
  setTxt(actId, actStr);
  setTxt(tgtId, tgtStr);
  const pct = Math.max(0, Math.min(100, (act / (tgt > 0 ? tgt : maxVal)) * 100)).toFixed(1);
  const color = tgt > 0 ? (Math.abs(act - tgt) <= 2 ? '#2e7d32' : '#ef6c00') : '#1976d2';
  const key = pct + '|' + color;
  if (lastCache[ringId] !== key) {
    lastCache[ringId] = key;
    const el = $(ringId);
    el.style.setProperty('--p', pct);
    el.style.setProperty('--c', color);
  }
}

function switchTab(name) {
  document.querySelectorAll('.tab').forEach(b => b.classList.remove('active'));
  document.querySelectorAll('.pane').forEach(p => p.classList.remove('active'));
  $('tabBtn' + name.charAt(0).toUpperCase() + name.slice(1)).classList.add('active');
  $('tab-' + name).classList.add('active');
}

function setStep(val) {
  currentStep = val;
  document.querySelectorAll('.step-btn').forEach(b => {
    b.classList.toggle('active', parseFloat(b.dataset.v) === val);
  });
}

function logTerm(msg, cls = '') {
  const box = $('termLog');
  const div = document.createElement('div');
  div.className = 'term-line ' + cls;
  div.textContent = '[' + new Date().toTimeString().slice(0, 8) + '] ' + msg;
  box.appendChild(div);
  if (box.children.length > 250) box.removeChild(box.firstChild);
  box.scrollTop = box.scrollHeight;
}

function handleTermKey(e) {
  if (e.key === 'Enter') {
    sendGcode();
  } else if (e.key === 'ArrowUp' && cmdHistory.length) {
    e.preventDefault();
    cmdIdx = Math.min(cmdIdx + 1, cmdHistory.length - 1);
    $('gcodeIn').value = cmdHistory[cmdIdx];
  } else if (e.key === 'ArrowDown') {
    e.preventDefault();
    cmdIdx = Math.max(cmdIdx - 1, -1);
    $('gcodeIn').value = cmdIdx >= 0 ? cmdHistory[cmdIdx] : '';
  }
}

const genKey = () => 'web-' + Math.random().toString(36).slice(2, 10) + Math.random().toString(36).slice(2, 10);
const getApiKey = () => {
  let k = localStorage.getItem('sm_api_key');
  if (!k) { k = genKey(); localStorage.setItem('sm_api_key', k); }
  return k;
};
$('apiKeyIn').value = getApiKey();

function toggleAuthBox() {
  manualAuthOpen = !manualAuthOpen;
  $('authBar').style.display = manualAuthOpen ? 'flex' : 'none';
}

function refreshAll() { poll(); pollAddons(); loadFiles(); }

function saveApiKey() {
  const v = $('apiKeyIn').value.trim();
  if (!v) return;
  localStorage.setItem('sm_api_key', v);
  manualAuthOpen = false;
  if (ws) ws.close();
  connectWs();
  refreshAll();
}

function regenApiKey() {
  const k = genKey();
  $('apiKeyIn').value = k;
  localStorage.setItem('sm_api_key', k);
  if (ws) ws.close();
  connectWs();
  refreshAll();
}

const fmtTime = s => {
  if (s == null || s < 0) return '--:--';
  const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), sec = Math.floor(s % 60);
  return (h > 0 ? h + ':' : '') + String(m).padStart(2, '0') + ':' + String(sec).padStart(2, '0');
};

const fmtSize = b => b == null ? '' : (b < 1024 ? b + ' B' : (b < 1048576 ? (b / 1024).toFixed(1) + ' KB' : (b / 1048576).toFixed(1) + ' MB'));

async function api(url, method = 'GET', body = null) {
  const opts = { method, headers: { 'X-Api-Key': getApiKey() } };
  if (body instanceof FormData) opts.body = body;
  else if (body) {
    opts.headers['Content-Type'] = 'application/json';
    opts.body = JSON.stringify(body);
  }
  const r = await fetch(url, opts);
  if (r.status === 401 || r.status === 403) {
    wasUnauth = true;
    $('authBar').style.display = 'flex';
    const b = $('stateBadge');
    b.textContent = 'UNAUTH';
    b.className = 'pill paused';
    setTxt('stText', 'Unauthorized');
    throw new Error('Unauthorized');
  }
  if (!r.ok) {
    let errMsg = 'HTTP ' + r.status;
    try { const d = await r.json(); if (d && d.error) errMsg = d.error; } catch (e) {}
    throw new Error(errMsg);
  }
  if (!manualAuthOpen) $('authBar').style.display = 'none';
  if (wasUnauth) { wasUnauth = false; loadFiles(); pollAddons(); }
  return r.status === 204 || !(r.headers.get('content-type') || '').includes('json') ? null : r.json();
}

async function gcode(cmd) {
  try {
    await api('/api/printer/command', 'POST', { commands: [cmd] });
  } catch (e) {
    logTerm('Err: ' + e.message, 'err');
  }
}

async function sendGcode() {
  const c = $('gcodeIn').value.trim();
  if (!c) return;
  if (cmdHistory[0] !== c) cmdHistory.unshift(c);
  if (cmdHistory.length > 50) cmdHistory.pop();
  cmdIdx = -1;
  $('gcodeIn').value = '';
  if (!ws || ws.readyState !== WebSocket.OPEN) logTerm('Send: ' + c);
  await gcode(c);
}

async function jobCmd(command, action) {
  try {
    await api('/api/job', 'POST', action ? { command, action } : { command });
    poll();
  } catch (e) {
    alert(e.message);
  }
}

async function setTool(idx, t) {
  await api('/api/printer/tool', 'POST', { command: 'target', targets: { ['tool' + idx]: t } });
  poll();
}

async function setBed(target) {
  await api('/api/printer/bed', 'POST', { command: 'target', target });
  poll();
}

async function presetTemp(nozzle, bed) {
  const tool = dualExtruder && activeTool > 0 ? activeTool : 0;
  $('inT' + tool).value = nozzle;
  $('inBed').value = bed;
  await Promise.all([setTool(tool, nozzle), setBed(bed)]);
}

async function cooldown() {
  const targets = { tool0: 0 };
  if (dualExtruder) targets.tool1 = 0;
  if (secondHead) targets.tool2 = targets.tool3 = 0;
  await Promise.all([api('/api/printer/tool', 'POST', { command: 'target', targets }), setBed(0)]);
  poll();
}

function showActiveTool(tool) {
  activeTool = tool;
  for (const i of TOOLS) $('btnTool' + i).classList.toggle('btn-pri', i === tool);
}

async function selectTool(tool) {
  // The controller only changes the coordinates, the head has to be there already.
  if (secondHead && (tool > 1) !== (activeTool > 1) && !confirm(EXT.otherHead.replace('{0}', tool))) return;
  try {
    await api('/api/printer/tool', 'POST', { command: 'select', tool: 'tool' + tool });
    showActiveTool(tool);
  } catch (e) {
    alert(toolError(e.message));
  }
}

async function extrude(amount) {
  const body = { command: 'extrude', amount };
  if (dualExtruder && activeTool >= 0) body.tool = 'tool' + activeTool;
  try {
    await api('/api/printer/tool', 'POST', body);
  } catch (e) {
    alert(toolError(e.message));
  }
}

async function setFan(i) {
  const percent = Math.max(0, Math.min(100, Math.round(+$('inFan' + i).value || 0)));
  $('inFan' + i).value = percent;
  try {
    await api('/api/snapmaker/fan', 'POST', { fan: i, percent, hold: $('chkFan' + i).checked });
  } catch (e) {
    alert(e.message);
  }
}

const EXT_TEXTS = {
  en: { user: 'Paused by user', filament: 'Paused: filament has run out', lift: 'Paused: nozzle was pushed up', door: 'Paused: enclosure door is open', controller: 'Paused by the controller', fan: 'Part Fan', hold: 'Hold', cooldown: 'Cooldown', unknownTool: 'Active tool is unknown', cold: 'T{0} is too cold ({1} °C)', switchFailed: 'Switching the tool failed', allTools: 'All nozzles', speed: 'Speed', flow: 'Flow', otherHead: 'T{0} belongs to the other head. Is this head mounted on the carriage?' },
  de: { user: 'Pausiert durch Benutzer', filament: 'Pausiert: Filament ist leer', lift: 'Pausiert: Düse wurde hochgedrückt', door: 'Pausiert: Gehäusetür ist offen', controller: 'Pausiert durch den Controller', fan: 'Bauteillüfter', hold: 'Dauerhaft', cooldown: 'Abkühlen', unknownTool: 'Aktives Werkzeug ist unbekannt', cold: 'T{0} ist zu kalt ({1} °C)', switchFailed: 'Umschalten der Düse fehlgeschlagen', allTools: 'Alle Düsen', speed: 'Geschwindigkeit', flow: 'Flussrate', otherHead: 'T{0} gehört zum anderen Kopf. Sitzt dieser Kopf auf dem Schlitten?' },
  fr: { user: 'En pause par l’utilisateur', filament: 'En pause : plus de filament', lift: 'En pause : la buse a été soulevée', door: 'En pause : la porte du caisson est ouverte', controller: 'En pause par le contrôleur', fan: 'Ventilateur', hold: 'Maintenir', cooldown: 'Refroidir', unknownTool: 'Outil actif inconnu', cold: 'T{0} est trop froid ({1} °C)', switchFailed: 'Échec du changement de buse', allTools: 'Toutes les buses', speed: 'Vitesse', flow: 'Débit', otherHead: 'T{0} appartient à l’autre tête. Cette tête est-elle montée sur le chariot ?' },
  es: { user: 'Pausado por el usuario', filament: 'Pausado: filamento agotado', lift: 'Pausado: la boquilla fue empujada hacia arriba', door: 'Pausado: la puerta de la carcasa está abierta', controller: 'Pausado por el controlador', fan: 'Ventilador', hold: 'Mantener', cooldown: 'Enfriar', unknownTool: 'Se desconoce la herramienta activa', cold: 'T{0} está demasiado frío ({1} °C)', switchFailed: 'No se pudo cambiar de boquilla', allTools: 'Todas las boquillas', speed: 'Velocidad', flow: 'Flujo', otherHead: 'T{0} pertenece al otro cabezal. ¿Está montado en el carro?' },
  pl: { user: 'Wstrzymano przez użytkownika', filament: 'Wstrzymano: brak filamentu', lift: 'Wstrzymano: dysza została uniesiona', door: 'Wstrzymano: drzwi obudowy są otwarte', controller: 'Wstrzymano przez kontroler', fan: 'Wentylator', hold: 'Utrzymaj', cooldown: 'Schłodź', unknownTool: 'Aktywne narzędzie jest nieznane', cold: 'T{0} jest za zimne ({1} °C)', switchFailed: 'Nie udało się przełączyć dyszy', allTools: 'Wszystkie dysze', speed: 'Prędkość', flow: 'Przepływ', otherHead: 'T{0} należy do drugiej głowicy. Czy ta głowica jest na wózku?' },
  ja: { user: 'ユーザーが一時停止しました', filament: '一時停止：フィラメント切れ', lift: '一時停止：ノズルが押し上げられました', door: '一時停止：エンクロージャーのドアが開いています', controller: 'コントローラーが一時停止しました', fan: 'パーツファン', hold: '固定', cooldown: '冷却', unknownTool: '使用中のツールが不明です', cold: 'T{0} の温度が低すぎます（{1} °C）', switchFailed: 'ノズルの切り替えに失敗しました', allTools: 'すべてのノズル', speed: '速度', flow: 'フロー', otherHead: 'T{0} はもう一方のヘッドのツールです。このヘッドはキャリッジに装着されていますか？' },
  zh: { user: '用户已暂停', filament: '已暂停：耗材用尽', lift: '已暂停：喷嘴被顶起', door: '已暂停：外罩门已打开', controller: '控制器已暂停', fan: '部件风扇', hold: '保持', cooldown: '冷却', unknownTool: '当前工具未知', cold: 'T{0} 温度过低（{1} °C）', switchFailed: '切换喷嘴失败', allTools: '所有喷嘴', speed: '速度', flow: '流量', otherHead: 'T{0} 属于另一个工具头。该工具头是否已安装在滑架上？' }
};
const PAUSE_REASONS = ['user', 'filament', 'lift', 'door', 'controller'];
const EXT = EXT_TEXTS[(navigator.language || 'en').slice(0, 2).toLowerCase()] || EXT_TEXTS.en;
setTxt('lblFan0', EXT.fan);
for (const i of [1, 2, 3]) setTxt('lblFan' + i, EXT.fan + ' T' + i);
for (const i of TOOLS) {
  setTxt('lblSpeed' + i, EXT.speed + ' T' + i);
  setTxt('lblFlow' + i, EXT.flow + ' T' + i);
}
setTxt('lblAllTools', EXT.allTools);
for (const el of document.querySelectorAll('.hold-txt')) el.textContent = EXT.hold;
setTxt('btnCooldown', EXT.cooldown);

// The messages of the server are English.
function toolError(message) {
  const cold = /T(\d) is too cold \((-?\d+)/.exec(message);
  if (cold) return EXT.cold.replace('{0}', cold[1]).replace('{1}', cold[2]);
  if (message.includes('Active tool is unknown')) return EXT.unknownTool;
  if (message.includes('Switching the tool failed')) return EXT.switchFailed;
  return message;
}

function showPauseReason(reason, errorBits) {
  let text = PAUSE_REASONS.includes(reason) ? EXT[reason] : '';
  if (reason === 'controller' && errorBits) text += ' (0x' + (errorBits >>> 0).toString(16).toUpperCase() + ')';
  $('pauseBox').classList.toggle('hide', !text);
  setTxt('pauseBox', text);
}

// T2/T3 disappear again if the second head is not connected.
function showSecondHead(online) {
  if (secondHead === online) return;
  secondHead = online;
  for (const i of [2, 3]) {
    for (const id of ['rowT', 'rowFan', 'btnTool']) $(id + i).classList.toggle('hide', !online);
  }
  showToolRows();
}

// Speed and flow of each nozzle, only if the controller firmware knows them.
function showToolValues(tools) {
  const first = !toolValues && tools;
  toolValues = tools || null;
  if (first) $('chkAllTools').checked = tools.every(t => t.speed === tools[0].speed);
  showToolRows();
  if (!tools) return;
  const show = (id, value) => {
    // Do not overwrite a value the user is just typing.
    if (document.activeElement === $(id) || lastCache[id] === value) return;
    lastCache[id] = value;
    $(id).value = value;
  };
  tools.forEach((t, i) => { show('inSpeed' + i, t.speed); show('inFlow' + i, t.flow); });
  if ($('chkAllTools').checked && tools[activeTool]) show('inSpeed', tools[activeTool].speed);
}

function showToolRows() {
  const count = toolValues ? toolValues.length : 0;
  const all = !count || $('chkAllTools').checked;
  $('rowSpeedMode').classList.toggle('hide', !count);
  $('rowSpeed').classList.toggle('hide', !all);
  $('rowFlow').classList.toggle('hide', count > 0);
  for (const i of TOOLS) {
    $('rowSpeed' + i).classList.toggle('hide', all || i >= count);
    $('rowFlow' + i).classList.toggle('hide', i >= count);
  }
}

async function setToolValue(kind, tool) {
  const el = $('in' + kind + tool);
  const value = Math.max(+el.min, Math.min(+el.max, Math.round(+el.value || 100)));
  el.value = value;
  await gcode((kind === 'Speed' ? 'M220' : 'M221') + ' T' + tool + ' S' + value);
}

function showFans(fans) {
  fans.forEach((f, i) => {
    if (i > 0) $('rowFan' + i).classList.remove('hide');
    // Do not overwrite a value the user is just typing.
    if (!isPrinting || document.activeElement === $('inFan' + i)) return;
    if (lastCache['fan' + i] !== f.percent) {
      lastCache['fan' + i] = f.percent;
      $('inFan' + i).value = f.percent;
    }
    $('chkFan' + i).checked = f.hold;
  });
}

const home = axes => api('/api/printer/printhead', 'POST', { command: 'home', axes });

function jog(d) {
  const p = { command: 'jog' };
  for (const k in d) p[k] = d[k] * currentStep;
  return api('/api/printer/printhead', 'POST', p);
}

async function postAddon(payload) {
  await api('/api/snapmaker/addons', 'POST', payload);
  pollAddons();
}
const toggleEncLed = () => postAddon({ enclosureLed: encLed > 0 ? 0 : 100 });
const toggleEncFan = () => postAddon({ enclosureFan: encFan > 0 ? 0 : 100 });
const togglePurifier = () => postAddon({ airPurifierOn: !purOn });

async function setLaserPower(power) {
  const p = Math.max(0, Math.min(100, power));
  await api('/api/snapmaker/addons', 'POST', { laserPower: p });
  pollAddons();
}

async function toggleCrosshair() {
  crosshairOn = !crosshairOn;
  $('btnCrosshair').textContent = 'Crosshair: ' + (crosshairOn ? 'ON' : 'OFF');
  $('btnCrosshair').className = crosshairOn ? 'motion btn-pri btn-sm' : 'motion btn-sm';
  await api('/api/snapmaker/addons', 'POST', { laserCrosshair: crosshairOn });
}

async function toggleWeakBeam() {
  weakBeamOn = !weakBeamOn;
  const p = Number(safeLaserPower || 0.5);
  $('btnWeakBeam').textContent = p + '% Dot: ' + (weakBeamOn ? 'ON' : 'OFF');
  $('btnWeakBeam').className = weakBeamOn ? 'motion btn-pri btn-sm' : 'motion btn-sm';
  const onCmd = isHighPowerLaser ? ('M3 P' + p) : ('M3 P' + p + ' S' + +(p * 2.55).toFixed(2));
  await gcode(weakBeamOn ? onCmd : 'M5');
}

async function setOrigin(op) {
  try {
    await postAddon({ origin: op });
  } catch (e) {
    if (e.message === 'Machine is not homed') {
      if (confirm('Machine is not homed. Home now?')) {
        try {
          await home(['x', 'y', 'z']);
          await postAddon({ origin: op });
        } catch (err) { alert(err.message); }
      }
    } else {
      alert(e.message);
    }
  }
}

async function printFile(n) {
  if (workType === 2) {
    const choice = prompt('Start ' + n + ':\n1 = Auto-measure thickness\n2 = Manual thickness\n3 = Configure on touchscreen', '3');
    if (!choice) return;
    try {
      if (choice === '1') {
        const a = await api('/api/snapmaker/addons');
        const m = await api('/api/request_Laser_Material_Thickness?x=' + a.measureX + '&y=' + a.measureY + '&feedRate=3000');
        if (!m || !m.status) { alert('Thickness measurement failed'); return; }
        await api('/api/files/local/' + encodeURIComponent(n), 'POST', { command: 'select', print: true, laserMode: 'manual', thickness: m.thickness });
      } else if (choice === '2') {
        const t = prompt('Material thickness (mm):', '3.0');
        if (t === null) return;
        await api('/api/files/local/' + encodeURIComponent(n), 'POST', { command: 'select', print: true, laserMode: 'manual', thickness: parseFloat(t) || 0 });
      } else {
        await api('/api/files/local/' + encodeURIComponent(n), 'POST', { command: 'select', print: true, laserMode: 'screen' });
      }
    } catch (e) {
      alert(e.message);
    }
    poll();
    return;
  }
  if (confirm('Start printing ' + n + '?')) {
    await api('/api/files/local/' + encodeURIComponent(n), 'POST', { command: 'select', print: true });
    poll();
  }
}

async function delFile(n) {
  if (confirm('Delete ' + n + '?')) {
    await api('/api/files/local/' + encodeURIComponent(n), 'DELETE');
    delete thumbCache[n];
    loadFiles();
  }
}

function mkBtn(cls, txt, fn) {
  const b = document.createElement('button');
  b.className = cls;
  b.textContent = txt;
  b.onclick = fn;
  return b;
}

const thumbCache = {};
let lastJobThumb = null;
function getThumbUrl(name) {
  if (!(name in thumbCache)) {
    thumbCache[name] = fetch('/api/files/local/' + encodeURIComponent(name) + '/thumbnail', {
      headers: { 'X-Api-Key': getApiKey() }
    }).then(r => r.ok ? r.blob().then(b => URL.createObjectURL(b)) : null).catch(() => null);
  }
  return thumbCache[name];
}
let hoveredFile = null;
async function showThumb(e, name) {
  hoveredFile = name;
  const tip = $('thumbTip'), img = $('thumbImg');
  const rect = e.currentTarget.getBoundingClientRect();
  const url = await getThumbUrl(name);
  if (hoveredFile !== name || !url) { if (hoveredFile === name) tip.style.display = 'none'; return; }
  img.src = url;
  if (window.innerWidth <= 820) {
    tip.style.left = Math.max(8, Math.min(window.innerWidth - 200, rect.left)) + 'px';
    tip.style.top = Math.min(window.innerHeight - 200, rect.bottom + 4) + 'px';
  } else {
    tip.style.left = Math.min(window.innerWidth - 200, rect.right + 8) + 'px';
    tip.style.top = Math.max(8, Math.min(window.innerHeight - 200, rect.top)) + 'px';
  }
  tip.style.display = 'block';
}
function hideThumb() { hoveredFile = null; $('thumbTip').style.display = 'none'; }

function renderFiles() {
  const q = $('fileFilter').value.toLowerCase();
  const list = $('fileList');
  const filtered = cachedFiles.filter(f => f.name.toLowerCase().includes(q));
  if (!filtered.length) {
    list.innerHTML = '<div class="muted">No matching files.</div>';
    return;
  }
  const frag = document.createDocumentFragment();
  for (const f of filtered) {
    const row = document.createElement('div');
    row.className = 'file-row';
    row.onmouseenter = e => { if (window.innerWidth > 820) showThumb(e, f.name); };
    row.onmouseleave = hideThumb;
    const info = document.createElement('div');
    info.className = 'file-info';
    info.onclick = e => { e.stopPropagation(); hoveredFile === f.name ? hideThumb() : showThumb({ currentTarget: row }, f.name); };
    const nm = document.createElement('span');
    nm.className = 'file-name';
    nm.title = f.name;
    nm.textContent = f.name;
    const sz = document.createElement('span');
    sz.className = 'file-sz';
    sz.textContent = fmtSize(f.size);
    info.append(nm, sz);
    row.append(info, mkBtn('btn-pri btn-xs', 'Print', () => printFile(f.name)), mkBtn('btn-danger btn-xs', 'Del', () => delFile(f.name)));
    frag.appendChild(row);
  }
  list.innerHTML = '';
  list.appendChild(frag);
}

async function loadFiles() {
  try {
    const d = await api('/api/files/local');
    cachedFiles = d.files || [];
    renderFiles();
  } catch (e) {}
}

async function pollAddons() {
  if (document.hidden || addonPolling) return;
  addonPolling = true;
  try {
    const a = await api('/api/snapmaker/addons');
    if (a.enclosureReady) {
      $('encRow').classList.remove('hide');
      encLed = a.enclosureLed;
      $('btnEncLed').textContent = encLed > 0 ? 'ON' : 'OFF';
      $('btnEncLed').className = encLed > 0 ? 'btn-pri btn-sm' : 'btn-sm';
      encFan = a.enclosureFan;
      $('btnEncFan').textContent = encFan > 0 ? (encFan === 100 ? 'ON' : encFan + '%') : 'OFF';
      $('btnEncFan').className = encFan > 0 ? 'btn-pri btn-sm' : 'btn-sm';
    }
    if (a.airPurifierReady) {
      $('purRow').classList.remove('hide');
      purOn = a.airPurifierOn;
      $('btnPur').textContent = purOn ? 'ON' : 'OFF';
      $('btnPur').className = purOn ? 'btn-pri btn-sm' : 'btn-sm';
    }
    if (a.activeTool != null) showActiveTool(a.activeTool);
    showToolValues(a.tools);
    if (a.fans) showFans(a.fans);
    if (a.isLaser) {
      $('btnCrosshair').classList.toggle('hide', !a.hasCrosshair);
      isHighPowerLaser = !!a.isHighPowerLaser;
      if (a.safeLaserPower != null && a.safeLaserPower !== safeLaserPower) {
        safeLaserPower = a.safeLaserPower;
        $('btnWeakBeam').textContent = safeLaserPower + '% Dot: ' + (weakBeamOn ? 'ON' : 'OFF');
      }
      setTxt('laserPwrVal', Number(a.laserPower || 0).toFixed(1) + ' %');
      setTxt('laserSpdVal', Math.round(a.feedRate || 0) + ' mm/m');
      const err = a.laserErrorState || 0;
      setTxt('laserErrVal', err === 0 ? 'OK' : 'ERR (' + err + ')');
    }
    if (workType !== 1 && a.x != null) {
      const fmtCoord = (axis, off) => {
        const work = Number(a[axis.toLowerCase()]);
        const o = Number(off || 0);
        setTxt('posAbs' + axis, (work - o).toFixed(2));
        setTxt('posJob' + axis, Math.abs(o) > 0.001 ? 'Job: ' + work.toFixed(2) : '');
      };
      fmtCoord('X', a.offsetX);
      fmtCoord('Y', a.offsetY);
      fmtCoord('Z', a.offsetZ);

      const hasB = a.b != null;
      $('boxPosB').classList.toggle('hide', !hasB);
      if (hasB) setTxt('posAbsB', Number(a.b).toFixed(2) + '°');
    }
  } catch (e) {} finally {
    addonPolling = false;
  }
}

async function poll() {
  if (document.hidden || polling) return;
  polling = true;
  try {
    const [p, j] = await Promise.all([api('/api/printer'), api('/api/job')]);
    const st = p.state.text, f = p.state.flags, b = $('stateBadge');
    const cls = 'pill ' + (f.error ? 'error' : (f.paused ? 'paused' : (f.printing ? 'printing' : '')));
    if (b.className !== cls) b.className = cls;
    setTxt('stateBadge', st.toUpperCase());
    setTxt('stText', st);
    showPauseReason(p.pauseReason, p.errorBits);
    isPrinting = f.printing || f.paused;
    for (const i of TOOLS) $('chkFan' + i).disabled = !isPrinting;

    $('btnPause').disabled = !f.printing;
    $('btnResume').disabled = !f.paused;
    $('btnCancel').disabled = !(f.printing || f.paused);
    for (const el of motionEls) el.disabled = f.printing;

    if (workType === 1 && p.temperature) {
      const t = p.temperature;
      setGauge('ringT0', 't0Act', 't0Tgt', t.tool0.actual, t.tool0.target, 300);
      if (t.tool1) {
        $('rowT1').classList.remove('hide');
        dualExtruder = true;
        setTxt('lblFan0', EXT.fan + ' T0');
        $('extTool').classList.remove('hide');
        setGauge('ringT1', 't1Act', 't1Tgt', t.tool1.actual, t.tool1.target, 300);
      }
      showSecondHead(!!t.tool2);
      for (const i of [2, 3]) {
        const tool = t['tool' + i];
        if (tool) setGauge('ringT' + i, 't' + i + 'Act', 't' + i + 'Tgt', tool.actual, tool.target, 300);
      }
      setGauge('ringBed', 'bedAct', 'bedTgt', t.bed.actual, t.bed.target, 110);
    }

    const active = f.printing || f.paused;
    const jName = active && j.job.file.name ? j.job.file.name : null;
    setTxt('jobFile', jName || 'None');
    if (lastJobThumb !== jName) {
      lastJobThumb = jName;
      const jt = $('jobThumb');
      if (!jName) {
        jt.classList.add('hide');
        jt.removeAttribute('src');
      } else {
        getThumbUrl(jName).then(url => {
          if (lastJobThumb === jName && url) { jt.src = url; jt.classList.remove('hide'); }
          else { jt.classList.add('hide'); }
        });
      }
    }
    const pct = active && j.progress.completion != null ? j.progress.completion : 0;
    const pctStr = pct.toFixed(1) + '%';
    if (lastCache.progPct !== pctStr) {
      $('progBar').style.width = pctStr;
      setTxt('progPct', pctStr);
      setTxt('dashPct', pctStr);
    }
    const elStr = active ? fmtTime(j.progress.printTime) : '00:00';
    const remStr = active ? fmtTime(j.progress.printTimeLeft) : '--:--';
    setTxt('timeEl', elStr);
    setTxt('dashEl', elStr);
    setTxt('timeRem', remStr);
    setTxt('dashRem', remStr);
    if (workType !== 1) pollAddons();
  } catch (e) {
    if (e.message !== 'Unauthorized') {
      const b = $('stateBadge');
      b.className = 'pill error';
      setTxt('stateBadge', 'OFFLINE');
      setTxt('stText', 'Offline');
      setTxt('dashZ', '-- mm');
    }
  } finally {
    polling = false;
  }
}

const dz = $('dropZone');
dz.addEventListener('dragover', e => { e.preventDefault(); dz.classList.add('dragover'); });
dz.addEventListener('dragleave', () => dz.classList.remove('dragover'));
dz.addEventListener('drop', e => {
  e.preventDefault();
  dz.classList.remove('dragover');
  if (e.dataTransfer.files.length) uploadFiles(e.dataTransfer.files);
});

async function uploadFiles(files) {
  const st = $('uploadStatus'), autoPrint = $('chkAutoPrint').checked;
  st.classList.remove('hide');
  let lastFile = null;
  for (const file of files) {
    st.textContent = 'Uploading ' + file.name + '...';
    const fd = new FormData();
    fd.append('file', file, file.name);
    try {
      await api('/api/files/local', 'POST', fd);
      delete thumbCache[file.name];
      lastFile = file.name;
      st.textContent = 'Uploaded ' + file.name;
    } catch (e) {
      st.textContent = 'Upload failed (' + file.name + '): ' + e.message;
      return;
    }
  }
  await loadFiles();
  if (autoPrint && lastFile) {
    if (workType === 2) {
      st.classList.add('hide');
      await printFile(lastFile);
      return;
    }
    st.textContent = 'Starting ' + lastFile + '...';
    await api('/api/files/local/' + encodeURIComponent(lastFile), 'POST', { command: 'select', print: true });
    poll();
  }
  setTimeout(() => st.classList.add('hide'), 3000);
}

document.addEventListener('visibilitychange', () => {
  if (!document.hidden) { connectWs(); poll(); pollAddons(); }
});
document.addEventListener('click', hideThumb);

let ws = null, wsTimer = null;

function connectWs() {
  if (document.hidden) return;
  if (ws && (ws.readyState === WebSocket.OPEN || ws.readyState === WebSocket.CONNECTING)) return;
  const proto = location.protocol === 'https:' ? 'wss:' : 'ws:';
  ws = new WebSocket(proto + '//' + location.host + '/sockjs/websocket');

  ws.onopen = () => {
    ws.send(JSON.stringify({ auth: 'snapmaker:' + getApiKey() }));
  };

  ws.onmessage = ev => {
    try {
      const msg = JSON.parse(ev.data);
      if (msg.connected && msg.connected.user) {
        logTerm('Connected to serial stream.', 'sys');
      }
      if (msg.current && Array.isArray(msg.current.logs)) {
        for (const line of msg.current.logs) {
          logTerm(line, line.includes('Error') ? 'err' : (line.startsWith('Send:') ? 'sys' : ''));
        }
      }
      if (msg.current && msg.current.currentZ != null) {
        setTxt('dashZ', Number(msg.current.currentZ).toFixed(2) + ' mm');
      }
    } catch (e) {}
  };

  ws.onclose = () => {
    ws = null;
    clearTimeout(wsTimer);
    wsTimer = setTimeout(connectWs, 3000);
  };

  ws.onerror = () => {
    if (ws) ws.close();
  };
}

connectWs();
if (window.innerWidth <= 820) {
  document.querySelectorAll('.sidebar .panel').forEach((p, i) => { if (i > 0) p.classList.add('collapsed'); });
}
refreshAll();
setInterval(poll, 1500);
setInterval(pollAddons, 5000);
