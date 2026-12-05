import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {mkdir, mkdtemp, readFile, writeFile} from 'node:fs/promises';
import {join} from 'node:path';
import {DatabaseSync} from 'node:sqlite';
import {chromium} from 'playwright';
import {readLibraryCopy} from './read-strict-admbw-copy.mjs';

// Requires a disposable local Taxonomy host with the standalone Sparx export plugin installed.
const base = new URL(process.env.TAXONOMY_QA_BASE_URL || 'http://127.0.0.1:18080');
assert(['localhost','127.0.0.1','[::1]'].includes(base.hostname));
const parent = process.env.TAXONOMY_QA_OUTPUT || 'target/admbw-native-pilot';
await mkdir(parent,{recursive:true});
const output = await mkdtemp(join(parent,'run-'));
const fixture = 'docs/testing/municipal-acceptance/inputs/ADMBW-BIB-001.dsl';
const source = await readFile(fixture,'utf8');
const sha = bytes => createHash('sha256').update(bytes).digest('hex');
const root = '{20000000-0000-0000-0000-000000000001}';
const capability = '{30000000-0000-0000-0000-000000000001}';
const role = '{30000000-0000-0000-0000-000000000002}';
const basisPath = join(output,'synthetic-basis.qea');
const initial = new DatabaseSync(basisPath);
try {
    // Independently authored SQLite schema. All catalogue records and GUIDs are synthetic.
    initial.exec(`
        CREATE TABLE usys_system (Property TEXT, Value TEXT);
        CREATE TABLE t_package (Package_ID INTEGER PRIMARY KEY, Name TEXT, Parent_ID INTEGER, ea_guid TEXT, Notes TEXT, TPos INTEGER);
        CREATE TABLE t_object (Object_ID INTEGER PRIMARY KEY, Object_Type TEXT, Name TEXT, Note TEXT, Package_ID INTEGER, Stereotype TEXT, ea_guid TEXT, ParentID INTEGER, Classifier INTEGER, Classifier_guid TEXT, PDATA1 TEXT, PDATA3 TEXT, Alias TEXT);
        CREATE TABLE t_connector (Connector_ID INTEGER PRIMARY KEY, Connector_Type TEXT, Start_Object_ID INTEGER, End_Object_ID INTEGER, ea_guid TEXT, Name TEXT, Notes TEXT, Stereotype TEXT, Direction TEXT, SourceIsAggregate INTEGER, DestIsAggregate INTEGER);
        CREATE TABLE t_diagram (Diagram_ID INTEGER PRIMARY KEY, Package_ID INTEGER, Name TEXT, Diagram_Type TEXT, ea_guid TEXT, Notes TEXT, StyleEx TEXT);
        CREATE TABLE t_diagramobjects (Diagram_ID INTEGER, Object_ID INTEGER, RectTop INTEGER, RectLeft INTEGER, RectRight INTEGER, RectBottom INTEGER, Sequence INTEGER, ObjectStyle TEXT, Instance_ID INTEGER);
        CREATE TABLE t_diagramlinks (DiagramID INTEGER, ConnectorID INTEGER, Geometry TEXT, Style TEXT, Hidden INTEGER, Instance_ID INTEGER);
        CREATE TABLE t_objectproperties (PropertyID INTEGER PRIMARY KEY, Object_ID INTEGER, Property TEXT, Value TEXT, Notes TEXT, ea_guid TEXT);
        CREATE TABLE t_connectortag (PropertyID INTEGER PRIMARY KEY, ElementID INTEGER, Property TEXT, Value TEXT, Notes TEXT, ea_guid TEXT);
        CREATE TABLE t_xref (XrefID TEXT, Name TEXT, Type TEXT, Client TEXT, Supplier TEXT, Behavior TEXT, Description TEXT, Visibility TEXT);
        INSERT INTO usys_system VALUES ('ProjectGUID','{10000000-0000-0000-0000-000000000000}');
        INSERT INTO t_package VALUES (1,'Library QA',0,'${root}','',0);
        INSERT INTO t_object (Object_ID,Object_Type,Name,Package_ID,Stereotype,ea_guid,ParentID) VALUES
          (10,'Class','Bibliotheksauskunft',1,'Capability','${capability}',0),
          (11,'Part','Bibliotheksauskunft erteilen',1,'OperationalRole','${role}',12),
          (12,'Class','Auskunftsstelle',1,'','{30000000-0000-0000-0000-000000000003}',0);
    `);
    const add = initial.prepare("INSERT INTO t_xref(XrefID,Name,Type,Client,Description) VALUES(?,'Stereotypes','element property',?,?)");
    for (const [guid,type] of [[capability,'Capability'],[role,'OperationalRole']])
        add.run(type,guid,'@STEREO;Name='+type+';FQName=NAFv4-ADMBw::'+type+';@ENDSTEREO;');
} finally { initial.close(); }
const basis = await readFile(basisPath);
const browser = await chromium.launch({headless:true,...(process.env.CHROMIUM_EXECUTABLE ? {executablePath:process.env.CHROMIUM_EXECUTABLE} : {})});
let result;
try {
    const page = await browser.newPage({locale:'de-DE'});
    page.setDefaultTimeout(60000);
    await page.goto(new URL('/?lang=de#analyze',base).href,{waitUntil:'domcontentloaded'});
    if (new URL(page.url()).pathname.includes('login')) {
        await page.locator('[name=username]').fill(process.env.TAXONOMY_QA_USER || 'admin');
        await page.locator('[name=password]').fill(process.env.TAXONOMY_QA_PASSWORD);
        await Promise.all([page.waitForURL(url => !url.pathname.includes('login'),{waitUntil:'domcontentloaded'}),page.locator('button[type=submit]').click()]);
    }
    await page.waitForFunction(() => window.TaxonomyArchitectureWorkflow?.getScope?.()?.workspaceId && window.TaxonomyAnalysisSession?.state?.().ready);
    const scope = await page.evaluate(()=>window.TaxonomyArchitectureWorkflow.getScope());
    const own = await page.evaluate(scope => window.TaxonomyApiClient.sendJson(
        '/api/repositories/' + encodeURIComponent(scope.repositoryId) + '/workspaces',
        {sourceBranch:scope.branch,displayName:'Native ADMBw test ' + Date.now()},'POST',{pinnedWorkspaceId:'',retries:0}),scope);
    assert(own.workspaceId && own.workspaceId !== scope.workspaceId);
    const exact = {repositoryId:own.sourceRepositoryId,workspaceId:own.workspaceId,workspaceScopeKey:own.workspaceId,branch:own.currentBranch};
    await Promise.all([page.waitForNavigation({waitUntil:'domcontentloaded'}),page.evaluate(id=>window.TaxonomyWorkspaceApi.switchWorkspace(id),own.workspaceId)]);
    const url = await page.evaluate(s=>window.TaxonomyArchitectureWorkspaceController.urlFor(new URL(location.href),{kind:'analysis',...s},'/').toString(),exact);
    await page.goto(url,{waitUntil:'domcontentloaded'});
    await page.waitForFunction(id => window.TaxonomyArchitectureWorkflow?.getScope?.()?.workspaceId === id && window.TaxonomyAnalysisSession?.state?.().ready,own.workspaceId);
    result = await page.evaluate(async ({source,root,encoded,scope}) => {
        const client = window.TaxonomyApiClient;
        const policy = {pinnedWorkspaceId:scope.workspaceId,retries:0};
        const pin = new URLSearchParams(scope);
        pin.set('message','Qualify complete library information checkpoint');
        const commitResponse = await client.request('/api/dsl/commit?' + pin, {method:'POST',headers:{'Content-Type':'text/plain;charset=UTF-8'},body:source},policy);
        const saved = await commitResponse.json();
        const commit = saved.commitId;
        if (!/^[a-f0-9]{40}$/.test(commit)) throw Error('No stored Git checkpoint: '+JSON.stringify(saved));
        const params = new URLSearchParams({...scope,commit,projectCode:'BIB'});
        const assessment = await client.getJson('/api/architecture/editor.admbw.json?'+params,policy);
        params.set('rootPackageGuid',root);
        params.set('requireCompleteCoverage','false'); // The commission already requires complete coverage.
        const bytes = Uint8Array.from(atob(encoded),c=>c.charCodeAt(0));
        const post = {method:'POST',headers:{'Content-Type':'application/vnd.sparx.qea'},body:bytes};
        const pre = await client.request('/api/architecture/editor.admbw.qea/preflight?'+params,post,policy);
        const file = await client.request('/api/architecture/editor.admbw.qea?'+params,post,policy);
        return {commit,assessment,preflight:await pre.json(),headers:Object.fromEntries(file.headers),
            content:btoa(Array.from(new Uint8Array(await file.arrayBuffer()),c=>String.fromCharCode(c)).join(''))};
    },{source,root,encoded:basis.toString('base64'),scope:exact});
} finally { await browser.close(); }
const {commit,assessment,preflight,headers} = result;
assert.equal(assessment.commit,commit);
assert.equal(assessment.assessment.requireCompleteCoverage,true);
const coverage = assessment.assessment.coverage;
assert.equal(coverage.status,'ALL_SOURCE_OBJECTS_REPRESENTED');
assert.deepEqual(coverage.omissions,[]);
assert.deepEqual([coverage.elements.represented,coverage.relations.represented,coverage.requirements.represented],[5,1,1]);
for (const view of [assessment.assessment.capabilityToService,assessment.assessment.requirementDerivation]) assert.deepEqual(view.issues,[]);
assert.deepEqual(assessment.qeaIssues,[]);
assert.deepEqual(preflight,{commit,coverage:'ALL_SOURCE_OBJECTS_REPRESENTED'});
assert.equal(headers['x-taxonomy-commit'],commit);
assert.equal(headers['x-taxonomy-source'],'GIT_CHECKPOINT');
assert.equal(headers['x-taxonomy-delivery-coverage'],coverage.status);
assert.equal(headers['content-type'],'application/vnd.sparx.qea');
assert.deepEqual(await readFile(basisPath),basis);
const content = Buffer.from(result.content,'base64');
const path = join(output,'library-checkpoint.qea');
await writeFile(path,content);
const proof = {fixture,sourceSha256:sha(source),commit,coverage,preflight,basisSha256:sha(basis),qeaSha256:sha(content),qeaBytes:content.length,
    source:headers['x-taxonomy-source'],...readLibraryCopy(path,commit)};
await writeFile(join(output,'proof.json'),JSON.stringify(proof,null,2)+'\n');
console.log(JSON.stringify({output,...proof}));
