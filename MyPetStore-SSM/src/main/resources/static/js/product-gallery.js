const gallery = document.querySelector('.detail-gallery-nav');
const preview = document.getElementById('detail-image');

gallery.addEventListener('click', event => {
    const picture = event.target.closest('a[data-gallery-image]');
    if (!picture || event.button !== 0 || event.metaKey || event.ctrlKey || event.altKey || event.shiftKey) {
        return;
    }
    event.preventDefault();
    preview.src = picture.href;
    preview.alt = picture.dataset.alt;
    gallery.querySelector('[aria-current="true"]').removeAttribute('aria-current');
    picture.setAttribute('aria-current', 'true');
});
