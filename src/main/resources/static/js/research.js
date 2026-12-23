(() => {
    const $ = id => document.getElementById(id);
    function showCloudNotice() {
        const notice = $('cloud-consent');
        const cloud = $('provider').value === 'cloud';
        notice.hidden = !cloud;
        notice.querySelector('input').required = cloud;
        notice.querySelector('input').checked = false;
    }
    $('provider').addEventListener('change', () => {
        showCloudNotice();
        if (['ollama', 'nanochat', 'local-ai'].includes($('provider').value)) {
            $('provider-form').requestSubmit();
        }
    });
    showCloudNotice();
    $('provider-form').addEventListener('submit', event => {
        const button = event.currentTarget.querySelector('button');
        button.disabled = true;
        button.textContent = 'Applying…';
        $('provider-scope').textContent = 'Checking the selected provider. Local startup may take a few seconds.';
    });
    const api = document.querySelector('main').dataset.api;
    const fmt = time => new Date(time).toLocaleString(undefined, {dateStyle:'medium', timeStyle:'short'});
    async function read(path) {
        const res = await fetch(api + '/' + path, {cache:'no-store', signal:AbortSignal.timeout(5000)});
        if (!res.ok || res.redirected) throw Error('Unavailable');
        return res.json();
    }

    const series = {};
    function card(id, pct, value, caption) {
        const box = $(id), meter = box.querySelector('meter');
        const valid = Number.isFinite(pct) && pct >= 0;
        box.querySelector('strong').textContent = valid ? value : '—';
        box.querySelector('span').textContent = valid ? caption : 'Unavailable';
        meter.hidden = !valid;
        if (valid) meter.value = pct;
        const history = series[id] ||= [];
        if (valid) history.push(pct);
        else history.length = 0;
        if (history.length > 30) history.shift();
        box.querySelector('polyline').setAttribute('points', history.map((n,i) =>
            (i*88/Math.max(1,history.length-1)+1)+','+(34-n*.32)).join(' '));
    }
    const gib = mib => (mib/1024).toFixed(1) + ' GiB';
    let paused = false, loading = false;
    async function sample() {
        if (paused || document.hidden || loading) return;
        loading = true;
        try {
            const h = await read('hardware'), g = h.gpu;
            if (paused) return;
            card('CPU', h.cpu, h.cpu+'%', h.threads+' logical processors');
            card('RAM', 100*h.usedMiB/h.totalMiB, gib(h.usedMiB), 'of '+gib(h.totalMiB));
            card('GPU', g?.load, g?.load+'%', g?.name);
            card('VRAM', 100*g?.used/g?.total, g ? gib(g.used) : '', g ? 'of '+gib(g.total)+' · '+g.temperature.toFixed(1)+' °C' : '');
            $('live').textContent = 'Live · '+new Date(h.timestamp).toLocaleTimeString();
            $('live').className = 'ok';
        } catch {
            if (paused) return;
            $('live').textContent = 'Disconnected';
            $('live').className = '';
            for (const id of ['CPU','RAM','GPU','VRAM']) card(id, null);
        } finally { loading = false; }
    }
    $('pause').onclick = () => {
        paused = !paused;
        $('pause').textContent = paused ? 'Resume' : 'Pause';
        $('live').textContent = paused ? 'Paused' : 'Connecting…';
        $('live').className = '';
        sample();
    };
    sample();
    setInterval(sample, 3000);
    document.addEventListener('visibilitychange', sample);

    let runs, metric = 'ms', losses;
    const metrics = {
        ms: ['Median response time after warm-up. Lower is faster. Output lengths differ.', s => {
            const times = s.map(v => v.ms).sort((a,b) => a-b);
            return (times[Math.floor((times.length-1)/2)] + times[Math.floor(times.length/2)])/2;
        }, ' ms'],
        speed: ['Generated tokens divided by decode time, excluding prompt processing and loading.', s =>
            1e9*s.reduce((n,x)=>n+x.tokens,0)/s.reduce((n,x)=>n+x.durationNs,0), ' tok/s'],
        exact: ['Share of replies containing only the requested price. Extra words fail this format check.', s =>
            100*s.filter(x=>x.exact).length/s.length, '%']
    };
    function bars() {
        const [explanation, calc, unit] = metrics[metric];
        const values = runs.map(r => calc(r.samples));
        const max = metric === 'exact' ? 100 : Math.max(1,...values);
        $('bars').replaceChildren();
        runs.forEach(({model}, i) => {
            const row = document.createElement('div'), val = document.createElement('b');
            row.className = 'row';
            val.textContent = values[i].toFixed(metric === 'exact' ? 0 : 2)+unit;
            row.append(model, val);
            const track = document.createElement('div'), bar = document.createElement('div');
            track.className = 'track';
            bar.style.width = 100*values[i]/max+'%';
            track.append(bar);
            $('bars').append(row,track);
        });
        $('explain').textContent = explanation;
        document.querySelectorAll('.tabs button').forEach(b=>b.setAttribute('aria-pressed', b.dataset.key===metric));
    }
    document.querySelectorAll('.tabs button').forEach(b=>b.onclick=()=>{metric=b.dataset.key;bars();});
    function compare(data) {
        runs = data.runs;
        const body = document.querySelector('#comparison tbody');
        body.replaceChildren();
        for (const r of runs) for (const sample of r.samples) {
            const row = body.insertRow();
            for (const val of [r.model,sample.ms.toFixed(2),sample.tokens,sample.exact?'Yes':'No'])
                row.insertCell().textContent = val;
        }
        bars();
    }

    function attrs(el, values) {
        for (const [key,value] of Object.entries(values)) el.setAttribute(key,value);
        return el;
    }
    function plot() {
        const log = $('log').checked;
        const data = losses.map(v=>log ? Math.log10(Math.max(1e-9,v)) : v);
        const low = log ? Math.floor(Math.min(...data)) : 0, high = Math.max(...data);
        const x = i => 48 + i*382/(data.length-1);
        const y = v => 134 - (v-low)*121/(high-low || 1);
        $('ticks').replaceChildren();
        const svg = tag => document.createElementNS('http://www.w3.org/2000/svg',tag);
        for(let i=0;i<=4;i++) {
            const v = low+(high-low)*i/4;
            const label = attrs(svg('text'),{x:41,y:y(v)+4,'text-anchor':'end'});
            label.textContent = log ? (10**v).toPrecision(2) : v.toFixed(2);
            $('ticks').append(attrs(svg('line'),{x1:48,x2:430,y1:y(v),y2:y(v)}),label);
        }
        attrs(document.querySelector('#curve polyline'),{points:data.map((v,i)=>x(i)+','+y(v)).join(' ')});
        const i = Number($('step').value);
        attrs($('cursor'),{x1:x(i),x2:x(i),y1:10,y2:136});
        attrs(document.querySelector('#curve circle'),{cx:x(i),cy:y(data[i])});
        $('value').textContent = 'Step '+i+' · '+losses[i].toFixed(6);
    }
    $('log').onchange = $('step').oninput = plot;
    function train(data) {
        losses = data.losses;
        $('params').textContent = data.parameters.toLocaleString();
        $('examples').textContent = data.examples;
        $('checks').textContent = data.correct+'/'+data.checks;
        $('peak').textContent = data.peakMiB+' MiB';
        $('step').max = losses.length-1;
        $('step').value = losses.length-1;
        plot();
    }

    async function refresh() {
        $('reload').disabled = true;
        $('error').hidden = true;
        try {
            const reports = await read('reports');
            for (const [name,id,draw] of [['comparison','compareBody',compare],['training','trainBody',train]]) {
                const {source,data} = reports[name];
                const label = $(name).querySelector('.source');
                $(id).hidden = true;
                try {
                    draw(data);
                    label.textContent = source+' · '+fmt(data.recorded);
                    $(id).hidden = false;
                } catch {label.textContent='Report unavailable';}
            }
        } catch { $('error').hidden = false; }
        finally { $('reload').disabled = false; }
    }
    $('reload').onclick = refresh;
    refresh();
})();
