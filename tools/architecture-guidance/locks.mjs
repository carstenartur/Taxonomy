import {existsSync, readFileSync} from 'node:fs';

// Each profile owns the edition bindings for its published references.
// prepare() checks publication IDs, URLs, editions and digest format before use.
export function publishedLocks(profile) {
    if (typeof profile.id !== 'string' || !/^[a-z0-9][a-z0-9._-]*$/i.test(profile.id))
        throw new Error('Invalid profile identifier');
    const file = new URL('locks/' + profile.id + '.json', import.meta.url);
    if (!existsSync(file)) return {};
    const locks = JSON.parse(readFileSync(file, 'utf8'));
    if (!locks || typeof locks !== 'object' || Array.isArray(locks) ||
            Object.keys(locks).some(id => !profile.publications.some(p => p.id === id)))
        throw new Error('Unexpected lock entry in ' + profile.id);
    return locks;
}
