// Downloads the official data.gouv.fr dataset "Liste des radars fixes en France"
// (Ministère de l'Intérieur, Licence Ouverte 2.0) into app/src/main/assets/data/.
// Usage: node tools/fetch-official-csv.mjs [--check]
//   --check : only query the data.gouv API and print the current resource list.
import { writeFileSync, mkdirSync } from 'node:fs';
import { createHash } from 'node:crypto';

const DATASET = 'liste-des-radars-fixes-en-france';
const API = `https://www.data.gouv.fr/api/1/datasets/${DATASET}/`;
const OUT_DIR = 'app/src/main/assets/data';
const OUT_CSV = `${OUT_DIR}/radars-fixes-france.csv`;
const OUT_META = `${OUT_DIR}/radars-fixes-france.meta.json`;
const checkOnly = process.argv.includes('--check');

const headers = { 'User-Agent': 'RadarWay-dataset-fetcher/0.1' };

const metaRes = await fetch(API, { headers });
if (!metaRes.ok) {
  console.error('data.gouv API', metaRes.status, await metaRes.text());
  process.exit(1);
}
const dataset = await metaRes.json();
const resources = (dataset.resources || []).map((r) => ({
  id: r.id,
  title: r.title,
  format: r.format,
  filesize: r.filesize,
  url: r.url,
  updatedAt: r.updated_at || r.last_modified,
}));

console.log('dataset:', dataset.title);
console.log('last_update:', dataset.last_update, 'license:', dataset.license);
for (const r of resources) console.log(` - ${r.format || '?'} | ${r.title} | ${r.filesize} B | ${r.url}`);

if (checkOnly) process.exit(0);

// Pick the CSV resource (the main data file, not the PDF documentation).
const csv = resources.find((r) => (r.format || '').toUpperCase() === 'CSV') || resources.find((r) => /\.csv$/i.test(r.url || ''));
if (!csv) {
  console.error('No CSV resource found in dataset');
  process.exit(1);
}

const csvRes = await fetch(csv.url, { headers });
if (!csvRes.ok) {
  console.error('CSV download failed', csvRes.status);
  process.exit(1);
}
const buf = Buffer.from(await csvRes.arrayBuffer());
mkdirSync(OUT_DIR, { recursive: true });
writeFileSync(OUT_CSV, buf);

const sha256 = createHash('sha256').update(buf).digest('hex');
const meta = {
  source: 'data.gouv.fr',
  dataset: DATASET,
  datasetUrl: `https://www.data.gouv.fr/fr/datasets/${DATASET}/`,
  organization: dataset.organization?.name || 'ministere-de-linterieur',
  title: dataset.title,
  license: dataset.license || 'lov2',
  frequency: dataset.frequency,
  datasetLastUpdate: dataset.last_update,
  resourceTitle: csv.title,
  resourceUrl: csv.url,
  resourceUpdatedAt: csv.updatedAt,
  bytes: buf.length,
  sha256,
  fetchedAt: new Date().toISOString(),
  attribution: 'Source : Ministère de l\u2019Intérieur / data.gouv.fr \u2014 Licence Ouverte 2.0',
};
writeFileSync(OUT_META, JSON.stringify(meta, null, 2) + '\n');
console.log('written', OUT_CSV, buf.length, 'bytes sha256', sha256);
console.log('written', OUT_META);
