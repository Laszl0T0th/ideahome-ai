(() => {
    const $ = id => document.getElementById(id);
    const panel = $('tokens'), filter = $('token-filter'), plot = panel.querySelector('svg');
    const format = value => value.toLocaleString();
    const models = new Map();
    const measuredOnly = new Set();
    const palette = ['#007b6c','#405ac3','#b8521b','#8a48a8','#bd365b','#2476a0','#797320','#5c677a'];
    const colors = new Map();
    let data, loading = false;

    function register(key, label = key) {
        models.set(key, label);
        measuredOnly.delete(key);
        if (!colors.has(key)) {
            const index = colors.size;
            colors.set(key, palette[index] || 'hsl(' + Math.round(index * 137.508 % 360) + ' 63% 39%)');
        }
    }
    document.querySelectorAll('#token-models span').forEach(node => register(node.textContent));
    document.querySelectorAll('#model option').forEach(option => register('Ollama · ' + option.value));
    panel.addEventListener('checkpoints', event => {
        for (const entry of event.detail) {
            const key = 'Nanochat · v' + entry.version;
            register(key, key + ' · ' + entry.name);
        }
        render();
    });
    panel.addEventListener('benchmarks', event => {
        event.detail.forEach(run => register('Ollama · ' + run.model));
        render();
    });

    function svg(tag, attrs, text = '') {
        const element = document.createElementNS('http://www.w3.org/2000/svg', tag);
        for (const [key, value] of Object.entries(attrs)) element.setAttribute(key, value);
        element.textContent = text;
        return element;
    }
    function chart(buckets) {
        const heights = buckets.map(bucket => [...bucket.values()].reduce((sum, n) => sum + n, 0));
        const peak = Math.max(...heights);
        $('token-empty').hidden = peak > 0;
        const top = Math.max(4, Math.ceil(peak / 4) * 4);
        const drawing = document.createDocumentFragment();
        for (let n = 0; n <= 4; n++) {
            const y = 128 - n * 29;
            drawing.append(svg('line', {x1:64, x2:944, y1:y, y2:y, stroke:'#dce8eb'}),
                svg('text',{x:56, y:y+4, 'text-anchor':'end'},format(n*top/4)));
        }
        for (let n = 0; n <= 4; n++) {
            drawing.append(svg('text', {x:64 + n*220, y:151, 'text-anchor':n === 4 ? 'end' : 'middle'},
                n === 4 ? 'Now' : '−' + (60 - 15*n) + 's'));
        }
        buckets.forEach((bucket, i) => {
            let y = 128;
            for (const [key, count] of bucket) {
                if (!count) continue;
                const height = 116 * count / top;
                y -= height;
                const rect = svg('rect', {x:65 + i*880/60, y, width:12.6, height, fill:colors.get(key)});
                const time = new Date((data.second - 59 + i)*1000).toLocaleTimeString();
                rect.append(svg('title', {}, time + ' · ' + models.get(key) + ' · ' + format(count)));
                drawing.append(rect);
            }
        });
        plot.replaceChildren(drawing);
    }

    function render() {
        if (!data) return;
        const rows = new Map();
        const buckets = Array.from({length:60}, () => new Map());
        const matches = row => !filter.value || row.activity === filter.value;
        let input = 0, output = 0, minute = 0, missing = 0;
        for (const key of models.keys()) rows.set(key, {input:0, output:0, minute:0, missing:0});
        for (const total of data.totals.filter(matches)) {
            const row = rows.get(total.model);
            row.input += total.input;
            row.output += total.output;
            row.missing += total.missing;
            input += total.input;
            output += total.output;
            missing += total.missing;
        }
        for (const item of data.recent.filter(matches)) {
            const count = item.input + item.output;
            const bucket = buckets[item.second - data.second + 59];
            bucket.set(item.model, (bucket.get(item.model) || 0) + count);
            rows.get(item.model).minute += count;
            minute += count;
        }
        $('token-minute').textContent = format(minute);
        $('token-total').textContent = format(input + output);
        $('token-input').textContent = format(input);
        $('token-output').textContent = format(output);
        chart(buckets);
        const shareBar = $('token-share');
        shareBar.replaceChildren();
        const body = $('token-rows');
        body.replaceChildren();
        for (const [key, row] of rows) {
            const tr = body.insertRow();
            tr.style.setProperty('--model-color', colors.get(key));
            const label = tr.insertCell();
            label.textContent = models.get(key) + (row.missing ? ' *' : '');
            for (const value of [row.minute, row.input, row.output, row.input + row.output]) {
                tr.insertCell().textContent = format(value);
            }
            const share = (row.input + row.output) / Math.max(1, input + output);
            tr.lastElementChild.style.setProperty('--share', share * 100 + '%');
            if (share > 0) {
                const slice = document.createElement('span');
                slice.style.width = share * 100 + '%';
                slice.style.backgroundColor = colors.get(key);
                slice.title = models.get(key) + ' · ' + (share * 100).toFixed(2) + '%';
                shareBar.append(slice);
            }
        }
        $('token-share-count').textContent = shareBar.childElementCount + ' of ' + rows.size + ' models with usage';
        const issues = [];
        if (missing) issues.push('* Incomplete token counts from ' + format(missing) + ' responses. Only reported values are included.');
        if (data.missedWrites) issues.push(format(data.missedWrites) + ' usage events could not be saved since startup.');
        $('token-warning').hidden = !issues.length;
        $('token-warning').textContent = issues.join(' ');
    }

    async function poll() {
        if (document.hidden || loading) return;
        loading = true;
        try {
            const response = await fetch(document.querySelector('main').dataset.api + '/tokens',
                {cache:'no-store', signal:AbortSignal.timeout(5000)});
            if (!response.ok || response.redirected) throw Error();
            data = await response.json();
            const measured = new Set([...data.totals, ...data.recent].map(item => item.model));
            for (const key of measured) {
                if (models.has(key)) continue;
                register(key);
                measuredOnly.add(key);
            }
            // Training rows switch from a temporary run name to a version on completion.
            for (const key of measuredOnly) {
                if (measured.has(key)) continue;
                models.delete(key);
                measuredOnly.delete(key);
            }
            render();
            $('token-live').textContent = 'Live · ' + new Date(data.second * 1000).toLocaleTimeString();
            $('token-live').className = 'connected';
        } catch {
            $('token-live').textContent = 'Disconnected · retrying';
            $('token-live').className = '';
        } finally { loading = false; }
    }
    filter.onchange = render;
    document.addEventListener('visibilitychange', poll);
    setInterval(poll, 1000);
    poll();
})();
