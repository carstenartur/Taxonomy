// Explicit acquisition outside the application. Only hashes and public source identifiers go to CI logs.
import {publishedLocks} from './locks.mjs';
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
const verifyPublished = process.argv.includes('--verify-published');
const expected = verifyPublished ? publishedLocks(profile) : {};
const unavailable = verifyPublished
    ? JSON.parse(await readFile(new URL('locks/naf41-unavailable.json', import.meta.url),'utf8')) : {};
const pageUrl = 'https://www.nato.int/en/about-us/organization/nato-structure/digital-policy-committee-dpc/nato-architecture-framework-version';

async function download(id,url) {
    const response = await fetch(url,{redirect:'error',signal:AbortSignal.timeout(90000)});
    if (response.status !== 200 || !response.body)
        throw Object.assign(new Error(id + ' HTTP ' + response.status),{status:response.status});
    const pieces = [];
    let length = 0;
    for await (const piece of response.body) {
        length += piece.length;
        if (length > 128*1024*1024) throw new Error('Unexpected size ' + id);
        pieces.push(piece);
    }
    return Buffer.concat(pieces);
}

async function fromCatalogue(page,id,url) {
    // The landing page can drop earlier editions. The profile keeps their original
    // NATO URLs. Require the current edition to still be linked on the source page.
    if (id === profile.framework && !await page.locator('a[href]').evaluateAll((links,expected) =>
            links.some(a => a.href.split(/[?#]/)[0] === expected),url))
        throw new Error('Public framework link missing for ' + id);
    // Fetch in the publication's origin. No automatic multi-file browser downloads.
    const encoded = await page.evaluate(async expected => {
        if (new URL(expected).origin !== location.origin) throw new Error('Cross-origin publication');
        const response = await fetch(expected,{redirect:'manual',signal:AbortSignal.timeout(90000)});
        if (response.status !== 200) return {status:response.status};
        if (Number(response.headers.get('content-length')) > 128*1024*1024) throw new Error('Oversized file');
        const blob = await response.blob();
        if (blob.size > 128*1024*1024) throw new Error('Oversized file');
        return new Promise((resolve,reject) => {
            const reader = new FileReader();
            reader.onload = () => resolve(reader.result.split(',')[1]);
            reader.onerror = () => reject(reader.error);
            reader.readAsDataURL(blob);
        });
    },url);
    if (typeof encoded !== 'string')
        throw Object.assign(new Error('HTTP ' + encoded.status),{status:encoded.status});
    return Buffer.from(encoded,'base64');
}

async function collect(page) {
    const failures = [];
    for (const {id,edition,url} of profile.publications) {
        try {
            await collectOne(page,id,edition,url);
        } catch (error) {
            const missing = unavailable[id];
            if (verifyPublished && !expected[id] && missing?.edition === edition && missing.url === url &&
                    error.status === 404 && missing.httpStatus === 404) {
                console.error('::warning::' + id + ' is still unavailable (HTTP 404). No digest verified.');
                continue;
            }
            failures.push(id + ' ' + error.message);
            console.error('Reference unavailable',id,error.message);
        }
    }
    if (verifyPublished && (!expected[profile.framework] ||
            result.length !== Object.keys(expected).length ||
            result.length + Object.keys(unavailable).length !== profile.publications.length))
        failures.push('The reference inventory is incomplete');
    process.stdout.write(JSON.stringify(result,null,2) + '\n');
    if (failures.length) throw new Error(failures.join(', '));
}

async function collectOne(page,id,edition,url) {
    if (!/^[a-z0-9._-]+$/i.test(id) ||
        !/^https:\/\/www\.nato\.int\/content\/dam\/nato\/webready\/documents\/publications-and-reports\/[a-z0-9._-]+\.pdf$/i.test(url))
        throw new Error('Unexpected reference ' + id);
    const bytes = page ? await fromCatalogue(page,id,url) : await download(id,url);
    const length = bytes.length;
    if (length > 128*1024*1024) throw new Error('Unexpected size ' + id);
    if (bytes.toString('latin1',0,5) !== '%PDF-' || !bytes.subarray(-2048).includes('%%EOF'))
        throw new Error('Invalid PDF ' + id);
    const sha256 = createHash('sha256').update(bytes).digest('hex');
    if (verifyPublished) {
        const pin = expected[id];
        if (!pin) throw new Error('Publication available again. Check the edition and record its digest.');
        if (pin.url !== url || pin.edition !== edition || pin.sha256 !== sha256)
            throw new Error('Published edition or checksum changed');
    }
    if (hashes.has(sha256)) throw new Error('Duplicate document ' + id);
    hashes.add(sha256);
    await writeFile(join(target,id + '.pdf'),bytes,{flag:'wx',mode:0o600});
    console.error(id, length, sha256);
    result.push({id,edition,url,length,sha256});
}

if (process.argv[3] === '--browser') {
    const {chromium} = await import('playwright');
    const browser = await chromium.launch({channel:'chrome',headless:true});
    try {
        const page = await browser.newPage();
        const response = await page.goto(pageUrl,{waitUntil:'domcontentloaded',timeout:60000});
        if (!response?.ok() || new URL(page.url()).origin !== new URL(pageUrl).origin)
            throw new Error('NATO publication page HTTP ' + response?.status());
        await collect(page);
    } finally {
        await browser.close();
    }
} else {
    await collect(null);
}
