import { initializeApp } from 'https://www.gstatic.com/firebasejs/11.1.0/firebase-app.js';
import { getAuth, GoogleAuthProvider, signInWithPopup, signOut, onAuthStateChanged } from 'https://www.gstatic.com/firebasejs/11.1.0/firebase-auth.js';
import { getFirestore, collection, doc, setDoc, updateDoc, deleteDoc, query, where, onSnapshot } from 'https://www.gstatic.com/firebasejs/11.1.0/firebase-firestore.js';

const standaloneUrl = new URL(window.location.href);
if (standaloneUrl.hostname === '127.0.0.1') {
  standaloneUrl.hostname = 'localhost';
  window.location.replace(standaloneUrl.toString());
}

const errorBanner = document.getElementById('errorBanner');
function showError(msg) {
  errorBanner.textContent = msg;
  errorBanner.classList.remove('hidden');
}
function clearError() {
  errorBanner.classList.add('hidden');
}

const cfgRes = await fetch('/api/config');
const firebaseConfig = await cfgRes.json();

const app = initializeApp(firebaseConfig);
const auth = getAuth(app);
const db = getFirestore(app, firebaseConfig.firestoreDatabaseId);

function handleFirestoreError(error, operationType, path) {
  const errMsg = error instanceof Error ? error.message : String(error);
  console.error('Firestore Error:', JSON.stringify({ operationType, path, error: errMsg }));
  showError('데이터 동기화 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.');
}

const btnSignIn = document.getElementById('btnSignIn');
const btnHeroSignIn = document.getElementById('btnHeroSignIn');
const btnSignOut = document.getElementById('btnSignOut');
const guestCard = document.getElementById('guestCard');
const dashboard = document.getElementById('dashboard');
const iframeFallback = document.getElementById('iframeFallback');
const openBrowserLink = document.getElementById('openBrowserLink');
openBrowserLink.href = standaloneUrl.toString();
if (window.self !== window.top) iframeFallback.classList.remove('hidden');

async function doSignIn() {
  clearError();
  try {
    await signInWithPopup(auth, new GoogleAuthProvider());
  } catch (err) {
    const code = err?.code || '';
    if (['auth/popup-blocked', 'auth/popup-closed-by-user', 'auth/cancelled-popup-request', 'auth/unauthorized-domain'].includes(code)) {
      iframeFallback.classList.remove('hidden');
    }
    showError('로그인에 실패했습니다: ' + (err?.message || code));
  }
}

btnSignIn.onclick = doSignIn;
btnHeroSignIn.onclick = doSignIn;
btnSignOut.onclick = () => signOut(auth);

const btnAddDevice = document.getElementById('btnAddDevice');
const btnShowClaim = document.getElementById('btnShowClaim');
const newDeviceForm = document.getElementById('newDeviceForm');
const claimDeviceForm = document.getElementById('claimDeviceForm');
const btnCreateDevice = document.getElementById('btnCreateDevice');
const btnClaimDevice = document.getElementById('btnClaimDevice');
const inputDeviceName = document.getElementById('inputDeviceName');
const inputClaimId = document.getElementById('inputClaimId');
const inputClaimCode = document.getElementById('inputClaimCode');
const devicesContainer = document.getElementById('devicesContainer');

btnAddDevice.onclick = () => {
  claimDeviceForm.classList.add('hidden');
  newDeviceForm.classList.toggle('hidden');
};
btnShowClaim.onclick = () => {
  newDeviceForm.classList.add('hidden');
  claimDeviceForm.classList.toggle('hidden');
};

btnClaimDevice.onclick = async () => {
  const user = auth.currentUser;
  if (!user) return;
  clearError();
  const deviceId = (inputClaimId.value || '').trim().toUpperCase();
  const pairingCode = (inputClaimCode.value || '').trim().toUpperCase();
  if (!deviceId || !pairingCode) {
    showError('기기 ID와 페어링 코드를 모두 입력해 주세요.');
    return;
  }
  try {
    const token = await user.getIdToken();
    const res = await fetch('/api/admin/claim', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'Authorization': 'Bearer ' + token,
      },
      body: JSON.stringify({ deviceId, pairingCode }),
    });
    const json = await res.json();
    if (!res.ok || !json.ok) {
      showError(json.error || '기기 불러오기에 실패했습니다.');
      return;
    }
    inputClaimId.value = '';
    inputClaimCode.value = '';
    claimDeviceForm.classList.add('hidden');
  } catch (_err) {
    showError('기기 불러오기 중 네트워크 오류가 발생했습니다.');
  }
};

