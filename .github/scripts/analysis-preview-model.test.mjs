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
