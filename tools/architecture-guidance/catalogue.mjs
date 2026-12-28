import {createHash} from 'node:crypto';
import {readFileSync, writeFileSync} from 'node:fs';
import {join} from 'node:path';
import {prepare} from './prepare.mjs';

const root = new URL('../../', import.meta.url);
const data = 'taxonomy-knowledge/src/main/resources/data/';
const read = file => JSON.parse(readFileSync(file, 'utf8'));
const format = value => JSON.stringify(value, null, 2) + '\n';
const [action, file, cache, lockPath] = process.argv.slice(2);
if (!file || !['report','check','lock','verify'].includes(action)) {
    throw new Error('catalogue.mjs report|check|lock|verify profile.json [PDF-directory locks.json]');
}
const profile = read(file);
const coverage = read(new URL(data + 'catalogue-release-coverage-v1.json', root));
const pack = read(new URL(data + 'prepared-catalogue-relations-v1.json', root));
const result = prepare(profile, coverage, pack);
if (action === 'lock' || action === 'verify') {
    if (!cache || !lockPath) throw new Error('Missing local source directory or lock file');
    const lock = action === 'verify' ? read(lockPath) : Object.create(null);
    for (const {id,edition,url} of profile.publications) {
        const name = action === 'lock' ? id : lock[id]?.sha256;
        if (action === 'verify' && !/^[a-f0-9]{64}$/.test(name)) throw new Error('Missing digest ' + id);
        const pdf = readFileSync(join(cache, name + '.pdf'));
        if (pdf.toString('ascii', 0, 5) !== '%PDF-' || !pdf.subarray(-2048).includes('%%EOF')) {
            throw new Error('Invalid PDF envelope ' + id);
        }
        const sha256 = createHash('sha256').update(pdf).digest('hex');
        if (action === 'verify') {
            if (sha256 !== name) throw new Error('PDF changed ' + id);
        } else {
            const target = join(cache, sha256 + '.pdf');
            try { writeFileSync(target, pdf, {flag:'wx'}); }
            catch (e) { if (e.code !== 'EEXIST' || !readFileSync(target).equals(pdf)) throw e; }
            lock[id] = {edition, url, sha256};
        }
    }
    const verified = prepare(profile, coverage, pack, lock);
    if (action === 'lock') writeFileSync(lockPath, format(lock), {flag:'wx'});
    process.stdout.write(format(verified));
} else if (action === 'report') {
    process.stdout.write(format(result));
} else {
    const expected = read(new URL('coverage/' + profile.id + '.json', import.meta.url));
    if (format(expected) !== format(result.summary)) throw new Error('Stale coverage for ' + profile.id);
    process.stdout.write(format(result.summary));
}
