package eu.kanade.tachiyomi.source.online.merged.comix

/**
 * Scripts that read what a page of Comix shows. [Comix] runs a script again and again until the
 * script passes its payload to the bridge.
 */
internal object ComixScripts {

    /**
     * Calls `failCheck` when the check of the site has been open for 30 seconds. The check is a
     * page of its own, or a dialog in the page that made a request. Most checks pass without a
     * press, but nobody can press one here.
     */
    fun openCheck(bridge: String): String =
        """
        (function () {
            const isOpen = document.title === 'Security check' || document.querySelector('.wafcap');
            window.__comixCheck = isOpen ? window.__comixCheck || Date.now() : null;
            if (isOpen && Date.now() - window.__comixCheck > 30000) window.$bridge.failCheck();
        })();
        """
            .trimIndent()

    /** Passes a list of [SearchResult]. */
    fun searchResults(bridge: String): String =
        """
        (function () {
            const images = document.querySelectorAll('.list-grid a[href^="/title/"] img');
            if (images.length === 0 && !document.querySelector('.list-empty')) return;
            const results = [...images].map(image => {
                const link = image.closest('a');
                return {
                    url: link.getAttribute('href'),
                    title: link.getAttribute('aria-label') || image.alt,
                    cover: image.src
                };
            });
            window.$bridge.passPayload(JSON.stringify(results));
        })();
        """
            .trimIndent()

    /** Reads each page of the chapter list, then passes [CapturedChapters]. */
    fun chapters(bridge: String): String =
        """
        (function () {
            const state = window.__comixChapters ||
                (window.__comixChapters = { items: [], last: 0, since: Date.now() });
            if (state.submitted) return;
            // The wait for the next page starts after the check of the site
            if (window.__comixCheck) state.since = Date.now();
            const submit = complete => {
                state.submitted = true;
                window.$bridge.passPayload(JSON.stringify({ items: state.items, complete }));
            };

            // The page shows this for a list without chapters, and also after a failed request
            if (document.querySelector('.mpage__chapters .uempty')) {
                return submit(state.items.length === 0);
            }

            // "Showing 21 to 40 of 458 items"
            const hint = document.querySelector('.mchap-foot__hint')?.textContent || '';
            const range = hint.match(/^\D*(\d+)\D+(\d+)\D+(\d+)\D*$/);
            if (!range) return;
            const [first, last, total] = range.slice(1).map(Number);
            if (first <= state.last) {
                if (Date.now() - state.since > 30000) submit(false);
                return;
            }

            document.querySelectorAll('.mchap-item').forEach(row => {
                const text = part => row.querySelector('.mchap-row__' + part)?.textContent || '';
                const label = text('ch');
                state.items.push({
                    url: row.querySelector('.mchap-row__primary').getAttribute('href'),
                    // "Ch.5", or "Vol.5" for a whole volume
                    number: label.startsWith('Vol.') ? 0 : parseFloat(label.replace('Ch.', '')),
                    name: text('title'),
                    createdAtFormatted: text('time'),
                    group: text('group')
                });
            });
            state.last = last;
            state.since = Date.now();
            window.$bridge.resetTimer();

            const next = document.querySelector('.mchap-foot [aria-current="page"]')?.nextElementSibling;
            if (last < total && next) {
                next.click();
            } else {
                submit(state.items.length >= total);
            }
        })();
        """
            .trimIndent()

    /**
     * Gives the reader the options that put all images of the chapter in the page. The saved
     * options of the user stay as they are.
     */
    val readerOptions: String =
        """
        (function () {
            if (window.__comixReaderOptions) return;
            window.__comixReaderOptions = true;
            const isReader = key => /^reader\.(default|webtoon)\./.test(key);
            const getItem = Storage.prototype.getItem;
            const setItem = Storage.prototype.setItem;
            Storage.prototype.getItem = function (key) {
                if (!isReader(key)) return getItem.call(this, key);
                return '{"state":{"readingDirection":"ttb","preload":"all"},"version":0}';
            };
            Storage.prototype.setItem = function (key, value) {
                if (!isReader(key)) setItem.call(this, key, value);
            };
        })();
        """
            .trimIndent()

    /** Passes the list of image addresses. */
    fun pages(bridge: String): String =
        """
        (function () {
            const images = [...document.querySelectorAll('.rpage-page')]
                .map(page => page.querySelector('.rpage-page__img')?.src);
            if (images.length === 0 || images.some(src => !src)) return;
            window.$bridge.passPayload(JSON.stringify(images));
        })();
        """
            .trimIndent()
}
