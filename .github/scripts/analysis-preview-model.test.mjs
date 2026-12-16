import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import vm from 'node:vm';

function fixture() {
    const window={};
    vm.runInNewContext(readFileSync(new URL('../../taxonomy-app/src/main/resources/static/js/core/taxonomy-preview-model.js',import.meta.url),'utf8'),{window});
    const nodes=[
        {code:'UA',taxonomyRoot:'UA',nameEn:'Applications',nameDe:'Anwendungen',architectureCandidate:false,score:null},
        {code:'UA-1',parentCode:'UA',taxonomyRoot:'UA',nameEn:'Records',nameDe:'Akten',architectureCandidate:true,score:81,sourceOrder:4},
        {code:'CR-1',taxonomyRoot:'CR',nameEn:'Archive',nameDe:'Archiv',architectureCandidate:true,score:null,retrievalProvenance:'PREPARED_RELATION'},
        {code:'IP-1',taxonomyRoot:'IP',nameEn:'Document',architectureCandidate:true,score:75}
    ];
    const recorded={sourceCode:'UA-1',targetCode:'CR-1',relationType:'USES',status:'accepted',provenance:'Catalogue'};
    const hypothesis={id:'hyp-1',preparationId:'prep-1',sourceCode:'UA-1',targetCode:'CR-1',relationType:'USES',
        rationale:'Retain records',conditions:['Only with consent'],evidence:[{code:'UA-1',field:'descriptionEn',quote:'Retain <records> exactly.'}]};
    const data={method:'CATALOGUE_HYBRID',catalogueRevision:'cat-1',semanticRevision:7,nodes,
        relationships:[recorded,{sourceCode:'UA-1',targetCode:'IP-1',relationType:'PRODUCES'}],
        preparedFocus:{complete:false,hypotheses:[hypothesis]},associations:[{sourceCode:'UA-1',targetCode:'IP-1',sharedTerms:['records']}]};
    const options={roots:['UA','CR'],sourceKey:'workspace-a/model-7',textVersion:12,language:'de'};
    return {api:window.TaxonomyPreviewModel,data,options};
}

test('one preview projection scopes every surface and excludes path wrappers from architecture candidates',()=>{
    const {api,data,options}=fixture(),model=api.create(data,options);
    assert.deepEqual(Array.from(model.nodes,n=>n.code),['UA','UA-1','CR-1']);
    assert.deepEqual(Array.from(model.includedElements,n=>n.nodeCode),['UA-1','CR-1']);
    assert.equal(model.includedElements[0].title,'Akten');
    assert.equal(model.relationships.length,1);assert.equal(model.associations.length,0);
    assert.equal(model.includedRelationships.length,1);assert.equal(model.preparedFocus.complete,false);
    assert.equal(model.sourceKey,options.sourceKey);assert.equal(model.textVersion,12);
    assert.equal(model.includedElements[0].localMatchScore,81);
    assert.equal(model.includedElements[1].localMatchScore,null);
    assert.equal(model.includedElements[1].assessedRelevance,null);
    assert.equal(model.includedElements[1].retrievalProvenance,'PREPARED_RELATION');
});

test('local reasons use admitted terms and exact role passages before any review', () => {
    const {api,data,options} = fixture(), requirement = '📄 Retain <records>.';
    const exactText = 'Retain <records>', start = requirement.indexOf(exactText);
    data.architectureFragments = [{id:'ARCHIVE_TRANSFER',status:'SUGGESTED',candidates:[{code:'UA-1',role:'transfer'}],
        roles:[{id:'transfer',evidence:{start,end:start+exactText.length,exactText}}]}];
    const explain = (text, roots) => {
        const item = api.create(data,{...options,requirement:text,roots}).includedElements.find(n => n.nodeCode === 'UA-1');
        return JSON.stringify(api.reasonRows(item,key => key));
    };
    assert.match(explain(requirement,[]),/reason.terms.*records.*ARCHIVE_TRANSFER.*Retain <records>.*reason.unreviewed/);
    assert.doesNotMatch(explain('Another demand',['UA']),/reason.terms|Retain <records>/);
});

