import {checkPanel} from './panel-check.mjs';
import {render} from '../../taxonomy-app/src/main/resources/static/architecture-guidance/panel.js';
import {readFileSync} from 'node:fs';
import {prepare,compile} from './prepare.mjs';
import {checkProfile} from './checks.mjs';
import {exercise} from './scenario-checks.mjs';
import {score,compare} from './score.mjs';
import {sequence} from '../../taxonomy-app/src/main/resources/static/architecture-guidance/sequence.js';
import {checkedGraph,inspect,fromAnalysis,compose,lookup} from '../../taxonomy-app/src/main/resources/static/architecture-guidance/model.js';

const read = path => JSON.parse(readFileSync(new URL(path,import.meta.url),'utf8'));
const data = '../../taxonomy-knowledge/src/main/resources/data/';
const profile = read('profiles/naf41.json');
const coverage = read(data + 'catalogue-release-coverage-v1.json');
const pack = read(data + 'prepared-catalogue-relations-v1.json');
console.log('Profile checks passed', checkProfile({profile,coverage,pack,prepare,compile,inspect,compose,fromAnalysis,lookup}));

const scenario = '../../docs/testing/search-and-rescue/';
const input = readFileSync(new URL(scenario+'requirement.txt',import.meta.url),'utf8');
const oracle = read(scenario+'oracle.json');
const results = exercise({profile,sequence,inspect,checkedGraph,score,compare,input,oracle});
if (JSON.stringify(results) !== JSON.stringify(read(scenario+'component-results.json'))) throw new Error('SAR drift');
console.log('SAR component and negative tests passed');
checkPanel(render,compile(profile,prepare(profile,coverage,pack)),input);
console.log('Panel text and selection checks passed');
