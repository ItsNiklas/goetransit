#!/usr/bin/env node
// Record a real ADS-B session, to be replayed as the port's acceptance gate.
//
// The replay test (tools/replay.js + EngineReplayTest.kt) drives both the shipped
// JavaScript and the Kotlin engine over these exact bytes with an injected clock,
// and compares per poll. It is the only test that reaches history de-duplication,
// insertion-order iteration, 13 s staleness eviction, sort-tie order, and which
// smoothing branch real noisy `track_rate` actually selects.
//
// Output is ONE gzipped JSONL file rather than ~300 loose files: it is a single git
// blob, and inter-poll redundancy compresses far better in one stream.
// Each line: {"i": pollIndex, "t": localRecvEpochMs, "body": <raw API response>}
//
// `t` is recorded separately from the payload's own `now` because the engine uses
// wall-clock for staleness eviction (13 s) and dead-reckoning, while `now` is the
// server's sample epoch. Replay needs both.
//
// Usage: node tools/capture/record.js [--minutes 30] [--out FILE]

const fs = require('fs');
const path = require('path');
const zlib = require('zlib');

const args = process.argv.slice(2);
const argOf = (name, dflt) => {
  const i = args.indexOf(name);
  return i >= 0 && args[i + 1] ? args[i + 1] : dflt;
};

const MINUTES = Number(argOf('--minutes', '30'));
const POLL_MS = 6000; // must match the app's setInterval
const LAT = 51.5413;
const LON = 9.9158;
const NM = 60;

const outPath = path.resolve(
  argOf('--out', path.join(__dirname, 'session.jsonl.gz')),
);
fs.mkdirSync(path.dirname(outPath), { recursive: true });

// Same URL shape as live_adsb.js, including the 4-decimal rounding.
const url = `https://api.airplanes.live/v2/point/${LAT.toFixed(4)}/${LON.toFixed(4)}/${NM}`;

const gzip = zlib.createGzip({ level: 9 });
// Hold the sink: exiting on gzip's own 'finish' truncates the file, because the
// downstream WriteStream has not necessarily flushed yet. Wait for its 'close'.
const sink = fs.createWriteStream(outPath);
gzip.pipe(sink);

const totalPolls = Math.max(1, Math.round((MINUTES * 60 * 1000) / POLL_MS));
let i = 0;
let ok = 0;
let failed = 0;

console.error(`recording ${totalPolls} polls (${MINUTES} min) from ${url}`);
console.error(`-> ${outPath}`);

async function pollOnce() {
  const idx = i++;
  const t = Date.now();
  try {
    const res = await fetch(url);
    if (!res.ok) throw new Error(`adsb HTTP ${res.status}`);
    const body = await res.json();
    // Record failures too: the engine's error path (pollStats.errors, the status
    // line) is part of the behaviour being ported.
    gzip.write(`${JSON.stringify({ i: idx, t, body })}\n`);
    ok++;
    if (idx % 25 === 0 || idx === totalPolls - 1) {
      const n = Array.isArray(body.ac) ? body.ac.length : 0;
      console.error(`  poll ${idx + 1}/${totalPolls}  ac=${n}  ok=${ok} failed=${failed}`);
    }
  } catch (err) {
    gzip.write(`${JSON.stringify({ i: idx, t, error: String(err.message || err) })}\n`);
    failed++;
    console.error(`  poll ${idx + 1}/${totalPolls}  ERROR ${err.message || err}`);
  }

  if (i >= totalPolls) {
    gzip.end();
    sink.on('close', () => {
      const sz = fs.statSync(outPath).size;
      console.error(
        `done: ${ok} ok, ${failed} failed, ${(sz / 1024 / 1024).toFixed(2)} MiB gzipped`,
      );
      process.exit(failed === totalPolls ? 1 : 0);
    });
    return;
  }
  setTimeout(pollOnce, POLL_MS);
}

pollOnce();
