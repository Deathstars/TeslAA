// Set TESLINK_TEST_CLASSPATH to the compiled controller classes and Kotlin stdlib.
// Uses the project's JDK 17+, Playwright, ws, and a Chromium build with AVC support.
const assert = require('node:assert/strict');
const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const {execFileSync} = require('node:child_process');
const {chromium} = require('playwright');
const {WebSocketServer: wsServer} = require('ws');
const assets = path.resolve(__dirname, '../../main/assets/web');

async function encode(hd) {
  const c = document.createElement('canvas');
  c.width = hd ? 1280 : 800; c.height = hd ? 720 : 480;
  const ctx = c.getContext('2d'), units = [];
  const encoder = new VideoEncoder({error(error) { throw error; }, output(chunk) {
    const bytes = new Uint8Array(chunk.byteLength);
    chunk.copyTo(bytes);
    units.push(btoa(String.fromCharCode(...bytes)));
  }});
  encoder.configure({codec:'avc1.42001f', width:c.width, height:c.height, bitrate:250000, framerate:30,
    latencyMode:'realtime', avc:{format:'annexb'}});
  for (let i = 0; i < (hd ? 150 : 360); i++) {
    ctx.fillStyle = 'green'; ctx.fillRect(0, 0, c.width, c.height / 2);
    ctx.fillStyle = 'blue'; ctx.fillRect(0, c.height / 2, c.width, c.height / 2);
    ctx.fillStyle = 'white'; ctx.fillRect(i % 310, 50, 8, 8);
    const frame = new VideoFrame(c, {timestamp:i * 33333});
    encoder.encode(frame, {keyFrame:i % 30 === 0});
    frame.close();
    if (i % 20 === 19) await encoder.flush();
  }
  await encoder.flush(); encoder.close();
  return units;
}

