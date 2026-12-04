/*
 * AttendanceSession（點名場次，entity）與 AttendanceSubmissionController（control）的前端示範版
 *
 * 對應 UML：
 *   AttendanceSession
 *     - sessionId: Long
 *     - status: SessionStatus
 *     - venueLatitude: double
 *     - venueLongitude: double
 *     - allowedRadiusMeters: double
 *     - maxAccuracyMeters: double
 *     + isOpen(): boolean
 *     + acceptsLocationAccuracy(accuracyMeters): boolean
 *     + isWithinAllowedArea(latitude, longitude): boolean
 *
 *   AttendanceSubmissionController
 *     + completeSubmission(sessionId, latitude, longitude, accuracyMeters)
 *
 * 注意：正式系統中這些檢查必須在 Java 後端執行（前端的判斷可以被竄改）。
 * 這裡先在瀏覽器實作同樣的規則，用來展示與實測門檻；後端完成後，
 * AttendanceSubmissionController 改成呼叫 POST /sessions/{id}/check-in 即可。
 */
(function () {
  'use strict';

  // 門檻預設值（spec 註明要以教室周邊實測決定，之後可調整）
  var DEFAULT_ALLOWED_RADIUS_METERS = 60;  // 距館舍中心點多遠內算「在同一棟」
  var DEFAULT_MAX_ACCURACY_METERS = 50;    // 手機回報的定位誤差超過這個值就不採信

  // 兩組經緯度之間的地表距離（公尺），Haversine 公式
  function distanceMeters(lat1, lon1, lat2, lon2) {
    var R = 6371000;
    var toRad = Math.PI / 180;
    var dLat = (lat2 - lat1) * toRad;
    var dLon = (lon2 - lon1) * toRad;
    var a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
      Math.cos(lat1 * toRad) * Math.cos(lat2 * toRad) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
    return 2 * R * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
  }

  var SessionStatus = { NOT_OPEN: 'NOT_OPEN', OPEN: 'OPEN', CLOSED: 'CLOSED', VOIDED: 'VOIDED' };

  function AttendanceSession(opts) {
    this.sessionId = opts.sessionId;
    this.status = opts.status || SessionStatus.OPEN;
    this.venueName = opts.venueName;
    this.venueLatitude = opts.venueLatitude;
    this.venueLongitude = opts.venueLongitude;
    this.allowedRadiusMeters = opts.allowedRadiusMeters || DEFAULT_ALLOWED_RADIUS_METERS;
    this.maxAccuracyMeters = opts.maxAccuracyMeters || DEFAULT_MAX_ACCURACY_METERS;
  }

  AttendanceSession.prototype.isOpen = function () {
    return this.status === SessionStatus.OPEN;
  };

  // 定位精度是否在門檻內（accuracy 越小越準）
  AttendanceSession.prototype.acceptsLocationAccuracy = function (accuracyMeters) {
    return typeof accuracyMeters === 'number' && accuracyMeters <= this.maxAccuracyMeters;
  };

  AttendanceSession.prototype.distanceTo = function (latitude, longitude) {
    return distanceMeters(latitude, longitude, this.venueLatitude, this.venueLongitude);
  };

  // 回報座標是否在本場次館舍的允許半徑內（＝是否在同一棟）
  AttendanceSession.prototype.isWithinAllowedArea = function (latitude, longitude) {
    return this.distanceTo(latitude, longitude) <= this.allowedRadiusMeters;
  };

  // 找出離某座標最近的館舍，用來在失敗時提示「你目前在哪棟附近」
  function findNearestBuilding(buildings, latitude, longitude) {
    var best = null;
    (buildings || []).forEach(function (b) {
      var d = distanceMeters(latitude, longitude, b.lat, b.lon);
      if (!best || d < best.distance) best = { name: b.name, distance: d };
    });
    return best;
  }

  // ---------- 控制器（前端示範版） ----------
  function AttendanceSubmissionController(sessions, buildings) {
    this.sessions = sessions;     // { sessionId: AttendanceSession }
    this.buildings = buildings;   // 館舍座標清單，僅用於提示最近館舍
  }

  // 回傳：
  //   { status: 'SUCCESS', distance, venueName, checkedInAt }
  //   { status: 'SESSION_UNAVAILABLE' }
  //   { status: 'LOW_ACCURACY', accuracyMeters, maxAccuracyMeters }
  //   { status: 'OUTSIDE_AREA', distance, allowedRadiusMeters, venueName, nearest }
  AttendanceSubmissionController.prototype.completeSubmission = function (sessionId, latitude, longitude, accuracyMeters) {
    var session = this.sessions[sessionId];
    if (!session || !session.isOpen()) return { status: 'SESSION_UNAVAILABLE' };

    if (!session.acceptsLocationAccuracy(accuracyMeters)) {
      return { status: 'LOW_ACCURACY', accuracyMeters: accuracyMeters, maxAccuracyMeters: session.maxAccuracyMeters };
    }

    var distance = session.distanceTo(latitude, longitude);
    if (!session.isWithinAllowedArea(latitude, longitude)) {
      return {
        status: 'OUTSIDE_AREA',
        distance: distance,
        allowedRadiusMeters: session.allowedRadiusMeters,
        venueName: session.venueName,
        nearest: findNearestBuilding(this.buildings, latitude, longitude)
      };
    }

    // 正式系統：recordCheckIn(studentId) → 建立 AttendanceRecord
    return { status: 'SUCCESS', distance: distance, venueName: session.venueName, checkedInAt: new Date() };
  };

  window.AttendanceSession = AttendanceSession;
  window.AttendanceSubmissionController = AttendanceSubmissionController;
  window.SessionStatus = SessionStatus;
  window.distanceMeters = distanceMeters;
})();
