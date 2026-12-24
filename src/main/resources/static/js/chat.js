(() => {
    const panel = document.querySelector('#chat');
    const launch = document.querySelector('#launch');
    const input = document.querySelector('#question');
    const close = document.querySelector('#close');
    const messages = document.querySelector('#messages');
    const status = document.querySelector('#status');
    const form = document.querySelector('#chat-form');
    const clear = document.querySelector('#clear');
    const {api, catalog, scope} = document.querySelector('#assistant').dataset;
    let loaded = false;

    function bubble(role, text, products = [], usage) {
        const node = document.createElement('div');
        node.className = role === 'user' ? 'sent' : 'received';
        node.textContent = text;
        for (const product of products) {
            const link = document.createElement('a');
            link.href = catalog + '/' + product.id;
            link.textContent = product.name + ' · $' + Number(product.price).toFixed(2);
            node.append(link);
        }
        if (usage && (usage.inputTokens != null || usage.outputTokens != null)) {
            const note = document.createElement('small');
            note.textContent = 'Tokens · ' + (usage.inputTokens ?? '—') + ' in · ' + (usage.outputTokens ?? '—') + ' out';
            node.append(note);
        }
        messages.append(node);
        messages.scrollTop = messages.scrollHeight;
    }

    function suggestions() {
        for (const question of ['Compare thermostats', 'Find products under $100', 'Recommend a smart speaker']) {
            const button = document.createElement('button');
            button.className = 'quiet';
            button.textContent = question;
            button.onclick = () => { input.value = question; input.focus(); };
            messages.append(button);
        }
    }

    async function request(method, message) {
        const token = document.querySelector('meta[name=csrf]').content;
        const header = document.querySelector('meta[name=csrf-header]').content;
        const response = await fetch(api + (method === 'POST' ? '' : '/history'), {
            method, headers: {[header]: token, 'X-Provider-Scope': scope, 'Content-Type':'application/json'},
            body: message ? JSON.stringify({message}) : undefined,
            signal: AbortSignal.timeout(method === 'POST' ? 105000 : 30000)
        });
        if (response.redirected || [401,403].includes(response.status)) throw Error('Please sign in again.');
        if (response.status === 412) throw Error('The AI provider changed. Reload this page before sending a message.');
        if (response.status === 429) throw Error('Too many questions. Try again in a minute.');
        if (response.status === 409) throw Error('Wait for the current answer.');
        if (!response.ok) throw Error('Assistant unavailable. Please try again later.');
        return response.status === 204 ? null : response.json();
    }

    async function run(label, action) {
        input.disabled = clear.disabled = form.querySelector('button').disabled = true;
        status.textContent = label;
        try {
            await action();
            status.textContent = '';
        } catch (e) {
            status.textContent = e.constructor === Error ? e.message : 'Connection failed. Please retry.';
        } finally {
            input.disabled = clear.disabled = form.querySelector('button').disabled = false;
            if (!panel.hidden) input.focus();
        }
    }

    function openChat() {
        panel.hidden = false;
        launch.hidden = true;
        launch.setAttribute('aria-expanded','true');
        close.focus();
        if (!input) return;
        if (!loaded && !input.disabled) run('Loading…', async () => {
            const history = await request('GET');
            messages.replaceChildren();
            if (!history.length) suggestions();
            history.forEach(m => bubble(m.role, m.content));
            loaded = true;
        });
        else input.focus();
    }
    launch.onclick = openChat;
    close.onclick = () => {
        panel.hidden = true;
        launch.hidden = false;
        launch.setAttribute('aria-expanded','false');
        launch.focus();
    };
    document.addEventListener('keydown', e => {
        if (e.key === 'Escape' && !panel.hidden) close.click();
    });
    if (!form) return;
    const ask = document.querySelector('#ask');
    if (ask) ask.onclick = () => {
        input.value = 'Tell me about ' + ask.dataset.name;
        openChat();
    };
    clear.onclick = () => run('Clearing…', async () => {
        await request('DELETE');
        messages.replaceChildren();
        suggestions();
    });
    form.onsubmit = e => {
        e.preventDefault();
        const message = input.value.trim();
        if (!message || input.disabled) return;
        messages.querySelectorAll('button').forEach(b => b.remove());
        bubble('user', message);
        input.value = '';
        run('Thinking…', async () => {
            const answer = await request('POST', message);
            if (answer.model) document.getElementById('chat-model').textContent = answer.model;
            bubble('assistant', answer.message, answer.products, answer);
        });
    };
})();
