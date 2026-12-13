const grid = document.querySelector('.grid');
const cards = [...grid.children];
const search = document.querySelector('#search');
const category = document.querySelector('#category');
const order = document.querySelector('#order');
function filterProducts() {
    const query = search.value.toLowerCase().trim();
    const sorted = [...cards];
    if (order.value === 'name') sorted.sort((a,b) => a.dataset.name.localeCompare(b.dataset.name));
    if (['high','low'].includes(order.value)) {
        sorted.sort((a,b) => (a.dataset.price - b.dataset.price) * (order.value === 'low' ? 1 : -1));
    }
    let matches = 0;
    for (const card of sorted) {
        card.hidden = (category.value && category.value !== card.dataset.category)
            || !card.textContent.toLowerCase().includes(query);
        if (!card.hidden) matches++;
    }
    grid.replaceChildren(...sorted);
    document.querySelector('#count').textContent = matches + (matches === 1 ? ' product' : ' products');
    document.querySelector('#empty').hidden = matches !== 0;
}
if (search) {
    for (const control of [search, category, order]) control.addEventListener('input', filterProducts);
    filterProducts();
}
