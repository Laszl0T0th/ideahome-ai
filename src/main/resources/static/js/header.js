const pageHeader = document.querySelector('.header');
new ResizeObserver(() => {
    document.documentElement.style.setProperty('--header-height', pageHeader.offsetHeight + 'px');
}).observe(pageHeader);
