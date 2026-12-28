// Explicit acquisition outside the application. Only hashes and public source identifiers go to CI logs.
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
const pageUrl = 'https://www.nato.int/en/about-us/organization/nato-structure/digital-policy-committee-dpc/nato-architecture-framework-version';

async function download(id,url) {
    const response = await fetch(url,{redirect:'error',signal:AbortSignal.timeout(90000)});
    if (response.status !== 200 || !response.body) throw new Error(id + ' HTTP ' + response.status);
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
    const [download] = await Promise.all([
        page.waitForEvent('download',{timeout:90000}),
        page.evaluate(expected => {
            if (new URL(expected).origin !== location.origin) throw new Error('Cross-origin publication');
            const anchor = document.createElement('a');
            anchor.href = expected;
            anchor.download = 'publication.pdf';
            document.body.appendChild(anchor);
            anchor.click();
            anchor.remove();
        },url)
    ]);
    if (download.url().split(/[?#]/)[0] !== url) throw new Error('Unexpected download URL for ' + id);
    const path = await download.path();
    if (!path) throw new Error(id + ' download failed');
    return readFile(path);
}

async function collect(page) {
    for (const {id,edition,url} of profile.publications) {
        if (!/^[a-z0-9._-]+$/i.test(id) ||
            !/^https:\/\/www\.nato\.int\/content\/dam\/nato\/webready\/documents\/publications-and-reports\/[a-z0-9._-]+\.pdf$/i.test(url))
            throw new Error('Unexpected reference ' + id);
        const bytes = page ? await fromCatalogue(page,id,url) : await download(id,url);
        const length = bytes.length;
        if (length > 128*1024*1024) throw new Error('Unexpected size ' + id);
        if (bytes.toString('latin1',0,5) !== '%PDF-' || !bytes.subarray(-2048).includes('%%EOF'))
            throw new Error('Invalid PDF ' + id);
        const sha256 = createHash('sha256').update(bytes).digest('hex');
        if (hashes.has(sha256)) throw new Error('Duplicate document ' + id);
        hashes.add(sha256);
        await writeFile(join(target,id + '.pdf'),bytes,{flag:'wx',mode:0o600});
        console.error(id, length, sha256);
        result.push({id,edition,url,length,sha256});
    }
    process.stdout.write(JSON.stringify(result,null,2) + '\n');
}

if (process.argv[3] === '--browser') {
    const {chromium} = await import('playwright');
    const browser = await chromium.launch({channel:'chrome',headless:true});
    try {
        const page = await browser.newPage({acceptDownloads:true});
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