function randCode(len) {
  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  let out = '';
  const bytes = crypto.getRandomValues(new Uint8Array(len));
  for (let i = 0; i < len; i++) out += chars[bytes[i] % chars.length];
  return out;
}

btnCreateDevice.onclick = async () => {
  const user = auth.currentUser;
  if (!user) return;
  const name = (inputDeviceName.value || '학습 기기').trim().slice(0, 40);
  const deviceId = randCode(4);
  const pairingCode = randCode(6);
  try {
    await setDoc(doc(db, 'devices', deviceId), {
      ownerId: user.uid,
      deviceName: name,
      pairingCode,
      kioskLocked: true,
      linkBlocked: true,
      bedtimeEnabled: false,
      bedtimeStart: '23:00',
      bedtimeEnd: '07:00',
      batteryPct: -1,
      currentApp: '',
      commandNonce: 0,
      pendingCommand: '',
      apps: [],
      lastSeenAt: '',
      updatedAt: new Date().toISOString(),
    });
    newDeviceForm.classList.add('hidden');
  } catch (err) {
    handleFirestoreError(err, 'create', `devices/${deviceId}`);
  }
};

function formatDurationSec(sec) {
  if (typeof sec !== 'number' || sec <= 0) return '0초';
  const m = Math.floor(sec / 60);
  const s = sec % 60;
  if (m > 0 && s > 0) return `${m}분 ${s}초`;
  if (m > 0) return `${m}분`;
  return `${s}초`;
}

const searchQueries = {};
const allowedOnlyFilter = {};
const openMaps = {};
const collapsedDevices = (() => {
  try { return JSON.parse(localStorage.getItem('collapsedDevices') || '{}'); }
  catch { return {}; }
})();

const DRAFT_ATTRS = ['data-msg-input', 'data-bed-enable', 'data-bed-start', 'data-bed-end', 'data-session', 'data-daily', 'data-bgaudio'];
const FOCUS_ATTRS = [...DRAFT_ATTRS, 'data-search'];
const drafts = new Map();

function fieldKeyOf(el, attrs) {
  if (!el || !el.hasAttribute) return null;
  for (const attr of attrs) {
    if (el.hasAttribute(attr)) return attr + '=' + el.getAttribute(attr);
  }
  return null;
}

function findField(key) {
  const eq = key.indexOf('=');
  const attr = key.slice(0, eq);
  const value = key.slice(eq + 1);
  for (const el of devicesContainer.querySelectorAll('[' + attr + ']')) {
    if (el.getAttribute(attr) === value) return el;
  }
  return null;
}

function rememberDraft(e) {
  const key = fieldKeyOf(e.target, DRAFT_ATTRS);
  if (key) drafts.set(key, e.target.type === 'checkbox' ? e.target.checked : e.target.value);
}
devicesContainer.addEventListener('input', rememberDraft);
devicesContainer.addEventListener('change', rememberDraft);

function captureFocus() {
  const el = document.activeElement;
  if (!el || !devicesContainer.contains(el)) return null;
  const key = fieldKeyOf(el, FOCUS_ATTRS);
  if (!key) return null;
  let start = null;
  let end = null;
  try { start = el.selectionStart; end = el.selectionEnd; } catch {}
  return { key, start, end };
}

function restoreDraftsAndFocus(focus) {
  for (const [key, value] of drafts) {
    const el = findField(key);
    if (!el) continue;
    if (el.type === 'checkbox') el.checked = Boolean(value);
    else el.value = value;
  }
  if (!focus) return;
  const el = findField(focus.key);
  if (!el) return;
  el.focus({ preventScroll: true });
  if (focus.start !== null && focus.start !== undefined) {
    try { el.setSelectionRange(focus.start, focus.end); } catch {}
  }
}

