/*
 * 課堂點名系統：前端（index.html）
 *
 * 和後端在同一個網址（http://localhost:8080），所以 API 都用相對路徑，登入 cookie 會自動帶上。
 *
 * 學生「我的課程」頁對應 UML 的 AttendancePage（boundary）：
 *   submitCheckIn(sessionId)   按下簽到 → POST check-in/start
 *   requestDeviceLocation()    收到 READY 才取得位置
 *   showCheckInResult(result)  在原課程卡片顯示結果
 *
 * 教師頁：我的授課課程、課程詳情（點名表）、編輯／匯入名單、建立與封存課程。
 * 點名進行中不能修改名單，也不提供補登（D6）；後端同樣會擋。
 */
(function () {
  'use strict';

  // =====================================================================
  // 共用
  // =====================================================================

  var POLL_MS = 15000;   // 每 15 秒重新整理，教師開關點名後學生端會自動更新

  var state = {
    me: null,            // /auth/me
    options: null,       // /auth/options
    role: null,          // 'student' | 'teacher'
    buildings: [],       // data/ncu-buildings.json
    timer: null,
    busy: {}             // 正在簽到中的課程，不要被自動更新蓋掉
  };

  function $(sel, root) { return (root || document).querySelector(sel); }
  function $all(sel, root) { return Array.prototype.slice.call((root || document).querySelectorAll(sel)); }

  function el(tag, attrs, children) {
    var node = document.createElement(tag);
    Object.keys(attrs || {}).forEach(function (k) {
      if (k === 'text') node.textContent = attrs[k];
      else if (k === 'className') { if (attrs[k]) node.className = attrs[k]; }
      else if (attrs[k] === true) node.setAttribute(k, '');
      else if (attrs[k] !== false && attrs[k] != null) node.setAttribute(k, attrs[k]);
    });
    (children || []).forEach(function (c) {
      if (c == null || c === false) return;
      node.appendChild(typeof c === 'string' ? document.createTextNode(c) : c);
    });
    return node;
  }

  function button(className, text, onClick, attrs) {
    var b = el('button', Object.assign({ className: 'btn ' + className, type: 'button', text: text }, attrs || {}));
    if (onClick) b.addEventListener('click', onClick);
    return b;
  }

  /** 呼叫後端。回傳 { status, data }；網路錯誤時 status 為 0。錯誤訊息在 data.message。 */
  function api(method, path, body) {
    var opts = { method: method, headers: { 'Accept': 'application/json' }, credentials: 'same-origin' };
    if (body instanceof FormData) {
      opts.body = body;
    } else if (body !== undefined) {
      opts.headers['Content-Type'] = 'application/json';
      opts.body = JSON.stringify(body);
    }
    return fetch(path, opts).then(function (res) {
      var ct = res.headers.get('Content-Type') || '';
      var parse = ct.indexOf('json') >= 0 ? res.json() : Promise.resolve(null);
      return parse.then(function (data) {
        if (res.status === 401 && path !== 'auth/me') { showLogin(); }
        return { status: res.status, data: data };
      });
    }, function () { return { status: 0, data: null }; });
  }

  function errorText(res, fallback) {
    if (res.status === 0) return '無法連到伺服器，請稍後再試。';
    return (res.data && res.data.message) || fallback;
  }

  var WEEKDAYS = '日一二三四五六';
  function pad(n) { return (n < 10 ? '0' : '') + n; }
  function hhmm(iso) { if (!iso) return ''; var d = new Date(iso); return pad(d.getHours()) + ':' + pad(d.getMinutes()); }
  function hhmmss(iso) { if (!iso) return ''; return hhmm(iso) + ':' + pad(new Date(iso).getSeconds()); }
  function mmdd(iso) { var d = new Date(iso); return pad(d.getMonth() + 1) + '/' + pad(d.getDate()); }
  function fullDate(iso) {
    var d = new Date(iso);
    return d.getFullYear() + '/' + pad(d.getMonth() + 1) + '/' + pad(d.getDate()) + '（' + WEEKDAYS[d.getDay()] + '）';
  }
  function sameDay(a, b) { return a.slice(0, 10) === b.slice(0, 10); }

  function showView(id) {
    $all('.view').forEach(function (v) { v.classList.toggle('show', v.id === 'v-' + id); });
  }

  function openModal(id) { $('#' + id).classList.add('show'); }
  function closeModals() { $all('.overlay').forEach(function (o) { o.classList.remove('show'); }); }

  function showFormError(sel, text) {
    var box = $(sel);
    box.hidden = !text;
    box.textContent = text || '';
  }

  function loadBuildings() {
    return fetch('data/ncu-buildings.json')
      .then(function (r) { return r.ok ? r.json() : { buildings: [] }; })
      .then(function (d) { state.buildings = d.buildings || []; })
      .catch(function () { state.buildings = []; });
  }

  /** 教室名稱（例如「管理二館 I2-301」）所在的館舍：名稱開頭最長的那一棟。 */
  function findBuilding(classroomName) {
    var best = null;
    (state.buildings || []).forEach(function (b) {
      if (classroomName && classroomName.indexOf(b.name) === 0 && (!best || b.name.length > best.name.length)) best = b;
    });
    return best;
  }

  /** 館舍下拉選單＋教室編號：依教室名稱預先選好。 */
  function fillClassroomPicker(select, roomInput, classroomName) {
    var current = findBuilding(classroomName);
    select.innerHTML = '';
    if (!current) select.appendChild(el('option', { value: '', text: '請選擇館舍' }));
    state.buildings.forEach(function (b) {
      var opt = el('option', { value: b.name, text: b.name });
      if (current && current.name === b.name) opt.selected = true;
      select.appendChild(opt);
    });
    roomInput.value = current ? classroomName.slice(current.name.length).trim() : '';
  }

  /** 由選單組出 { classroomName, latitude, longitude }。 */
  function readClassroomPicker(select, roomInput) {
    var b = findBuilding(select.value);
    if (!b) return null;
    var room = roomInput.value.trim();
    return { classroomName: room ? b.name + ' ' + room : b.name, latitude: b.lat, longitude: b.lon };
  }

  // =====================================================================
  // 啟動、登入與頁面切換
  // =====================================================================

  function start() {
    $all('[data-logout]').forEach(function (b) { b.addEventListener('click', logout); });
    $all('[data-switch-role]').forEach(function (b) {
      b.addEventListener('click', function () {
        history.replaceState(null, '', location.pathname);
        enter(b.getAttribute('data-switch-role'));
      });
    });
    $all('[data-close-modal]').forEach(function (b) { b.addEventListener('click', closeModals); });
    $all('.overlay').forEach(function (o) {
      o.addEventListener('mousedown', function (e) { if (e.target === o) closeModals(); });
    });
    document.addEventListener('keydown', function (e) { if (e.key === 'Escape') closeModals(); });
    window.addEventListener('hashchange', route);
    document.addEventListener('visibilitychange', function () {
      if (!document.hidden && state.me) refresh();
    });
    initStudentPage();
    initTeacherPage();
    initDetailPage();

    Promise.all([api('GET', 'auth/options'), api('GET', 'auth/me'), loadBuildings()]).then(function (r) {
      var options = r[0], me = r[1];
      if (options.status !== 200) { showView('offline'); return; }
      state.options = options.data;
      if (me.status === 200) {
        state.me = me.data;
        enter(hasRole('TEACHER') && !hasRole('STUDENT') ? 'teacher' : 'student');
      } else {
        showLogin();
      }
    });
  }

  function hasRole(r) { return !!state.me && state.me.roles.indexOf(r) >= 0; }

  function showLogin() {
    stopPolling();
    state.me = null;
    var opts = state.options || {};
    $('#v-login').classList.toggle('fail', location.hash === '#login-fail');
    $('[data-demo-logins]').hidden = !opts.demoLoginEnabled;
    $('[data-portal-note]').hidden = !!opts.portalConfigured;
    $('[data-portal-login]').classList.toggle('btn-outline', !opts.portalConfigured);
    $('[data-portal-login]').classList.toggle('btn-primary', !!opts.portalConfigured);
    closeModals();
    showView('login');
  }

  function logout() {
    api('POST', 'auth/logout').then(function () {
      history.replaceState(null, '', location.pathname);
      showLogin();
    });
  }

  function enter(role) {
    var me = state.me;
    if (role === 'teacher' && !hasRole('TEACHER')) role = 'student';
    if (role === 'student' && !hasRole('STUDENT')) role = 'teacher';
    state.role = role;

    var label = me.name || me.identifier || '';
    $all('[data-user-label]').forEach(function (s) {
      s.textContent = role === 'student' && me.studentId ? label + ' · ' + me.studentId : label;
    });
    var both = hasRole('STUDENT') && hasRole('TEACHER');
    $all('[data-switch-role]').forEach(function (b) { b.hidden = !both; });
    if (location.hash === '#login-fail') history.replaceState(null, '', location.pathname);

    route();
    stopPolling();
    state.timer = setInterval(refresh, POLL_MS);
  }

  /** 依網址決定頁面：#course/12 是課程詳情，其他是首頁。 */
  function route() {
    if (!state.me) return;
    closeModals();
    var m = /^#course\/(\d+)$/.exec(location.hash);
    if (state.role === 'teacher' && m) {
      openDetail(Number(m[1]));
    } else {
      detail.courseId = null;
      showView(state.role);
      window.scrollTo(0, 0);
      refresh();
    }
  }

  function stopPolling() {
    if (state.timer) clearInterval(state.timer);
    state.timer = null;
  }

  function refresh() {
    if (state.role === 'student') return loadStudentCourses();
    if (detail.courseId) {
      // 編輯中或有浮窗時不要重畫，免得蓋掉正在輸入的內容
      if (!detail.editing && !$('.overlay.show')) return loadDetail();
      return;
    }
    if (state.role === 'teacher') return loadTeacherCourses();
  }

  // =====================================================================
  // 學生：我的課程（AttendancePage）
  // =====================================================================

  var LOCATION_OPTIONS = { enableHighAccuracy: true, timeout: 15000, maximumAge: 0 };

  var LOCATION_MESSAGES = {
    INSECURE: '網頁需要透過 HTTPS 或 localhost 開啟才能取得定位。',
    UNSUPPORTED: '這個瀏覽器不支援定位，請改用 Chrome、Edge 或 Safari。',
    DENIED: '你已拒絕定位權限，請在瀏覽器網址列左側的網站設定中允許「位置」後再簽到。',
    UNAVAILABLE: '無法取得裝置位置，請確認定位服務已開啟。',
    TIMEOUT: '定位逾時，請移到訊號較好的地方再試一次。',
    NO_CLASSROOM: '找不到本次教室的座標，無法模擬位置。請改用裝置定位。'
  };

  var lastCards = {};   // courseId → 上次畫的資料（JSON），沒變就不重畫，保留卡片上的訊息

  function initStudentPage() {
    var select = $('[data-location-mode]');
    try {
      var saved = localStorage.getItem('attendance.locationMode');
      if (saved) select.value = saved;
    } catch (e) { /* 無痕模式等情況，不記也沒關係 */ }
    select.addEventListener('change', function () {
      try { localStorage.setItem('attendance.locationMode', select.value); } catch (e) { /* 同上 */ }
    });
  }

  function loadStudentCourses() {
    $('[data-location-panel]').hidden = !(state.options && state.options.demoLoginEnabled);
    return api('GET', 'api/student/courses').then(function (res) {
      if (res.status !== 200) return;
      var active = res.data.filter(function (c) { return !c.archived; });
      var archived = res.data.filter(function (c) { return c.archived; });
      syncCards($('[data-student-courses]'), active, '目前沒有你在修課名單上的課程。');
      syncCards($('[data-student-archived-grid]'), archived, null);
      $('[data-student-archived]').hidden = archived.length === 0;
    });
  }

  /** 只重畫有變動的卡片，正在簽到或剛顯示結果的卡片不會被蓋掉。 */
  function syncCards(grid, list, emptyText) {
    var ids = list.map(function (c) { return String(c.courseId); });
    $all('[data-course-id]', grid).forEach(function (card) {
      if (ids.indexOf(card.getAttribute('data-course-id')) < 0) card.remove();
    });
    var empty = $('.empty', grid);
    if (list.length === 0) {
      if (!empty && emptyText) grid.appendChild(el('div', { className: 'empty', text: emptyText }));
      return;
    }
    if (empty) empty.remove();
    list.forEach(function (course, i) {
      var key = String(course.courseId);
      var json = JSON.stringify(course);
      var existing = $('[data-course-id="' + key + '"]', grid);
      if (existing && (state.busy[key] || lastCards[key] === json)) return;
      lastCards[key] = json;
      var card = renderStudentCard(course);
      if (existing) grid.replaceChild(card, existing);
      else grid.insertBefore(card, grid.children[i] || null);
    });
  }

  function renderStudentCard(course) {
    var s = course.session;
    var open = !!s;
    var checkedIn = open && !!s.checkedInAt;

    var btn = el('button', { className: 'btn btn-checkin', type: 'button', 'data-checkin': true, text: '簽到' });
    if (!open) { btn.disabled = true; btn.classList.add('is-idle'); }
    if (checkedIn) { btn.disabled = true; btn.classList.add('is-done'); btn.textContent = '✓ 已簽到'; }
    btn.addEventListener('click', function () { submitCheckIn(course, card); });

    var badge = course.archived ? ['badge-archived', '已封存'] : open ? ['badge-open', '點名中'] : ['badge-idle', '未開放'];
    var line1 = [course.teacherName, course.archived ? course.term : course.schedule].filter(Boolean).join(' · ');
    var line2 = course.archived ? null : open ? '本次教室：' + s.classroomName
      : course.defaultClassroomName ? '預設教室：' + course.defaultClassroomName : null;

    var card = el('article', { className: 'course-card' + (course.archived ? ' archived' : ''), 'data-course-id': String(course.courseId) }, [
      el('div', { className: 'card-top' }, [
        el('h3', { text: course.courseName }),
        el('span', { className: 'badge ' + badge[0], text: badge[1] })
      ]),
      el('div', { className: 'course-meta' }, [
        line1 ? el('span', { text: line1 }) : null,
        line2 ? el('span', { text: line2 }) : null
      ]),
      el('div', { className: 'card-msg', role: 'status', 'aria-live': 'polite', hidden: true, 'data-card-msg': true }),
      el('div', { className: 'card-actions' }, [
        btn,
        button('btn-outline', '紀錄', function () { showHistory(course); })
      ])
    ]);

    if (checkedIn) setCardMessage(card, 'ok', '已於 ' + hhmmss(s.checkedInAt) + ' 完成簽到。');
    return card;
  }

  function setCardMessage(card, type, text, detailText) {
    var box = $('[data-card-msg]', card);
    box.className = 'card-msg card-msg-' + type;
    box.hidden = false;
    box.textContent = text;
    if (detailText) box.appendChild(el('small', { text: detailText }));
  }

  function setButton(card, mode, text) {
    var btn = $('[data-checkin]', card);
    btn.classList.remove('is-busy', 'is-done', 'is-idle');
    btn.disabled = mode !== 'ready';
    if (mode === 'busy') btn.classList.add('is-busy');
    if (mode === 'done') btn.classList.add('is-done');
    if (mode === 'idle') btn.classList.add('is-idle');
    btn.textContent = text;
  }

  /** 學生按下「簽到」（UCD Normal Flow 第 1 步）。 */
  function submitCheckIn(course, card) {
    var key = String(course.courseId);
    var sessionId = course.session.sessionId;
    state.busy[key] = true;
    setButton(card, 'busy', '確認中…');
    setCardMessage(card, 'info', '正在確認點名場次與修課名單…');

    api('POST', 'api/sessions/' + sessionId + '/check-in/start')
      .then(function (res) {
        if (res.status !== 200) throw { message: '無法連到伺服器，請稍後再試。' };
        if (res.data.status !== 'READY') return res.data;   // 2a、3a、4a：不要求定位

        setButton(card, 'busy', '定位中…');
        setCardMessage(card, 'info', '正在取得你的位置，瀏覽器詢問時請選擇「允許」。');
        return requestDeviceLocation(course.session.classroomName).then(function (loc) {
          return api('POST', 'api/sessions/' + sessionId + '/check-in', {
            latitude: loc.latitude, longitude: loc.longitude, accuracyMeters: loc.accuracyMeters
          }).then(function (r) {
            if (r.status !== 200) throw { message: '無法連到伺服器，請稍後再試。' };
            r.data.location = loc;
            return r.data;
          });
        });
      })
      .then(function (result) { showCheckInResult(course, card, result); })
      .catch(function (err) { showCheckInResult(course, card, { status: 'LOCAL_ERROR', message: err.message }); })
      .then(function () { delete state.busy[key]; });
  }

  /** 取得位置。本機展示模式可改用模擬位置（後端一樣會驗證）。 */
  function requestDeviceLocation(classroomName) {
    var mode = state.options && state.options.demoLoginEnabled ? $('[data-location-mode]').value : 'device';
    if (mode !== 'device') {
      var b = findBuilding(classroomName);
      if (!b) return Promise.reject({ message: LOCATION_MESSAGES.NO_CLASSROOM });
      var simulated = {
        inside: { latitude: b.lat + 0.0001, longitude: b.lon, accuracyMeters: 15 },
        outside: { latitude: b.lat + 0.00135, longitude: b.lon, accuracyMeters: 15 },
        inaccurate: { latitude: b.lat, longitude: b.lon, accuracyMeters: 200 }
      }[mode];
      simulated.simulated = true;
      return Promise.resolve(simulated);
    }

    return new Promise(function (resolve, reject) {
      function fail(code) { reject({ code: code, message: LOCATION_MESSAGES[code] }); }
      if (!window.isSecureContext) { fail('INSECURE'); return; }
      if (!('geolocation' in navigator)) { fail('UNSUPPORTED'); return; }
      navigator.geolocation.getCurrentPosition(function (p) {
        resolve({ latitude: p.coords.latitude, longitude: p.coords.longitude, accuracyMeters: p.coords.accuracy });
      }, function (err) {
        if (err.code === err.PERMISSION_DENIED) fail('DENIED');
        else if (err.code === err.TIMEOUT) fail('TIMEOUT');
        else fail('UNAVAILABLE');
      }, LOCATION_OPTIONS);
    });
  }

  /** 在原課程卡片顯示結果（UCD Normal Flow 第 9 步與各例外流程）。 */
  function showCheckInResult(course, card, result) {
    var loc = result.location;
    var where = loc
      ? (loc.simulated ? '模擬位置' : '你的位置') + '：' + loc.latitude.toFixed(5) + ', ' + loc.longitude.toFixed(5) +
        '（誤差 ±' + Math.round(loc.accuracyMeters) + ' 公尺）'
      : '';

    switch (result.status) {
      case 'SAVED':
        setButton(card, 'done', '✓ 已簽到');
        setCardMessage(card, 'ok', '簽到成功，時間 ' + hhmmss(result.checkedInAt) + '。', where);
        lastCards[String(course.courseId)] = null;   // 下次更新時用伺服器資料重畫
        return;
      case 'ALREADY_CHECKED_IN':   // 4a、8b
        setButton(card, 'done', '✓ 已簽到');
        setCardMessage(card, 'ok', '你已經簽到過了，時間 ' + hhmmss(result.checkedInAt) + '。');
        return;
      case 'SESSION_UNAVAILABLE':   // 2a、8a
        setButton(card, 'idle', '簽到');
        setCardMessage(card, 'error', '點名未開放：這場點名已經結束或被取消。');
        lastCards[String(course.courseId)] = null;
        return;
      case 'INELIGIBLE':   // 3a
        setButton(card, 'ready', '簽到');
        setCardMessage(card, 'error', '你不在這門課的修課名單上，無法簽到。');
        return;
      case 'LOW_ACCURACY':   // 6a
        setButton(card, 'ready', '簽到');
        setCardMessage(card, 'error', '定位精度不足，請到窗邊或開啟 Wi-Fi 後再試一次。', where);
        return;
      case 'OUTSIDE_AREA':   // 7a
        setButton(card, 'ready', '簽到');
        setCardMessage(card, 'error', '你目前不在「' + course.session.classroomName + '」的簽到範圍內。', where);
        return;
      case 'SAVE_FAILED':   // 8c
        setButton(card, 'ready', '簽到');
        setCardMessage(card, 'error', '系統暫時無法儲存簽到，請再試一次。');
        return;
      default:   // 5a 無法取得位置，或連線失敗
        setButton(card, 'ready', '簽到');
        setCardMessage(card, 'error', result.message || '簽到失敗，請再試一次。');
    }
  }

  /** 學生的出席紀錄（View My Attendance History）。 */
  function showHistory(course) {
    $('#m-history-title').textContent = '出席紀錄 · ' + course.courseName;
    var subtitle = (state.me.name || '') + ' · ' + (state.me.studentId || '');
    $('[data-history-subtitle]').textContent = subtitle;
    var body = $('[data-history-body]');
    function message(text) {
      body.innerHTML = '';
      body.appendChild(el('tr', {}, [el('td', { colspan: '3', className: 'records-empty', text: text })]));
    }
    message('載入中…');
    openModal('m-history');
    api('GET', 'api/student/courses/' + course.courseId + '/history').then(function (res) {
      if (res.status !== 200) { message(errorText(res, '無法載入出席紀錄。')); return; }
      if (res.data.length === 0) { message('還沒有點名紀錄。'); return; }
      body.innerHTML = '';
      var present = res.data.filter(function (r) { return r.result === 'PRESENT' && r.result !== 'OPEN'; }).length;
      var closed = res.data.filter(function (r) { return r.result !== 'OPEN'; }).length;
      $('[data-history-subtitle]').textContent = subtitle + ' · 出席 ' + present + ' / ' + closed + ' 次';
      res.data.forEach(function (r) {
        var pill = r.result === 'PRESENT' ? el('span', { className: 'pill pill-ok', text: '已簽到' })
          : r.result === 'OPEN' ? el('span', { className: 'pill', text: '點名中' })
          : el('span', { className: 'pill pill-no', text: '未簽到' });
        body.appendChild(el('tr', {}, [
          el('td', { text: fullDate(r.openedAt) }),
          el('td', {}, [pill]),
          el('td', { text: r.checkedInAt ? hhmm(r.checkedInAt) : '—' })
        ]));
      });
    });
  }

  // =====================================================================
  // 教師：我的授課課程
  // =====================================================================

  var openTarget = null;   // 正在開啟點名的課程
  var voidTarget = null;   // { courseName, sessionId, openedAt, classroomName, count }

  function initTeacherPage() {
    $('[data-open-form]').addEventListener('submit', function (e) { e.preventDefault(); submitOpenSession(); });
    $('[data-create-form]').addEventListener('submit', function (e) { e.preventDefault(); submitCreateCourse(); });
    $('[data-void-confirm]').addEventListener('click', confirmVoid);
  }

  function loadTeacherCourses() {
    return api('GET', 'api/teacher/courses').then(function (res) {
      if (res.status !== 200) return;
      var active = res.data.filter(function (c) { return !c.archived; });
      var archived = res.data.filter(function (c) { return c.archived; });

      var grid = $('[data-teacher-courses]');
      grid.innerHTML = '';
      var add = el('button', { className: 'add-card', type: 'button' }, [
        el('span', { className: 'plus', text: '＋' }), el('span', { text: '建立課程' })
      ]);
      add.addEventListener('click', askCreate);
      grid.appendChild(add);
      active.forEach(function (c) { grid.appendChild(renderTeacherCard(c)); });

      var agrid = $('[data-teacher-archived-grid]');
      agrid.innerHTML = '';
      archived.forEach(function (c) { agrid.appendChild(renderTeacherCard(c)); });
      $('[data-teacher-archived]').hidden = archived.length === 0;
    });
  }

  function renderTeacherCard(c) {
    var s = c.openSession;
    var view = button('btn-outline', '查看課程', function () { location.hash = 'course/' + c.courseId; });
    var meta, actions, badge;
    if (c.archived) {
      badge = el('span', { className: 'badge badge-archived', text: '已封存' });
      meta = [el('span', { text: (c.term || '') + ' · 修課 ' + c.memberCount + ' 人' })];
      actions = [el('div', { className: 'card-actions' }, [view])];
    } else if (s) {
      badge = el('span', { className: 'badge badge-open', text: '點名中' });
      meta = [
        el('span', { text: '修課 ' + c.memberCount + ' 人 · 已簽到 ' + s.checkedInCount + ' 人' }),
        el('span', { text: '本次教室：' + s.classroomName }),
        el('span', { text: '開始於 ' + hhmm(s.openedAt) })
      ];
      var close = button('btn-danger-outline', '關閉點名', function () { closeSession(s.sessionId, close); });
      actions = [
        el('div', { className: 'card-actions' }, [close, view]),
        button('btn-ghost btn-sm card-link', '作廢這場點名', function () {
          askVoid({ courseName: c.courseName, sessionId: s.sessionId, openedAt: s.openedAt,
                    classroomName: s.classroomName, count: s.checkedInCount });
        })
      ];
    } else {
      badge = el('span', { className: 'badge badge-idle', text: '未點名' });
      meta = [
        el('span', { text: [c.schedule, '修課 ' + c.memberCount + ' 人'].filter(Boolean).join(' · ') }),
        el('span', { text: '預設教室：' + (c.defaultClassroomName || '未設定') }),
        el('span', { text: c.lastOpenedAt ? '上次點名：' + mmdd(c.lastOpenedAt) : '尚無點名紀錄' })
      ];
      actions = [el('div', { className: 'card-actions' }, [button('btn-primary', '開啟點名', function () { askOpen(c); }), view])];
    }
    return el('article', { className: 'course-card' + (c.archived ? ' archived' : '') }, [
      el('div', { className: 'card-top' }, [el('h3', { text: c.courseName }), badge]),
      el('div', { className: 'course-meta' }, meta)
    ].concat(actions));
  }

  function askCreate() {
    $('[data-create-form]').reset();
    fillClassroomPicker($('[data-create-building]'), $('[data-create-room]'), '');
    showFormError('[data-create-error]', null);
    openModal('m-create');
    $('[data-create-name]').focus();
  }

  function submitCreateCourse() {
    var room = readClassroomPicker($('[data-create-building]'), $('[data-create-room]'));
    if (!room) { showFormError('[data-create-error]', '請選擇預設教室所在的館舍。'); return; }
    var submit = $('[data-create-form] button[type="submit"]');
    submit.disabled = true;
    api('POST', 'api/teacher/courses', {
      name: $('[data-create-name]').value, schedule: $('[data-create-schedule]').value,
      classroomName: room.classroomName, latitude: room.latitude, longitude: room.longitude
    }).then(function (res) {
      submit.disabled = false;
      if (res.status !== 201) { showFormError('[data-create-error]', errorText(res, '建立課程失敗，請再試一次。')); return; }
      closeModals();
      detail.flash = { type: 'ok', text: '已建立課程。請按「匯入」上傳修課名單，或按「編輯」逐一新增學生。' };
      location.hash = 'course/' + res.data.courseId;
    });
  }

  function askOpen(course) {
    openTarget = course;
    $('#m-open-title').textContent = '開啟點名 · ' + course.courseName;
    $('[data-open-subtitle]').textContent = fullDate(new Date().toISOString()) + ' · 本次名單 ' + course.memberCount + ' 人';
    fillClassroomPicker($('[data-open-building]'), $('[data-open-room]'), course.defaultClassroomName);
    showFormError('[data-open-error]', course.memberCount === 0 ? '名單目前是空的，開啟點名後沒有學生能簽到；請先匯入名單。' : null);
    openModal('m-open');
    $('[data-open-building]').focus();
  }

  function submitOpenSession() {
    var room = readClassroomPicker($('[data-open-building]'), $('[data-open-room]'));
    if (!room) { showFormError('[data-open-error]', '請選擇上課館舍。'); return; }
    var submit = $('[data-open-form] button[type="submit"]');
    submit.disabled = true;
    api('POST', 'api/teacher/courses/' + openTarget.courseId + '/sessions', room).then(function (res) {
      submit.disabled = false;
      if (res.status === 201) { closeModals(); refresh(); return; }
      showFormError('[data-open-error]', errorText(res, '開啟點名失敗，請再試一次。'));
      if (res.status === 409) refresh();
    });
  }

  function closeSession(sessionId, btn) {
    if (btn) btn.disabled = true;
    api('POST', 'api/teacher/sessions/' + sessionId + '/close').then(function () { refresh(); });
  }

  function askVoid(target) {
    voidTarget = target;
    $('[data-void-course]').textContent = target.courseName;
    $('[data-void-time]').textContent = fullDate(target.openedAt) + ' ' + hhmm(target.openedAt) + ' · ' + target.classroomName;
    $('[data-void-count]').textContent = target.count + ' 筆簽到紀錄';
    openModal('m-void');
  }

  function confirmVoid() {
    var btn = $('[data-void-confirm]');
    btn.disabled = true;
    api('DELETE', 'api/teacher/sessions/' + voidTarget.sessionId).then(function (res) {
      btn.disabled = false;
      closeModals();
      if (detail.courseId && res.status === 204) flash('ok', '已作廢 ' + mmdd(voidTarget.openedAt) + ' 的點名場次。');
      if (detail.courseId) loadDetail(); else refresh();
    });
  }

  // =====================================================================
  // 教師：課程詳情（點名表、編輯名單、匯入、報表、封存）
  // =====================================================================

  var detail = {
    courseId: null,
    data: null,          // GET /api/teacher/courses/{id}
    editing: false,
    adding: false,
    flash: null,         // 換頁後要顯示的訊息
    removeTarget: null,
    file: null
  };

  function initDetailPage() {
    $('[data-back]').addEventListener('click', function () { location.hash = ''; });
    $('[data-go-home]').addEventListener('click', function (e) { e.preventDefault(); location.hash = ''; });
    $('[data-edit]').addEventListener('click', function () { setEditing(true); });
    $('[data-edit-done]').addEventListener('click', function () { setEditing(false); });
    $('[data-show-removed]').addEventListener('change', renderSheet);
    $('[data-detail-close]').addEventListener('click', function () {
      var s = openSessionOf(detail.data);
      if (s) closeSession(s.sessionId, $('[data-detail-close]'));
    });
    $('[data-export]').addEventListener('click', exportCsv);
    $('[data-archive]').addEventListener('click', function () {
      $('#m-archive-title').textContent = '封存「' + detail.data.course.courseName + '」？';
      showFormError('[data-archive-error]', null);
      openModal('m-archive');
    });
    $('[data-archive-confirm]').addEventListener('click', function () {
      mutate('POST', 'archive', undefined, '[data-archive-error]').then(function (ok) {
        if (ok) { closeModals(); flash('ok', '課程已封存。'); }
      });
    });
    $('[data-remove-confirm]').addEventListener('click', function () {
      var t = detail.removeTarget;
      mutate('DELETE', 'roster/members/' + encodeURIComponent(t.studentId)).then(function (ok) {
        closeModals();
        if (ok) flash('ok', '已將' + (t.name || t.studentId) + '移出課程，紀錄保留。');
      });
    });
    initImport();
  }

  function openDetail(courseId) {
    if (detail.courseId !== courseId) {
      detail.courseId = courseId;
      detail.data = null;
      detail.editing = false;
      detail.adding = false;
      $('[data-sheet-head]').innerHTML = '';
      $('[data-sheet-body]').innerHTML = '';
      $('[data-detail-title]').textContent = '';
      $('[data-detail-crumb]').textContent = '';
      $('[data-detail-meta]').textContent = '載入中…';
      $('[data-notice-live]').hidden = true;
      $('[data-notice-archived]').hidden = true;
    }
    var f = detail.flash;
    detail.flash = null;
    if (f) flash(f.type, f.text); else $('[data-notice-result]').hidden = true;
    showView('detail');
    window.scrollTo(0, 0);
    loadDetail();
  }

  function loadDetail() {
    var id = detail.courseId;
    return api('GET', 'api/teacher/courses/' + id).then(function (res) {
      if (detail.courseId !== id) return;
      if (res.status !== 200) {
        $('[data-detail-meta]').textContent = errorText(res, '找不到這門課。');
        return;
      }
      detail.data = res.data;
      renderDetail();
    });
  }

  function openSessionOf(data) {
    return data && data.sessions.filter(function (s) { return s.status === 'OPEN'; })[0];
  }

  function renderDetail() {
    var d = detail.data, c = d.course;
    var open = openSessionOf(d);
    if ((open || c.archived) && detail.editing) detail.editing = false;   // 有人在別處開了點名

    $('[data-detail-title]').textContent = c.courseName;
    $('[data-detail-crumb]').textContent = c.courseName;
    $('[data-detail-meta]').textContent = [
      c.schedule, '預設教室：' + (c.defaultClassroomName || '未設定'),
      '目前名單 ' + c.memberCount + ' 人', '有效場次 ' + d.sessions.length + ' 次'
    ].filter(Boolean).join(' · ');

    var live = $('[data-notice-live]');
    live.hidden = !open;
    if (open) {
      $('[data-notice-live-text]').textContent = '點名進行中：' + open.classroomName + '，' + hhmm(open.openedAt) +
        ' 開始，已簽到 ' + Object.keys(open.checkIns).length + ' / ' + open.expected.length +
        ' 人。點名期間名單暫停修改。';
      $('[data-detail-close]').disabled = false;
    }
    var arch = $('[data-notice-archived]');
    arch.hidden = !c.archived;
    arch.textContent = c.archived ? '這門課已封存（' + (c.term || '') + '）：只能查看與產出報表，不能再開啟點名或修改名單。' : '';

    var lockReason = c.archived ? '課程已封存' : open ? '點名進行中，名單暫停修改；請先關閉點名' : null;
    ['[data-edit]', '[data-import]', '[data-archive]'].forEach(function (sel) {
      var b = $(sel);
      b.disabled = !!lockReason;
      b.title = lockReason || '';
      b.hidden = c.archived;
    });
    $('[data-toolbar-view]').hidden = detail.editing;
    $('[data-toolbar-edit]').hidden = !detail.editing;
    $('[data-edit-banner]').hidden = !detail.editing;
    renderSheet();
  }

  function setEditing(on) {
    detail.editing = on;
    detail.adding = false;
    if (!on) loadDetail(); else renderDetail();
  }

  function flash(type, text) {
    var box = $('[data-notice-result]');
    box.className = 'notice notice-' + type;
    box.textContent = text;
    box.hidden = false;
  }

  /** 點名表：列是學生，欄是場次。✓ 已簽到、× 未簽到、— 當次不在名單。 */
  function renderSheet() {
    var d = detail.data;
    if (!d) return;
    var editing = detail.editing;
    var showRemoved = $('[data-show-removed]').checked;
    var sessions = d.sessions;

    // 表頭
    var head = $('[data-sheet-head]');
    head.innerHTML = '';
    var tr = el('tr');
    if (editing) tr.appendChild(el('th', { style: 'width:44px' }));
    tr.appendChild(el('th', { className: 'left', text: '學號' }));
    tr.appendChild(el('th', { className: 'left', text: '姓名' }));
    sessions.forEach(function (s, i) {
      var sameDayAsOther = sessions.some(function (o, j) { return j !== i && sameDay(o.openedAt, s.openedAt); });
      var label = mmdd(s.openedAt);
      var th = el('th', { className: s.status === 'OPEN' ? 'th-open' : null,
                          title: fullDate(s.openedAt) + ' ' + hhmm(s.openedAt) + ' · ' + s.classroomName });
      if (editing) {
        var v = el('button', { className: 'icon-btn', type: 'button', title: '作廢此場次', text: '⊘' });
        v.addEventListener('click', function () {
          askVoid({ courseName: d.course.courseName, sessionId: s.sessionId, openedAt: s.openedAt,
                    classroomName: s.classroomName, count: Object.keys(s.checkIns).length });
        });
        th.appendChild(el('span', { className: 'th-edit' }, [label + (sameDayAsOther ? ' ' + hhmm(s.openedAt) : '') + ' ', v]));
      } else {
        th.appendChild(document.createTextNode(label));
        if (s.status === 'OPEN') th.appendChild(el('span', { className: 'sub', text: '點名中' }));
        else if (sameDayAsOther) th.appendChild(el('span', { className: 'sub', text: hhmm(s.openedAt) }));
      }
      tr.appendChild(th);
    });
    tr.appendChild(el('th', { text: '出席' }));
    head.appendChild(tr);

    // 內容
    var body = $('[data-sheet-body]');
    body.innerHTML = '';
    var cols = sessions.length + 3 + (editing ? 1 : 0);
    var members = d.members.filter(function (m) { return showRemoved || !m.removedAt; });

    if (d.members.length === 0) {
      body.appendChild(el('tr', { className: 'sheet-empty' }, [el('td', { colspan: String(cols),
        text: '名單是空的。請按「匯入」上傳 Excel 名單，或按「編輯」逐一新增學生。' })]));
    }
    members.forEach(function (m) {
      var row = el('tr', { className: m.removedAt ? 'removed' : null });
      if (editing) {
        var act = m.removedAt
          ? el('button', { className: 'restore-btn', type: 'button', title: '復原學生', text: '復原' })
          : el('button', { className: 'icon-btn', type: 'button', title: '移出學生', text: '×' });
        act.addEventListener('click', function () {
          if (m.removedAt) {
            mutate('POST', 'roster/members/' + encodeURIComponent(m.studentId) + '/restore')
              .then(function (ok) { if (ok) flash('ok', '已將' + (m.name || m.studentId) + '加回課程。'); });
          } else {
            askRemove(m);
          }
        });
        row.appendChild(el('td', {}, [act]));
      }
      row.appendChild(el('td', { className: 'left', text: m.studentId }));
      row.appendChild(m.removedAt
        ? el('td', { className: 'left name-cell' }, [el('span', { className: 'n', text: m.name || '（未填姓名）' }),
            el('span', { className: 'tag-removed', text: '已移出 ' + mmdd(m.removedAt) })])
        : el('td', { className: 'left', text: m.name || '（未填姓名）' }));

      var present = 0, expected = 0;
      sessions.forEach(function (s) {
        var at = s.checkIns[m.studentId];
        var isExpected = s.expected.indexOf(m.studentId) >= 0;
        if (s.status === 'CLOSED' && isExpected) expected++;
        if (at) {
          if (s.status === 'CLOSED') present++;
          row.appendChild(el('td', { className: 'mark-ok', text: '✓', title: '簽到時間 ' + hhmmss(at) }));
        } else if (!isExpected) {
          row.appendChild(el('td', { className: 'mark-na', text: '—', title: '當次不在名單' }));
        } else if (s.status === 'OPEN') {
          row.appendChild(el('td', { className: 'mark-wait', text: '·', title: '尚未簽到' }));
        } else {
          row.appendChild(el('td', { className: 'mark-no', text: '×' }));
        }
      });
      row.appendChild(el('td', { className: 'rate', text: expected ? present + ' / ' + expected : '—' }));
      body.appendChild(row);
    });

    if (editing) body.appendChild(detail.adding ? addForm(cols) : el('tr', { className: 'add-row' }, [
      el('td', { colspan: String(cols) }, [button('add-row-btn', '＋ 新增學生', function () {
        detail.adding = true;
        renderSheet();
        $('[data-add-id]').focus();
      })])
    ]));

    if (sessions.length === 0 && d.members.length > 0) {
      body.appendChild(el('tr', { className: 'sheet-empty' }, [el('td', { colspan: String(cols),
        text: d.course.archived ? '這門課沒有點名紀錄。' : '還沒有點過名。回到「我的授課課程」按「開啟點名」開始第一次點名。' })]));
    }
  }

  function addForm(cols) {
    var id = el('input', { className: 'input', placeholder: '學號', maxlength: '20', 'data-add-id': true, 'aria-label': '學號' });
    var name = el('input', { className: 'input', placeholder: '姓名', maxlength: '50', 'aria-label': '姓名' });
    var msg = el('span', { className: 'msg' });
    var ok = button('btn-primary btn-sm', '加入', null, { type: 'submit' });
    var cancel = button('btn-outline btn-sm', '取消', function () { detail.adding = false; renderSheet(); });
    var form = el('form', { className: 'inline' }, [id, name, ok, cancel, msg]);
    form.addEventListener('submit', function (e) {
      e.preventDefault();
      var studentId = id.value.trim();
      if (!/^[0-9A-Za-z]{5,20}$/.test(studentId)) { msg.textContent = '學號格式不正確（英數字 5～20 碼）'; id.focus(); return; }
      ok.disabled = true;
      api('POST', 'api/teacher/courses/' + detail.courseId + '/roster/members', { studentId: studentId, name: name.value.trim() })
        .then(function (res) {
          ok.disabled = false;
          if (res.status !== 200) { msg.textContent = errorText(res, '新增失敗，請再試一次。'); return; }
          detail.data = res.data;
          flash('ok', '已新增 ' + (name.value.trim() || studentId) + '。');
          renderDetail();
          $('[data-add-id]').focus();
        });
    });
    return el('tr', { className: 'add-form' }, [el('td', { colspan: String(cols) }, [form])]);
  }

  function askRemove(m) {
    detail.removeTarget = m;
    $('#m-remove-title').textContent = '將' + (m.name || m.studentId) + '移出課程？';
    $('[data-remove-text]').textContent = '學號 ' + m.studentId + '。移出後，此學生不會出現在之後的點名名單中，學生端也不再顯示這門課。';
    openModal('m-remove');
  }

  /** 呼叫會修改名單或課程的 API，成功後用回傳的課程詳情重畫。 */
  function mutate(method, path, body, errorSel) {
    return api(method, 'api/teacher/courses/' + detail.courseId + '/' + path, body).then(function (res) {
      if (res.status !== 200) {
        if (errorSel) showFormError(errorSel, errorText(res, '操作失敗，請再試一次。'));
        else flash('error', errorText(res, '操作失敗，請再試一次。'));
        loadDetail();
        return false;
      }
      detail.data = res.data;
      renderDetail();
      return true;
    });
  }

  // ---------- 匯入名單 ----------

  function initImport() {
    var input = $('[data-file-input]');
    var zone = $('[data-dropzone]');
    $('[data-import]').addEventListener('click', function () {
      $('[data-import-form]').reset();
      setFile(null);
      openModal('m-import');
    });
    $('[data-pick-file]').addEventListener('click', function () { input.click(); });
    input.addEventListener('change', function () { setFile(input.files[0] || null); });
    ['dragenter', 'dragover'].forEach(function (t) {
      zone.addEventListener(t, function (e) { e.preventDefault(); zone.classList.add('drag'); });
    });
    ['dragleave', 'drop'].forEach(function (t) {
      zone.addEventListener(t, function (e) { e.preventDefault(); zone.classList.remove('drag'); });
    });
    zone.addEventListener('drop', function (e) { setFile(e.dataTransfer.files[0] || null); });
    $('[data-import-form]').addEventListener('submit', function (e) {
      e.preventDefault();
      if (!detail.file) return;
      var form = new FormData();
      form.append('file', detail.file);
      var mode = $('[name="import-mode"]:checked').value;
      var submit = $('[data-import-submit]');
      submit.disabled = true;
      submit.textContent = '匯入中…';
      api('POST', 'api/teacher/courses/' + detail.courseId + '/roster/import?mode=' + mode, form).then(function (res) {
        submit.disabled = false;
        submit.textContent = '匯入';
        if (res.status !== 200) { showFormError('[data-import-error]', errorText(res, '匯入失敗，請確認檔案格式。')); return; }
        var s = res.data.summary;
        closeModals();
        detail.data = res.data.detail;
        renderDetail();
        flash('ok', '匯入完成：新增 ' + s.added + ' 人、復原 ' + s.restored + ' 人、已在名單 ' + s.unchanged + ' 人' +
          (mode === 'replace' ? '、移出 ' + s.removed + ' 人' : '') + '。');
      });
    });
  }

  function setFile(file) {
    if (file && !/\.(xlsx|csv)$/i.test(file.name)) {
      showFormError('[data-import-error]', '請選擇 Excel（.xlsx）或 CSV 檔。');
      file = null;
    } else {
      showFormError('[data-import-error]', null);
    }
    detail.file = file;
    var name = $('[data-file-name]');
    name.hidden = !file;
    name.textContent = file ? file.name : '';
    $('[data-import-submit]').disabled = !file;
  }

  // ---------- 產出報表 ----------

  /** 點名表另存成 CSV（加 BOM，Excel 開啟中文不會亂碼）。只含已結束的場次。 */
  function exportCsv() {
    var d = detail.data;
    if (!d) return;
    var sessions = d.sessions.filter(function (s) { return s.status === 'CLOSED'; });
    var rows = [['學號', '姓名', '狀態'].concat(sessions.map(function (s) {
      return fullDate(s.openedAt) + ' ' + hhmm(s.openedAt);
    })).concat(['出席次數', '應出席次數'])];
    d.members.forEach(function (m) {
      var present = 0, expected = 0;
      var cells = sessions.map(function (s) {
        var isExpected = s.expected.indexOf(m.studentId) >= 0;
        if (isExpected) expected++;
        if (s.checkIns[m.studentId]) { present++; return hhmm(s.checkIns[m.studentId]); }
        return isExpected ? '未簽到' : '—';
      });
      // 學號寫成 ="013403041"，Excel 開啟時才會保留前導零
      rows.push(['="' + m.studentId + '"', m.name || '', m.removedAt ? '已移出' : '修課中']
        .concat(cells).concat([present, expected]));
    });
    var csv = '﻿' + rows.map(function (r) {
      return r.map(function (v) {
        v = String(v);
        return v.indexOf('="') !== 0 && /[",\n]/.test(v) ? '"' + v.replace(/"/g, '""') + '"' : v;
      }).join(',');
    }).join('\r\n');
    var a = el('a', { href: URL.createObjectURL(new Blob([csv], { type: 'text/csv;charset=utf-8' })),
                      download: d.course.courseName + '_點名表.csv' });
    document.body.appendChild(a);
    a.click();
    setTimeout(function () { URL.revokeObjectURL(a.href); a.remove(); }, 1000);
  }

  document.addEventListener('DOMContentLoaded', start);
})();
