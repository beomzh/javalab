(function () {
  'use strict';

  var Lab = window.Lab, $ = Lab.$, call = Lab.call, act = Lab.act;
  var OUTCOMES = {
    GROWING: '늘리는 중', LIMIT_REACHED: '정한 만큼 도달', OUT_OF_MEMORY: 'OutOfMemoryError 발생',
    STACK_OVERFLOW: 'StackOverflowError 발생', DEPTH_REACHED: '정한 깊이까지 도달', RESERVE_REACHED: '남겨 둘 공간에 도달',
    DISK_FULL: '디스크 쓰기 실패', WRITING: '쓰는 중', DONE: '모두 씀', STOPPED: '중간에 멈춤'
  };
  var VALUES = {
    allocatedMb: function (v) { return v + 'MB 할당'; }, classes: function (v) { return '클래스 ' + v + '개'; },
    depth: function (v) { return '깊이 ' + v; }, threads: function (v) { return '스레드 ' + v + '개'; },
    occupied: function (v) { return 'WAS 스레드 ' + v + '개 차지'; }, sent: function (v) { return '요청 ' + v + '개 보냄'; },
    writtenMb: function (v) { return v + 'MB 씀'; }, freeMb: function (v) { return '남은 공간 ' + v + 'MB'; },
    lines: function (v) { return v + '줄'; }
  };
  // 위험도가 높은 테스트는 실행하기 전에 예상 영향과 복구 방법을 보여준다
  var EFFECTS = {
    heap: '힙이 가득 차는 동안 GC가 잦아지고 다른 요청도 실패할 수 있습니다. OutOfMemoryError가 나면 메모리를 바로 놓지만, 그 뒤에는 앱을 재시작하는 것이 안전합니다.',
    direct: '네트워크처럼 Direct 메모리를 쓰는 기능이 실패할 수 있습니다. 중지하면 GC 뒤에 풀립니다.',
    metaspace: '새 클래스를 읽는 기능이 실패할 수 있습니다. 끝난 뒤에는 앱을 재시작하는 것이 안전합니다.',
    'thread-starve': '이 WAS의 모든 요청이 멈추고 이 화면도 응답하지 않습니다. 정한 시간이 지나면 풀리고, 더 일찍 멈추려면 제어 화면을 쓰세요. 제어 화면 포트: ',
    'thread-create': '스레드를 더 만들 수 없게 될 수 있습니다. 중지하면 모두 정리됩니다.',
    deadlock: '전용 스레드 두 개가 멈춥니다. 앱의 다른 기능에는 영향이 없고 중지하면 풀립니다.',
    'deadlock-synchronized': '전용 스레드 두 개가 영원히 멈춥니다. 중지할 수 없고 앱을 재시작해야 풀립니다.',
    'disk-fill': '디스크 공간을 차지합니다. 같은 디스크를 쓰는 다른 프로그램도 영향을 받습니다. 중지하면 파일을 지웁니다.'
  };
  var WEB = {
    delay: { path: function (v) { return 'api/web/delay?seconds=' + v; }, max: 'delaySeconds', min: 0 },
    status: { path: function (v) { return 'api/web/status/' + v; }, min: 200, limit: 599 },
    payload: { path: function (v) { return 'api/web/payload?sizeMb=' + v; }, max: 'payloadMb', min: 1 },
    download: { path: function (v) { return 'api/web/download?sizeMb=' + v; }, max: 'payloadMb', min: 1 }
  };
  var forms = Array.prototype.slice.call(document.querySelectorAll('form[data-scenario]'));
  var checks = {}, notes = {}, guardrails = {}, dumpText = '', portEdited = false;

  Lab.outcome = function (job) {
    var result = job.result;
    if (!result || typeof result !== 'object') return '';
    var parts = OUTCOMES[result.outcome] ? [OUTCOMES[result.outcome]] : [];
    Object.keys(VALUES).forEach(function (key) { if (result[key] != null) parts.push(VALUES[key](result[key])); });
    return parts.join(' · ');
  };

  function scenario(form) {
    return form.id === 'deadlock' && form.type.value === 'SYNCHRONIZED' ? 'deadlock-synchronized' : form.dataset.scenario;
  }
  // 폼 바로 뒤에 막힌 이유와 결과를 보여주는 문단이 차례로 있다
  function reason(form) { return form.nextElementSibling; }
  function outcome(form) { return form.nextElementSibling.nextElementSibling; }
  function say(element, message, bad) {
    element.hidden = !message;
    if (element.textContent !== message) element.textContent = message;
    element.classList.toggle('bad', !!bad);
  }

  function render(jobs) {
    forms.forEach(function (form) {
      var id = scenario(form), check = checks[id] || {};
      var job = jobs.filter(function (j) { return j.scenario === id; })[0];
      var running = !!job && job.state === 'RUNNING';
      var submit = form.querySelector('button[type=submit]');
      form.dataset.job = running ? job.id : '';
      if (form.id !== 'gc') submit.textContent = running ? '중지' : '시작';
      // 멈출 때는 입력값이 비어 있어도 상관없다
      submit.formNoValidate = running;
      submit.disabled = running ? job.stopRequested : check.status === 'BLOCKED';
      say(reason(form), check.reason ? (check.status === 'BLOCKED' ? '실행할 수 없음: ' : '주의: ') + check.reason : notes[form.id] || '');
      if (form.id !== 'gc') {
        var detail = job ? Lab.outcome(job) : '';
        say(outcome(form), !job ? '' : (running ? (job.stopRequested ? '중지하는 중' : '실행 중') : Lab.time(job.endedAt) + ' 끝남')
          + (detail ? ' · ' + detail : '') + (job.error ? ' · ' + job.error : ''), job && job.error);
      }
    });
    $('heap-clear').disabled = !!checks.gc && checks.gc.status === 'BLOCKED';
  }

  function ask(title, message) {
    var dialog = $('confirm');
    $('confirm-title').textContent = title; $('confirm-text').textContent = message;
    dialog.returnValue = 'no';
    dialog.showModal();
    return new Promise(function (resolve) {
      dialog.onclose = function () { resolve(dialog.returnValue === 'yes'); };
    });
  }
  function collected(result) {
    return '힙 ' + result.beforeMb + 'MB → ' + result.afterMb + 'MB, GC ' + result.collections + '회';
  }
  // 화면을 새로 고쳐도 다음 테스트를 시작할 때까지 남긴다
  function note(id, message) { notes[id] = message; say(reason($(id)), message); }

  forms.forEach(function (form) {
    form.onsubmit = function (event) {
      event.preventDefault();
      if (form.dataset.job) { act(call('POST', 'api/jobs/' + form.dataset.job + '/stop', null, 15000)); return; }
      var id = scenario(form), query = new URLSearchParams(new FormData(form));
      var title = checks[id] ? checks[id].title : '';
      var effect = EFFECTS[id] + (id === 'thread-starve' ? form.controlPort.value : '');
      (EFFECTS[id] ? ask(title + ' 테스트를 실행할까요?', effect) : Promise.resolve(true)).then(function (yes) {
        if (!yes) return;
        notes[form.id] = '';
        if (form.controlPort) { Lab.useControlPort(form.controlPort.value); }
        act(call('POST', form.dataset.path + '?' + query, null, 15000)).then(function (result) {
          if (form.id === 'gc' && result) say(outcome(form), collected(result));
          if (form.id === 'starve' && result) portEdited = false;
        });
      });
    };
  });
  $('starve').controlPort.oninput = function () { portEdited = true; };
  $('deadlock').type.onchange = Lab.refresh;
  $('heap-clear').onclick = function () { act(call('POST', 'api/jvm/heap/clear', null, 15000)).then(function (result) { if (result) note('heap', collected(result)); }); };
  $('disk-clean').onclick = function () {
    act(call('DELETE', 'api/io/disk/files', null, 15000)).then(function (result) {
      if (result) note('disk', result.deleted ? '파일 ' + result.deleted + '개를 지웠습니다.' : '지울 파일이 없습니다.');
    });
  };

  $('dump').onclick = function () {
    act(call('GET', 'api/thread/dump', null, 15000)).then(function (dump) {
      if (!dump) return;
      dumpText = dump.text;
      var box = $('dump-result'), title = document.createElement('strong'), states = document.createElement('p'), pre = document.createElement('pre');
      box.hidden = false; box.textContent = '';
      title.textContent = dump.deadlocked.length ? '데드락 발견: ' + dump.deadlocked.join(', ') : '데드락 없음';
      title.className = dump.deadlocked.length ? 'bad' : 'ok';
      states.textContent = '스레드 ' + dump.count + '개 · ' + Lab.text('', dump.states);
      pre.textContent = dump.text; pre.tabIndex = 0;
      box.appendChild(title); box.appendChild(states); box.appendChild(pre);
      $('dump-save').hidden = false;
    });
  };
  $('dump-save').onclick = function () {
    var link = document.createElement('a');
    link.href = URL.createObjectURL(new Blob([dumpText], { type: 'text/plain' }));
    link.download = 'thread-dump.txt';
    link.click();
    URL.revokeObjectURL(link.href);
  };

  function webFields(reset) {
    var form = $('web'), kind = WEB[form.kind.value];
    form.value.min = kind.min; form.value.max = kind.limit || guardrails[kind.max] || '';
    if (reset === true) form.value.value = form.kind.value === 'status' ? 503 : form.kind.value === 'delay' ? 5 : 10;
    $('web-url').textContent = new URL(kind.path(form.value.value), location.href).href;
  }
  $('web').kind.onchange = function () { webFields(true); };
  $('web').value.oninput = webFields;
  $('web').onsubmit = function (event) {
    event.preventDefault();
    var form = event.target, button = form.querySelector('button'), started = performance.now();
    button.disabled = true;
    say($('web-result'), '응답을 기다리는 중입니다.');
    fetch(WEB[form.kind.value].path(form.value.value), { cache: 'no-store' }).then(function (response) {
      // 큰 응답을 화면 메모리에 쌓지 않고 크기만 센다
      var size = 0, reader = response.body ? response.body.getReader() : null;
      function next() {
        return reader ? reader.read().then(function (part) { if (part.done) return; size += part.value.length; return next(); }) : null;
      }
      return Promise.resolve(next()).then(function () {
        say($('web-result'), '상태 코드 ' + response.status + ' · ' + Math.round(performance.now() - started) + 'ms · ' + size.toLocaleString() + '바이트');
      });
    }).catch(function (e) { say($('web-result'), '실패: ' + e.message, true); }).then(function () { button.disabled = false; });
  };

  var before = Lab.onRefresh;
  Lab.onRefresh = function (jobs, info) {
    guardrails = info.guardrails;
    if (!portEdited) $('starve').controlPort.value = info.control.port || '';
    if (Lab.view !== 'fault') return before ? before(jobs, info) : null;
    webFields();
    return call('GET', 'api/system/preflight').then(function (list) {
      checks = {};
      list.forEach(function (item) { checks[item.id] = item; });
      render(jobs);
    });
  };
  webFields();
  Lab.refresh();
})();
