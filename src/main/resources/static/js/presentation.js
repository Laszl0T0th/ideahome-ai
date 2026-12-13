const slides = [...document.querySelectorAll('#slides section')];
const topics = document.querySelector('#topics');
const deck = document.querySelector('#deck');
const progress = deck.querySelector('progress');
const previous = document.querySelector('#previous');
const next = document.querySelector('#next');
const theme = document.querySelector('#theme');
const fullscreen = document.querySelector('#fullscreen');
let current = 0;
slides.forEach((slide,i) => topics.add(new Option((i+1) + '. ' + slide.querySelector('h1').textContent, i)));
function show(index) {
    current = Math.max(0,Math.min(index,slides.length-1));
    slides.forEach((slide,i) => slide.hidden = i !== current);
    topics.selectedIndex = current;
    progress.max = slides.length;
    progress.value = current + 1;
    document.querySelector('#number').textContent = (current+1) + ' / ' + slides.length;
    previous.disabled = current === 0;
    next.disabled = current === slides.length-1;
    history.replaceState(null,'','#slide-' + (current+1));
}
previous.onclick = () => show(current-1);
next.onclick = () => show(current+1);
topics.onchange = () => show(topics.selectedIndex);
document.addEventListener('keydown', e => {
    if (e.target.closest('input,select,#assistant') || e.altKey || e.ctrlKey || e.metaKey) return;
    if (e.key === 'ArrowRight') show(current+1);
    if (e.key === 'ArrowLeft') show(current-1);
});
theme.onclick = () => {
    const light = deck.classList.toggle('light');
    theme.setAttribute('aria-pressed', String(light));
    theme.textContent = light ? 'Dark mode' : 'Light mode';
};
fullscreen.hidden = !document.fullscreenEnabled;
fullscreen.onclick = () => document.fullscreenElement ? document.exitFullscreen() : document.body.requestFullscreen();
document.onfullscreenchange = () => fullscreen.textContent = document.fullscreenElement ? 'Exit full screen' : 'Full screen';
document.querySelectorAll('.demo').forEach(b => b.onclick = () => document.querySelector('#launch').click());
show((Number(location.hash.split('-')[1]) || 1) - 1);
