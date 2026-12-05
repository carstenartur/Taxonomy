import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {readFile} from 'node:fs/promises';
import {pathToFileURL} from 'node:url';
import {DatabaseSync} from 'node:sqlite';

const sha = bytes => createHash('sha256').update(bytes).digest('hex');
const capability = '{30000000-0000-0000-0000-000000000001}';
const role = '{30000000-0000-0000-0000-000000000002}';

export function readLibraryCopy(path,commit) {
    const db = new DatabaseSync(path,{readOnly:true});
    let diagrams,links,objects,qualifiedStereotypes,requirementTags;
    try {
        assert.equal(db.prepare('PRAGMA integrity_check').get().integrity_check,'ok');
        diagrams = db.prepare('select Name, Notes, Diagram_Type, StyleEx from t_diagram order by Name').all();
        assert.deepEqual(diagrams.map(d=>d.Name),['C1-S1 : BIB : Capability to Service Mapping','R7 : BIB : Requirements Derivation']);
        assert.deepEqual(diagrams.map(d=>[d.Diagram_Type,d.StyleEx]),[
            ['Custom','MDGDgm=NAFv4-ADMBw Service Specification Viewpoints::C1-S1 - Capability to Service Mapping;'],
            ['Custom','MDGDgm=NAFv4-ADMBw Requirement Viewpoints::R7 - Requirement Derivation;']]);
        assert(diagrams.every(d=>d.Notes.includes('Taxonomy Git checkpoint '+commit) && d.Notes.includes('ALL_SOURCE_OBJECTS_REPRESENTED')));
        links=db.prepare(`select d.Name diagram,c.Stereotype connector,c.Connector_Type uml,src.Stereotype client,dst.Stereotype supplier,c.Direction direction
            from t_diagramlinks l join t_diagram d on d.Diagram_ID=l.DiagramID join t_connector c on l.ConnectorID=c.Connector_ID
            join t_object src on src.Object_ID=c.Start_Object_ID join t_object dst on dst.Object_ID=c.End_Object_ID
            order by c.Stereotype`).all();
        assert.deepEqual(links.map(r=>[r.diagram.split(' : ')[0],r.connector,r.uml,r.client,r.supplier,r.direction]),[
            ['R7','DerivedFrom','Dependency','FunctionalRequirement','OperationalConstraint','Source -> Destination'],
            ['C1-S1','Exhibits','Abstraction','ServiceSpecification','Capability','Source -> Destination'],
            ['R7','Satisfy','Dependency','OperationalRole','OperationalConstraint','Source -> Destination'],
            ['R7','ToBeRealizedBy','Dependency','FunctionalRequirement','CapabilityConfiguration','Source -> Destination']]);
        objects=db.prepare(`select d.Name diagram,o.Object_Type uml,o.Stereotype stereotype,o.ea_guid guid
            from t_diagramobjects m join t_diagram d on m.Diagram_ID=d.Diagram_ID join t_object o on m.Object_ID=o.Object_ID
            order by d.Name,o.Stereotype`).all();
        assert.deepEqual(objects.map(o=>[o.stereotype,o.uml]),[
            ['Capability','Class'],['ServiceSpecification','Class'],['CapabilityConfiguration','Class'],
            ['FunctionalRequirement','Requirement'],['OperationalConstraint','Class'],['OperationalRole','Part']]);
        const native = db.prepare(`select Stereotype stereo,ea_guid guid from t_object where coalesce(Stereotype,'')!=''
            union all select Stereotype,ea_guid from t_connector`).all();
        const records = db.prepare("select Description from t_xref where Client=? and Name='Stereotypes'");
        for (const x of native) assert(records.all(x.guid).some(r=>r.Description.includes('FQName=NAFv4-ADMBw::'+x.stereo+';')));
        qualifiedStereotypes = native.length;
        assert.equal(qualifiedStereotypes,10);
        assert.equal(objects.find(o=>o.stereotype==='Capability').guid,capability);
        assert.equal(objects.find(o=>o.stereotype==='OperationalRole').guid,role);
        const req=db.prepare("select Note from t_object where Stereotype='FunctionalRequirement'").get();
        assert.equal(req.Note,'Der Auskunftsdienst muss die freigegebenen Öffnungszeiten der Stadtbibliothek anzeigen.');
        requirementTags = Object.fromEntries(db.prepare(`select p.Property,p.Value from t_objectproperties p join t_object o
            on p.Object_ID=o.Object_ID where o.Stereotype='FunctionalRequirement' and
            p.Property in ('Text','Taxonomy.RequirementVersion','Taxonomy.RequirementContentSha256','Taxonomy.SourceRef')`).all().map(p=>[p.Property,p.Value]));
        assert.deepEqual(requirementTags,{'Text':req.Note,'Taxonomy.RequirementVersion':'1',
            'Taxonomy.RequirementContentSha256':sha(req.Note),'Taxonomy.SourceRef':'requirement:BIB-1'});
    } finally { db.close(); }
    return {diagrams:diagrams.map(d=>({name:d.Name,uml:d.Diagram_Type,mdg:d.StyleEx})),objects,links,qualifiedStereotypes,requirementTags};
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
    const [, , qea, receipt] = process.argv;
    assert(qea && receipt,'Provide the native QEA copy and its JSON receipt.');
    const proof=JSON.parse(await readFile(receipt,'utf8'));
    assert.equal(sha(await readFile(qea)),proof.qeaSha256);
    const observed=readLibraryCopy(qea,proof.commit);
    for (const key of Object.keys(observed)) assert.equal(JSON.stringify(observed[key]),JSON.stringify(proof[key]),key);
    console.log(JSON.stringify({source:proof.commit,objects:observed.objects.length,connectors:observed.links.length,
        qualifiedStereotypes:observed.qualifiedStereotypes,integrity:'ok'}));
}
