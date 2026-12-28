(function () {
  'use strict';

  var Lab = window.Lab, $ = Lab.$, call = Lab.call, act = Lab.act;
  var ERRORS = {
    NOT_ALLOWED: '허용되지 않은 주소', DNS_FAILED: '이름을 찾지 못함', CONNECT_REFUSED: '연결 거부',
    CONNECT_TIMEOUT: '연결 시간 초과', UNREACHABLE: '경로 없음', READ_TIMEOUT: '응답 시간 초과',
    TOTAL_TIMEOUT: '전체 시간 초과', RESET: '연결 끊김', INCOMPLETE_RESPONSE: '응답 도중 끊김',
    PROTOCOL_ERROR: '프로토콜 오류', TLS_FAILED: 'TLS 실패', AUTH_FAILED: '인증 실패', DB_NOT_FOUND: 'DB 이름이 틀림 (또는 권한 없음)',
    POOL_TIMEOUT: '커넥션 풀 고갈', UNEXPECTED_STATUS: '예상과 다른 상태 코드', NOT_FOUND: '등록되지 않음', OTHER: '기타 오류'
  };
  var STAGES = { DNS: '이름 찾기', TCP: 'TCP 접속', TLS: 'TLS', HTTP: 'HTTP 응답', LOGIN: '로그인', QUERY: '쿼리',
                 PING: 'PING', LOOKUP: 'JNDI 조회', BORROW: '커넥션 빌리기' };
  var PORTS = { postgres: 5432, mysql: 3306, mariadb: 3306, oracle: 1521, MONGO: 27017, REDIS: 6379, TLS: 443 };
  var channel = sessionStorage.getItem('channel') || 'default', targetsShown = '', receivedShown = '';

  function make(tag, content, className) {
    var element = document.createElement(tag);
    if (content != null) element.textContent = content;
    if (className) element.className = className;
    return element;
  }
  function button(label, action) {
    var element = make('button', label); element.type = 'button';
    element.onclick = function () { action(element); };
    return element;
  }
  function busy(element, promise) {
    element.disabled = true;
    return promise.then(function (data) { element.disabled = false; return data; });
  }
  function submit(form) { return form.querySelector('button[type=submit]'); }
  function error(type) { return ERRORS[type] || type; }
  function ms(value) { return value == null ? '-' : value + 'ms'; }
  function stats(value) {
    return value ? '최소 ' + ms(value.min) + ', 평균 ' + ms(value.avg) + ', p95 ' + ms(value.p95) + ', 최대 ' + ms(value.max) : '성공 없음';
  }
  function open(id) { var box = $(id); box.hidden = false; box.textContent = ''; return box; }
  function pairs(box, rows) {
    var table = make('table', null, 'pairs');
    rows.forEach(function (r) {
      var row = table.insertRow(), th = make('th', r[0]); th.scope = 'row'; row.appendChild(th);
      var cell = row.insertCell(); cell.textContent = r[1]; if (r[2]) cell.className = r[2];
    });
    box.appendChild(table);
  }
  function latest(jobs, scenario) { return jobs.filter(function (j) { return j.scenario === scenario; })[0]; }
  /** 같은 내용이면 다시 그리지 않는다. 버튼의 초점과 스크롤이 사라지지 않게 한다. */
  function changed(before, value) { return before !== JSON.stringify(value); }

  // ---- 연결
  function renderProbe(result) {
    var box = open('probe');
    box.appendChild(make('strong', result.target + ': ' + (result.ok ? '정상' : error(result.errorType)), result.ok ? 'ok' : 'bad'));
    pairs(box, (result.stages || []).map(function (s) {
      return [(STAGES[s.name] || s.name), (s.ok ? '성공' : error(s.errorType)) + ' · ' + ms(s.ms)
        + (s.detail ? ' · ' + s.detail : '') + (s.message ? ' · ' + s.message : '')
        + (s.sqlState ? ' (SQLState ' + s.sqlState + ')' : ''), s.ok ? '' : 'bad'];
    }));
    if (result.repeat) {
      box.appendChild(make('p', result.repeat.done + '회 중 ' + result.repeat.succeeded + '회 성공. ' + stats(result.repeat.ms)));
    }
    if (result.hint) box.appendChild(make('p', result.hint));
  }
  function probe(element, id, count) {
    busy(element, act(call('POST', 'api/conn/targets/' + id + '/test?count=' + count, null, 60000)))
      .then(function (result) { if (result) renderProbe(result); });
  }
  function renderTargets(targets) {
    if (!changed(targetsShown, targets)) return;
    targetsShown = JSON.stringify(targets);
    var body = $('targets'); body.textContent = '';
    targets.forEach(function (t) {
      var row = body.insertRow(), last = t.last;
      Lab.cells(row, [t.id, t.type + (t.vendor ? ' (' + t.vendor + ')' : ''), t.address]);
      var state = row.insertCell();
      state.textContent = !last ? '점검 전' : last.ok ? '정상 · ' + ms(last.ms) : error(last.errorType);
      if (last) state.className = last.ok ? 'ok' : 'bad';
      var actions = row.insertCell(); actions.className = 'actions';
      actions.appendChild(button('점검', function (b) { probe(b, t.id, 1); }));
      actions.appendChild(button('10회', function (b) { probe(b, t.id, 10); }));
      if (t.id !== 'primary') {
        actions.appendChild(button('삭제', function (b) { busy(b, act(call('DELETE', 'api/conn/targets/' + t.id))); }));
      }
    });
    var select = $('rule').targetId, chosen = select.value;
    select.length = 1;
    targets.filter(function (t) { return t.type === 'HTTP'; }).forEach(function (t) { select.add(new Option(t.id, t.id)); });
    select.value = chosen; if (select.selectedIndex < 0) select.value = '';
  }
  function renderMonitor(jobs) {
    var job = latest(jobs, 'conn-monitor');
    if (!job || !job.result) { $('monitor-result').hidden = true; return; }
    var box = open('monitor-result');
    box.appendChild(make('strong', (job.state === 'RUNNING' ? '감시 중' : '감시 끝남') + ' · ' + job.result.rounds + '회 점검 · 지금 실패 '
      + job.result.failing + '개', job.result.failing ? 'bad' : 'ok'));
    if (!job.result.changes.length) box.appendChild(make('p', '아직 끊긴 대상이 없습니다.'));
    pairs(box, job.result.changes.slice().reverse().map(function (c) {
      return [Lab.time(c.time), c.target + ' · ' + (c.ok ? '복구됨' : error(c.errorType)), c.ok ? 'ok' : 'bad'];
    }));
  }

  $('test-all').onclick = function (event) {
    $('test-all-state').textContent = '점검하는 중입니다.';
    busy(event.target, act(call('POST', 'api/conn/test-all', null, 60000))).then(function (all) {
      $('test-all-state').textContent = all ? all.length + '개 중 ' + all.filter(function (r) { return r.ok; }).length + '개 정상' : '';
    });
  };
  $('monitor').onsubmit = function (event) {
    event.preventDefault();
    act(call('POST', 'api/conn/monitor?' + new URLSearchParams(new FormData(event.target))));
  };
  function targetFields() {
    var form = $('target'), type = form.type.value;
    form.querySelectorAll('[data-for]').forEach(function (label) {
      var used = label.dataset.for.split(' ').indexOf(type) >= 0, input = label.querySelector('input,select');
      label.hidden = !used; input.disabled = !used;
      input.required = used && ['url', 'host', 'port', 'database'].indexOf(input.name) >= 0;
    });
    form.port.value = PORTS[type === 'JDBC' ? form.vendor.value : type] || '';
    $('database-label').textContent = type === 'JDBC' && form.vendor.value === 'oracle' ? '서비스 이름' : 'DB 이름';
  }
  // form.type은 select를 가리킨다
  $('target').type.onchange = $('target').vendor.onchange = targetFields;
  $('target').onsubmit = function (event) {
    event.preventDefault();
    var form = event.target, target = {};
    new FormData(form).forEach(function (value, key) { if (value !== '') target[key] = key === 'port' ? Number(value) : value; });
    busy(submit(form), act(call('POST', 'api/conn/targets', target, 15000))).then(function (added) {
      if (!added) return;
      form.id.value = ''; form.password.value = '';
    });
  };
  targetFields();

  // ---- 호출
  function request() {
    var form = $('send'), headers = {};
    form.headers.value.split('\n').forEach(function (line) {
      var at = line.indexOf(':');
      if (at > 0) headers[line.slice(0, at).trim()] = line.slice(at + 1).trim();
    });
    return { method: form.method.value, url: form.url.value.trim(), headers: headers, body: form.body.value || null,
             connectTimeoutMs: Number(form.connectTimeoutMs.value), readTimeoutMs: Number(form.readTimeoutMs.value),
             retry: Number(form.retry.value), keepAlive: form.keepAlive.checked, followRedirects: form.followRedirects.checked };
  }
  function outcome(result) {
    return (result.status || '') + (result.status && result.errorType ? ' · ' : '') + (result.errorType ? error(result.errorType) : '');
  }
  function renderSent(result) {
    var box = open('sent');
    box.appendChild(make('strong', outcome(result), result.ok && result.status < 400 ? 'ok' : 'bad'));
    var rows = [['걸린 시간', ms(result.totalMs) + ' (첫 응답 ' + (result.status ? ms(result.firstByteMs) : '없음') + ')'], ['요청 ID', result.requestId]];
    if (result.attempts.length > 1) rows.push(['시도', result.attempts.map(function (a) { return outcome(a) + ' ' + ms(a.ms); }).join(' → ')]);
    if (result.redirects) rows.push(['리다이렉트', result.redirects + '번']);
    if (result.message) rows.push(['오류', result.message]);
    pairs(box, rows);
    if (result.hint) box.appendChild(make('p', result.hint));
    if (result.body) box.appendChild(make('pre', result.body + (result.bodyTruncated ? '\n(일부만 표시)' : '')));
    var names = Object.keys(result.headers);
    if (names.length) {
      var more = make('details'); more.appendChild(make('summary', '응답 헤더 ' + names.length + '개'));
      pairs(more, names.map(function (name) { return [name, result.headers[name]]; }));
      box.appendChild(more);
    }
  }
  function renderBurst(jobs) {
    var job = latest(jobs, 'call-burst');
    if (!job || !job.result) { $('burst-result').hidden = true; return; }
    var r = job.result, box = open('burst-result');
    box.appendChild(make('strong', (job.state === 'RUNNING' ? '호출하는 중' : '호출 끝남') + ' · ' + r.done + ' / ' + r.requested));
    pairs(box, [
      ['결과', Object.keys(r.outcomes).map(function (k) { return error(k) + ' ' + r.outcomes[k] + '회'; }).join(', ') || '-'],
      ['응답 시간', stats(r.ms)],
      ['커넥션 풀', '사용 ' + r.pool.active + ', 유휴 ' + r.pool.idle + ', 대기 ' + r.pool.pending + ', 최대 ' + r.pool.max]]);
  }
  function renderFault(jobs) {
    var job = latest(jobs, 'fault-server'), box = $('fault-result');
    var key = job && job.state === 'RUNNING' ? job.id + (job.result ? job.result.accepted : 0) : '';
    if (box.dataset.key === key) return;
    box.dataset.key = key; box.textContent = ''; box.hidden = !key;
    if (!key) return;
    var url = 'http://127.0.0.1:' + job.params.port + '/';
    box.appendChild(make('strong', url));
    box.appendChild(make('p', job.params.mode + ' · 접속 ' + (job.result ? job.result.accepted : 0) + '회. 이 앱이 실행 중인 서버에서만 접속할 수 있습니다.'));
    var row = make('div', null, 'row');
    row.appendChild(button('위 URL에 넣기', function () { $('send').url.value = url; $('send').url.focus(); }));
    row.appendChild(button('중지', function (b) { busy(b, act(call('POST', 'api/jobs/' + job.id + '/stop'))); }));
    box.appendChild(row);
  }
  function renderHistory(history) {
    var body = $('history'); body.textContent = '';
    if (!history.length) return Lab.empty(body, 5, '아직 보낸 호출이 없습니다.');
    history.slice(0, 20).forEach(function (h) {
      Lab.cells(body.insertRow(), [Lab.time(h.time), h.method + ' ' + h.url, outcome(h), ms(h.totalMs), h.attempts.length]);
    });
  }

  // 이 앱에 있는 주소만 쓴다. 어느 환경에서나 허용 목록 없이 부를 수 있다
  var self, EXAMPLES = [
    { name: '조회 (GET)', method: 'GET', path: '/api/web/echo?id=1', hint: '보낸 내용을 그대로 돌려줍니다. 응답에서 query가 id=1인지 보세요.' },
    { name: '등록 (POST)', method: 'POST', path: '/api/web/echo', body: '{"name": "test"}', hint: '응답의 body에 보낸 본문이 그대로 나옵니다.' },
    { name: '수정 (PUT)', method: 'PUT', path: '/api/web/echo', body: '{"id": 1, "name": "changed"}', hint: '응답의 method가 PUT인지 보세요.' },
    { name: '삭제 (DELETE)', method: 'DELETE', path: '/api/web/echo?id=1', hint: '보낸 내용만 돌려주고 실제로 지우는 것은 없습니다.' },
    { name: '서버 정보', method: 'GET', path: '/api/system/info', hint: '이 서버의 IP, CPU, 메모리, Java 버전이 나옵니다.' },
    { name: '오류 응답 (503)', method: 'GET', path: '/api/web/status/503', hint: '503이 나오면 정상입니다. 재시도를 2로 바꾸면 세 번 시도합니다.' },
    { name: '느린 응답 (2초)', method: 'GET', path: '/api/web/delay?seconds=2', hint: '걸린 시간이 2초쯤 나옵니다.' },
    { name: '타임아웃', method: 'GET', path: '/api/web/delay?seconds=5', readTimeoutMs: 2000, hint: '5초 걸리는 응답을 2초만 기다립니다. "응답 시간 초과"가 나오면 정상입니다.' },
    { name: '헤더 없이 호출 (403)', method: 'POST', path: '/api/web/echo', headers: '', hint: '이 앱은 값을 바꾸는 요청에 X-Chaos-Client 헤더를 요구합니다. 403이 나오면 정상입니다.' }
  ];
  EXAMPLES.forEach(function (example, index) { $('example').add(new Option(example.name, index)); });
  $('example').onchange = function (event) {
    var example = EXAMPLES[event.target.value], form = $('send');
    Lab.show('example-hint', example ? example.hint : '');
    if (!example) return;
    form.method.value = example.method;
    // 호출은 서버가 보내므로 브라우저의 주소가 아니라 서버에서 본 주소를 쓴다
    form.url.value = self + example.path;
    form.headers.value = example.headers != null ? example.headers : example.method === 'GET' ? ''
      : 'X-Chaos-Client: test' + (example.body ? '\nContent-Type: application/json' : '');
    form.body.value = example.body || '';
    form.readTimeoutMs.value = example.readTimeoutMs || 5000;
    form.retry.value = 0;
  };
  $('send').onsubmit = function (event) {
    event.preventDefault();
    busy(submit(event.target), act(call('POST', 'api/call/send', request(), 75000))).then(function (r) { if (r) renderSent(r); });
  };
  $('burst').onsubmit = function (event) {
    event.preventDefault();
    if (!$('send').reportValidity()) return;
    act(call('POST', 'api/call/burst', { request: request(), count: Number(event.target.count.value), concurrency: Number(event.target.concurrency.value) }));
  };
  $('fault').onsubmit = function (event) {
    event.preventDefault();
    act(call('POST', 'api/call/fault-server?' + new URLSearchParams(new FormData(event.target))));
  };

  // ---- 받기
  function addStep(step) {
    var row = make('div', null, 'row step');
    function field(label, name, type, value) {
      var box = make('label', label + ' '), input = make(type === 'text' ? 'textarea' : 'input');
      input.name = name; if (type !== 'text') { input.type = type; input.min = name === 'delayMs' ? 0 : name === 'status' ? 200 : 1; input.required = true; }
      if (type === 'text') input.rows = 1;
      input.value = value == null ? '' : value; box.appendChild(input); row.appendChild(box);
    }
    field('상태 코드', 'status', 'number', step.status); field('횟수', 'times', 'number', step.times);
    field('지연(ms)', 'delayMs', 'number', step.delayMs); field('본문', 'body', 'text', step.body);
    row.dataset.contentType = step.contentType || 'application/json';
    row.appendChild(button('빼기', function () { row.remove(); }));
    $('steps').appendChild(row);
  }
  function preset(status, times, delayMs, body) { return { status: status, times: times, delayMs: delayMs, body: body, contentType: 'application/json' }; }
  var PRESETS = [
    { name: '항상 200', sequence: [] },
    { name: '503을 두 번 준 뒤 200 (재시도 확인)', sequence: [preset(503, 2, 0, null), preset(200, 1, 0, '{"ok":true}')] },
    { name: '항상 500', sequence: [preset(500, 1, 0, null)] },
    { name: '3초 늦게 200 (타임아웃 확인)', sequence: [preset(200, 1, 3000, '{"ok":true}')] }
  ];
  PRESETS.forEach(function (item, index) { $('preset').add(new Option(item.name, index)); });
  $('preset').add(new Option('직접 정하기', 'custom'));

  function hookUrl(base) { return new URL('hook/' + channel, base || location.href.split('#')[0]).href; }
  function hookState(message, bad) {
    Lab.show('hook-state', message);
    $('hook-state').className = 'outcome ' + (bad ? 'bad' : 'ok');
  }
  function showRule(rule) {
    var sequence = (rule && rule.sequence) || [], callback = rule && rule.callback;
    function key(list) { return JSON.stringify(list.map(function (s) { return [s.status, s.times, s.delayMs, s.body || null]; })); }
    var found = callback ? -1 : PRESETS.findIndex(function (p) { return key(p.sequence) === key(sequence); });
    $('preset').value = found < 0 ? 'custom' : found; $('rule').hidden = found >= 0;
    $('steps').textContent = ''; sequence.forEach(addStep);
    $('rule').targetId.value = callback ? callback.targetId : '';
    if (callback) $('rule').afterMs.value = callback.afterMs;
  }
  function loadRule() {
    return call('GET', 'api/hook').then(function (list) {
      var found = list.filter(function (c) { return c.channel === channel; })[0];
      showRule(found && found.rule);
    }).catch(function () { /* 새로 고침이 오류를 보여준다 */ });
  }
  function saveRule(rule) {
    return act(call('PUT', 'api/hook/' + channel + '/rule', rule)).then(function (saved) {
      if (saved) hookState('적용했습니다. 다음 호출부터 이렇게 응답합니다.');
      return saved;
    });
  }
  function openChannel(name) {
    channel = name; receivedShown = ''; sessionStorage.setItem('channel', name);
    $('channel').channel.value = name; $('received-detail').hidden = true; hookState('');
    $('hook-url').textContent = hookUrl();
    return loadRule();
  }
  function renderReceived(requests) {
    if (!changed(receivedShown, requests)) return;
    receivedShown = JSON.stringify(requests);
    var body = $('received'); body.textContent = '';
    if (!requests.length) return Lab.empty(body, 6, '아직 받은 요청이 없습니다. 위의 "시험 호출 보내기"를 눌러 보세요.');
    requests.slice(0, 30).forEach(function (r) {
      var row = body.insertRow();
      Lab.cells(row, [Lab.time(r.time), r.ip, r.method + ' ' + r.path + (r.query ? '?' + r.query : ''), r.replied, r.bytes + 'B']);
      row.insertCell().appendChild(button('보기', function () { renderDetail(r); }));
    });
  }
  function renderDetail(r) {
    var box = open('received-detail');
    box.appendChild(make('strong', r.method + ' ' + r.path));
    pairs(box, Object.keys(r.headers).map(function (name) { return [name, r.headers[name]]; }));
    if (r.body) box.appendChild(make('pre', r.body + (r.bodyTruncated ? '\n(일부만 표시)' : '')));
    var options = Array.from($('rule').targetId.options).slice(1), row = make('div', null, 'row');
    if (!options.length) { box.appendChild(make('p', '연결 화면에 HTTP 대상을 추가하면 이 요청을 다시 보낼 수 있습니다.')); return; }
    var label = make('label', '다시 보낼 곳 '), select = make('select');
    options.forEach(function (o) { select.add(new Option(o.text, o.value)); });
    label.appendChild(select); row.appendChild(label);
    row.appendChild(button('다시 보내기', function (b) {
      busy(b, act(call('POST', 'api/hook/' + channel + '/replay/' + r.id + '?targetId=' + encodeURIComponent(select.value), null, 75000)))
        .then(function (result) { if (result) { state.textContent = outcome(result) + ' · ' + ms(result.totalMs); } });
    }));
    var state = make('span', '', 'hint'); state.setAttribute('role', 'status'); row.appendChild(state);
    box.appendChild(row);
  }

  $('channel').onsubmit = function (event) { event.preventDefault(); openChannel(event.target.channel.value).then(Lab.refresh); };
  $('channel-remove').onclick = function () {
    // 아직 부른 적 없는 이름이면 지울 것이 없다
    call('GET', 'api/hook').then(function (list) {
      return list.some(function (c) { return c.channel === channel; }) ? act(call('DELETE', 'api/hook/' + channel)) : null;
    }).catch(function () { /* 새로 고침이 오류를 보여준다 */ }).then(function () { return openChannel(channel); }).then(Lab.refresh);
  };
  $('preset').onchange = function (event) {
    var chosen = PRESETS[event.target.value];
    if (chosen) { saveRule({ sequence: chosen.sequence }).then(loadRule); return; }
    $('rule').hidden = false;
    if (!$('steps').children.length) addStep({ status: 200, times: 1, delayMs: 0, body: '' });
  };
  $('hook-copy').onclick = function () {
    // https가 아니면 클립보드 API를 쓸 수 없어 선택해서 복사한다
    var range = document.createRange(), selection = window.getSelection();
    range.selectNodeContents($('hook-url')); selection.removeAllRanges(); selection.addRange(range);
    var copied = document.execCommand('copy');
    hookState(copied ? '주소를 복사했습니다.' : '복사하지 못했습니다. 선택된 주소를 직접 복사하세요.', !copied);
  };
  $('hook-try').onclick = function (event) {
    var started = performance.now(), abort = new AbortController(), timer = setTimeout(function () { abort.abort(); }, 65000);
    hookState('보내는 중입니다.');
    busy(event.target, fetch(hookUrl(), { method: 'POST', headers: { 'Content-Type': 'application/json' }, signal: abort.signal,
      body: JSON.stringify({ message: 'javalab 시험 호출' }) }).then(function (response) {
        hookState('시험 호출을 보냈고 ' + response.status + ' 응답을 ' + Math.round(performance.now() - started) + 'ms 만에 받았습니다. 받은 내용은 아래 목록에 있습니다.');
      }, function () { hookState('시험 호출에 응답이 없습니다.', true); })).then(function () { clearTimeout(timer); Lab.refresh(); });
  };
  $('step-add').onclick = function () { addStep({ status: 200, times: 1, delayMs: 0, body: '' }); };
  $('rule').onsubmit = function (event) {
    event.preventDefault();
    var form = event.target, rule = { sequence: [] };
    document.querySelectorAll('.step').forEach(function (row) {
      function value(name) { return row.querySelector('[name=' + name + ']').value; }
      rule.sequence.push({ status: Number(value('status')), times: Number(value('times')), delayMs: Number(value('delayMs')),
                           body: value('body') || null, contentType: row.dataset.contentType });
    });
    if (form.targetId.value) rule.callback = { targetId: form.targetId.value, afterMs: Number(form.afterMs.value) };
    busy(submit(form), saveRule(rule));
  };

  // ---- 새로 고침. 보고 있는 화면의 내용만 가져온다
  Lab.onRefresh = function (jobs, info) {
    self = 'http://localhost:' + info.usage.port + info.runtime.contextPath;
    $('example').disabled = false;
    // 내 PC에서 터널로 접속하면 localhost로 보이므로 다른 서버가 부를 주소를 따로 알려준다
    var remote = info.runtime.deployment === 'EXTERNAL_WAS' && info.usage.addresses[0]
      ? hookUrl('http://' + info.usage.addresses[0] + ':' + info.usage.port + info.runtime.contextPath + '/') : '';
    Lab.show('hook-remote', remote && remote !== hookUrl() ? '다른 서버에서 부를 때: ' + remote : '');
    if (Lab.view === 'conn') {
      renderMonitor(jobs);
      return call('GET', 'api/conn/targets').then(renderTargets);
    }
    if (Lab.view === 'call') {
      renderBurst(jobs); renderFault(jobs);
      return Promise.all([call('GET', 'api/call/history'), call('GET', 'api/hook'), call('GET', 'api/conn/targets')]).then(function (r) {
        renderHistory(r[0]); renderTargets(r[2]);
        $('channels').textContent = '';
        r[1].forEach(function (c) { $('channels').appendChild(new Option(c.channel)); });
        if (!r[1].some(function (c) { return c.channel === channel; })) return renderReceived([]);
        return call('GET', 'api/hook/' + channel + '/requests').then(renderReceived);
      });
    }
  };
  openChannel(channel);
  Lab.refresh();
})();