async function run() {
  const fixtures = {frames:[], mp4:[]};
  const layoutFixtures = {frames:[], mp4:[]};
  let testLayout = false, drive = 1, session = 1, openedCount = 0;
  const layoutOffers = [];
  const sockets = new wsServer({noServer:true});
  async function playerTray(page, show) {
    await page.evaluate(open => { location.hash = open ? 'player' : ''; }, show);
    await page.locator('#projection-tray').waitFor({state: show ? 'visible' : 'hidden'});
  }
  async function checkUncoveredCorner(page) {
    assert.equal(await page.getByRole('button', {name:'Controls', exact:true}).count(), 0);
    assert.equal(await page.locator('#projection-tray').isVisible(), false);
    const x = page.viewportSize().width - 56, y = 32;
    assert(await page.evaluate(([x,y]) =>
      !!document.elementFromPoint(x,y).closest('#projection-surface'), [x,y]), 'Corner covered');
    const count = touches.length;
    await page.mouse.click(x, y);
    await page.waitForTimeout(150);
    assert(touches.slice(count).some(msg => msg[0] === 0), 'Top-right touch was not sent');
  }
  const remembered = 'ram_trust_fixture=' + 'a'.repeat(43);
  const httpServer = http.createServer((req, res) => {
    const cookies = (req.headers.cookie || '').split('; ');
    const viewer = 'teslink_viewer=fixture' + session;
    const paired = cookies.includes(viewer);
    if (req.url === '/api/projection/open' || req.url === '/api/projection/session')
      res.setHeader('X-Ram-Drive', 'drive-' + drive);
    if (req.url === '/api/projection/open' && req.method === 'POST') {
      assert.equal(req.headers.origin, 'http://' + req.headers.host);
      const trusted = cookies.includes(remembered);
      const pin = req.headers['x-pairing-code'];
      if (!trusted && !paired && pin !== '012345') {
        res.writeHead(401).end(pin ? 'Incorrect PIN' : 'Pair this browser once');
        return;
      }
      if (trusted) assert.equal(pin, undefined, 'Remembered browser must not send a PIN');
      openedCount++;
      const setCookies = [viewer + '; HttpOnly; SameSite=Strict; Path=/api/projection'];
      if (!trusted) setCookies.push(remembered + '; HttpOnly; SameSite=Strict; Path=/api/projection/open; Max-Age=31536000');
      res.setHeader('Set-Cookie', setCookies);
      res.end();
      return;
    }
    assert(!cookies.includes(remembered), 'The trust cookie belongs only on the open endpoint');
    if (req.url.startsWith('/api/')) { res.writeHead(paired ? 200 : 403).end(); return; }
    const name = req.url === '/' ? 'index.html' : req.url.slice(1);
    if (name.includes('..')) { res.writeHead(404).end(); return; }
    const type = {js:'application/javascript', mjs:'application/javascript', wasm:'application/wasm',
      html:'text/html', css:'text/css'}[name.split('.').pop()];
    if (!type) { res.writeHead(404).end(); return; }
    if (name === 'avc-worker.mjs') res.setHeader('Content-Security-Policy', "default-src 'self'; script-src 'self' 'wasm-unsafe-eval'");
    res.setHeader('content-type', type); res.end(fs.readFileSync(path.join(assets, name)));
  });
  const touches = [];
  httpServer.on('upgrade', (req, stream, head) => sockets.handleUpgrade(req, stream, head, socket => {
    assert.equal(req.headers.cookie, 'teslink_viewer=fixture' + session, 'The session must be paired before video');
    const isCanvas = socket.protocol === 'teslink.frames.v1';
    const data = testLayout ? layoutFixtures : fixtures;
    const packets = isCanvas ? data.frames : data.mp4;
    if (testLayout) {
      const offered = req.headers['sec-websocket-protocol'].match(/teslink\.compact\.(\d+)/);
      assert(offered, 'Missing viewport offer');
      layoutOffers.push(Number(offered[1]));
      socket.send('margin ' + offered[1]);
      if (req.headers['sec-websocket-protocol'].split(',').some(p => p.trim() === 'teslink.media'))
        socket.send('media ' + JSON.stringify(['Spotify', 'Test track', 'Artist', true]));
    }
    socket.on('message', data => touches.push([...data]));
    let index = 0;
    const timer = setInterval(() => {
      while (index < packets.length) {
        const [type, detail, bytes] = packets[index++];
        if (type === 'init') socket.send((testLayout ? '1280 720 ' : '800 480 ') + detail);
        if (type === 'video' && !isCanvas && detail !== 'null') socket.send('idr ' + detail);
        socket.send(bytes);
        if (type === 'video') break;
      }
    }, 33);
    socket.on('close', () => clearInterval(timer));
  }));
  await new Promise(resolve => httpServer.listen(0, '127.0.0.1', resolve));
  const origin = 'http://127.0.0.1:' + httpServer.address().port;
  let browser;
  try {
    browser = await chromium.launch({executablePath:process.env.CHROME_PATH, headless:true,
      args:['--no-proxy-server', '--host-resolver-rules=MAP teslink.test 127.0.0.1']});
    const source = await browser.newPage();
    await source.goto(origin + '/styles.css');
    const java = process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, 'bin/java') : 'java';
    for (const hd of [false, true]) {
      const input = await source.evaluate(encode, hd);
      const result = execFileSync(java, ['-cp', process.env.TESLINK_TEST_CLASSPATH,
        path.join(__dirname, 'ProjectionFixture.java'), hd ? '1280' : '800', hd ? '720' : '480'],
        {input:input.join('\n'), encoding:'utf8', maxBuffer:32*1024*1024});
      for (const line of result.trim().split(/\r?\n/)) {
        const [mode, type, detail, data] = line.split('\t');
        (hd ? layoutFixtures : fixtures)[mode].push([type, detail, Buffer.from(data, 'base64')]);
      }
    }
    await source.close();
    for (const mode of ['WebGL', 'Canvas 2D', 'WASM / WebGL', 'WASM / Canvas 2D', 'HTML5 / MSE', 'unsupported-profile']) {
      const page = await browser.newPage({viewport:{width:773,height:601}});
      const errors = [];
      page.on('pageerror', error => errors.push(error.message));
      await page.addInitScript(mode => {
        if (mode === 'HTML5 / MSE') window.VideoDecoder = undefined;
        if (mode === 'HTML5 / MSE' || mode === 'unsupported-profile') window.WebAssembly = undefined;
        if (mode === 'unsupported-profile') VideoDecoder.isConfigSupported = async () => ({supported:false});
        if (mode.endsWith('Canvas 2D')) {
          const get = HTMLCanvasElement.prototype.getContext;
          HTMLCanvasElement.prototype.getContext = function(type, ...args) {
            return type === 'webgl' ? null : get.call(this, type, ...args);
          };
        }
        window.pcmStarts = 0;
        const start = AudioBufferSourceNode.prototype.start;
        AudioBufferSourceNode.prototype.start = function(...args) {
          if (this.buffer && this.buffer.getChannelData(0).some(sample => sample > 0.1)) window.pcmStarts++;
          return start.apply(this, args);
        };
      }, mode);
      const opened = page.waitForRequest(req => req.method() === 'POST' && req.url().endsWith('/api/projection/open'));
      await page.goto(mode.startsWith('WASM') ? origin.replace('127.0.0.1', 'teslink.test') : origin);
      if (mode.startsWith('WASM')) assert(await page.evaluate(() => !isSecureContext && typeof VideoDecoder === 'undefined'));
      const open = await opened;
      assert.equal(open.postData(), null);
      assert.equal(open.headers()['x-pairing-code'], undefined);
      await page.locator('#pairing-code').fill('111111');
      await page.locator('#android-auto').click();
      await page.getByText('Incorrect PIN', {exact:true}).waitFor();
      assert.equal(await page.locator('#pairing-code').inputValue(), '');
      assert.equal(await page.locator('#projection').isVisible(), false);
      await page.locator('#pairing-code').fill('012345');
      await page.locator('#android-auto').click();
      await page.locator('#projection.active').waitFor();
      assert.equal(await page.locator('#pairing-code').inputValue(), '');
      assert(await page.evaluate(() => {
        const bounds = document.querySelector('#projection-surface').getBoundingClientRect();
        return bounds.left === 0 && bounds.top === 0 && bounds.width === innerWidth && bounds.height === innerHeight;
      }), 'Projection must occupy the complete browser viewport');
      const renderer = mode === 'unsupported-profile' ? 'HTML5 / MSE' : mode;
      await page.waitForFunction(name => {
        const d = TeslinkProjection.diagnostics();
        return d.renderer === name && d.presentedFrames > 25;
      }, renderer, {timeout:14000});
      assert.equal(await page.evaluate(() => TeslinkProjection.diagnostics().size), '800 × 480');
      assert(await page.locator('#projection-layout').evaluate(el => el.hidden));
      assert.equal(await page.locator('#projection-menu').count(), 0);
      assert.equal(await page.locator('#projection-tray').isVisible(), false);
      if (mode === 'WebGL' || mode === 'HTML5 / MSE') {
        const socket = [...sockets.clients][0];
        // First letterbox top/bottom, then left/right. Taps in the bars must be ignored.
        for (const [w, h, barX, barY, tapX, tapY, expectedX, expectedY] of [
          [773, 601, 400, 48, 10, 78, 10, 9], [1200, 600, 50, 300, 1090, 590, 792, 472]
        ]) {
          await page.setViewportSize({width:w, height:h});
          await page.waitForTimeout(450);
          assert(sockets.clients.has(socket), '480p resize reconnected the receiver');
          const count = touches.length;
          await page.mouse.click(barX, barY);
          await page.mouse.click(tapX, tapY);
          await page.waitForTimeout(120);
          const down = touches.slice(count).filter(msg => msg[0] === 0);
          assert.equal(down.length, 1, 'Expected only an in-picture touch');
          assert.deepEqual(down[0], [0, expectedX >> 8, expectedX & 255, expectedY >> 8, expectedY & 255]);
        }
        await page.setViewportSize({width:800, height:480});
        await checkUncoveredCorner(page);
        await page.setViewportSize({width:773, height:601});
      }
      const pixels = await page.locator('#projection-surface').screenshot();
      const colors = await page.evaluate(async png => {
        const bitmap = await createImageBitmap(await (await fetch('data:image/png;base64,' + png)).blob());
        const canvas = document.createElement('canvas');
        const ctx = canvas.getContext('2d'); ctx.drawImage(bitmap, 0, 0, 20, 20); bitmap.close();
        return [5,15].map(y => [...ctx.getImageData(10,y,1,1).data]);
      }, pixels.toString('base64'));
      assert(colors[0][1] > 80 && colors[1][2] > 150, 'Picture is absent or inverted');
      await playerTray(page, true);
      await page.getByRole('button', {name:'Enable sound'}).click();
      await page.waitForFunction(() => window.pcmStarts > 3);
      await page.locator('#projection-surface').click();
      assert(touches.some(message => message[0] === 0), 'Live input was not sent');
      if (mode === 'WebGL') {
        await page.evaluate(() => document.querySelector('#projection-canvas canvas').getContext('webgl')
          .getExtension('WEBGL_lose_context').loseContext());
        await page.waitForFunction(() => TeslinkProjection.diagnostics().renderer === 'Canvas 2D');
      }
      await page.getByRole('button', {name:'Pause', exact:true}).click();
      const count = touches.length;
      await page.locator('#projection-seek').fill('0.4');
      await page.waitForTimeout(300);
      assert(Math.abs(Number(await page.locator('#projection-seek').inputValue()) - 0.4) < 0.05);
      await page.locator('#projection-surface').click();
      assert.equal(touches.length, count, 'Replay sent a live touch');
      await page.getByRole('button', {name:'Resume'}).click();
      await page.getByRole('button', {name:'Go live'}).click();
      if (await page.evaluate(() => !!document.fullscreenElement))
        await page.getByRole('button', {name:'Exit fullscreen'}).click();
      await page.getByRole('button', {name:'Fullscreen',exact:true}).click();
      assert(await page.evaluate(() => document.fullscreenElement.id === 'projection-panel'));
      await page.getByRole('button', {name:'Exit fullscreen'}).click();
      await page.locator('#projection .back').click();
      assert.equal(await page.locator('#projection-canvas canvas').count(), 0);
      assert(await page.locator('#sources').isVisible());
      assert(await page.getByRole('button', {name:'Open Android Auto'}).isVisible());
      if (mode === 'WebGL' || mode === 'WASM / WebGL') {
        // Simulate another drive with only this browser's remembered-phone cookie left.
        await page.context().clearCookies({name:'teslink_viewer'});
        const saved = await page.context().cookies();
        assert.equal(saved.length, 1);
        assert(saved[0].httpOnly && saved[0].name === 'ram_trust_fixture');
        const reopened = page.waitForRequest(req => req.method() === 'POST' && req.url().endsWith('/api/projection/open'));
        await page.reload();
        assert.equal((await reopened).headers()['x-pairing-code'], undefined);
        await page.locator('#projection.active').waitFor();
        await page.waitForFunction(() => TeslinkProjection.diagnostics().presentedFrames > 4);
        assert.equal(await page.locator('#pairing-code').isVisible(), false);
        console.log(mode + ' automatic opening on the next drive passed');
        if (mode === 'WASM / WebGL') {
          // Same tab, new phone session. Neither reload nor a user gesture should be needed.
          const before = openedCount;
          const recovered = page.waitForRequest(req => req.method() === 'POST' && req.url().endsWith('/api/projection/open'));
          drive++; session++;
          for (const socket of sockets.clients) socket.close();
          assert.equal((await recovered).headers()['x-pairing-code'], undefined);
          await page.waitForFunction(() => TeslinkProjection.diagnostics().presentedFrames > 4);
          assert.equal(openedCount, before + 1);
          // Explicit same-drive disconnect must not be mistaken for another drive.
          session++;
          for (const socket of sockets.clients) socket.close();
          await page.getByRole('button', {name:'Retry', exact:true}).waitFor();
          assert.equal(openedCount, before + 1);
          assert.equal(await page.locator('#projection').isVisible(), false);
          console.log('Live tab recovered after phone restart and honored same-drive disconnect');
        }
      }
      assert.deepEqual(errors, []);
      await page.close();
      console.log(mode + ' passed');
    }
    testLayout = true;
    const page = await browser.newPage({viewport:{width:1256, height:706}});
    await page.addInitScript(() => { Element.prototype.requestFullscreen = () => Promise.resolve(); });
    await page.goto(origin);
    await page.locator('#pairing-code').fill('012345');
    await page.locator('#android-auto').click();
    await page.locator('#projection.active').waitFor();
    const sizes = [[1256,706,0],[773,601,176],[773,601,256],[1256,706,0]];
    for (const [index, [width, height, inset]] of sizes.entries()) {
      await page.setViewportSize({width,height});
      const stacked = inset === 256;
      if (stacked) {
        await playerTray(page, true);
        await page.getByRole('button', {name:'Media below'}).click();
        await playerTray(page, false);
      }
      for (let i = 0; i < 80 && layoutOffers.length <= index; i++) await page.waitForTimeout(100);
      assert.deepEqual(layoutOffers, sizes.slice(0, index + 1).map(size => size[2]));
      await page.waitForFunction(inset => {
        const transform = document.querySelector('#projection-canvas').style.transform;
        return (inset ? parseFloat(transform.slice(6)) > 1.37 : !transform) &&
          TeslinkProjection.diagnostics().presentedFrames > 12;
      }, inset);
      if (!inset) await checkUncoveredCorner(page);
      const card = page.locator('#compact-media');
      const surface = await page.locator('#projection-surface').boundingBox();
      assert.equal(await card.isVisible(), stacked);
      if (stacked) {
        const footer = await card.boundingBox();
        assert.equal(footer.y, surface.height);
        assert.equal(footer.height + surface.height, height);
        assert.equal(footer.height, 120);
        assert.equal(await page.locator('#compact-title').textContent(), 'Test track');
        await page.getByRole('button', {name:'Pause music'}).click();
        await page.waitForTimeout(100);
        assert.deepEqual(touches.at(-1), [4,1]);
      }
      const count = touches.length;
      await page.mouse.click(10, surface.height / 2);
      await page.waitForTimeout(150);
      const down = touches.slice(count).find(msg => msg[0] === 0);
      assert(down, 'Touch missing after layout change');
      const x = down[1] * 256 + down[2], y = down[3] * 256 + down[4];
      const scale = Math.min(width / (1280 - inset * 2), surface.height / (stacked ? 480 : 720));
      assert(Math.abs(x - (640 + (10 - width / 2) / scale)) <= 1 && Math.abs(y - 360) <= 1,
        'Incorrect touch coordinates at ' + width + '×' + height + ': ' + x + ',' + y);
    }
    await page.close();
    console.log('Compact and expanded video geometry and touches passed');
  } finally {
    if (browser) await browser.close();
    for (const socket of sockets.clients) socket.terminate();
    sockets.close(); httpServer.close();
  }
}
run().catch(error => { console.error(error); process.exitCode = 1; });
