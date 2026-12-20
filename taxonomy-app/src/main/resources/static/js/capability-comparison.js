(() => {
    'use strict';
    const panel = document.getElementById('capabilityComparison');
    const form = panel.querySelector('form');
    const input = form.querySelector('textarea');
    const output = panel.querySelector('pre');
    const inbox = {organisation: 'A', capability: 'Mail', service: 'Inbox', owner: 'IT',
        reference: 'DA-example', prerequisites: ['Login']};
    const login = {...inbox, capability: 'Identity', service: 'Login', prerequisites: []};
    const shared = {...inbox, organisation: 'B'};
    input.value = JSON.stringify({current: [login, inbox, {...shared, service: 'Local'}],
        target: [login, inbox, shared]}, null, 2);
    input.addEventListener('input', () => { output.textContent = ''; });
    form.addEventListener('submit', async event => {
        event.preventDefault();
        input.readOnly = true;
        form.querySelector('button').disabled = true;
        output.textContent = '…';
        try {
            const report = await window.ArchitectureWorkbenchApi.compareCapabilities(JSON.parse(input.value));
            output.textContent = [output.dataset.order, report.migrationOrder.join(' → '),
                ...report.findings, JSON.stringify({current: report.current, target: report.target}, null, 2)].join('\n');
        } catch {
            output.textContent = output.dataset.error;
        } finally {
            form.querySelector('button').disabled = false;
            input.readOnly = false;
        }
    });
})();