function normHhMm(value, fallback) {
  const m = /^(\d{1,2}):(\d{2})$/.exec(String(value || '').trim());
  if (!m || Number(m[1]) > 23 || Number(m[2]) > 59) return fallback;
  return m[1].padStart(2, '0') + ':' + m[2];
}

function saveCollapsedDevices() {
  try { localStorage.setItem('collapsedDevices', JSON.stringify(collapsedDevices)); }
  catch {}
}

function escapeHtml(str) {
  return String(str).replace(/[&<>"']/g, (s) => ({
    '&': '&amp;',
    '<': '&lt;',
    '>': '&gt;',
    '"': '&quot;',
    "'": '&#39;',
  }[s]));
}

function renderDevices(docs) {
  const savedScrollY = window.scrollY;
  const savedFocus = captureFocus();
  document.getElementById('deviceCountLabel').textContent = `연결된 기기 ${docs.length}대`;
  devicesContainer.innerHTML = '';

  if (docs.length === 0) {
    devicesContainer.innerHTML = `<div class="card muted empty-card">
      등록된 기기가 없습니다. 위 <b>+ 새 기기 등록</b>을 눌러 기기 코드를 생성하세요.
    </div>`;
    return;
  }

  for (const d of docs) {
    const data = d.data();
    const id = d.id;
    const isCollapsed = Boolean(collapsedDevices[id]);
    const card = document.createElement('div');
    card.className = 'card';

    const lastSeen = data.lastSeenAt ? new Date(data.lastSeenAt).toLocaleString('ko-KR') : '아직 동기화되지 않음';
    const batText = (typeof data.batteryPct === 'number' && data.batteryPct >= 0) ? `🔋 ${data.batteryPct}%` : '';
    const curAppText = data.currentApp ? `📱 현재: ${data.currentApp}` : '';
    const statusLine = [batText, curAppText, `동기화: ${lastSeen}`].filter(Boolean).join(' · ');

    const apps = Array.isArray(data.apps) ? data.apps : [];
    const q = (searchQueries[id] || '').toLowerCase();
    const onlyAllowed = Boolean(allowedOnlyFilter[id]);
    const filtered = apps
      .filter((a) => (!onlyAllowed || a.allowed) && (!q || (a.label || '').toLowerCase().includes(q) || (a.packageName || '').toLowerCase().includes(q)))
      .sort((a, b) => (b.allowed ? 1 : 0) - (a.allowed ? 1 : 0) || (b.usedSec || 0) - (a.usedSec || 0) || (a.label || '').localeCompare(b.label || ''));

    card.innerHTML = `
      <div class="row device-header-row ${isCollapsed ? 'is-collapsed' : ''}">
        <div class="cursor-pointer flex-1" data-toggle-collapse="${escapeHtml(id)}">
          <div class="device-title">${escapeHtml(data.deviceName || id)} <span class="code device-id-chip">${escapeHtml(id)}</span></div>
          <div class="muted">${escapeHtml(statusLine)}</div>
        </div>
        <div class="action-group">
          <span class="badge ${data.kioskLocked ? 'badge-ok' : 'badge-warn'}">${data.kioskLocked ? '🔒 잠금 중' : '🔓 잠금 해제됨'}</span>
          <button class="btn btn-outline btn-sm" data-toggle-collapse-btn="${escapeHtml(id)}">${isCollapsed ? '▼ 펼치기' : '▲ 접기'}</button>
          <button class="btn btn-outline btn-sm" data-del="${escapeHtml(id)}">삭제</button>
        </div>
      </div>

      <div data-body="${escapeHtml(id)}" class="${isCollapsed ? 'hidden' : ''}">
        <div class="pair-box">
          <div><b>폰 / 관리자 APK 연결 정보</b></div>
          <div>서버 주소: <span class="code">${escapeHtml(window.location.origin)}</span></div>
          <div>기기 ID: <span class="code">${escapeHtml(id)}</span> &nbsp; 페어링 코드: <span class="code">${escapeHtml(data.pairingCode || '')}</span></div>
        </div>

        <div class="row mt-12">
          <button class="btn ${data.kioskLocked ? 'btn-red' : 'btn-green'} btn-sm" data-toggle-lock="${escapeHtml(id)}">
            ${data.kioskLocked ? '🔓 완전 잠금 끄기' : '🔒 완전 잠금 켜기'}
          </button>
          <button class="btn btn-outline btn-sm" data-toggle-link="${escapeHtml(id)}">
            ${data.linkBlocked ? '🚫 외부 링크 차단: 켜짐' : '🔗 외부 링크 차단: 꺼짐'}
          </button>
          <button class="btn btn-outline btn-sm" data-cmd="${escapeHtml(id)}|home">🏠 즉시 런처 복귀</button>
        </div>

        <div class="sub-box">
          <div class="row gap-8 mb-8">
            <input class="input input-msg" maxlength="180" placeholder="학습 기기 화면에 띄울 알림 메시지..." data-msg-input="${escapeHtml(id)}" />
            <button class="btn btn-sm" data-send-msg="${escapeHtml(id)}">💬 알림 보내기</button>
          </div>
          <div class="row gap-8">
            <label class="muted inline-check">
              <input type="checkbox" ${data.bedtimeEnabled ? 'checked' : ''} data-bed-enable="${escapeHtml(id)}" />
              🌙 야간 취침 잠금
            </label>
            <input type="time" class="input input-sm input-time" value="${escapeHtml(normHhMm(data.bedtimeStart, '23:00'))}" data-bed-start="${escapeHtml(id)}" />
            <span class="muted">~</span>
            <input type="time" class="input input-sm input-time" value="${escapeHtml(normHhMm(data.bedtimeEnd, '07:00'))}" data-bed-end="${escapeHtml(id)}" />
            <button class="btn btn-outline btn-sm" data-save-bed="${escapeHtml(id)}">저장</button>
            <button class="btn btn-outline btn-sm" data-change-pin="${escapeHtml(id)}">🔑 원격 PIN 변경</button>
          </div>
        </div>

        <div class="sub-box">
          <div class="row gap-8">
            <div>
              <div class="section-title">📍 기기 위치</div>
              <div class="muted">${
                data.location && typeof data.location.lat === 'number' && typeof data.location.lng === 'number'
                  ? `${data.location.lat.toFixed(5)}, ${data.location.lng.toFixed(5)}${data.location.accuracy ? ` (오차 약 ${data.location.accuracy}m)` : ''}${data.location.updatedAt ? ` · ${escapeHtml(new Date(data.location.updatedAt).toLocaleString('ko-KR'))}` : ''}`
                  : '아직 수집된 위치 정보가 없습니다 (폰에서 위치 기능 켜짐 확인)'
              }</div>
            </div>
            <div class="action-group">
              <button class="btn btn-sm" data-cmd="${escapeHtml(id)}|locate">📍 위치 새로고침</button>
              ${data.location && typeof data.location.lat === 'number' ? `
                <button class="btn btn-outline btn-sm" data-toggle-map="${escapeHtml(id)}">${openMaps[id] ? '지도 접기' : '🗺️ 지도 보기'}</button>
                <a class="btn btn-outline btn-sm" target="_blank" rel="noopener noreferrer" href="https://map.naver.com/p/search/${data.location.lat},${data.location.lng}">네이버 지도 ↗</a>
                <a class="btn btn-outline btn-sm" target="_blank" rel="noopener noreferrer" href="https://www.google.com/maps?q=${data.location.lat},${data.location.lng}">구글 지도 ↗</a>
              ` : ''}
            </div>
          </div>
          ${data.location && typeof data.location.lat === 'number' && openMaps[id] ? `
            <div class="map-frame-wrap">
              <iframe
                class="map-iframe"
                src="https://www.openstreetmap.org/export/embed.html?bbox=${data.location.lng - 0.005},${data.location.lat - 0.003},${data.location.lng + 0.005},${data.location.lat + 0.003}&layer=mapnik&marker=${data.location.lat},${data.location.lng}">
              </iframe>
            </div>
          ` : ''}
        </div>

        <div class="mt-14">
          <div class="row mb-8">
            <b class="apps-title">앱 허용 · 오늘 사용 시간 (${apps.filter((a) => a.allowed).length}개 허용됨)</b>
            <div class="action-group">
              <label class="muted inline-check-sm">
                <input type="checkbox" ${allowedOnlyFilter[id] ? 'checked' : ''} data-allowed-only="${escapeHtml(id)}" />
                허용 앱만
              </label>
              <input class="input input-search" placeholder="앱 검색..." value="${escapeHtml(searchQueries[id] || '')}" data-search="${escapeHtml(id)}" />
            </div>
          </div>
          ${apps.length === 0 ? '<div class="muted empty-apps">폰에서 원격 관리 연결 및 동기화를 1회 실행하면 설치된 앱 목록이 표시됩니다.</div>' : ''}
          <div data-applist="${escapeHtml(id)}"></div>
        </div>
      </div>
    `;

    const appListEl = card.querySelector(`[data-applist="${id}"]`);
    const allowedList = filtered.filter((a) => a.allowed);
    const blockedList = filtered.filter((a) => !a.allowed);

    const renderAppRow = (appItem) => {
      const itemEl = document.createElement('div');
      itemEl.className = 'app-item';
      const pkgAttr = escapeHtml(appItem.packageName);
      const usedText = `오늘 ${formatDurationSec(Number(appItem.usedSec || 0))} 사용`;
      const remText = (appItem.dailyLimitMin > 0 && typeof appItem.remainingSec === 'number' && appItem.remainingSec >= 0)
        ? ` · 남음 ${formatDurationSec(appItem.remainingSec)}`
        : '';
      itemEl.innerHTML = `
        <div class="row">
          <div>
            <div class="app-label">${escapeHtml(appItem.label)}</div>
            <div class="muted">${pkgAttr}</div>
            <div class="app-usage">⏱ ${usedText}${remText}</div>
          </div>
          <label class="allow-check">
            <input type="checkbox" ${appItem.allowed ? 'checked' : ''} data-allow="${escapeHtml(id)}|${pkgAttr}" />
            허용
          </label>
        </div>
        ${appItem.allowed ? `
          <div class="row row-start">
            <label class="muted">1회(분): <input type="number" min="0" max="300" class="input input-sm" value="${Number(appItem.sessionLimitMin || 0)}" data-session="${escapeHtml(id)}|${pkgAttr}" /></label>
            <label class="muted">총(분): <input type="number" min="0" max="600" class="input input-sm" value="${Number(appItem.dailyLimitMin || 0)}" data-daily="${escapeHtml(id)}|${pkgAttr}" /></label>
            <label class="muted inline-check-sm">
              <input type="checkbox" ${appItem.bgAudio ? 'checked' : ''} data-bgaudio="${escapeHtml(id)}|${pkgAttr}" />
              🎵 백그라운드
            </label>
            <button class="btn btn-outline btn-sm" data-save-app="${escapeHtml(id)}|${pkgAttr}">적용</button>
            ${appItem.dailyLimitMin > 0 ? `
              <button class="btn btn-sm" data-cmd="${escapeHtml(id)}|extend:${pkgAttr}:5">+5분</button>
              <button class="btn btn-sm" data-cmd="${escapeHtml(id)}|extend:${pkgAttr}:10">+10분</button>
              <button class="btn btn-outline btn-sm" data-cmd="${escapeHtml(id)}|reset:${pkgAttr}">초기화</button>
            ` : ''}
          </div>
        ` : ''}
      `;
      return itemEl;
    };

    const renderSectionBlock = (title, isAllowed, items) => {
      const wrap = document.createElement('div');
      wrap.className = 'section-block';
      const hdr = document.createElement('div');
      hdr.className = `section-header ${isAllowed ? 'section-header-allowed' : 'section-header-blocked'}`;
      hdr.textContent = title;
      wrap.appendChild(hdr);
      const scroller = document.createElement('div');
      scroller.className = 'section-scroller';
      for (const appItem of items) scroller.appendChild(renderAppRow(appItem));
      wrap.appendChild(scroller);
      return wrap;
    };

    if (allowedList.length > 0) {
      appListEl.appendChild(renderSectionBlock(`✅ 허용된 앱 (${allowedList.length}개)`, true, allowedList));
    }
    if (blockedList.length > 0 && !onlyAllowed) {
      appListEl.appendChild(renderSectionBlock(`⛔ 허용되지 않은 앱 (${blockedList.length}개)`, false, blockedList));
    }

    const toggleCollapse = () => {
      collapsedDevices[id] = !collapsedDevices[id];
      saveCollapsedDevices();
      const bodyEl = card.querySelector(`[data-body="${id}"]`);
      const btnEl = card.querySelector(`[data-toggle-collapse-btn="${id}"]`);
      const headerRow = card.querySelector('.device-header-row');
      if (bodyEl) bodyEl.classList.toggle('hidden', collapsedDevices[id]);
      if (btnEl) btnEl.textContent = collapsedDevices[id] ? '▼ 펼치기' : '▲ 접기';
      if (headerRow) headerRow.classList.toggle('is-collapsed', collapsedDevices[id]);
    };
    card.querySelector(`[data-toggle-collapse="${id}"]`).onclick = toggleCollapse;
    card.querySelector(`[data-toggle-collapse-btn="${id}"]`).onclick = toggleCollapse;

    const mapBtn = card.querySelector(`[data-toggle-map="${id}"]`);
    if (mapBtn) {
      mapBtn.onclick = () => {
        openMaps[id] = !openMaps[id];
        renderDevices(docs);
      };
    }

    card.querySelector(`[data-del="${id}"]`).onclick = async () => {
      if (!confirm('이 기기를 목록에서 삭제하시겠습니까?')) return;
      try { await deleteDoc(doc(db, 'devices', id)); } catch (e) { handleFirestoreError(e, 'delete', `devices/${id}`); }
    };
    card.querySelector(`[data-toggle-lock="${id}"]`).onclick = async () => {
      try { await updateDoc(doc(db, 'devices', id), { kioskLocked: !data.kioskLocked, updatedAt: new Date().toISOString() }); }
      catch (e) { handleFirestoreError(e, 'update', `devices/${id}`); }
    };
    card.querySelector(`[data-toggle-link="${id}"]`).onclick = async () => {
      try { await updateDoc(doc(db, 'devices', id), { linkBlocked: !data.linkBlocked, updatedAt: new Date().toISOString() }); }
      catch (e) { handleFirestoreError(e, 'update', `devices/${id}`); }
    };

    card.querySelector(`[data-send-msg="${id}"]`).onclick = async () => {
      const inp = card.querySelector(`[data-msg-input="${id}"]`);
      const msg = (inp.value || '').trim();
      if (!msg) return;
      const draftKey = 'data-msg-input=' + id;
      drafts.delete(draftKey);
      inp.value = '';
      try {
        await updateDoc(doc(db, 'devices', id), {
          pendingCommand: 'toast:' + msg.slice(0, 180),
          commandNonce: Number(data.commandNonce || 0) + 1,
          updatedAt: new Date().toISOString(),
        });
      } catch (e) {
        drafts.set(draftKey, msg);
        const live = findField(draftKey);
        if (live) live.value = msg;
        handleFirestoreError(e, 'update', `devices/${id}`);
      }
    };

    card.querySelector(`[data-save-bed="${id}"]`).onclick = async () => {
      const enabled = card.querySelector(`[data-bed-enable="${id}"]`).checked;
      const start = normHhMm(card.querySelector(`[data-bed-start="${id}"]`).value, '');
      const end = normHhMm(card.querySelector(`[data-bed-end="${id}"]`).value, '');
      if (!start || !end) {
        showError('취침 시간은 HH:MM 형식(예: 23:00)으로 입력해 주세요.');
        return;
      }
      clearError();
      for (const attr of ['data-bed-enable', 'data-bed-start', 'data-bed-end']) drafts.delete(attr + '=' + id);
      try {
        await updateDoc(doc(db, 'devices', id), {
          bedtimeEnabled: enabled,
          bedtimeStart: start,
          bedtimeEnd: end,
          updatedAt: new Date().toISOString(),
        });
      } catch (e) { handleFirestoreError(e, 'update', `devices/${id}`); }
    };

    card.querySelector(`[data-change-pin="${id}"]`).onclick = async () => {
      const newPin = prompt('새 관리자 PIN 번호를 입력하세요 (4자리 이상 숫자):');
      if (!newPin || !/^[0-9]{4,16}$/.test(newPin.trim())) return;
      try {
        await updateDoc(doc(db, 'devices', id), {
          pendingCommand: 'setpin:' + newPin.trim(),
          commandNonce: Number(data.commandNonce || 0) + 1,
          updatedAt: new Date().toISOString(),
        });
        alert('원격 PIN 변경 명령을 전송했습니다.');
      } catch (e) { handleFirestoreError(e, 'update', `devices/${id}`); }
    };

    const allowedOnlyCb = card.querySelector(`[data-allowed-only="${id}"]`);
    if (allowedOnlyCb) {
      allowedOnlyCb.onchange = (e) => {
        allowedOnlyFilter[id] = e.target.checked;
        renderDevices(docs);
      };
    }

    const searchInput = card.querySelector(`[data-search="${id}"]`);
    searchInput.oninput = (e) => {
      searchQueries[id] = e.target.value;
      renderDevices(docs);
    };

    card.querySelectorAll('[data-allow]').forEach((cb) => {
      cb.onchange = async () => {
        const [, pkg] = cb.getAttribute('data-allow').split('|');
        const nextApps = apps.map((a) => (a.packageName === pkg ? { ...a, allowed: cb.checked } : a));
        try { await updateDoc(doc(db, 'devices', id), { apps: nextApps, updatedAt: new Date().toISOString() }); }
        catch (e) { handleFirestoreError(e, 'update', `devices/${id}`); }
      };
    });

    card.querySelectorAll('[data-save-app]').forEach((btn) => {
      btn.onclick = async () => {
        const rowKey = btn.getAttribute('data-save-app');
        const [, pkg] = rowKey.split('|');
        const row = btn.closest('.app-item');
        const toMinutes = (v) => {
          const n = Math.round(Number(v || 0));
          return Number.isFinite(n) ? Math.min(1440, Math.max(0, n)) : 0;
        };
        const sVal = toMinutes(row.querySelector('[data-session]').value);
        const dVal = toMinutes(row.querySelector('[data-daily]').value);
        const bgVal = Boolean(row.querySelector('[data-bgaudio]').checked);
        for (const attr of ['data-session', 'data-daily', 'data-bgaudio']) drafts.delete(attr + '=' + rowKey);
        const nextApps = apps.map((a) => (a.packageName === pkg
          ? { ...a, sessionLimitMin: sVal, dailyLimitMin: dVal, bgAudio: bgVal }
          : a));
        try { await updateDoc(doc(db, 'devices', id), { apps: nextApps, updatedAt: new Date().toISOString() }); }
        catch (e) { handleFirestoreError(e, 'update', `devices/${id}`); }
      };
    });

    card.querySelectorAll('[data-cmd]').forEach((btn) => {
      btn.onclick = async () => {
        const [, cmd] = btn.getAttribute('data-cmd').split('|');
        try {
          await updateDoc(doc(db, 'devices', id), {
            pendingCommand: cmd,
            commandNonce: Number(data.commandNonce || 0) + 1,
            updatedAt: new Date().toISOString(),
          });
        } catch (e) { handleFirestoreError(e, 'update', `devices/${id}`); }
      };
    });

    devicesContainer.appendChild(card);
  }

  restoreDraftsAndFocus(savedFocus);
  if (savedScrollY > 0) {
    requestAnimationFrame(() => window.scrollTo(0, savedScrollY));
  }
}

let unsubDevices = null;
onAuthStateChanged(auth, (user) => {
  if (unsubDevices) { unsubDevices(); unsubDevices = null; }
  if (!user) {
    btnSignIn.classList.remove('hidden');
    btnSignOut.classList.add('hidden');
    guestCard.classList.remove('hidden');
    dashboard.classList.add('hidden');
    return;
  }
  btnSignIn.classList.add('hidden');
  btnSignOut.classList.remove('hidden');
  guestCard.classList.add('hidden');
  dashboard.classList.remove('hidden');
  document.getElementById('userEmailLabel').textContent = user.email || user.uid;

  const q = query(collection(db, 'devices'), where('ownerId', '==', user.uid));
  unsubDevices = onSnapshot(
    q,
    (snap) => renderDevices(snap.docs),
    (err) => handleFirestoreError(err, 'list', 'devices')
  );
});
