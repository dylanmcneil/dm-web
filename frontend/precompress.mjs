// Writes a Brotli (.br) and a gzip (.gz) copy next to each text file of the production build, compressed at the
// highest levels once here rather than by the server on every request. Spring serves whichever the browser accepts
// (SpaWebConfig, EncodedResourceResolver). Runs after `ng build` (npm run build).
import { readdir, readFile, writeFile } from 'node:fs/promises';
import { extname, join } from 'node:path';
import { brotliCompressSync, constants, gzipSync } from 'node:zlib';

const dist = new URL('./dist/frontend/browser/', import.meta.url);
const TEXT = new Set(['.js', '.mjs', '.css', '.html', '.svg', '.json', '.txt', '.xml', '.ico']);
// Below this, the saving is smaller than the cost of a response header or two
const MIN_BYTES = 1024;

let original = 0;
let brotli = 0;
for (const entry of await readdir(dist, { recursive: true, withFileTypes: true })) {
  if (!entry.isFile() || !TEXT.has(extname(entry.name))) continue;
  const file = join(entry.parentPath, entry.name);
  const bytes = await readFile(file);
  if (bytes.length < MIN_BYTES) continue;
  const br = brotliCompressSync(bytes, {
    params: {
      [constants.BROTLI_PARAM_QUALITY]: constants.BROTLI_MAX_QUALITY,
      [constants.BROTLI_PARAM_SIZE_HINT]: bytes.length,
    },
  });
  const gz = gzipSync(bytes, { level: constants.Z_BEST_COMPRESSION });
  // A copy no smaller than the file is left out, and the server sends the file itself
  if (br.length < bytes.length) await writeFile(`${file}.br`, br);
  if (gz.length < bytes.length) await writeFile(`${file}.gz`, gz);
  original += bytes.length;
  brotli += Math.min(br.length, bytes.length);
}
console.warn(`precompress: ${original} bytes of text, ${brotli} with Brotli`);
