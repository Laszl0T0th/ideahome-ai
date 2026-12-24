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
        $('pause').textContent = paused ? 'Resume hardware' : 'Pause hardware';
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
        const x = i => 48 + i*382/Math.max(1, data.length-1);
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
        $('value').textContent = 'Step '+(i+1)+' · '+losses[i].toFixed(6);
    }
    $('log').onchange = $('step').oninput = plot;
    const form = $('job-form');
    const fields = form.elements;
    let lastConfig;
    function describeConfig() {
        const cpu = fields.device.value === 'cpu';
        fields.precision.options[1].disabled = cpu;
        if (cpu) fields.precision.value = 'float32';
        const n = Number($('saved-data').dataset.count);
        const batch = Number(fields.batchSize.value);
        const batches = batch > 0 ? Math.ceil(n / batch) : 1;
        $('batch-info').textContent = batches > 1
            ? 'One shuffled pass takes ' + batches + ' steps. The final batch may be smaller.'
            : 'Each step uses the full dataset. Set batch size to 0 for full batches of any size.';
        $('context-info').textContent = 'The model reads the first ' + (fields.context.value - 1)
            + ' words of each question. The final position is reserved for classification.';
    }
    function applyConfig(config) {
        for (const [name, value] of Object.entries(config)) fields.namedItem(name).value = value;
        describeConfig();
    }
    function showSettings(config) {
        $('run-settings').hidden = !config;
        if (!config) return;
        $('run-settings').textContent = settingsText(config);
    }
    function settingsText(config) {
        return [
            config.device.toUpperCase(), config.precision, config.steps + ' steps',
            'LR ' + config.learningRate, config.batchSize ? 'Batch ' + config.batchSize : 'Full batch',
            'Seed ' + config.seed, config.layers + ' layers', config.heads + ' heads',
            'Embedding ' + config.embedding, 'Context ' + config.context
        ].join(' · ');
    }
    form.oninput = describeConfig;
    form.onreset = () => setTimeout(describeConfig, 0);
    $('saved-data').onchange = describeConfig;
    $('experiments-history').addEventListener('reuse', event => {
        if (busy) return;
        applyConfig(event.detail.config);
        fields.namedItem('name').value = event.detail.name;
        $('architecture').open = true;
        $('trainer').scrollIntoView({block:'start'});
    });
    $('reuse-config').onclick = () => applyConfig(lastConfig);
    describeConfig();

    function train(data) {
        lastConfig = data.config;
        $('reuse-config').hidden = !lastConfig;
        showSettings(lastConfig);
        losses = data.losses;
        $('params').textContent = data.parameters.toLocaleString();
        $('examples').textContent = data.examples;
        $('checks').textContent = data.correct+'/'+data.checks;
        $('peak').textContent = data.config?.device === 'cpu' ? '—' : data.peakMiB+' MiB';
        $('step').max = losses.length-1;
        $('step').value = losses.length-1;
        plot();
    }

    let catalog, activating = false, loadNumber = 0;
    const modelList = $('versions-model');
    const selectedModel = () => catalog?.versions.find(v => v.version === Number(modelList.value));
    const modelLabel = entry => 'v' + entry.version + ' · ' + entry.name;

    function showModel() {
        $('confirm-model').hidden = true;
        const entry = selectedModel();
        const current = entry && entry.version === catalog.active;
        $('activate-model').disabled = !entry || current || activating;
        $('activate-model').textContent = current ? 'Active' : 'Activate';
        $('copy-settings').hidden = !entry?.config;
        $('try-model').disabled = !entry || activating;
        $('model-settings').hidden = !entry?.config;
        if (!entry) {
            $('model-info').textContent = 'Complete a training run to save your first version.';
            return;
        }
        const size = (entry.bytes / 1048576).toFixed(2) + ' MiB';
        $('model-info').textContent = [fmt(entry.created), size, entry.config
            ? 'Dataset v' + entry.datasetVersion + ' · Final loss ' + entry.loss.toPrecision(4)
                + ' · Checks ' + entry.correct + '/' + entry.checks
            : 'Imported checkpoint · No linked training report'].join(' · ');
        if (entry.config) $('model-settings').textContent = settingsText(entry.config);
    }

    function renderModels(data, selectVersion) {
        catalog = data;
        $('playground').dispatchEvent(new CustomEvent('models', {detail:data}));
        $('tokens').dispatchEvent(new CustomEvent('checkpoints', {detail:data.versions}));
        const current = data.versions.find(v => v.version === data.active);
        $('active-model').textContent = current ? 'Active · ' + modelLabel(current) : 'No active version';
        modelList.replaceChildren();
        for (const entry of data.versions) {
            modelList.add(new Option(modelLabel(entry) + (entry === current ? ' (active)' : ''), entry.version));
        }
        if (selectVersion) modelList.value = selectVersion;
        modelList.disabled = !data.versions.length;
        showModel();
    }

    async function loadModels() {
        if (activating) return;
        const token = ++loadNumber;
        try {
            const data = await read('models');
            if (token === loadNumber) renderModels(data);
        } catch {
            if (token !== loadNumber) return;
            $('playground').dispatchEvent(new CustomEvent('models', {detail:null}));
            $('try-model').disabled = true;
            $('active-model').textContent = 'Unavailable · Refresh results to retry';
            $('activate-model').disabled = true;
        }
    }

    modelList.onchange = showModel;
    $('copy-settings').onclick = () => {
        const entry = selectedModel();
        if (busy || !entry?.config) return;
        applyConfig(entry.config);
        fields.namedItem('name').value = entry.name;
        $('architecture').open = true;
        $('trainer').scrollIntoView({block:'start'});
    };
    $('activate-model').onclick = () => {
        $('confirm-question').textContent = 'Activate ' + modelLabel(selectedModel())
            + '? A running managed Nanochat server will restart and start fresh chats.';
        $('confirm-model').hidden = false;
    };
    $('cancel-model').onclick = () => { $('confirm-model').hidden = true; };
    $('confirm-activate').onclick = async () => {
        const entry = selectedModel();
        if (!entry || activating || $('confirm-model').hidden) return;
        $('confirm-model').hidden = true;
        activating = true;
        ++loadNumber;
        modelList.disabled = $('activate-model').disabled = true;
        $('model-status').textContent = 'Activating checkpoint…';
        const headers = {[document.querySelector('meta[name=csrf-header]').content]:
            document.querySelector('meta[name=csrf]').content};
        try {
            const response = await fetch(api + '/models/' + entry.version + '/activate', {
                method:'POST', headers, body:new URLSearchParams({expected:catalog.active}),
                signal:AbortSignal.timeout(70000)
            });
            if (response.status === 409) throw Error('The active version changed, Nanochat is busy or its server is external. Refresh results before retrying.');
            if (response.status === 422) throw Error('Checkpoint missing or damaged. Activation blocked.');
            if (response.redirected || response.status === 403) throw Error('Sign in as ADMIN again.');
            if (!response.ok) throw Error('Activation failed. Check the application and Nanochat logs.');
            renderModels(await response.json(), entry.version);
            $('model-status').textContent = 'Activated ' + modelLabel(entry) + '. Reload open Nanochat pages.';
        } catch (error) {
            $('model-status').textContent = error.constructor === Error ? error.message : 'Connection interrupted. Refresh results to verify the active version.';
        } finally {
            activating = false;
            modelList.disabled = false;
            showModel();
        }
    };

    async function refresh() {
        loadModels();
        $('experiments-history').dispatchEvent(new Event('refresh'));
        $('reload').disabled = true;
        $('error').hidden = true;
        try {
            const reports = await read('reports');
            if (reports.comparison.source === 'Local run' && reports.comparison.data?.runs) {
                $('tokens').dispatchEvent(new CustomEvent('benchmarks', {detail:reports.comparison.data.runs}));
            }
            for (const [name,id,draw] of [['comparison','compareBody',compare],['training','trainBody',train]]) {
                if (name === 'training' && busy) continue;
                const {source,data} = reports[name];
                const label = $(name).querySelector('.source');
                $(id).hidden = true;
                try {
                    draw(data);
                    label.textContent = source+' · '+fmt(data.recorded)+(data.datasetVersion ? ' · Dataset v'+data.datasetVersion : '');
                    $(id).hidden = false;
                } catch {label.textContent='Report unavailable';}
            }
        } catch { $('error').hidden = false; }
        finally { $('reload').disabled = false; }
    }
    $('reload').onclick = refresh;
    let busy = false, jobId = '', timer, generation = 0;
    const activeStates = ['Starting', 'Training', 'Evaluating', 'Stopping'];
    function showJob(job) {
        const previous = busy;
        const changed = jobId !== job.id;
        busy = activeStates.includes(job.state);
        jobId = job.id;
        $('job-state').textContent = job.state;
        $('job-state').classList.toggle('running', busy);
        $('job-message').textContent = job.message;
        $('training-config').disabled = busy;
        $('copy-settings').disabled = busy;
        $('reuse-a').disabled = $('reuse-b').disabled = busy;
        if (busy && changed) {
            applyConfig(job.config);
            showSettings(job.config);
        }
        $('start-job').disabled = busy || !$('saved-data').dataset.version;
        $('start-job').hidden = busy;
        $('stop-job').hidden = !busy;
        $('stop-job').disabled = job.state === 'Stopping';
        const count = job.losses.length;
        $('job-progress').max = job.steps || 100;
        $('job-progress').value = count;
        $('job-counter').textContent = job.steps ? count+' / '+job.steps+' steps · '+Math.floor(100*count/job.steps)+'%' : 'Ready';
        $('job-time').textContent = job.steps ? (job.elapsedMs/1000).toFixed(1)+' s' : '';
        $('step').disabled = busy;
        $('training').querySelector('.facts').hidden = busy;
        if (busy) {
            $('training').querySelector('.source').textContent = count ? 'Live · Dataset v'+job.datasetVersion : 'Initializing ' + job.config.device.toUpperCase() + '…';
            $('trainBody').hidden = !count;
            if (count) {
                losses = job.losses;
                $('step').max = count-1;
                $('step').value = count-1;
                plot();
            }
        } else if (previous || changed) {
            refresh();
        }
    }

    async function updateJob(action = '') {
        clearTimeout(timer);
        const token = ++generation;
        const headers = {};
        const options = {cache:'no-store', signal:AbortSignal.timeout(8000), headers};
        let url = api+'/training';
        if (action) {
            $('start-job').disabled = $('stop-job').disabled = true;
            headers[document.querySelector('meta[name=csrf-header]').content] =
                document.querySelector('meta[name=csrf]').content;
            options.method = 'POST';
            if (action === 'stop') url += '/cancel';
            options.body = new URLSearchParams(action === 'stop' ? {id:jobId} : new FormData(form));
            if (action === 'start') options.body.set('version', $('saved-data').dataset.version);
        }
        try {
            const response = await fetch(url,options);
            if (token !== generation) return;
            if (response.status === 400) throw Error('Invalid configuration. Check the training settings and device.');
            if (response.status === 409 && action === 'start') throw Error('Another run started or the dataset changed. Reload the latest dataset and check the run status.');
            if (response.status === 409) throw Error('The run changed. Checking current status…');
            if (response.status === 503) throw Error('Cannot start training. Check the research workspace and Python environment.');
            if (response.redirected || [401,403].includes(response.status)) throw Error('Please sign in as ADMIN again.');
            if (!response.ok) throw Error('Training request failed. Check the application log.');
            const job = await response.json();
            if (token !== generation) return;
            if (action || busy || job.id !== jobId) $('job-error').hidden = true;
            showJob(job);
        } catch (e) {
            if (token !== generation) return;
            $('job-error').textContent = e.constructor === Error ? e.message : 'Connection interrupted. Retrying…';
            $('job-error').hidden = false;
            $('job-state').textContent = 'Checking';
        } finally {
            if (token === generation) timer = setTimeout(() => updateJob(), busy ? 180 : 3000);
        }
    }
    $('job-form').onsubmit = event => {event.preventDefault(); if (!busy) updateJob('start');};
    $('stop-job').onclick = () => updateJob('stop');
    refresh();
    updateJob();
})();
