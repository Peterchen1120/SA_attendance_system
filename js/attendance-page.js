/*
 * AttendancePage（學生端手機網頁的邊界類別）
 *
 * 對應 UML：
 *   AttendancePage
 *     - selectedSessionId: Long
 *     + submitCheckIn(sessionId)
 *     + requestDeviceLocation()
 *     + showCheckInResult(result)
 *
 * 流程：向手機索取定位 → 交給 AttendanceSubmissionController.completeSubmission
 *      → AttendanceSession 檢查定位精度與是否在同一棟館舍 → 在原卡片顯示結果。
 * 控制器與場次目前是前端示範版（js/attendance-session.js），館舍座標來自
 * data/ncu-buildings.json；後端完成後改成呼叫 POST /sessions/{id}/check-in。
 */
(function () {
  'use strict';

  // ---------- 定位設定 ----------
  // enableHighAccuracy：要求 GPS 等高精度來源（較耗電、較慢，但簽到需要）
  // timeout：最多等 15 秒，超過視為逾時
  // maximumAge: 0：不使用快取的舊位置，避免學生拿之前的位置簽到
  var LOCATION_OPTIONS = { enableHighAccuracy: true, timeout: 15000, maximumAge: 0 };

  // ---------- 失敗原因 ----------
  var LocationError = {
    UNSUPPORTED: 'UNSUPPORTED',   // 瀏覽器沒有 Geolocation API
    INSECURE: 'INSECURE',         // 不是 HTTPS，瀏覽器不允許取得定位
    DENIED: 'DENIED',             // 使用者拒絕定位權限
    UNAVAILABLE: 'UNAVAILABLE',   // 手機定位關閉或收不到訊號
    TIMEOUT: 'TIMEOUT'            // 等太久沒有結果
  };

  var MESSAGES = {
    UNSUPPORTED: '這個瀏覽器不支援定位，請改用 Safari 或 Chrome 開啟。',
    INSECURE: '網頁需要透過 HTTPS 開啟才能取得定位。',
    DENIED: '你已拒絕定位權限，請到瀏覽器設定開啟後再簽到。',
    UNAVAILABLE: '無法取得位置，請確認手機的定位服務已開啟。',
    TIMEOUT: '定位逾時，請移到訊號較好的地方再試一次。'
  };

  function isIOS() {
    return /iPhone|iPad|iPod/i.test(navigator.userAgent) ||
      (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
  }

  // ---------- 查詢目前的權限狀態（不會跳出詢問視窗） ----------
  // 回傳 'granted' | 'denied' | 'prompt' | 'unknown'
  function getPermissionState() {
    if (!navigator.permissions || !navigator.permissions.query) {
      return Promise.resolve({ state: 'unknown', status: null });
    }
    return navigator.permissions.query({ name: 'geolocation' })
      .then(function (status) { return { state: status.state, status: status }; })
      .catch(function () { return { state: 'unknown', status: null }; });
  }

  // ---------- 向手機索取定位（第一次呼叫時瀏覽器會跳出權限詢問） ----------
  // 成功：resolve({ latitude, longitude, accuracyMeters, timestamp })
  // 失敗：reject({ code: LocationError.xxx, message })
  function requestDeviceLocation() {
    return new Promise(function (resolve, reject) {
      function fail(code) { reject({ code: code, message: MESSAGES[code] }); }

      if (!window.isSecureContext) { fail(LocationError.INSECURE); return; }
      if (!('geolocation' in navigator)) { fail(LocationError.UNSUPPORTED); return; }

      navigator.geolocation.getCurrentPosition(
        function (position) {
          resolve({
            latitude: position.coords.latitude,
            longitude: position.coords.longitude,
            accuracyMeters: position.coords.accuracy,   // 單位：公尺，數字越小越準
            timestamp: position.timestamp
          });
        },
        function (err) {
          if (err.code === err.PERMISSION_DENIED) fail(LocationError.DENIED);
          else if (err.code === err.TIMEOUT) fail(LocationError.TIMEOUT);
          else fail(LocationError.UNAVAILABLE);
        },
        LOCATION_OPTIONS
      );
    });
  }

  // ---------- 館舍座標 ----------
  var BUILDINGS_URL = 'data/ncu-buildings.json';
  var DEFAULT_CLASSROOM = '管理二館';

  function loadBuildings() {
    return fetch(BUILDINGS_URL)
      .then(function (res) { if (!res.ok) throw new Error(res.status); return res.json(); })
      .then(function (data) { return data.buildings; });
  }

  function m(n) { return Math.round(n) + ' 公尺'; }

  // ---------- 畫面 ----------
  function AttendancePage(root) {
    this.root = root;
    this.selectedSessionId = null;
    this.banner = root.querySelector('[data-permission-banner]');
    this.buildings = [];
    this.sessions = {};
    this.controller = null;
    this.bindCards();
    this.refreshPermissionBanner();
    this.initSessions();
  }

  // 載入館舍座標，為每張可簽到的卡片建立 AttendanceSession
  AttendancePage.prototype.initSessions = function () {
    var self = this;
    var picker = this.root.querySelector('[data-classroom-picker]');
    loadBuildings()
      .then(function (buildings) {
        self.buildings = buildings;
        self.controller = new window.AttendanceSubmissionController(self.sessions, buildings);
        if (picker) {
          picker.innerHTML = buildings.map(function (b) {
            return '<option value="' + b.name + '">' + b.name + (b.confidence === 'inferred' ? '（位置推定）' : '') + '</option>';
          }).join('');
          picker.value = DEFAULT_CLASSROOM;
          picker.addEventListener('change', function () { self.setClassroomForAll(picker.value); });
        }
        self.setClassroomForAll(picker ? picker.value : DEFAULT_CLASSROOM);
      })
      .catch(function () {
        self.root.querySelectorAll('[data-session-id]').forEach(function (card) {
          self.setCardMessage(card, 'error', '無法載入教室座標資料（' + BUILDINGS_URL + '）。');
        });
      });
  };

  // 示範用：模擬老師開啟點名時指定的館舍
  AttendancePage.prototype.setClassroomForAll = function (classroomName) {
    var self = this;
    var b = this.buildings.filter(function (x) { return x.name === classroomName; })[0];
    if (!b) return;
    this.root.querySelectorAll('[data-session-id]').forEach(function (card) {
      var id = Number(card.dataset.sessionId);
      self.sessions[id] = new window.AttendanceSession({
        sessionId: id,
        status: window.SessionStatus.OPEN,
        classroomName: b.name,
        classroomLatitude: b.lat,
        classroomLongitude: b.lon
      });
      var classroom = card.querySelector('[data-classroom-name]');
      if (classroom) classroom.textContent = b.name;
      // 換了地點就回到「開放中、尚未簽到」
      var btn = card.querySelector('[data-checkin]');
      btn.disabled = false;
      btn.className = 'btn btn-checkin';
      btn.textContent = '簽到';
      card.querySelector('[data-card-msg]').hidden = true;
    });
    var info = this.root.querySelector('[data-classroom-rule]');
    var s = this.sessions[Object.keys(this.sessions)[0]];
    if (info && s) info.textContent = '允許半徑 ' + m(s.allowedRadiusMeters) + '・定位誤差需 ≤ ' + m(s.maxAccuracyMeters);
  };

  AttendancePage.prototype.bindCards = function () {
    var self = this;
    this.root.querySelectorAll('[data-checkin]').forEach(function (btn) {
      btn.addEventListener('click', function () {
        var card = btn.closest('[data-session-id]');
        self.submitCheckIn(Number(card.dataset.sessionId), card);
      });
    });
  };

  // 學生按下「簽到」
  AttendancePage.prototype.submitCheckIn = function (sessionId, card) {
    var self = this;
    var btn = card.querySelector('[data-checkin]');
    if (btn.disabled) return;

    this.selectedSessionId = sessionId;
    // 送出期間暫時停用同一按鈕，避免重複送出
    btn.disabled = true;
    btn.classList.add('is-busy');
    btn.textContent = '定位中…';
    this.setCardMessage(card, 'info', '正在取得你的位置，請在跳出的視窗選擇「允許」。');

    // 正式流程：startSubmission 回應「可取得定位」後才呼叫 requestDeviceLocation
    this.requestDeviceLocation()
      .then(function (loc) {
        if (!self.controller) throw { code: 'NO_DATA', message: '教室座標資料尚未載入，請稍後再試。' };
        var result = self.controller.completeSubmission(sessionId, loc.latitude, loc.longitude, loc.accuracyMeters);
        result.location = loc;
        return result;
      })
      .then(function (result) { self.showCheckInResult(card, result); })
      .catch(function (error) { self.showCheckInResult(card, { status: 'LOCATION_FAILED', error: error }); })
      .then(function () { self.refreshPermissionBanner(); });
  };

  AttendancePage.prototype.requestDeviceLocation = requestDeviceLocation;

  // 在原課程卡片顯示結果
  AttendancePage.prototype.showCheckInResult = function (card, result) {
    var btn = card.querySelector('[data-checkin]');
    btn.classList.remove('is-busy');
    btn.textContent = '簽到';
    // 失敗時場次仍開放，按鈕維持可點擊
    btn.disabled = false;

    var loc = result.location;
    var coords = loc ? loc.latitude.toFixed(6) + ', ' + loc.longitude.toFixed(6) + '（誤差 ±' + m(loc.accuracyMeters) + '）' : '';

    switch (result.status) {
      case 'LOCATION_FAILED':
        this.setCardMessage(card, 'error', result.error.message);
        break;

      case 'SESSION_UNAVAILABLE':
        this.setCardMessage(card, 'error', '此場次目前無法簽到。');
        break;

      case 'LOW_ACCURACY':
        this.setCardMessage(card, 'error',
          '定位精度不足：目前誤差約 ' + m(result.accuracyMeters) + '，需在 ' + m(result.maxAccuracyMeters) +
          ' 以內。請到窗邊或開啟 Wi-Fi 後再試。', coords);
        break;

      case 'OUTSIDE_AREA':
        var near = result.nearest && result.nearest.name !== result.classroomName
          ? '你目前最接近「' + result.nearest.name + '」。' : '';
        this.setCardMessage(card, 'error',
          '你目前位於簽到範圍外：距離' + result.classroomName + '約 ' + m(result.distance) +
          '（需在 ' + m(result.allowedRadiusMeters) + ' 內）。' + near, coords);
        break;

      case 'SUCCESS':
        // 場次仍開放 → 綠色「已簽到」且不可點擊
        btn.disabled = true;
        btn.classList.add('is-done');
        btn.textContent = '✓ 已簽到';
        this.setCardMessage(card, 'ok',
          '位置驗證通過：你在' + result.classroomName + '範圍內（距離約 ' + m(result.distance) + '）。' +
          '示範模式，紀錄尚未寫入資料庫。', coords);
        break;
    }
  };

  AttendancePage.prototype.setCardMessage = function (card, type, text, detail) {
    var box = card.querySelector('[data-card-msg]');
    box.className = 'card-msg card-msg-' + type;
    box.hidden = false;
    box.textContent = text;
    if (detail) {
      var small = document.createElement('small');
      small.textContent = detail;
      box.appendChild(small);
    }
  };

  // ---------- 頂部權限提示 ----------
  AttendancePage.prototype.refreshPermissionBanner = function () {
    var self = this;
    var banner = this.banner;
    if (!banner) return;

    if (!window.isSecureContext) { this.renderBanner('insecure'); return; }
    if (!('geolocation' in navigator)) { this.renderBanner('unsupported'); return; }

    getPermissionState().then(function (res) {
      self.renderBanner(res.state);
      // 使用者在設定裡改了權限時，自動更新提示
      if (res.status && !res.status._watched) {
        res.status._watched = true;
        res.status.onchange = function () { self.renderBanner(res.status.state); };
      }
    });
  };

  AttendancePage.prototype.renderBanner = function (state) {
    var self = this;
    var b = this.banner;
    b.hidden = false;
    b.className = 'perm-banner';

    if (state === 'granted') {
      b.classList.add('perm-ok');
      b.innerHTML = '<span class="perm-icon">📍</span><div><b>已允許使用定位</b><p>按「簽到」就會讀取目前位置。</p></div>';
      return;
    }

    if (state === 'denied') {
      b.classList.add('perm-denied');
      var steps = isIOS()
        ? '<ol><li>開啟「設定」→「隱私權與安全性」→「定位服務」，確認已開啟</li>' +
          '<li>在同一頁找到「Safari 網站」，選「使用 App 期間」</li>' +
          '<li>回到 Safari，點網址列左側的「大小」圖示 →「網站設定」→ 位置選「允許」</li>' +
          '<li>重新整理這個頁面</li></ol>'
        : '<ol><li>點網址列左側的圖示 →「權限」或「網站設定」</li>' +
          '<li>把「位置」改成「允許」</li>' +
          '<li>確認手機下拉選單中的「定位」已開啟</li>' +
          '<li>重新整理這個頁面</li></ol>';
      b.innerHTML = '<span class="perm-icon">🚫</span><div><b>定位權限已被拒絕</b>' +
        '<p>簽到需要你的位置，請照以下步驟開啟：</p>' + steps + '</div>';
      return;
    }

    if (state === 'insecure') {
      b.classList.add('perm-denied');
      b.innerHTML = '<span class="perm-icon">🔒</span><div><b>無法使用定位</b><p>' + MESSAGES.INSECURE + '</p></div>';
      return;
    }

    if (state === 'unsupported') {
      b.classList.add('perm-denied');
      b.innerHTML = '<span class="perm-icon">⚠️</span><div><b>無法使用定位</b><p>' + MESSAGES.UNSUPPORTED + '</p></div>';
      return;
    }

    // 'prompt' 或 'unknown'：還沒問過，先說明為什麼需要定位，再由使用者按按鈕觸發系統詢問
    b.classList.add('perm-ask');
    b.innerHTML = '<span class="perm-icon">📍</span><div><b>簽到需要使用你的位置</b>' +
      '<p>系統只在你按下「簽到」時讀取一次位置，用來確認你在教室範圍內。</p>' +
      '<button type="button" class="btn btn-primary btn-block" data-ask-permission>允許使用定位</button></div>';
    b.querySelector('[data-ask-permission]').addEventListener('click', function (e) {
      var btn = e.currentTarget;
      btn.disabled = true;
      btn.textContent = '等待你的回應…';
      requestDeviceLocation()
        .then(function () { self.renderBanner('granted'); })
        .catch(function (err) {
          if (err.code === LocationError.DENIED) self.renderBanner('denied');
          else {
            self.renderBanner('prompt');
            var p = self.banner.querySelector('p');
            p.textContent = err.message;
            p.className = 'perm-err';
          }
        });
    });
  };

  // 開放給其他程式（或測試）使用
  window.AttendancePage = AttendancePage;
  window.requestDeviceLocation = requestDeviceLocation;
  window.LocationError = LocationError;

  document.addEventListener('DOMContentLoaded', function () {
    var root = document.querySelector('[data-attendance-page]') || document.body;
    window.attendancePage = new AttendancePage(root);
  });
})();
