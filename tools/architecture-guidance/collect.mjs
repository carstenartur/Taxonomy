// Opt-in local acquisition for the four public NATO references. Never invoked by the application or build.
import {createHash} from 'node:crypto';
import {mkdir,readFile,writeFile} from 'node:fs/promises';
import {join,resolve} from 'node:path';
import {fileURLToPath} from 'node:url';

const directory = process.argv[2];
if (!directory) throw new Error('collect.mjs NEW_DIRECTORY_OUTSIDE_REPOSITORY');
const root = fileURLToPath(new URL('../../', import.meta.url));
const target = resolve(directory);
if (target.startsWith(root) || resolve(root)===target) throw new Error('Store reference documents outside the repository');
const profile = JSON.parse(await readFile(new URL('profiles/naf41.json', import.meta.url),'utf8'));
await mkdir(target,{mode:0o700});
const hashes = new Set();
const result = [];
for (const {id,edition,url} of profile.publications) {
    if (!/^[a-z0-9._-]+$/i.test(id) ||
        !/^https:\/\/www\.nato\.int\/content\/dam\/nato\/webready\/documents\/publications-and-reports\/[a-z0-9._-]+\.pdf$/i.test(url))
        throw new Error('Unexpected reference ' + id);
    const response = await fetch(url,{redirect:'error',signal:AbortSignal.timeout(90000)});
    if (response.status !== 200 || !response.body) throw new Error(id + ' HTTP ' + response.status);
    const pieces = [];
    let length = 0;
    for await (const piece of response.body) {
        length += piece.length;
        if (length > 128*1024*1024) throw new Error('Unexpected size ' + id);
        pieces.push(piece);
    }
    const bytes = Buffer.concat(pieces);
    if (bytes.toString('latin1',0,5) !== '%PDF-' || !bytes.subarray(-2048).includes('%%EOF'))
        throw new Error('Invalid PDF ' + id);
    const sha256 = createHash('sha256').update(bytes).digest('hex');
    if (hashes.has(sha256)) throw new Error('Duplicate document ' + id);
    hashes.add(sha256);
    await writeFile(join(target,id + '.pdf'),bytes,{flag:'wx',mode:0o600});
    result.push({id,edition,url,length,sha256});
}
process.stdout.write(JSON.stringify(result,null,2) + '\n');
