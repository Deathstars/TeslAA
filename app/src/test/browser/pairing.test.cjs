// Run with node --test app/src/test/browser/pairing.test.cjs. No package installation required.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');
const web = path.resolve(__dirname, '../../main/assets/web');
const launcher = fs.readFileSync(path.join(web, 'app.js'), 'utf8');
const settled = () => new Promise(resolve => setImmediate(resolve));

function setup({hidden = false, replies = []} = {}) {
  const calls = [], timers = new Map();
  let starts = 0;
  function element() {
    const events = {};
    const classes = new Set();
    return {
      hidden: true, value: '',
      classList: {
        contains: name => classes.has(name),
        toggle: (name, active) => active ? classes.add(name) : classes.delete(name)
      },
      addEventListener: (name, fn) => { events[name] = fn; },
      fire: (name, detail) => events[name]({ detail, preventDefault() {} })
    };
  }
  const ids = new Map();
  const byId = id => {
    if (!ids.has(id)) ids.set(id, element());
    return ids.get(id);
  };
  byId('projection').querySelector = byId;
  const window = Object.assign(element(), {
    scrollTo() {},
    TeslinkProjection: { start() { starts++; }, stop() {} }
  });
  const document = Object.assign(element(), {body: element(), hidden, getElementById: byId});
  const fetch = async (url, options) => {
    calls.push([url, options]);
    if (url === '/api/test-touch') return { ok: true, text: async () => 'Touch reached the phone.' };
    if (url !== '/api/projection/open') throw Error('Unexpected request');
    const [status, message = '', drive = null] = replies.shift() || [200];
    const headers = {get: name => name === 'X-Ram-Drive' ? drive : null};
    return {ok: status === 200, status, headers, text: async () => message};
  };
  vm.runInNewContext(launcher, {
    document, window, fetch, AbortController,
    setTimeout(callback, delay) { timers.set(callback, delay); return callback; },
    clearTimeout(callback) { timers.delete(callback); }
  });
  return {
    byId, calls, window, document, timers, starts: () => starts,
    submit(pin = '') { byId('pairing-code').value = pin; byId('pairing').fire('submit'); },
    async tick() {
      const [callback] = timers.keys();
      timers.delete(callback);
      callback();
      await settled();
    }
  };
}

test('a remembered browser opens once automatically with cookies and no PIN', async () => {
  const app = setup();
  app.window.fire('pageshow');
  await settled();
  assert.equal(app.calls.length, 1);
  const [url, options] = app.calls[0];
  assert.equal(url, '/api/projection/open');
  assert.equal(options.method, 'POST');
  assert.equal(options.headers, undefined);
  assert.equal(options.credentials, 'same-origin');
  assert.equal(app.starts(), 1);
  assert(app.byId('projection').classList.contains('active'));
  assert(app.byId('code-entry').hidden);
  assert(app.byId('android-auto').hidden);
});

test('first-time pairing needs an explicit submission and clears the PIN on either result', async () => {
  const app = setup({replies: [[401], [401, 'Incorrect PIN'], [200]]});
  await settled();
  assert.equal(app.starts(), 0);
  assert.equal(app.byId('code-entry').hidden, false);
  app.submit('1234');
  assert.equal(app.calls.length, 1);
  app.submit('111111');
  assert.equal(app.byId('pairing-code').value, '');
  await settled();
  assert.equal(app.byId('connection-status').textContent, 'Incorrect PIN');
  assert.equal(app.starts(), 0);
  app.submit('012345');
  await settled();
  assert.equal(app.calls[2][0], '/api/projection/open');
  assert.equal(app.calls[2][1].headers['X-Pairing-Code'], '012345');
  assert.equal(app.byId('pairing-code').value, '');
  assert.equal(app.starts(), 1);
  assert(app.byId('code-entry').hidden);
});

