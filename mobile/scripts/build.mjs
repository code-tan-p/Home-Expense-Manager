// Builds the app into www/: the screens bundled into one script, the computer program's stylesheet copied in
// unchanged, and SQLite (sql.js) for the phone.
import { build } from 'esbuild';
import { cpSync, mkdirSync, rmSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const mobile = dirname(dirname(fileURLToPath(import.meta.url)));
const repo = dirname(mobile);
const www = join(mobile, 'www');
const computerStatic = join(repo, 'src', 'main', 'resources', 'static');

rmSync(www, { recursive: true, force: true });
for (const dir of ['js', 'css', 'vendor', 'images']) {
    mkdirSync(join(www, dir), { recursive: true });
}

await build({
    entryPoints: [join(mobile, 'src', 'app', 'main.js')],
    outfile: join(www, 'js', 'app.js'),
    bundle: true,
    format: 'esm',
    platform: 'browser',
    target: ['chrome100'],
    legalComments: 'eof',
    logLevel: 'warning',
});

cpSync(join(mobile, 'src', 'index.html'), join(www, 'index.html'));
cpSync(join(mobile, 'src', 'theme-boot.js'), join(www, 'js', 'theme-boot.js'));
cpSync(join(mobile, 'src', 'mobile.css'), join(www, 'css', 'mobile.css'));
cpSync(join(computerStatic, 'css', 'app.css'), join(www, 'css', 'app.css'));
cpSync(join(computerStatic, 'images', 'favicon.svg'), join(www, 'images', 'favicon.svg'));
cpSync(join(mobile, 'node_modules', 'sql.js', 'dist', 'sql-wasm-browser.wasm'), join(www, 'vendor', 'sql-wasm-browser.wasm'));
console.log('Built ' + www);
