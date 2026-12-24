(() => {
    const $ = id => document.getElementById(id);
    const panel = $('playground'), form = $('play-form'), fields = $('play-fields');
    const first = $('play-a'), second = $('play-b'), question = $('play-text');
    const status = $('play-status'), results = $('play-results');
    const label = entry => 'v' + entry.version + ' · ' + entry.name;
    const percent = new Intl.NumberFormat('en', {style:'percent', minimumFractionDigits:2, maximumFractionDigits:2});
    let catalog, running = false;

    function reset() {
        status.textContent = '';
        results.replaceChildren();
        $('play-run').textContent = second.value ? 'Run comparison' : 'Test question';
    }

    function alternatives(preferred) {
        second.replaceChildren(new Option('No comparison', ''));
        for (const option of first.options) {
            if (option.value !== first.value) second.add(new Option(option.text, option.value));
        }
        second.value = preferred || '';
        if (second.selectedIndex < 0) second.selectedIndex = 0;
    }

    panel.addEventListener('models', event => {
        const previous = first.value, compare = second.value;
        catalog = event.detail;
        fields.disabled = running || !catalog?.versions.length;
        if (!catalog?.versions.length) {
            reset();
            first.replaceChildren();
            second.replaceChildren();
            status.textContent = catalog ? 'Train a model to save your first checkpoint.' : 'Models unavailable. Refresh results to retry.';
            return;
        }
        first.replaceChildren();
        for (const entry of catalog.versions) {
            first.add(new Option(label(entry) + (entry.version === catalog.active ? ' (active)' : ''), entry.version));
        }
        first.value = previous || catalog.active || catalog.versions[0].version;
        if (first.selectedIndex < 0) first.selectedIndex = 0;
        alternatives(previous ? compare : catalog.versions.find(v => v.version !== Number(first.value))?.version);
        if (previous !== first.value || compare !== second.value) reset();
    });
    first.onchange = () => {
        alternatives(second.value);
        reset();
    };
    second.onchange = question.oninput = reset;
    $('try-model').onclick = () => {
        if (running || !catalog) return;
        first.value = $('versions-model').value;
        alternatives(catalog.active);
        reset();
        panel.open = true;
        question.focus();
        panel.scrollIntoView({block:'start'});
    };
    $('play-samples').onclick = event => {
        if (event.target.tagName !== 'BUTTON') return;
        question.value = event.target.textContent;
        reset();
        question.focus();
    };

    function element(tag, text) {
        const node = document.createElement(tag);
        node.textContent = text;
        return node;
    }

    function card(result, entry) {
        const box = document.createElement('article');
        box.append(element('h3', label(entry)), element('strong', result.prediction));
        for (const key of ['price', 'stock', 'other']) {
            const line = document.createElement('div');
            const bar = document.createElement('progress');
            bar.max = 1;
            bar.value = result.scores[key];
            bar.setAttribute('aria-label', key);
            line.append(element('span', key), bar, element('b', percent.format(bar.value)));
            box.append(line);
        }
        const note = [result.used + ' words read', result.unknown + ' unknown', result.truncated + ' omitted'];
        if (result.used === result.unknown) note.push('No recognized words');
        box.append(element('p', note.join(' · ')));
        return box;
    }

    form.onsubmit = async event => {
        event.preventDefault();
        if (running || fields.disabled) return;
        const versions = [first.value, second.value].filter(Boolean).map(Number);
        const entries = catalog.versions;
        reset();
        running = fields.disabled = true;
        status.textContent = 'Loading checkpoints and classifying locally…';
        try {
            const response = await fetch(document.querySelector('main').dataset.api + '/models/playground', {
                method:'POST', signal:AbortSignal.timeout(35000),
                headers:{'Content-Type':'application/json',
                    [document.querySelector('meta[name=csrf-header]').content]:document.querySelector('meta[name=csrf]').content},
                body:JSON.stringify({question:question.value.trim(), versions})
            });
            if (response.redirected || [401,403].includes(response.status)) throw Error('Sign in as ADMIN again.');
            if (response.status === 400) throw Error('Enter a question with at least one letter or digit.');
            if (response.status === 429) throw Error('A comparison is already running. Try again shortly.');
            if ([404,422].includes(response.status)) throw Error('Checkpoint missing or damaged. Refresh results and choose another version.');
            if (!response.ok) throw Error('Could not classify. Check the research workspace and Python script.');
            const data = await response.json();
            results.replaceChildren(...data.map(item => card(item, entries.find(e => e.version === item.version))));
            status.textContent = data.length === 1 ? 'Predicted intent · ' + data[0].prediction
                : data[0].prediction === data[1].prediction ? 'Both models predict ' + data[0].prediction + '.'
                : 'Models disagree · A predicts ' + data[0].prediction + ', B predicts ' + data[1].prediction + '.';
        } catch (error) {
            status.textContent = error.constructor === Error ? error.message : 'Comparison interrupted. Try again.';
        } finally {
            running = false;
            fields.disabled = !catalog?.versions.length;
        }
    };
})();
