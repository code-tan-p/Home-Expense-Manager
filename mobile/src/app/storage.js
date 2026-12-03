// Where the records live on the phone: the app's own private folder (Capacitor Filesystem, Directory.Data). In a
// desktop browser the same calls are kept in the browser's storage, which is what the browser tests use.
//
// The database is one file. A save writes a spare copy first and removes it once the main file is written, so a
// crash in the middle of saving leaves one good copy. One automatic copy a day is kept in backups/, newest 14.
import { Filesystem, Directory } from '@capacitor/filesystem';
import { Capacitor } from '@capacitor/core';

const DIR = Directory.Data;
const MAIN = 'home-expense.db';
const SPARE = 'home-expense.db.saving';
const BACKUPS = 'backups';
export const KEEP_AUTOMATIC = 14;
const AUTOMATIC_NAME = /^home-expense-\d{4}-\d{2}-\d{2}\.db$/;

export function isPhone() {
    return Capacitor.isNativePlatform();
}

export function toBase64(bytes) {
    let text = '';
    const chunk = 0x8000;
    for (let i = 0; i < bytes.length; i += chunk) {
        text += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
    }
    return btoa(text);
}

export function fromBase64(text) {
    const binary = atob(text);
    const bytes = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i++) {
        bytes[i] = binary.charCodeAt(i);
    }
    return bytes;
}

async function read(path) {
    try {
        const { data } = await Filesystem.readFile({ path, directory: DIR });
        if (typeof data === 'string') {
            return fromBase64(data);
        }
        return new Uint8Array(await data.arrayBuffer());
    } catch {
        return null;
    }
}

async function write(path, bytes) {
    await Filesystem.writeFile({ path, directory: DIR, data: toBase64(bytes), recursive: true });
}

async function remove(path) {
    try {
        await Filesystem.deleteFile({ path, directory: DIR });
    } catch {
        // already gone
    }
}

/** The saved database files to try, in order: the main file, then a spare left by an interrupted save. */
export async function loadCandidates() {
    const found = [];
    for (const [name, label] of [[MAIN, 'main'], [SPARE, 'spare']]) {
        const bytes = await read(name);
        if (bytes !== null && bytes.length > 0) {
            found.push({ label, bytes });
        }
    }
    return found;
}

let queue = Promise.resolve();

/** Saves the database. Saves run one after another, never at the same time. */
export function save(bytes) {
    const copy = new Uint8Array(bytes);
    queue = queue.then(async () => {
        await write(SPARE, copy);
        await write(MAIN, copy);
        await remove(SPARE);
    });
    return queue;
}

// ------------------------------------------------------------------ automatic daily copies

export async function listBackups() {
    try {
        const { files } = await Filesystem.readdir({ path: BACKUPS, directory: DIR });
        return files.filter((f) => AUTOMATIC_NAME.test(f.name) || f.name.startsWith('before-restore-'))
            .map((f) => ({ name: f.name, size: f.size ?? 0 }))
            .sort((a, b) => (a.name < b.name ? 1 : -1));
    } catch {
        return [];
    }
}

export async function readBackup(name) {
    if (!AUTOMATIC_NAME.test(name) && !/^before-restore-[\d-]+T[\d-]+\.db$/.test(name)) {
        return null;
    }
    return read(BACKUPS + '/' + name);
}

/** Keeps one copy for the day if there is none yet, then drops the oldest beyond 14. */
export async function dailyCopy(today, bytes) {
    const name = 'home-expense-' + today + '.db';
    const existing = await listBackups();
    if (!existing.some((b) => b.name === name)) {
        await write(BACKUPS + '/' + name, bytes);
    }
    const automatic = (await listBackups()).filter((b) => AUTOMATIC_NAME.test(b.name));
    for (const old of automatic.slice(KEEP_AUTOMATIC)) {
        await remove(BACKUPS + '/' + old.name);
    }
}

/** The records as they were before a restore, kept as a safety copy. The newest 5 are kept. */
export async function safetyCopy(stamp, bytes) {
    await write(BACKUPS + '/before-restore-' + stamp + '.db', bytes);
    const safety = (await listBackups()).filter((b) => b.name.startsWith('before-restore-'));
    for (const old of safety.slice(5)) {
        await remove(BACKUPS + '/' + old.name);
    }
}

// ------------------------------------------------------------------ handing a file to the person

/**
 * Hands a backup file over: on the phone the share sheet opens (WhatsApp, email, Drive, Files ...); in a browser the
 * file is downloaded.
 */
export async function shareFile(name, bytes, dialogTitle = 'Send or save the backup') {
    if (!isPhone()) {
        const blob = new Blob([bytes], { type: 'application/octet-stream' });
        const url = URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = url;
        link.download = name;
        document.body.appendChild(link);
        link.click();
        link.remove();
        setTimeout(() => URL.revokeObjectURL(url), 10000);
        return 'downloaded';
    }
    const { Share } = await import('@capacitor/share');
    const { uri } = await Filesystem.writeFile({
        path: 'share/' + name, directory: Directory.Cache, data: toBase64(bytes), recursive: true,
    });
    try {
        await Share.share({ title: name, dialogTitle, files: [uri] });
    } catch (error) {
        if (/cancel/i.test(String(error && error.message))) {
            return 'cancelled';
        }
        throw error;
    }
    return 'shared';
}

/** Saves a copy in the phone's Downloads folder, where the Files app and a USB cable can reach it. */
export async function saveToDownloads(name, bytes) {
    await Filesystem.writeFile({
        path: 'Download/' + name, directory: Directory.ExternalStorage, data: toBase64(bytes), recursive: true,
    });
}