test('graph projection retains both evidence kinds, literal quotes and explicit bidirectionality',()=>{
    const {api,data,options}=fixture();
    data.relationships.push({sourceCode:'CR-1',targetCode:'UA-1',relationType:'ASSOCIATED_WITH',bidirectional:true});
    const model=api.create(data,options),edge=model.includedRelationships.find(e=>e.relationType==='USES');
    assert.deepEqual(Array.from(edge.previewEvidence,e=>e.kind),['RECORDED','PREPARED']);
    assert.equal(edge.previewEvidence[0].status,'accepted');
    assert.equal(edge.previewEvidence[1].conditions[0],'Only with consent');
    assert.equal(edge.previewEvidence[1].evidence[0].quote,'Retain <records> exactly.');
    assert.equal(model.includedRelationships.find(e=>e.relationType==='ASSOCIATED_WITH').bidirectional,true);
    const changed=api.create({...data,relationships:[...data.relationships].reverse()},options);
    assert.deepEqual(Array.from(model.includedRelationships,e=>e.id).sort(),Array.from(changed.includedRelationships,e=>e.id).sort());
});

test('projection is immutable and cannot be changed through its original response or nested evidence',()=>{
    const {api,data,options}=fixture(),model=api.create(data,options);
    assert.ok(Object.isFrozen(model));assert.ok(Object.isFrozen(model.nodes[1]));
    assert.ok(Object.isFrozen(model.includedRelationships[0].previewEvidence[1].conditions));
    data.nodes[1].nameDe='Changed';data.preparedFocus.hypotheses[0].conditions[0]='Changed';
    assert.equal(model.includedElements[0].title,'Akten');
    assert.equal(model.preparedFocus.hypotheses[0].conditions[0],'Only with consent');
});

test('current assessments update independently of local matches and can be revoked without changing source identity',()=>{
    const {api,data,options}=fixture(),model=api.create(data,options);
    const reviewed=api.withAssessments(model,{'UA-1':{label:'Reviewed rejection',relevance:0},'CR-1':{label:'Supported',relevance:0.8}});
    assert.equal(reviewed.includedElements[0].assessedRelevance,0);
    assert.equal(reviewed.includedElements[0].localMatchScore,81);
    assert.equal(reviewed.includedElements[1].localMatchScore,null);
    assert.equal(reviewed.includedElements[1].assessmentLabel,'Supported');
    assert.equal(model.includedElements[1].assessmentLabel,null);
    const stale=api.withAssessments(reviewed,{});
    assert.equal(stale.sourceKey,reviewed.sourceKey);assert.equal(stale.textVersion,reviewed.textVersion);
    assert.ok(stale.includedElements.every(n=>n.assessedRelevance===null && n.assessmentLabel===null));
});

test('prepared edges and vocabulary cannot escape the selected endpoint cohort',()=>{
    const {api,data,options}=fixture();
    const model=api.create(data,{...options,roots:['UA']});
    assert.equal(model.includedElements.length,1);assert.equal(model.includedRelationships.length,0);
    assert.equal(model.relationships.length,0);assert.equal(model.preparedFocus.hypotheses.length,0);
    assert.equal(model.associations.length,0);
});

test('open assessments use typed status, preserve unknowns and revoke a former zero assessment',()=>{
    const {api,data,options}=fixture(),model=api.create(data,{...options,roots:[]});
    const reviewed=api.withAssessments(model,{
        'UA-1':{state:'REJECTED',label:'Unreviewed is only a translation',relevance:0},
        'CR-1':{state:'QUESTIONED',label:'Needs a decision'},
        'IP-1':{state:'unexpected',label:'Supported',relevance:0.8}
    });
    const open=api.perspective(reviewed,'open');
    assert.deepEqual(Array.from(open.includedElements,n=>n.nodeCode),['CR-1']);
    assert.equal(open.perspective.unknownAssessments,1);
    assert.equal(open.perspective.totalNodes,3);
    assert.equal(open.sourceKey,model.sourceKey);
    const stale=api.perspective(api.withAssessments(reviewed,{}),'open');
    assert.equal(stale.includedElements.length,3);
    assert.ok(stale.includedElements.every(n=>n.assessmentState==='UNREVIEWED'));
    assert.equal(reviewed.includedElements[0].assessedRelevance,0);
});

