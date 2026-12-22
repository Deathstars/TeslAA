// Run with node --test app/src/test/browser/latency.test.cjs.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');
const script = fs.readFileSync(path.resolve(__dirname, '../../main/assets/web/canvas-player.js'), 'utf8');

// Use the production playout clock and queue with a deterministic, instantaneous
// decoder. This measures deliberate buffering, not hardware or network latency.
function setup() {
  let now = 0, animation;
  const window = {};
  const canvas = {
    setAttribute() {},
    getContext(type) { return type === '2d' ? {drawImage() {}} : null; }
  };
  vm.runInNewContext(script, {
    window, document: {createElement: () => canvas}, performance: {now: () => now},
    requestAnimationFrame(callback) { animation = callback; return 1; },
    cancelAnimationFrame() { animation = null; },
    EncodedVideoChunk: class { constructor({timestamp}) { this.timestamp = timestamp; } },
    VideoDecoder: class {
      constructor({output}) { this.output = output; }
      configure() {}
      close() {}
      decode(chunk) { this.output({timestamp: chunk.timestamp, close() {}}); }
    }
  });
  const player = window.TeslinkCanvasPlayer(
    {clientWidth: 1280, clientHeight: 720, replaceChildren() {}},
    {codedWidth: 1280, codedHeight: 720},
    {picture() {}, fallback() { assert.fail('unexpected fallback'); }, overflow() { assert.fail('overflow'); }}
  );
  function tick(ms) {
    const callback = animation;
    animation = null;
    now = ms;
    callback(ms);
  }
  function send(first, count) {
    for (let n = first; n < first + count; n++) {
      const data = new DataView(new ArrayBuffer(18));
      data.setUint32(0, 0x41564331);
      data.setFloat64(4, n * 33333);
      data.setUint32(12, 33333);
      data.setUint8(16, n % 6 === 0 ? 1 : 0);
      player.push(data.buffer);
    }
  }
  send(0, 3);
  tick(0);
  tick(16);
  return {player, tick, send};
}

test('live playback starts with a short cushion and catches up after a burst', () => {
  const {player, tick, send} = setup();
  assert.equal(player.state().shown, 1);
  tick(60);
  assert.equal(player.state().time, 0);
  tick(100);
  assert.equal(player.state().shown, 2);
  send(3, 17);
  tick(116);
  const {end, time, live} = player.state();
  assert(live);
  assert(Math.abs(end - time - 0.07) < 0.001);
  player.close();
});

test('paused replay stays on the requested frame and Go live avoids a second startup delay', () => {
  const {player, tick, send} = setup();
  player.pause();
  send(3, 17);
  player.seek(0.04, false);
  tick(32);
  tick(48);
  const replay = player.state();
  assert(replay.paused && !replay.live && !replay.seeking);
  assert.equal(replay.time, 0.033333);
  player.seek(0, true);
  tick(64);
  tick(80);
  const resumed = player.state();
  assert(!resumed.paused && resumed.live && !resumed.seeking);
  assert(resumed.end - resumed.time < 0.105);
  tick(114);
  assert(player.state().time > resumed.time + 0.03);
  player.close();
});

