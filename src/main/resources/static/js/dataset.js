(() => {
    const $ = id => document.getElementById(id);
    const api = document.querySelector('main').dataset.api + '/dataset';
    const labels = ['price', 'stock', 'other'];
    const size = 8;
    let latest = 0, selected = 0, rows = [], page = 0, dirty = false;

    function message(text, error = false) {
        $('data-message').textContent = text;
        $('data-message').classList.toggle('error', error);
    }

    function summary() {
        $('dataset-summary').textContent = 'v' + selected + ' · ' + rows.length + ' questions' + (dirty ? ' · Unsaved draft' : '');
        $('distribution').textContent = labels.map(label => label + ' ' + rows.filter(r => r.label === label).length).join('  ·  ');
        $('save-data').disabled = !dirty;
    }

    function changed() {
        dirty = true;
        summary();
        message('Save a new version to use this draft for training.');
    }

    function render() {
        const query = $('search-data').value.toLowerCase();
        const label = $('filter-data').value;
        const matches = rows.filter(row => (!label || row.label === label) && row.question.toLowerCase().includes(query));
        const last = Math.max(0, Math.ceil(matches.length / size) - 1);
        page = Math.min(page, last);
        $('page-data').textContent = matches.length ? 'Page ' + (page + 1) + ' of ' + (last + 1) : 'No matches';
        $('prev-data').disabled = !page;
        $('next-data').disabled = page >= last;
        $('examples-list').replaceChildren();
        for (const row of matches.slice(page * size, (page + 1) * size)) {
            const item = document.createElement('div');
            const input = document.createElement('input');
            input.setAttribute('aria-label', 'Question');
            input.maxLength = 512;
            input.value = row.question;
            input.oninput = () => { row.question = input.value; changed(); };
            const select = document.createElement('select');
            select.setAttribute('aria-label', 'Intent');
            labels.forEach(name => select.add(new Option(name, name)));
            select.value = row.label;
            select.onchange = () => { row.label = select.value; changed(); };
            const remove = document.createElement('button');
            remove.textContent = 'Remove';
            remove.onclick = () => { rows.splice(rows.indexOf(row), 1); changed(); render(); };
            item.append(input, select, remove);
            $('examples-list').append(item);
        }
        summary();
    }

    function resetView() {
        $('search-data').value = $('filter-data').value = '';
        page = 0;
        render();
    }
    $('search-data').oninput = $('filter-data').onchange = () => { page = 0; render(); };
    $('prev-data').onclick = () => { page--; render(); };
    $('next-data').onclick = () => { page++; render(); };
    $('add-data').onclick = () => {
        rows.unshift({question:'', label:$('filter-data').value || 'price'});
        changed();
        resetView();
        $('examples-list').querySelector('input').focus();
    };

    async function request(version = 0, save = false) {
        $('versions').value = selected;
        if (!save && dirty && !confirm('Discard the current draft?')) return;
        $('editor').disabled = true;
        const options = {cache:'no-store', signal:AbortSignal.timeout(12000)};
        if (save) {
            options.method = 'POST';
            options.headers = {'Content-Type':'application/json',
                [document.querySelector('meta[name=csrf-header]').content]: document.querySelector('meta[name=csrf]').content};
            options.body = JSON.stringify({version:latest, examples:rows});
        }
        try {
            const response = await fetch(api + (version ? '?version=' + version : ''), options);
            if (response.status === 409) throw Error('A newer version exists. Export your draft before reloading the latest version.');
            if (response.status === 400) throw Error('Check the question count, length, duplicate questions and missing labels.');
            if (response.redirected || !response.ok) throw Error('Dataset unavailable. Check your admin session and database.');
            const data = await response.json();
            selected = data.version;
            rows = data.examples;
            if (!version) {
                latest = selected;
                $('saved-data').dataset.version = latest;
                $('saved-data').dataset.count = rows.length;
                $('saved-data').dispatchEvent(new Event('change'));
                $('saved-data').textContent = 'dataset v' + latest + ' (' + rows.length + ' questions)';
                $('versions').replaceChildren();
                for (let v = latest; v > 0; v--) $('versions').add(new Option('v' + v + (v === latest ? ' · latest' : ''), v));
            }
            $('versions').value = selected;
            dirty = selected !== latest;
            resetView();
            message(dirty ? 'Save as a new version to restore these examples.' : save ? 'Saved v' + latest + ' in MySQL.' : '');
        } catch (e) {
            message(e.message, true);
            if (!latest) $('dataset-summary').textContent = 'Unavailable';
        } finally {
            $('editor').disabled = !latest;
        }
    }
    $('versions').onchange = () => request(Number($('versions').value));
    $('reset-data').onclick = () => request();
    $('save-data').onclick = () => request(0, true);

    function parse(text, format) {
        const lines = text.split(/\r?\n/).filter(line => line.trim());
        if (format === 'csv' && lines[0]?.trim() === 'question,label') lines.shift();
        if (!lines.length) throw Error('No examples found.');
        return lines.map((line, i) => {
            let question, label;
            if (format === 'jsonl') {
                try { ({question, label} = JSON.parse(line)); } catch { /* Report the row below. */ }
            } else if (format === 'txt') {
                const fields = line.split('\t');
                if (fields.length === 2) [question, label] = fields;
            } else if (format === 'csv') {
                const fields = line.match(/^(?:"((?:[^"]|"")*)"|([^",]*)),(?:"([^"]*)"|([^",]*))$/);
                if (fields) {
                    question = (fields[1] ?? fields[2]).replaceAll('""', '"');
                    label = fields[3] ?? fields[4];
                }
            }
            if (typeof question !== 'string' || !question.trim() || !labels.includes(label))
                throw Error('Invalid question or label at example ' + (i + 1) + '.');
            return {question, label};
        });
    }
    $('import-data').onclick = async () => {
        const file = $('file-data').files[0];
        if (!file || file.size > 1048576) return message('Select a file up to 1 MiB.', true);
        $('editor').disabled = true;
        try {
            const text = new TextDecoder('utf-8', {fatal:true}).decode(await file.arrayBuffer());
            const imported = parse(text, file.name.split('.').pop().toLowerCase());
            const next = $('mode-data').value === 'append' ? [...rows, ...imported] : imported;
            if (next.length > 512) throw Error('The draft would exceed 512 questions.');
            rows = next;
            changed();
            resetView();
            message('Imported ' + imported.length + ' examples into the draft. Review before saving.');
        } catch (e) { message(e.message, true); }
        finally { $('editor').disabled = false; }
    };
    $('export-data').onclick = () => {
        const link = document.createElement('a');
        link.href = URL.createObjectURL(new Blob(rows.map(row => JSON.stringify(row) + '\n'), {type:'application/x-ndjson'}));
        link.download = 'intent-v' + selected + (dirty ? '-draft' : '') + '.jsonl';
        link.click();
        setTimeout(() => URL.revokeObjectURL(link.href), 1000);
    };
    request();
})();