test('conditional perspective keeps exact directed evidence, endpoints and tree ancestry within scope',()=>{
    const {api,data,options}=fixture();
    data.relationships.push({sourceCode:'CR-1',targetCode:'UA-1',relationType:'USES',conditions:[]});
    const model=api.create(data,options),view=api.perspective(model,'conditions');
    assert.deepEqual(Array.from(view.nodes,n=>n.code),['UA','UA-1','CR-1']);
    assert.equal(view.includedRelationships.length,1);
    assert.equal(view.includedRelationships[0].sourceCode,'UA-1');
    assert.equal(view.includedRelationships[0].targetCode,'CR-1');
    assert.equal(view.includedRelationships[0].previewEvidence.length,2);
    assert.equal(view.preparedFocus.hypotheses[0].conditions[0],'Only with consent');
    assert.equal(view.perspective.complete,false);
    assert.ok(Object.isFrozen(view));
    assert.equal(model.includedRelationships.length,2,'Choosing a perspective must not mutate admitted evidence');
    assert.equal(api.perspective(api.create(data,{...options,roots:['UA']}),'conditions').includedElements.length,0);
});

test('missing conditions differ from explicitly empty conditions and do not become a false match',()=>{
    const {api,data,options}=fixture();
    data.preparedFocus.hypotheses=[];
    data.relationships.push({sourceCode:'CR-1',targetCode:'UA-1',relationType:'USES',conditions:['  ']});
    const view=api.perspective(api.create(data,options),'conditions');
    assert.equal(view.includedElements.length,0);
    assert.equal(view.includedRelationships.length,0);
    assert.equal(view.perspective.unknownConditions,1);
    assert.equal(view.perspective.totalRelationships,2);
});

test('a reviewed candidate needed as an ancestor stays a path wrapper in the open perspective',()=>{
    const {api,data,options}=fixture();
    data.nodes.push({code:'UA-2',parentCode:'UA-1',taxonomyRoot:'UA',nameEn:'Child',architectureCandidate:true,score:12});
    const model=api.withAssessments(api.create(data,options),{'UA-1':{state:'SUPPORTED'}});
    const view=api.perspective(model,'open');
    assert.ok(view.nodes.some(n=>n.code==='UA-1' && !n.architectureCandidate && n.perspectiveContext));
    assert.ok(!view.includedElements.some(n=>n.nodeCode==='UA-1'));
    assert.ok(view.includedElements.some(n=>n.nodeCode==='UA-2'));
});

test('the fragment view admits suggested C3 roles and only their recorded directed edges', () => {
    const {api,data,options}=fixture();
    const edge=data.relationships[0];
    data.architectureFragments=[
        {status:'SUGGESTED',candidates:[{code:'UA-1'},{code:'CR-1'}],recordedRelationships:[]},
        {status:'INCOMPLETE',candidates:[{code:'UA'}],recordedRelationships:[edge]}];
    let view=api.perspective(api.create(data,options),'fragments');
    assert.deepEqual(Array.from(view.includedElements,x=>x.nodeCode),['UA-1','CR-1']);
    assert.equal(view.includedRelationships.length,0);
    data.architectureFragments[0].recordedRelationships.push(edge);
    view=api.perspective(api.create(data,options),'fragments');
    assert.equal(view.includedRelationships.length,1);
    assert.equal(view.includedRelationships[0].previewEvidence.every(e=>e.kind==='RECORDED'),true);
    assert.equal(view.preparedFocus.hypotheses.length,0);
    assert.equal(view.associations.length,0);
});

test('fragment roles gain verified links without borrowing unrelated recorded or prepared evidence', () => {
    const {api,data,options}=fixture();
    data.architectureFragments=[{status:'SUGGESTED',candidates:[{code:'UA-1'},{code:'CR-1'}],recordedRelationships:[]}];
    const model=api.create(data,{...options,roots:[]});
    const edge={contribution:{source:{id:'UA-1'},text:'Preserve',quote:'file'},target:{id:'CR-1'},type:'USES',direction:'OUTGOING',
        evidence:{targetId:'CR-1',outcome:'VERIFIED',rationale:'Required for retention',necessity:'REQUIRED'}};
    const findings=[edge,{...edge,direction:'INCOMING'}, {...edge,target:{id:'IP-1'},evidence:{...edge.evidence,targetId:'IP-1'}}];
    for (const provisional of [true,false]) {
        const updated=api.withAssessments(model,{},findings,provisional);
        const view=api.perspective(updated,'fragments');
        assert.deepEqual(Array.from(view.includedElements,item=>item.nodeCode),['UA-1','CR-1']);
        assert.deepEqual(Array.from(view.includedRelationships,item=>item.sourceCode),['UA-1','CR-1']);
        for (const item of view.includedRelationships) {
            assert.deepEqual(Array.from(item.previewEvidence,entry=>entry.kind),['REVIEWED']);
            assert.equal(item.previewEvidence[0].provisional,provisional);
            assert.equal(item.previewEvidence[0].reviewedSource,'UA-1');
            assert.equal(item.previewEvidence[0].reviewedTarget,'CR-1');
        }
        assert.equal(view.relationships.length,0);
        assert.equal(view.preparedFocus.hypotheses.length,0);
        assert.equal(api.perspective(api.withAssessments(updated,{}),'fragments').includedRelationships.length,0);
    }
    data.architectureFragments[0].recordedRelationships.push(data.relationships[0]);
    const combined=api.perspective(api.withAssessments(api.create(data,options),{},findings),'fragments');
    assert.deepEqual(Array.from(combined.includedRelationships[0].previewEvidence,item=>item.kind),['RECORDED','REVIEWED']);
});

