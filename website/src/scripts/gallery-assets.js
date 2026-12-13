export function prepareGallery(film, reel, panels) {
    const firstPanel = panels[0];
    const preview = film.getAttribute("poster");
    let thumbnailsLoaded = false;

    function revealThumbnails() {
        if (thumbnailsLoaded) return;
        thumbnailsLoaded = true;
        observer.unobserve(reel);
        for (const img of reel.querySelectorAll("img")) img.loading = "eager";
        for (const placeholder of reel.querySelectorAll("picture source")) placeholder.remove();
    }

    function revealPoster(panel = firstPanel) {
        observer.unobserve(film);
        if (panel && film.getAttribute("poster") !== panel.dataset.poster) {
            film.poster = panel.dataset.poster;
        }
    }

    function revealAll(panel = firstPanel) {
        revealPoster(panel);
        revealThumbnails();
    }

    const observer = new IntersectionObserver((entries) => {
        for (const { target, isIntersecting } of entries) {
            if (!isIntersecting) continue;
            observer.unobserve(target);
            if (target === film) {
                if (film.getAttribute("poster") === preview) {
                    film.poster = firstPanel.dataset.poster;
                }
            } else {
                revealThumbnails();
            }
        }
    });
    observer.observe(film);
    observer.observe(reel);

    return { revealPoster, revealThumbnails, revealAll };
}
