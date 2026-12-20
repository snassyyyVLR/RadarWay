// Downloads the Android toolchain pieces (JDK 17, Gradle, SDK platform, build-tools)
// into .toolchain/. Node's fetch is used because PowerShell/curl TLS is broken on this host.
import { createWriteStream, existsSync, mkdirSync, statSync } from 'node:fs';
import { Readable } from 'node:stream';
import { pipeline } from 'node:stream/promises';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const out = join(root, '.toolchain', 'dl');
mkdirSync(out, { recursive: true });

const targets = {
  'jdk17.zip': 'https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse',
  'gradle-8.11.1-bin.zip': 'https://services.gradle.org/distributions/gradle-8.11.1-bin.zip',
  'platform-36_r02.zip': 'https://dl.google.com/android/repository/platform-36_r02.zip',
  'build-tools_r36_windows.zip': 'https://dl.google.com/android/repository/build-tools_r36_windows.zip',
};

for (const [name, url] of Object.entries(targets)) {
  const dest = join(out, name);
  if (existsSync(dest) && statSync(dest).size > 100000) {
    console.log(`have ${name} (${statSync(dest).size} bytes)`);
    continue;
  }
  console.log(`fetch ${name} <- ${url}`);
  const res = await fetch(url, { redirect: 'follow' });
  if (!res.ok) throw new Error(`${name}: HTTP ${res.status}`);
  const total = Number(res.headers.get('content-length') || 0);
  let got = 0;
  let lastPrint = 0;
  const body = Readable.fromWeb(res.body);
  body.on('data', (chunk) => {
    got += chunk.length;
    if (Date.now() - lastPrint > 5000) {
      lastPrint = Date.now();
      console.log(`  ${name} ${(got / 1048576).toFixed(1)}/${(total / 1048576).toFixed(1)} MB`);
    }
  });
  await pipeline(body, createWriteStream(dest));
  console.log(`done ${name} ${(got / 1048576).toFixed(1)} MB`);
}
console.log('ALL DOWNLOADS DONE');