test('branch shares sum direct candidate weight once and switch to recorded contributions without inventing relevance', () => {
    const {api,data,options}=fixture();
    data.nodes.push({code:'UA-2',parentCode:'UA',taxonomyRoot:'UA',nameEn:'Other records',architectureCandidate:true,score:27});
    const model=api.create(data,options),local=api.previewShares(model);
    assert.equal(local.kind,'local');
    assert.equal(local.shares.get('UA'),100);
    assert.equal(local.shares.get('UA-1'),75);
    assert.equal(local.shares.get('UA-2'),25);
    assert.equal(local.shares.get('CR-1'),0);
    const reviewed=api.withAssessments(model,{'UA-1':{state:'SUPPORTED',contributions:[{text:'One'}]},
        'UA-2':{state:'SUPPORTED',contributions:[{text:'Two'},{text:'Three'},{text:'Four'}]}});
    const shares=api.previewShares(reviewed);
    assert.equal(shares.kind,'contributions');
    assert.equal(shares.shares.get('UA-1'),25);
    assert.equal(shares.shares.get('UA-2'),75);
    assert.ok(reviewed.includedElements.every(node=>node.assessedRelevance===null));
    assert.equal(reviewed.includedElements.find(node=>node.nodeCode==='UA-1').localMatchScore,81);
    assert.equal(api.previewShares(api.withAssessments(reviewed,{})).kind,'local');
});

test('ranked and live sources share directional identity and a related direct hit retains its rank',()=>{
    const {api,data,options}=fixture();
    const [edge]=data.relationships;
    const hybrid=api.fromRankedHits([{code:'UA-1', nameEn:'Records'},{code:'CR-1'}],[edge],data.nodes,options);
    const live=api.create(data,options);
    assert.equal(hybrid.includedRelationships[0].id,live.includedRelationships[0].id);
    assert.notEqual(api.edgeKey(edge),api.edgeKey({...edge,bidirectional:true}));
    assert.notEqual(api.edgeKey(edge),api.edgeKey({...edge,sourceCode:edge.targetCode,targetCode:edge.sourceCode}));
    assert.equal(api.hitKind(hybrid.includedElements[1]),'direct');
    assert.equal(hybrid.includedElements[1].searchRank,2);
    assert.equal(hybrid.includedElements[1].title,'Archiv');
    assert.equal(hybrid.includedElements[1].localMatchScore,null);
    assert.equal(data.nodes[1].searchRank,undefined);
});

test('catalogue-only conditions retain their quotes and preparation in provisional and final views',()=>{
    const {api,data,options}=fixture();
    const model=api.create({nodes:data.nodes},options);
    const origin={hypothesis:{id:'hyp-1',preparationId:'prep-7',conditions:['Explicit consent']},
        applicability:[{conditionIndex:0,disposition:'SATISFIED',requirementQuote:'I consent',rationale:'Recorded in writing'}]};
    const edge={contribution:{source:{id:'CR-1'}},target:{id:'UA-1'},direction:'INCOMING',type:'USES',
        evidence:{targetId:'UA-1',outcome:'VERIFIED',preparedEvidence:[origin]}};
    for (const provisional of [true,false]) {
        const view=api.withAssessments(model,{},[edge],provisional);
        const [related]=api.perspective(view,'conditions').includedRelationships;
        const [review]=related.previewEvidence;
        assert.equal(review.provisional,provisional);
        assert.deepEqual(Array.from(api.preparedRows(review,key=>key),row=>row[1]),
            ['hyp-1','prep-7','Explicit consent','ui.enum.SATISFIED','I consent','Recorded in writing']);
        assert.equal(Object.isFrozen(origin.applicability),false);
    }
    origin.hypothesis.targetCode='elsewhere';
    assert.equal(api.perspective(api.withAssessments(model,{},[edge]),'conditions').includedRelationships.length,0);
});
