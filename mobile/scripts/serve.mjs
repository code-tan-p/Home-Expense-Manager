// Serves www/ on http://127.0.0.1:<port> (default 8095) so the app can be tried in a desktop browser at phone size.
// In a browser the records are kept in the browser's own storage, not in any file on this computer.
import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
import { dirname, extname, join, normalize } from 'node:path';
import { fileURLToPath } from 'node:url';

const www = join(dirname(dirname(fileURLToPath(import.meta.url))), 'www');
const port = Number(process.argv[2] || 8095);
const TYPES = {
    '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8',
    '.wasm': 'application/wasm', '.svg': 'image/svg+xml', '.png': 'image/png',
};

createServer(async (request, response) => {
    const path = decodeURIComponent(new URL(request.url, 'http://x').pathname);
    const file = normalize(join(www, path === '/' ? 'index.html' : path));
    if (!file.startsWith(www)) {
        response.writeHead(403).end();
        return;
    }
    try {
        const body = await readFile(file);
        response.writeHead(200, { 'Content-Type': TYPES[extname(file)] || 'application/octet-stream', 'Cache-Control': 'no-store' });
        response.end(body);
    } catch {
        response.writeHead(404).end('Not found');
    }
}).listen(port, '127.0.0.1', () => console.log('Serving ' + www + ' on http://127.0.0.1:' + port + '/'));
