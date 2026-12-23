(function () {
  'use strict';

  var Lab = window.Lab, $ = Lab.$;
  var BEFORE = { NONE: '새로 만듦', KEPT: '유지됨', LOST: '잃어버려 새로 만듦', VALUE_LOST: '값을 잃어 새로 저장함' };
  var KEEP = 20, rows = 0;

  function pairs(id, list) {
    var body = $(id); body.textContent = '';
    list.forEach(function (pair) {
      var row = body.insertRow(), th = document.createElement('th');
      th.scope = 'row'; th.textContent = pair[0]; row.appendChild(th);
      Lab.cells(row, [pair[1]]);
    });
  }
  function log(values, bad) {
    var body = $('home-log');
    if (!rows) body.textContent = '';
    var row = body.insertRow(0);
    Lab.cells(row, [new Date().toLocaleTimeString('ko-KR', { hour12: false })].concat(values));
    if (bad) row.cells[1].className = 'bad';
    if (++rows > KEEP) body.deleteRow(--rows);
  }
  function result(title, detail, raw, bad) {
    $('home-result').hidden = false;
    $('home-title').textContent = title; $('home-title').className = bad ? 'bad' : 'ok';
    $('home-detail').textContent = detail;
    $('home-raw').parentNode.hidden = !raw; $('home-raw').textContent = raw;
  }
  function renderSession(data) {
    if (!data.sessionId) {
      return pairs('home-session', [['세션', data.state === 'LOST'
        ? data.instance + ' 서버에 내 세션이 없습니다. 만료됐거나 다른 서버에 있습니다.'
        : '아직 없습니다. 위의 "호출하기"를 누르면 만들어집니다.']]);
    }
    pairs('home-session', [['세션 ID', data.sessionId], ['저장된 값', data.value || '없음'],
      ['만든 서버', data.savedBy || '-'], ['만든 시각', Lab.time(data.savedAt)], ['호출 횟수', data.reads == null ? '-' : data.reads]]);
  }

  function percent(n) { return n == null ? '알 수 없음' : n + '%'; }
  function uptime(s) {
    var d = Math.floor(s / 86400), h = Math.floor(s % 86400 / 3600), m = Math.floor(s % 3600 / 60);
    return (d ? d + '일 ' : '') + (d || h ? h + '시간 ' : '') + m + '분';
  }
  Lab.renderServer = function (info) {
    var use = info.usage, heap = info.memory.heap, sessions = info.sessions;
    pairs('home-server', [
      ['이름', info.runtime.instance],
      ['IP', (use.addresses.join(', ') || '알 수 없음') + ' (포트 ' + use.port + ')'],
      ['WAS', info.runtime.server + ', Java ' + info.java.version],
      ['CPU', 'WAS ' + percent(use.processCpu) + ', 서버 전체 ' + percent(use.systemCpu)],
      ['WAS 메모리(힙)', Lab.mb(heap.used) + ' / 최대 ' + Lab.mb(heap.max)],
      ['서버 메모리', use.memoryTotal == null ? '알 수 없음 (리눅스에서만 나옵니다)'
        : Lab.mb(use.memoryUsed) + ' / ' + Lab.mb(use.memoryTotal)],
      ['접속한 세션', sessions.active + '개 (최근 ' + sessions.recentMinutes + '분 안에 쓴 것 ' + sessions.recent + '개)'],
      ['켜진 지', uptime(use.uptimeSeconds)]
    ]);
  };

  $('home-call').onclick = function () {
    var button = $('home-call'), started = performance.now(), status, abort = new AbortController();
    var timer = setTimeout(function () { abort.abort(); }, 10000);
    function ms() { return Math.round(performance.now() - started) + 'ms'; }
    button.disabled = true;
    fetch('api/web/session/call', { method: 'POST', headers: { 'X-Chaos-Client': 'dashboard' }, signal: abort.signal }).then(function (response) {
      status = response.status;
      return response.text();
    }).then(function (raw) {
      var took = ms(), body = null;
      try { body = JSON.parse(raw); } catch (e) { /* 프록시의 오류 화면이면 받은 그대로 보여준다 */ }
      if (status !== 200 || !body || !body.data) {
        result('HTTP ' + status, took + ' 만에 오류 응답을 받았습니다.', body ? JSON.stringify(body, null, 2) : raw, true);
        return log(['HTTP ' + status, took, '-', '-', '-', '-'], true);
      }
      var data = body.data, address = data.serverIp + ':' + data.serverPort;
      result('HTTP 200, ' + data.instance + ' 서버가 응답했습니다', took + ' 걸렸습니다. 서버가 요청을 받은 주소는 ' + address
        + ', 서버에서 본 접속 IP는 ' + data.clientIp + ', 세션은 ' + BEFORE[data.state] + '.', JSON.stringify(body, null, 2), false);
      log(['HTTP 200', took, data.instance, address, BEFORE[data.state], data.sessionId], false);
      renderSession(data);
      Lab.refresh();
    }).catch(function () {
      result('응답 없음', ms() + ' 동안 응답을 받지 못했습니다.', '', true);
      log(['응답 없음', ms(), '-', '-', '-', '-'], true);
    }).then(function () { clearTimeout(timer); button.disabled = false; });
  };

  // 세션을 만들거나 횟수를 올리지 않고 지금 상태만 본다
  function peek() {
    if (Lab.view === 'home') Lab.call('GET', 'api/web/session?count=false').then(renderSession, function () {});
  }
  window.addEventListener('hashchange', peek);
  Lab.empty($('home-log'), 7, '아직 호출하지 않았습니다.');
  peek();
})();
