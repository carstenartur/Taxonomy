// For editorial inspection only. An archived copy cannot authenticate a missing original.
import {readFile} from 'node:fs/promises';
import {createHash} from 'node:crypto';

const outstanding = JSON.parse(await readFile(new URL('locks/naf41-unavailable.json',import.meta.url),'utf8'));
async function inspect(id,source) {
    const url = new URL(source);
    if (url.origin !== 'https://www.nato.int' || url.href !== source || !url.pathname.endsWith('.pdf'))
        throw new Error('Expected an official public NATO publication');
    const lookup = new URL('https://archive.org/wayback/available');
    lookup.searchParams.set('url',source);
    const get = async target => {
        const response = await fetch(target,{redirect:'error',signal:AbortSignal.timeout(25000)});
        if (!response.ok) throw new Error('HTTP ' + response.status);
        return response;
    };
    const catalogue = await (await get(lookup)).json();
    const snapshot = catalogue.archived_snapshots?.closest;
    if (!snapshot?.available || snapshot.status !== '200') {
        console.log('No capture reported for',source);
        return;
    }
    const timestamp = snapshot.timestamp;
    if (!/^\d{14}$/.test(timestamp)) throw new Error('Invalid capture timestamp');
    const target = 'https://web.archive.org/web/' + timestamp + 'id_/' + source;
    console.log('Archive catalogue entry for',id,target);
    const response = await get(target);
    const hash = createHash('sha256');
    let bytes = 0, tail = Buffer.alloc(0), start = Buffer.alloc(0);
    for await (const piece of response.body) {
        bytes += piece.length;
        if (bytes > 128*1024*1024) throw new Error('File too large');
        if (start.length < 5) start = Buffer.concat([start,piece]).subarray(0,5);
        tail = Buffer.concat([tail,piece]).subarray(-2048);
        hash.update(piece);
    }
    if (start.toString('latin1') !== '%PDF-' || !tail.includes('%%EOF')) throw new Error('Invalid PDF');
    console.log('Archive candidate only',id,bytes,hash.digest('hex'),target);
}

for (const [id,entry] of Object.entries(outstanding)) {
    for (const source of [entry.url,entry.formerUrl]) {
        try {
            await inspect(id,source);
        } catch (error) {
            console.error('Archive lookup unavailable',source,error.message);
        }
    }
}
