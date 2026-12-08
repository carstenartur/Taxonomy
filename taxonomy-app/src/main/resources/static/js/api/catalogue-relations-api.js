/* Explicit catalogue preparation; all writes remain administrator operations. */
window.TaxonomyCatalogueRelationsApi = (function () {
    'use strict';
    const base = '/api/admin/catalogue-relations/preparations';
    const request = (path, init, options) => window.TaxonomyApiClient.request(base + path, init,
        Object.assign({selectedRepository:false, retries:0, acceptedStatuses:[400,404,409,422,503]}, options));
    return Object.freeze({
        release: () => request('/release', {method:'GET',cache:'no-store'}),
        latest: () => request('', {method:'GET',cache:'no-store'}),
        read: id => request('/' + encodeURIComponent(id), {method:'GET',cache:'no-store'}),
        outcomes: (id, outcome, offset) => request('/' + encodeURIComponent(id) + '/outcomes?'
            + new URLSearchParams({outcome,offset,limit:25}), {method:'GET',cache:'no-store'}),
        create: body => request('', {method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)},
            {timeoutMillis:180000}),
        advance: id => request('/' + encodeURIComponent(id) + '/advance', {method:'POST'}, {timeoutMillis:180000})
    });
}());