test('manual Home and revocation require an explicit retry even after restoring the tab', async () => {
  const app = setup();
  await settled();
  app.byId('.back').fire('click');
  assert.equal(app.byId('sources').hidden, false);
  app.window.fire('pagehide');
  app.window.fire('pageshow');
  await settled();
  assert.equal(app.starts(), 1);
  app.submit();
  await settled();
  assert.equal(app.calls.at(-1)[1].headers, undefined);
  assert.equal(app.starts(), 2);
  app.window.fire('viewerended');
  app.document.fire('visibilitychange');
  app.window.fire('pageshow');
  await settled();
  assert.equal(app.byId('projection').classList.contains('active'), false);
  assert(app.byId('sources').hidden);
  assert.equal(app.calls.length, 2);
  assert.equal(app.timers.size, 0);
});

test('an invisible page waits, a restored live page resumes without user interaction', async () => {
  const app = setup({hidden: true});
  await settled();
  assert.equal(app.calls.length, 0);
  app.document.hidden = false;
  app.document.fire('visibilitychange');
  await settled();
  assert.equal(app.starts(), 1);
  app.window.fire('pagehide');
  app.window.fire('pageshow');
  await settled();
  assert.equal(app.starts(), 2);
  assert.equal(app.calls.at(-1)[1].headers, undefined);
});

test('a changed drive ID permits a single new open once the live tab is visible', async () => {
  const app = setup({replies: [[200, '', 'A'], [200, '', 'B']]});
  await settled();
  app.document.hidden = true;
  app.window.fire('viewerended', 'B');
  assert.equal(app.calls.length, 1);
  app.document.hidden = false;
  app.document.fire('visibilitychange');
  await settled();
  assert.equal(app.starts(), 2);
  assert.equal(app.calls.at(-1)[1].headers, undefined);
  app.window.fire('viewerended', 'B');
  await settled();
  assert.equal(app.calls.length, 2);
  assert.equal(app.byId('android-auto').textContent, 'Retry');
});

test('no automatic reclaim on same drive, missing drive, or Home, and a fresh phone still needs pairing', async () => {
  for (const [previous, next] of [['A', 'A'], [null, 'B'], ['A', null], ['A', '']]) {
    const app = setup({replies: [[200, '', previous]]});
    await settled();
    app.window.fire('viewerended', next);
    app.document.fire('visibilitychange');
    await settled();
    assert.equal(app.calls.length, 1);
  }
  const home = setup({replies: [[200, '', 'A']]});
  await settled();
  home.byId('.back').fire('click');
  home.window.fire('viewerended', 'B');
  await settled();
  assert.equal(home.calls.length, 1);
  const app = setup({replies: [[200, '', 'A'], [401]]});
  await settled();
  app.window.fire('viewerended', 'B');
  await settled();
  assert.equal(app.starts(), 1);
  assert.equal(app.byId('code-entry').hidden, false);
});

test('a response from before navigation cannot open a hidden page', async () => {
  const app = setup();
  app.window.fire('pagehide');
  await settled();
  assert.equal(app.starts(), 0);
  app.window.fire('pageshow');
  await settled();
  assert.equal(app.starts(), 1);
});

test('only transient startup failures retry, with a bounded window and no PIN replay', async () => {
  const app = setup({replies: [[401], [503], [503], [200]]});
  await settled();
  app.submit('012345');
  await settled();
  await app.tick();
  await app.tick();
  assert.equal(app.starts(), 1);
  assert.equal(app.calls[2][1].headers, undefined);
  assert.equal(app.calls[3][1].headers, undefined);
  const timeout = setup({replies: Array(32).fill([503])});
  await settled();
  let delayed = 0;
  for (let n = 0; n < 32 && timeout.timers.size; n++) {
    delayed += [...timeout.timers.values()][0];
    await timeout.tick();
  }
  assert(delayed >= 20000 && delayed <= 35000);
  assert.equal(timeout.timers.size, 0);
  assert.equal(timeout.starts(), 0);
  assert.equal(timeout.byId('android-auto').textContent, 'Retry');
  for (const status of [403, 409, 429]) {
    const denied = setup({replies: [[status, 'Cannot open']]});
    await settled();
    assert.equal(denied.byId('connection-status').textContent, 'Cannot open');
    assert.equal(denied.starts(), 0);
    assert.equal(denied.timers.size, 0);
  }
});

