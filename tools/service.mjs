// Packs the bookmarks servelet into the applet. Run it after `applet prepare` and before `applet build`.
import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { copyFileSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const REVISION = '420235b67d9574da7beefe202f899b95e004c58c';
const applet = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const workspace = process.env.MOKSHA_HOME || resolve(applet, '../../..');
const service = resolve(process.env.MOKSHA_SERVELETS_DIR || resolve(applet, '../../servelets'), 'bookmarks');

const git = (...args) => execFileSync('git', args, { cwd: service, encoding: 'utf8' }).trim();
if (git('status', '--porcelain', '--', '.')) throw Error('Build bookmarks from a clean checkout.');
if (git('rev-parse', 'HEAD') !== REVISION) throw Error('Unexpected bookmarks source revision.');

execFileSync(process.execPath, [resolve(workspace, 'cli/moksha/bin/moksha.mjs'), 'servelet', 'check', service], { stdio: 'inherit' });
const assets = resolve(applet, 'android/build/generated/services/moksha-services');
mkdirSync(assets, { recursive: true });
const module = resolve(service, 'dist/servelet.wasm');
copyFileSync(module, resolve(assets, 'library.wasm'));
writeFileSync(resolve(assets, 'library.wasm.sha256'), createHash('sha256').update(readFileSync(module)).digest('hex'));
// Gradle packs only a module that was built from this revision.
writeFileSync(resolve(applet, 'android/build/generated/services-revision'), REVISION);
