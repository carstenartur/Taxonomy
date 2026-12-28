import {readFileSync} from 'node:fs';
import {prepare,compile} from './prepare.mjs';
import {checkProfile} from './checks.mjs';
import {inspect,fromAnalysis,compose,lookup} from '../../taxonomy-app/src/main/resources/static/architecture-guidance/model.js';

const read = path => JSON.parse(readFileSync(new URL(path,import.meta.url),'utf8'));
const data = '../../taxonomy-knowledge/src/main/resources/data/';
const profile = read('profiles/naf41.json');
const coverage = read(data + 'catalogue-release-coverage-v1.json');
const pack = read(data + 'prepared-catalogue-relations-v1.json');
console.log('Profile checks passed', checkProfile({profile,coverage,pack,prepare,compile,inspect,compose,fromAnalysis,lookup}));
