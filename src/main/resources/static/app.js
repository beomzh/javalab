(function () {
  'use strict';

  var STATES = { RUNNING: '실행 중', COMPLETED: '완료', STOPPED: '중지됨', EXPIRED: '시간 만료', FAILED: '실패' };
  var EVENTS = { START: '시작', END: '끝남', STOP: '중지', STOP_ALL: '전체 중지', REJECTED: '거부됨',
                 CONN_TEST: '연결 점검', TARGET_ADD: '대상 추가', TARGET_REMOVE: '대상 삭제', CALL: '호출',
                 HOOK_RULE: '응답 규칙', HOOK_REMOVE: '채널 삭제' };
  var SECTIONS = { runtime: '실행 형태', java: 'Java', memory: '메모리', pool: 'DB 커넥션 풀', os: 'OS',
                   limits: '컨테이너 제한', guardrails: '1회 실행 상한', build: '빌드' };
  var failures = 0, controlPort = 9090, build;

  function $(id) { return document.getElementById(id); }
  function show(id, message) { $(id).textContent = message || ''; $(id).hidden = !message; }

  $('operator').value = sessionStorage.getItem('operator') || '';

  // war는 경로가 달라지므로 상대 경로로 부른다
  function call(method, path, body, timeoutMs) {
    var headers = { 'X-Chaos-Client': 'dashboard' };
    var operator = sessionStorage.getItem('operator');
    if (operator) headers['X-Operator'] = encodeURIComponent(operator);
    if (body) headers['Content-Type'] = 'application/json';
    var abort = new AbortController(), timer = setTimeout(function () { abort.abort(); }, timeoutMs || 5000);
    return fetch(path, { method: method, headers: headers, signal: abort.signal, cache: 'no-store', body: body ? JSON.stringify(body) : undefined }).then(function (response) {
      return response.json().then(function (body) {
        if (!response.ok) throw Object.assign(new Error((body.error && body.error.message) || 'HTTP ' + response.status), { answered: true });
        return body.data;
      });
    }).finally(function () { clearTimeout(timer); });
  }

  function act(promise) {
    return promise.then(function (data) { show('error', ''); return data; })
      .catch(function (e) { show('error', e.answered ? e.message : '서버가 응답하지 않습니다. ' + controlHelp()); })
      .then(function (data) { refresh(); return data; });
  }

  function controlHelp() {
    var local = /^(localhost|127\.0\.0\.1|\[::1\])$/.test(location.hostname);
    return local ? '제어 화면 http://' + location.hostname + ':' + controlPort + ' 에서 중지하세요.'
      : '서버의 ' + controlPort + ' 포트로 SSH 터널을 열어 제어 화면에서 중지하세요.';
  }

  function mb(n) { return n == null ? '제한 없음' : (n / 1048576).toFixed(1) + ' MB'; }
  function time(iso) { return iso ? new Date(iso).toLocaleTimeString('ko-KR', { hour12: false }) : '-'; }
  function text(key, value) {
    if (value && typeof value === 'object' && 'committed' in value) return mb(value.used) + ' / 최대 ' + mb(value.max);
    if (key === 'memoryLimitBytes') return mb(value);
    if (Array.isArray(value)) return value.length ? value.map(function (v) { return text('', v); }).join(', ') : '없음';
    if (value == null) return '-';
    if (typeof value === 'object') return Object.keys(value).map(function (k) { return k + ' ' + text(k, value[k]); }).join(', ');
    return value === '' ? '/' : String(value);
  }
  function cells(row, values) { values.forEach(function (v) { row.insertCell().textContent = v; }); }
  function empty(body, columns, message) {
    var cell = body.insertRow().insertCell(); cell.colSpan = columns; cell.textContent = message;
  }

  function renderInfo(data) {
    $('instance').textContent = data.runtime.instance;
    $('version').textContent = data.build.version || '';
    document.title = data.runtime.instance + ' - javalab';
    if (data.control.port) controlPort = data.control.port;

    var warnings = [];
    // 화면을 열어 둔 채 war를 바꾸면 예전 화면이 새 서버를 부르게 된다. 이중화한 서버의 버전이 다르면 계속 바뀌므로 저절로 새로 고치지는 않는다
    build = build || JSON.stringify(data.build);
    if (build !== JSON.stringify(data.build)) warnings.push('서버에 올린 앱이 바뀌었습니다. 이 화면을 새로 고치세요.');
    if (data.runtime.sharedJvm) warnings.push('다른 앱과 JVM을 함께 쓰도록 설정돼 있어 JVM 전체에 영향을 주는 테스트는 차단됩니다.');
    if (!data.control.available) warnings.push(data.control.problem + '. "장애" 화면의 WAS 스레드 고갈에서 다른 포트를 정할 수 있습니다.');
    show('warning', warnings.join(' '));

    var max = data.guardrails;
    document.querySelectorAll('input[data-max]').forEach(function (input) { input.max = max[input.dataset.max]; });
    $('cpu-hint').textContent = '코어 ' + data.os.processors + '개. 최대 ' + max.cpuThreads + '스레드, ' + max.cpuSeconds + '초까지 실행할 수 있습니다.';
    document.querySelectorAll('input[name=minutes]').forEach(function (input) { input.max = max.jobMinutes; });
    $('burst').count.max = max.callCount; $('burst').concurrency.max = max.callConcurrency;

    var box = $('info'); box.textContent = '';
    Object.keys(SECTIONS).forEach(function (name) {
      var h3 = document.createElement('h3'), table = document.createElement('table');
      h3.textContent = SECTIONS[name]; table.className = 'pairs';
      Object.keys(data[name]).forEach(function (key) {
        var row = table.insertRow(), th = document.createElement('th');
        th.scope = 'row'; th.textContent = key; row.appendChild(th); cells(row, [text(key, data[name][key])]);
      });
      box.appendChild(h3); box.appendChild(table);
    });
  }

  function canStop(yes) {
    $('stop-all').disabled = !yes;
    $('stop-all').title = yes ? '' : '실행 중인 테스트가 없습니다';
  }

  function renderJobs(jobs) {
    var running = jobs.filter(function (j) { return j.state === 'RUNNING'; }).length;
    $('running').textContent = running ? running + '개 실행 중' : '';
    canStop(running > 0);
    // 다시 그리면 키보드 초점이 사라지므로 되돌린다
    var focused = document.activeElement && document.activeElement.dataset.job;
    var body = $('jobs'); body.textContent = '';
    if (!jobs.length) return empty(body, 7, '아직 실행한 테스트가 없습니다.');
    jobs.forEach(function (job) {
      var row = body.insertRow();
      var state = job.state === 'RUNNING' && job.stopRequested ? '중지하는 중' : STATES[job.state];
      cells(row, [state + (job.error ? ': ' + job.error : ''), job.title, text('', job.params), window.Lab.outcome ? window.Lab.outcome(job) : '', time(job.startedAt), time(job.endedAt)]);
      var cell = row.insertCell();
      if (job.state !== 'RUNNING') return;
      var button = document.createElement('button');
      button.type = 'button'; button.textContent = '중지'; button.dataset.job = job.id;
      button.onclick = function () { button.disabled = true; act(call('POST', 'api/jobs/' + job.id + '/stop')); };
      cell.appendChild(button);
      if (focused === job.id) button.focus();
    });
  }

  function renderAudit(entries) {
    var body = $('audit'); body.textContent = '';
    // 잠금은 없어진 기능이라 예전 버전이 남긴 이력도 보여주지 않는다
    entries = entries.filter(function (e) { return e.event !== 'LOCK' && e.event !== 'UNLOCK'; });
    if (!entries.length) return empty(body, 6, '아직 이력이 없습니다.');
    entries.slice(0, 20).forEach(function (e) {
      var detail = typeof e.detail === 'string' && STATES[e.detail] ? STATES[e.detail] : text('', e.detail);
      cells(body.insertRow(), [time(e.time), e.operator || '-', e.ip, EVENTS[e.event] || e.event, e.jobId || e.scenario || '-', detail]);
    });
  }

  function refresh() {
    return Promise.all([call('GET', 'api/system/info'), call('GET', 'api/jobs'), call('GET', 'api/audit')])
      .then(function (r) {
        if (failures) show('error', '');
        failures = 0;
        renderInfo(r[0]); renderJobs(r[1]); renderAudit(r[2]);
        window.Lab.renderServer(r[0]);
        if (window.Lab.onRefresh) return window.Lab.onRefresh(r[1], r[0]);
      }).catch(function (e) {
        failures++;
        // 실행 중인지 알 수 없을 때는 멈출 수 있게 열어 둔다
        if (!e.answered) canStop(true);
        if (e.answered) show('error', e.message);
        else if (failures >= 2) show('error', '서버가 응답하지 않습니다. ' + controlHelp());
      });
  }

  $('operator').oninput = function () { sessionStorage.setItem('operator', $('operator').value.trim()); };
  $('stop-all').onclick = function () {
    canStop(false);
    act(call('POST', 'api/reset')).then(function (result) {
      if (result && result.restartRequired) show('error', '멈추지 못한 테스트가 있습니다. 앱을 재시작해야 합니다: ' + result.remaining.join(', '));
    });
  };

  function route() {
    var view = /^#(status|fault|conn|call|ha)$/.test(location.hash) ? location.hash.slice(1) : 'home';
    ['home', 'status', 'fault', 'conn', 'call', 'ha'].forEach(function (name) { $('view-' + name).hidden = name !== view; });
    document.querySelectorAll('nav a').forEach(function (a) {
      if (a.hash === '#' + view) a.setAttribute('aria-current', 'page'); else a.removeAttribute('aria-current');
    });
    window.Lab.view = view;
  }
  // WAS가 막힌 뒤에는 서버에 물어볼 수 없으므로 안내에 쓸 포트를 미리 바꿔 둔다
  function useControlPort(port) { controlPort = port; }
  window.Lab = { useControlPort: useControlPort, $: $, call: call, act: act, text: text, time: time, mb: mb, cells: cells, empty: empty, show: show, refresh: refresh };
  window.addEventListener('hashchange', function () { route(); window.scrollTo(0, 0); refresh(); });
  route();

  (function loop() { refresh().then(function () { setTimeout(loop, 2000); }); })();
})();
