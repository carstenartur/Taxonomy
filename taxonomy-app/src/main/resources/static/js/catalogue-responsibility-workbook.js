/* Review one Excel import against the directory's exact workspace revision. */
(function () {
    'use strict';

    function create({root, api, t, onStale, onAccepted}) {
        const el = name => root.querySelector('#catalogueWorkbook' + name);
        const text = (key, ...args) => t('responsibility.xlsx.' + key, ...args);
        const file = el('File'), id = el('Id'), unit = el('Unit'), header = el('Header');
        const skipUnknown = el('SkipUnknown');
        const review = el('Review'), apply = el('Apply'), status = el('Status');
        let directory, sheet, request, command, applying = false;

        function updateControls() {
            file.disabled = id.disabled = unit.disabled = header.disabled = skipUnknown.disabled = applying;
            review.disabled = applying || Boolean(request) || !sheet || !unit.value || id.value === unit.value;
            apply.disabled = applying || !command;
        }

        function discardReview() {
            request?.abort();
            request = command = null;
            el('Result').hidden = true;
            status.textContent = '';
            updateControls();
        }

        function reset() {
            directory = sheet = null;
            applying = false;
            root.hidden = el('Import').hidden = el('Mapping').hidden = true;
            el('Download').removeAttribute('href');
            file.value = '';
            skipUnknown.checked = false;
            discardReview();
        }

        function bind(view, stand) {
            directory = view;
            el('Download').href = api.catalogueWorkbookUrl(view.context, stand);
            root.hidden = false;
            el('Import').hidden = !view.editable;
        }

        function createNode(tag, value) {
            const node = root.ownerDocument.createElement(tag);
            node.textContent = value;
            return node;
        }

        function columnName(index) {
            let name = '';
            for (let n = index + 1; n > 0; n = Math.floor((n - 1) / 26)) {
                name = String.fromCharCode(65 + ((n - 1) % 26)) + name;
            }
            return name;
        }

        function showRows() {
            // A sparse sheet can reach Excel column XFD. Keep the sample readable and always include both choices.
            const visible = new Set([Number(id.value), Number(unit.value)].filter(col => col < sheet.columnCount));
            for (let col = 0; col < sheet.columnCount && visible.size < 12; col++) {
                if (sheet.rows.some(row => row.cells[col])) visible.add(col);
            }
            const columns = [...visible].sort((a, b) => a - b);
            const headings = createNode('tr', '');
            headings.append(createNode('th', text('row')));
            for (const col of columns) headings.append(createNode('th', columnName(col)));
            el('Columns').replaceChildren(headings);
            el('Rows').replaceChildren(...sheet.rows.map(({rowNumber, cells}) => {
                const row = createNode('tr', '');
                row.append(createNode('th', rowNumber));
                for (const col of columns) row.append(createNode('td', cells[col] || ''));
                return row;
            }));
        }

        function showSheet(result) {
            sheet = result;
            el('Sheet').textContent = text('sample', result.sheetName);
            id.replaceChildren();
            unit.replaceChildren();
            const first = result.rows[0]?.cells || [];
            // Fill off-DOM so a very wide sheet does not reflow the select for every column.
            const choices = root.ownerDocument.createDocumentFragment();
            for (let col = 0; col < result.columnCount; col++) {
                const letter = columnName(col);
                choices.append(new Option(first[col] ? letter + ' · ' + first[col] : letter, String(col)));
            }
            id.append(choices.cloneNode(true));
            unit.append(choices);
            const knownId = first.findIndex(value => /^(taxonomy[ -]?id|taxonomie[ -]?id)$/i.test(value.trim()));
            const knownUnit = first.findIndex(value => /^(organi[sz]ation|organisationselement|organizational unit)$/i.test(value.trim()));
            id.value = String(knownId >= 0 ? knownId : 0);
            const otherColumn = id.value === '0' ? 1 : 0;
            unit.value = String(knownUnit >= 0 && knownUnit !== Number(id.value) ? knownUnit : otherColumn);
            // Imported spreadsheets without recognizable headings must keep their first data row.
            header.checked = knownId >= 0;
            showRows();
            el('Mapping').hidden = false;
            status.textContent = result.columnCount < 2 ? text('missingColumn') : '';
        }

        function list(name, items) {
            const target = el(name);
            target.replaceChildren(...items.map(value => createNode('li', value)));
            target.hidden = !items.length;
        }

        function showReview(result) {
            status.textContent = text('summary', result.changed, result.unchanged, result.newOrganizations.length,
                result.issues.length);
            list('Units', result.newOrganizations.map(title => text('createUnit', title)));
            const sample = el('ChangeSample');
            sample.textContent = text('changes', result.changes.length, result.changed);
            sample.hidden = !result.changes.length;
            list('Changes', result.changes.map(row => row.code + ' → ' + row.organization));
            const skipped = result.skipped || [];
            el('SkippedDetails').hidden = !skipped.length;
            el('SkippedDetails').open = false;
            el('SkippedSummary').textContent = text('skippedSummary', skipped.length);
            list('Skipped', skipped.map(row => text('rowIssue', row.rowNumber,
                text('issue.' + row.code), row.value || '')));
            const unknownIssues = result.issues.filter(issue => issue.code === 'UNKNOWN_TAXONOMY_ID');
            const guidance = [];
            if (unknownIssues.length) guidance.push(text('fixUnknown'));
            if (result.issues.length > unknownIssues.length) guidance.push(text('fix'));
            el('Fix').textContent = guidance.join(' ');
            el('Fix').hidden = !result.issues.length;
            list('Issues', result.issues.map(issue => text('rowIssue', issue.rowNumber,
                text('issue.' + issue.code), issue.value || '')));
            command = result.issues.length ? null : result.command;
            el('NoChanges').hidden = Boolean(command) || Boolean(result.issues.length) || !skipped.length;
            el('Result').hidden = false;
        }

        async function read(action, message, render) {
            const current = new AbortController();
            request = current;
            updateControls();
            status.textContent = text(message);
            try {
                const result = await action(current.signal);
                if (request === current) render(result);
            } catch (error) {
                if (request !== current) return;
                if (!sheet) file.value = '';
                if (error.status === 412) await onStale();
                else status.textContent = error.message || t('responsibility.unavailable');
            } finally {
                if (request === current) {
                    request = null;
                    updateControls();
                }
            }
        }

        file.addEventListener('change', () => {
            if (!directory?.editable || applying) return;
            sheet = null;
            skipUnknown.checked = false;
            el('Mapping').hidden = true;
            discardReview();
            if (file.files[0]) return read(signal => api.inspectCatalogueWorkbook(directory.context, file.files[0], signal),
                'reading', showSheet);
        });
        for (const field of [id, unit, header, skipUnknown]) field.addEventListener('change', () => {
            if (applying) return;
            discardReview();
            if (sheet) showRows();
            if (id.value === unit.value) status.textContent = text('distinct');
            else if (field === skipUnknown) status.textContent = text('reviewAgain');
        });
        review.addEventListener('click', () => {
            if (review.disabled || !directory?.editable) return;
            discardReview();
            const selection = {idColumn: Number(id.value), organizationColumn: Number(unit.value), header: header.checked,
                skipUnknownTaxonomyIds: skipUnknown.checked};
            return read(signal => api.previewCatalogueWorkbook(directory.context, file.files[0], selection, signal),
                'checking', showReview);
        });
        apply.addEventListener('click', async () => {
            if (apply.disabled || !directory?.editable) return;
            const original = directory;
            applying = true;
            updateControls();
            status.textContent = text('applying');
            try {
                const result = await api.execute(command);
                if (original === directory) await onAccepted(result);
            } catch (error) {
                if (original !== directory) return;
                if (error.status === 412) await onStale();
                else status.textContent = error.message || t('responsibility.unavailable');
            } finally {
                if (original === directory) { applying = false; updateControls(); }
            }
        });
        return {bind, reset};
    }

    window.TaxonomyCatalogueWorkbook = {create};
}());