test('browser-only test never asks for a PIN or retries projection', async () => {
  const app = setup({replies: [[412]]});
  await settled();
  assert.equal(app.byId('test-touch').hidden, false);
  assert(app.byId('code-entry').hidden);
  await app.byId('test-touch').fire('click');
  app.window.fire('pageshow');
  await settled();
  assert.equal(app.starts(), 0);
  assert.equal(app.timers.size, 0);
  assert.equal(app.calls.length, 2);
  assert.equal(app.byId('connection-status').textContent, 'Touch reached the phone.');
  const [url, options] = app.calls.at(-1);
  assert.equal(url, '/api/test-touch');
  assert.equal(options.method, 'POST');
  assert.equal(options.headers, undefined);
});

test('all launcher and player elements exist, no external URLs or script-managed credential storage', () => {
  const html = fs.readFileSync(path.join(web, 'index.html'), 'utf8');
  const player = fs.readFileSync(path.join(web, 'projection.js'), 'utf8');
  for (const [, id] of (launcher + player).matchAll(/getElementById\('([^']+)'\)/g)) {
    assert.equal(html.split('id="' + id + '"').length, 2, 'missing or duplicate ' + id);
  }
  assert.doesNotMatch(html + player, /projection-menu|>Controls<|aria-controls="projection-tray"/);
  assert.match(html, /id="projection-tray" hidden/);
  assert.doesNotMatch(html + launcher, /https?:\/\//);
  assert.doesNotMatch(launcher, /document\.cookie|localStorage|sessionStorage/);
});

test('the paired player waits for Android Auto and cancels pending retries on exit', async () => {
  const elements = new Map(), timers = new Map(), sockets = [], requests = [];
  function byId(id) {
    if (!elements.has(id)) elements.set(id, {
      addEventListener() {}, setAttribute() {}, removeAttribute() {},
      pause() {}, load() {}, clientWidth: 1280, clientHeight: 720,
      classList: {toggle() {}}, style: {setProperty() {}},
      querySelectorAll: () => [byId('previous'), byId('play'), byId('next')]
    });
    return elements.get(id);
  }
  const window = {
    addEventListener() {},
    TeslinkProjectionAudio: () => ({reset() {}, close() {}})
  };
  const responses = [503, 503, 200, 503];
  vm.runInNewContext(fs.readFileSync(path.join(web, 'projection.js'), 'utf8'), {
    document: {getElementById: byId, addEventListener() {}}, window,
    location: {protocol: 'http:', host: 'car.local'}, MediaSource: class {},
    async fetch(url) {
      requests.push(url);
      const status = responses.shift();
      return {status, ok: status === 200};
    },
    WebSocket: class {
      constructor(url) { sockets.push(url); }
      close() {}
    },
    setTimeout(fn, delay) { timers.set(fn, delay); return fn; },
    clearTimeout(fn) { timers.delete(fn); }, setInterval() {}, clearInterval() {}
  });
  const player = window.TeslinkProjection;
  player.start();
  await settled();
  assert.equal(byId('projection-tray').hidden, true);
  for (let attempt = 1; attempt <= 2; attempt++) {
    assert.equal(sockets.length, 0);
    assert.match(byId('projection-status').textContent, /Starting Android Auto/);
    assert.deepEqual([...timers.values()], [1000]);
    const [retry] = timers.keys();
    timers.delete(retry);
    retry();
    await settled();
  }
  assert.deepEqual(sockets, ['ws://car.local/api/projection/video']);
  player.stop();
  player.start();
  await settled();
  assert.deepEqual([...timers.values()], [1000]);
  const [stale] = timers.keys();
  player.stop();
  assert.equal(timers.size, 0);
  stale();
  await settled();
  assert.deepEqual(requests, Array(4).fill('/api/projection/session'));
  assert.equal(sockets.length, 1);
});
