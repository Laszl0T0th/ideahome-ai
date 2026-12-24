(() => {
    const $ = id => document.getElementById(id);
    const panel = $('experiments-history'), filter = $('history-filter');
    const a = $('run-a'), b = $('run-b'), notice = $('history-notice');
    const plot = $('loss-overlay'), slider = $('history-step');
    const api = document.querySelector('main').dataset.api + '/experiments';
    const date = new Intl.DateTimeFormat(undefined, {dateStyle:'short', timeStyle:'medium'});
    const loss = value => value == null ? '—' : Number(value.toPrecision(5)).toString();
    const version = value => value == null ? '—' : 'v' + value;
    const title = r => [date.format(r.recorded), r.name, r.modelVersion && version(r.modelVersion), r.state].filter(Boolean).join(' · ');
    let runs = [], curves = [], request = 0, refreshId = 0;
    const selected = input => runs.find(r => r.id === input.value);

    async function read(suffix = '') {
        const response = await fetch(api + suffix, {cache:'no-store', signal:AbortSignal.timeout(10000)});
        if (!response.ok || response.redirected) throw Error();
        return response.json();
    }

    function metrics(left, right) {
        const body = $('history-metrics').tBodies[0];
        body.replaceChildren();
        $('history-metrics').tHead.rows[0].cells[2].hidden = !right;
        function row(label, format) {
            const line = body.insertRow();
            line.insertCell().textContent = label;
            for (const run of [left, right].filter(Boolean)) line.insertCell().textContent = format(run) ?? '—';
        }
        row('Model', r => r.name);
        row('Checkpoint', r => version(r.modelVersion));
        row('Status', r => r.state);
        row('Dataset', r => version(r.datasetVersion));
        row('Examples', r => r.examples);
        row('Steps', r => r.stepsDone + (r.config ? ' / ' + r.config.steps : ''));
        row('Final recorded loss', r => loss(r.finalLoss));
        row('Checks passed', r => r.checks ? r.correct + ' / ' + r.checks + ' (' + (100*r.correct/r.checks).toFixed(1) + '%)' : null);
        row('Elapsed', r => r.elapsedMs == null ? null : (r.elapsedMs / 1000).toFixed(2) + ' s');
        row('Peak GPU', r => r.peakMiB == null ? null : r.peakMiB + ' MiB');
        row('Parameters', r => r.parameters?.toLocaleString());
        row('Device', r => r.config?.device.toUpperCase());
        row('Precision', r => r.config?.precision);
        row('Learning rate', r => r.config?.learningRate);
        row('Batch size', r => r.config?.batchSize === 0 ? 'Full' : r.config?.batchSize);
        row('Random seed', r => r.config?.seed);
        row('Layers', r => r.config?.layers);
        row('Heads', r => r.config?.heads);
        row('Embedding', r => r.config?.embedding);
        row('Context', r => r.config?.context);
        $('reuse-a').hidden = !left.config;
        $('reuse-b').hidden = !right?.config;
        $('history-warning').textContent = right && (left.datasetVersion !== right.datasetVersion ||
                left.config?.batchSize !== right.config?.batchSize)
            ? 'These runs used different datasets or batch sizes. Interpret loss differences with care.' : '';
    }

    function svg(tag, attrs, text = '') {
        const node = document.createElementNS('http://www.w3.org/2000/svg', tag);
        for (const [name, value] of Object.entries(attrs)) node.setAttribute(name, value);
        node.textContent = text;
        plot.append(node);
        return node;
    }
    function x(step) {
        return 85 + 650 * (step - 1) / Math.max(1, slider.max - 1);
    }
    function inspect() {
        const step = Number(slider.value);
        $('history-position').textContent = 'Step ' + step;
        $('loss-a').textContent = 'A · ' + loss(curves[0][step - 1]);
        $('loss-b').textContent = curves[1] ? 'B · ' + loss(curves[1][step - 1]) : '';
        $('history-cursor').setAttribute('transform', 'translate(' + x(step) + ' 0)');
    }
    function draw() {
        plot.replaceChildren();
        const values = curves.flat();
        $('history-chart').hidden = !values.length;
        if (!values.length) return;
        const toggle = $('history-log');
        toggle.disabled = values.includes(0);
        const log = toggle.checked && !toggle.disabled;
        const scale = log ? Math.log10 : value => value;
        const low = log ? scale(Math.min(...values)) : 0;
        const high = Math.max(scale(Math.max(...values)), low + 0.000001);
        const y = v => 175 - 155 * (scale(v) - low) / (high - low);
        for (let i = 0; i <= 4; i++) {
            const level = low + (high - low) * i / 4;
            const pos = 175 - 155 * i / 4;
            svg('line', {x1:85, x2:735, y1:pos, y2:pos, stroke:'#dbe6ea'});
            svg('text', {x:77, y:pos+5, 'text-anchor':'end'}, Number((log ? 10 ** level : level).toPrecision(3)));
        }
        const ticks = Math.min(5, Number(slider.max));
        for (let i = 0; i < ticks; i++) {
            const step = 1 + Math.round(i * (slider.max-1) / Math.max(1, ticks-1));
            svg('text', {x:x(step), y:199, 'text-anchor':'middle'}, step);
        }
        curves.forEach((points, index) => {
            if (!points.length) return;
            const color = index ? '#465ab3' : '#007568';
            const line = svg('polyline', {points:points.map((v,i) => x(i+1)+','+y(v)).join(' ')});
            line.style.stroke = color;
            if (index) line.style.strokeDasharray = '6 4';
            svg('circle', {cx:x(points.length), cy:y(points.at(-1)), r:4, fill:color});
        });
        svg('line', {id:'history-cursor', x1:0, x2:0, y1:15, y2:180, stroke:'#42515b', 'stroke-dasharray':'3 3'});
        inspect();
    }

    async function compare() {
        const token = ++request;
        const left = selected(a), right = selected(b);
        $('run-comparison').hidden = !left;
        $('history-chart').hidden = true;
        if (!left) {
            notice.textContent = runs.length ? 'No runs match this filter.' : 'Finish a training run to see it here.';
            return;
        }
        metrics(left, right);
        notice.textContent = 'Loading loss curves…';
        try {
            const data = await Promise.all([left,right].filter(Boolean).map(r => read('/' + r.id + '/losses')));
            if (token !== request) return;
            curves = data;
            slider.max = Math.max(1, ...data.map(points => points.length));
            const lengths = data.map(points => points.length).filter(Boolean);
            slider.value = lengths.length ? Math.min(...lengths) : 1;
            draw();
            notice.textContent = data.every(points => !points.length) ? 'No steps were recorded.' : '';
        } catch {
            if (token === request) notice.textContent = 'Could not load loss curves. Refresh history to retry.';
        }
    }

    function chooseB(preferred) {
        b.replaceChildren(new Option('No comparison', ''));
        for (const option of a.options) {
            if (option.value !== a.value) b.add(new Option(option.text, option.value));
        }
        b.value = preferred ?? b.options[1]?.value ?? '';
        if (b.selectedIndex < 0) b.selectedIndex = 0;
        compare();
    }
    function chooseA() {
        a.replaceChildren();
        for (const run of runs) {
            if (!filter.value || run.state === filter.value) a.add(new Option(title(run), run.id));
        }
        chooseB();
    }
    async function refresh() {
        const token = ++refreshId;
        try {
            const data = await read();
            if (token !== refreshId) return;
            runs = data;
            $('run-count').textContent = runs.length + (runs.length === 1 ? ' run' : ' runs');
            chooseA();
        } catch {
            if (token !== refreshId) return;
            ++request;
            $('run-comparison').hidden = true;
            $('run-count').textContent = 'Unavailable';
            notice.textContent = 'Could not read experiment history. Refresh to retry.';
        }
    }
    for (const [button, input] of [['reuse-a', a], ['reuse-b', b]]) {
        $(button).onclick = () => panel.dispatchEvent(new CustomEvent('reuse', {detail:selected(input)}));
    }
    panel.addEventListener('refresh', refresh);
    $('reload-history').onclick = refresh;
    filter.onchange = chooseA;
    a.onchange = () => chooseB(b.value === a.value ? undefined : b.value);
    b.onchange = compare;
    slider.oninput = inspect;
    $('history-log').onchange = draw;
})();
