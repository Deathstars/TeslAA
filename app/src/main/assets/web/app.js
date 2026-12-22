(function () {
  'use strict';
  var home = document.getElementById('home');
  var projection = document.getElementById('projection');
  var form = document.getElementById('pairing');
  var entry = document.getElementById('code-entry');
  var code = document.getElementById('pairing-code');
  var button = document.getElementById('android-auto');
  var status = document.getElementById('connection-status');
  var sources = document.getElementById('sources');
  var testTouch = document.getElementById('test-touch');
  var phase = 'ready', generation = 0, retries = 0, retryTimer, drive;

  function showProjection(active) {
    home.classList.toggle('active', !active);
    projection.classList.toggle('active', active);
    document.body.classList.toggle('projecting', active);
    if (active) window.TeslinkProjection.start();
    else {
      window.TeslinkProjection.stop();
      if (document.fullscreenElement) document.exitFullscreen().catch(function () {});
    }
    window.scrollTo(0, 0);
  }

  function post(path, pin) {
    var controller = new AbortController();
    var timeout = setTimeout(function () { controller.abort(); }, 8000);
    var options = {
      method: 'POST', credentials: 'same-origin', signal: controller.signal, cache: 'no-store', redirect: 'error'
    };
    // The browser manages both HttpOnly cookies. Send a PIN only on a manual pairing submission.
    if (pin) options.headers = {'X-Pairing-Code': pin};
    return fetch('/api/' + path, options).finally(function () { clearTimeout(timeout); });
  }

  function waitForUser(message, action) {
    if (phase === 'live') showProjection(false);
    phase = 'manual';
    status.textContent = message;
    sources.hidden = action !== 'resume';
    code.disabled = entry.hidden = action !== 'pair';
    button.textContent = action === 'pair' ? 'Pair and open' : action === 'resume' ? 'Open Android Auto' : 'Retry';
    button.hidden = false;
  }

  async function open(pin) {
    if (document.hidden || phase !== 'ready') return;
    var version = generation;
    phase = 'opening';
    button.hidden = sources.hidden = entry.hidden = code.disabled = true;
    status.textContent = 'Opening Android Auto…';
    try {
      var response = await post('projection/open', pin);
      if (version !== generation) return;
      if (response.ok) {
        drive = response.headers.get('X-Ram-Drive');
        phase = 'live';
        showProjection(true);
        return;
      }
      if (response.status === 412) {
        phase = 'test';
        status.textContent = 'Browser test only. Tap Test touch to check the connection.';
        testTouch.hidden = false;
        return;
      }
      // The phone may be starting the head unit server. Bound retries to about 30 seconds.
      if (response.status === 503 && retries < 17) {
        status.textContent = 'Waiting for Android Auto on the phone…';
        phase = 'waiting';
        retryTimer = setTimeout(function () {
          phase = 'ready';
          open();
        }, Math.min(2000, 500 * ++retries));
        return;
      }
      var detail = await response.text();
      if (version !== generation) return;
      if (response.status === 401) {
        waitForUser(detail || 'Pair this browser with your phone while parked.', 'pair');
      } else {
        waitForUser(detail || 'Check TeslAA on your phone and retry.');
      }
    } catch (_) {
      if (version === generation) waitForUser('Check the phone hotspot and start TeslAA, then retry.');
    }
  }

  testTouch.addEventListener('click', async function () {
    if (phase !== 'test' || testTouch.disabled) return;
    testTouch.disabled = true;
    status.textContent = 'Checking touch…';
    try {
      var response = await post('test-touch');
      if (!response.ok || (await response.text()) !== 'Touch reached the phone.') throw Error('Test failed');
      status.textContent = 'Touch reached the phone.';
    } catch (_) {
      status.textContent = 'Touch test failed. Check the hotspot and retry.';
    } finally {
      testTouch.disabled = false;
    }
  });

  form.addEventListener('submit', function (event) {
    event.preventDefault();
    if (phase !== 'manual' || document.hidden) return;
    var pin = code.disabled ? '' : code.value;
    code.value = '';
    if (!code.disabled && !/^[0-9]{6}$/.test(pin)) {
      status.textContent = 'Enter all six digits from the phone.';
      return;
    }
    retries = 0;
    phase = 'ready';
    open(pin);
  });

  // A manual Home or a phone disconnect stays on this screen until the user chooses to reconnect.
  projection.querySelector('.back').addEventListener('click', function () {
    waitForUser('Projection paused on this screen.', 'resume');
  });
  window.addEventListener('viewerended', function (event) {
    if (phase !== 'live') return;
    // A parked car may leave this tab open across phone restarts. Only a different
    // drive may try a fresh open, always subject to the normal server checks.
    if (drive && event.detail && drive !== event.detail) {
      showProjection(false);
      retries = 0;
      phase = 'ready';
      open();
      return;
    }
    waitForUser('Session ended. Check the phone and allow cookies for this address.');
  });
  window.addEventListener('pagehide', function () {
    generation++;
    code.value = '';
    clearTimeout(retryTimer);
    if (phase === 'live') showProjection(false);
    if (phase !== 'manual' && phase !== 'test') {
      phase = 'ready';
      retries = 0;
    }
  });
  function openWhenVisible() { open(); }
  window.addEventListener('pageshow', openWhenVisible);
  document.addEventListener('visibilitychange', openWhenVisible);
  openWhenVisible();
}());
