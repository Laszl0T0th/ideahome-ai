const filters = document.querySelector('.filters');
if (filters) {
    const rows = [...document.querySelectorAll('.case')];
    const query = document.querySelector('#query');
    const language = document.querySelector('#language');
    const result = document.querySelector('#result');
    const count = document.querySelector('#count');
    function filterCases() {
        const term = query.value.toLowerCase().trim();
        let visible = 0;
        for (const row of rows) {
            const hit = row.dataset.hit === 'true';
            const lost = row.dataset.raw === 'true' && !hit;
            const text = row.querySelector('summary').textContent + ' ' + row.querySelector('p').textContent;
            row.hidden = (language.value && language.value !== row.dataset.lang)
                || (result.value === 'pass' && !hit) || (result.value === 'miss' && hit)
                || (result.value === 'false-positive' && (hit || row.dataset.scenario !== 'negative'))
                || (result.value === 'lost' && !lost) || !text.toLowerCase().includes(term);
            if (!row.hidden) visible++;
        }
        count.textContent = visible === 1 ? '1 case' : visible + ' cases';
    }
    filters.addEventListener('input', filterCases);
    filterCases();
}
