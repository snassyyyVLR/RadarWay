// Download a Gradle distribution (AGP 8.13.x needs Gradle 8.13+).
import { createWriteStream, existsSync, mkdirSync, statSync } from 'node:fs';
import { Readable } from 'node:stream';
import { pipeline } from 'node:stream/promises';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const out = join(root, '.toolchain', 'dl');
mkdirSync(out, { recursive: true });

const name = 'gradle-8.14.9-bin.zip';
const url = `https://services.gradle.org/distributions/${name}`;
const dest = join(out, name);
if (!(existsSync(dest) && statSync(dest).size > 100000)) {
  console.log(`fetch ${name}`);
  const res = await fetch(url, { redirect: 'follow' });
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  await pipeline(Readable.fromWeb(res.body), createWriteStream(dest));
}
console.log('have', statSync(dest).size, 'bytes');
