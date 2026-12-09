/* Explicit catalogue preparation; all writes remain administrator operations. */
window.TaxonomyCatalogueRelationsApi = (function () {
    'use strict';
    const base = '/api/admin/catalogue-relations/preparations';
    const request = (path, init, options) => window.TaxonomyApiClient.request(base + path, init,
        Object.assign({selectedRepository:false, retries:0, acceptedStatuses:[400,404,409,422,503]}, options));
    // The release and saved preparation statuses belong to the installation across workspace navigation.
    const sharedRead = path => request(path, {method:'GET',cache:'no-store'}, {workspaceScoped:false,contextSensitive:false});
    return Object.freeze({
        release: () => sharedRead('/release'),
        latest: () => sharedRead(''),
        read: id => sharedRead('/' + encodeURIComponent(id)),
        outcomes: (id, outcome, offset) => sharedRead('/' + encodeURIComponent(id) + '/outcomes?'
            + new URLSearchParams({outcome,offset,limit:25})),
        create: body => request('', {method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)},
            {timeoutMillis:180000}),
        advance: id => request('/' + encodeURIComponent(id) + '/advance', {method:'POST'}, {timeoutMillis:180000})
    });
}());
