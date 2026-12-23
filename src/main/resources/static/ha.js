(function () {
  'use strict';

  var Lab = window.Lab, $ = Lab.$;
  var STATES = { NONE: '저장 전', KEPT: '유지됨', LOST: '잃음', VALUE_LOST: '값을 잃음' };
  var KEEP = 100, rows = 0, timer = null, checking = false;

  function log(values, bad) {
    var body = $('session-log');
    if (!rows) body.textContent = '';
    var row = body.insertRow(0);
    Lab.cells(row, [new Date().toLocaleTimeString('ko-KR', { hour12: false })].concat(values));
    row.cells[2].className = bad ? 'bad' : '';
    if (++rows > KEEP) body.deleteRow(--rows);
  }

  function explain(data) {
    if (data.state === 'NONE') return '아직 세션이 없습니다. 값을 저장하세요.';
    if (data.state === 'LOST') return data.instance + ' 서버에 이 세션이 없습니다. 세션 복제가 안 됐거나, 만료됐거나, 지운 세션입니다.';
    if (data.state === 'VALUE_LOST') return data.instance + ' 서버에 세션은 있지만 저장한 값이 없습니다. 비동기 복제에서 가끔 생기는 문제입니다.';
    return data.savedBy === data.instance ? '저장한 서버가 응답했습니다. 다른 서버가 응답할 때도 유지되는지 보세요.'
      : data.savedBy + ' 서버에서 저장한 세션을 ' + data.instance + ' 서버가 이어받았습니다.';
  }

  function render(data) {
    var box = $('session-result'), title = document.createElement('strong'), detail = document.createElement('p');
    title.textContent = data.instance + ': ' + STATES[data.state];
    title.className = data.state === 'KEPT' ? 'ok' : /LOST$/.test(data.state) ? 'bad' : '';
    detail.textContent = explain(data);
    box.hidden = false; box.textContent = '';
    box.appendChild(title); box.appendChild(detail);
    log([data.instance, STATES[data.state], data.value == null ? '-' : data.value, data.savedBy || '-',
      data.reads == null ? '-' : data.reads, data.sessionId || data.requestedSessionId || '-'], /LOST$/.test(data.state));
  }

  function send(method, body) {
    return Lab.call(method, 'api/web/session', body).then(function (data) {
      Lab.show('error', '');
      if (data) render(data);
      return data;
    }, function (e) {
      // 전환되는 동안의 실패도 봐야 하므로 기록에 남긴다
      log(['-', e.answered ? e.message : '응답 없음', '-', '-', '-', '-'], true);
    });
  }

  function check() {
    // 응답이 늦으면 겹쳐 보내지 않는다
    if (checking) return;
    checking = true;
    send('GET').then(function () { checking = false; });
  }

  $('session').onsubmit = function (event) { event.preventDefault(); send('POST', { value: event.target.value.value }); };
  $('session-check').onclick = check;
  $('session-remove').onclick = function () { send('DELETE').then(check); };
  $('session-auto').onchange = function (event) {
    clearInterval(timer);
    if (event.target.checked) { check(); timer = setInterval(check, 1000); }
  };
  Lab.empty($('session-log'), 7, '아직 확인하지 않았습니다.');
})();
