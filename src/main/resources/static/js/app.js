/* Small helpers for every page: the colour choice (light, dark or the device's setting, kept up to date when the
   device changes) and the menu (slide-in on phones, narrow or wide on computers). The card entrance is pure CSS.
   Nothing here talks to the server. */
(function () {
    'use strict';

    var root = document.documentElement;
    var THEME_KEY = 'hem-theme';
    var SIDEBAR_KEY = 'hem-sidebar';
    var darkQuery = window.matchMedia ? window.matchMedia('(prefers-color-scheme: dark)') : null;

    function read(key, fallback) {
        try {
            return localStorage.getItem(key) || fallback;
        } catch (e) {
            return fallback;
        }
    }

    function write(key, value) {
        try {
            localStorage.setItem(key, value);
        } catch (e) {
            // Storage blocked: the choice lasts for this page only.
        }
    }

    // ---------------------------------------------------------------- colours

    function applyTheme() {
        var pref = read(THEME_KEY, 'system');
        if (pref !== 'light' && pref !== 'dark') {
            pref = 'system';
        }
        var dark = pref === 'dark' || (pref === 'system' && darkQuery !== null && darkQuery.matches);
        root.setAttribute('data-theme', dark ? 'dark' : 'light');
        root.setAttribute('data-theme-pref', pref);
        document.querySelectorAll('[data-theme-choice]').forEach(function (button) {
            button.setAttribute('aria-checked', button.getAttribute('data-theme-choice') === pref ? 'true' : 'false');
        });
    }

    if (darkQuery !== null) {
        var onDeviceChange = function () {
            if (read(THEME_KEY, 'system') === 'system') {
                applyTheme();
            }
        };
        if (darkQuery.addEventListener) {
            darkQuery.addEventListener('change', onDeviceChange);
        } else if (darkQuery.addListener) {
            darkQuery.addListener(onDeviceChange);
        }
    }

    // ---------------------------------------------------------------- menu

    var sidebar = document.getElementById('sidebar');
    var opener = document.querySelector('[data-sidebar-open]');
    var collapser = document.querySelector('[data-sidebar-collapse]');

    function setOpen(open) {
        root.classList.toggle('sb-open', open);
        if (opener) {
            opener.setAttribute('aria-expanded', open ? 'true' : 'false');
        }
        if (open && sidebar) {
            var first = sidebar.querySelector('.nav-link.active') || sidebar.querySelector('.nav-link');
            if (first) {
                first.focus();
            }
        } else if (!open && opener && sidebar && sidebar.contains(document.activeElement)) {
            opener.focus();
        }
    }

    function showCollapsed() {
        if (collapser) {
            collapser.setAttribute('aria-pressed', root.classList.contains('sb-collapsed') ? 'true' : 'false');
        }
    }

    document.addEventListener('click', function (event) {
        var target = event.target instanceof Element ? event.target : null;
        if (!target) {
            return;
        }
        var choice = target.closest('[data-theme-choice]');
        if (choice) {
            write(THEME_KEY, choice.getAttribute('data-theme-choice'));
            applyTheme();
            return;
        }
        if (target.closest('[data-sidebar-open]')) {
            setOpen(true);
            return;
        }
        if (target.closest('[data-sidebar-close]')) {
            setOpen(false);
            return;
        }
        if (target.closest('[data-sidebar-collapse]')) {
            var narrow = !root.classList.contains('sb-collapsed');
            root.classList.toggle('sb-collapsed', narrow);
            write(SIDEBAR_KEY, narrow ? 'narrow' : 'wide');
            showCollapsed();
        }
    });

    document.addEventListener('keydown', function (event) {
        if (event.key === 'Escape' && root.classList.contains('sb-open')) {
            setOpen(false);
        }
    });

    // Leaving phone size with the menu open must not leave the page dimmed.
    var wide = window.matchMedia ? window.matchMedia('(min-width: 60.0625rem)') : null;
    if (wide !== null) {
        var onResize = function () {
            if (wide.matches) {
                root.classList.remove('sb-open');
                if (opener) {
                    opener.setAttribute('aria-expanded', 'false');
                }
            }
        };
        if (wide.addEventListener) {
            wide.addEventListener('change', onResize);
        } else if (wide.addListener) {
            wide.addListener(onResize);
        }
    }

    // ---------------------------------------------------------------- confirm before a consequential action

    /* A form with data-confirm="..." asks first, in a small dialog that says exactly what will happen. The tick boxes
       and checks on the server stay as they are; this only adds a clear last look. Without JavaScript the form works
       as before. */
    var dialog = null;

    function confirmDialog(message, onYes) {
        if (!window.HTMLDialogElement) {
            if (window.confirm(message)) {
                onYes();
            }
            return;
        }
        if (dialog === null) {
            dialog = document.createElement('dialog');
            dialog.className = 'confirm-dialog';
            dialog.setAttribute('aria-labelledby', 'confirmText');
            dialog.innerHTML = '<p id="confirmText"></p><div class="actions">'
                + '<button type="button" class="btn" data-answer="no">No, go back</button>'
                + '<button type="button" class="btn primary" data-answer="yes">Yes, go ahead</button></div>';
            document.body.appendChild(dialog);
        }
        dialog.querySelector('#confirmText').textContent = message;
        dialog.onclick = function (event) {
            var answer = event.target instanceof Element ? event.target.closest('[data-answer]') : null;
            if (event.target === dialog || answer) {
                dialog.close();
                if (answer && answer.getAttribute('data-answer') === 'yes') {
                    onYes();
                }
            }
        };
        dialog.showModal();
        dialog.querySelector('[data-answer="no"]').focus();
    }

    // ---------------------------------------------------------------- saving state

    function markBusy(button) {
        if (!button || button.classList.contains('is-busy')) {
            return;
        }
        button.classList.add('is-busy');
        button.setAttribute('aria-busy', 'true');
        // A download never leaves the page, so the button is freed again after a moment.
        window.setTimeout(function () {
            button.classList.remove('is-busy');
            button.removeAttribute('aria-busy');
        }, 6000);
    }

    // ---------------------------------------------------------------- recording without a full reload

    /* On a page whose main has data-live (Today), a form is sent in the background and only the page content is
       replaced, so the page keeps its place instead of jumping to the top. Anything unexpected falls back to a normal
       page load, which works exactly as before. */
    function sendLive(form, submitter) {
        var main = document.querySelector('main[data-live]');
        var body = new URLSearchParams();
        new FormData(form).forEach(function (value, key) {
            body.append(key, value);
        });
        if (submitter && submitter.name) {
            body.append(submitter.name, submitter.value);
        }
        var scroll = window.scrollY;
        form.dataset.sending = 'yes';
        fetch(form.action, {
            method: 'POST', body: body, credentials: 'same-origin', redirect: 'follow',
            headers: { 'Content-Type': 'application/x-www-form-urlencoded;charset=UTF-8' }
        }).then(function (response) {
            var landed = new URL(response.url);
            if (!response.ok || landed.pathname !== window.location.pathname
                || (response.headers.get('Content-Type') || '').indexOf('text/html') < 0) {
                window.location.assign(response.url);
                return null;
            }
            return response.text().then(function (html) {
                var next = new DOMParser().parseFromString(html, 'text/html').querySelector('main[data-live]');
                if (!next) {
                    window.location.assign(response.url);
                    return;
                }
                main.innerHTML = next.innerHTML;
                main.classList.add('swapped');
                if (landed.search !== window.location.search) {
                    window.history.replaceState(null, '', landed.pathname + landed.search + window.location.hash);
                }
                window.scrollTo(0, scroll);
                var flash = main.querySelector('.flash');
                if (flash) {
                    flash.setAttribute('tabindex', '-1');
                }
            });
        }).catch(function () {
            form.dataset.sending = '';
            form.dataset.live = 'off';
            if (submitter) {
                form.requestSubmit(submitter);
            } else {
                form.requestSubmit();
            }
        });
    }

    document.addEventListener('submit', function (event) {
        var form = event.target;
        if (!(form instanceof HTMLFormElement) || event.defaultPrevented) {
            return;
        }
        var submitter = event.submitter || null;
        var message = form.getAttribute('data-confirm');
        if (message && form.dataset.confirmed !== 'yes') {
            event.preventDefault();
            confirmDialog(message, function () {
                form.dataset.confirmed = 'yes';
                if (submitter) {
                    form.requestSubmit(submitter);
                } else {
                    form.requestSubmit();
                }
                form.dataset.confirmed = '';
            });
            return;
        }
        var live = form.closest('main[data-live]') && form.method.toLowerCase() === 'post' && form.dataset.live !== 'off'
            && form.enctype !== 'multipart/form-data' && window.fetch && window.URLSearchParams;
        if (live && form.dataset.sending === 'yes') {
            event.preventDefault();
            return;
        }
        markBusy(submitter);
        if (live) {
            event.preventDefault();
            sendLive(form, submitter);
        }
    });

    // Coming back with the browser's Back button must not leave buttons marked as busy.
    window.addEventListener('pageshow', function () {
        document.querySelectorAll('.is-busy').forEach(function (button) {
            button.classList.remove('is-busy');
            button.removeAttribute('aria-busy');
        });
    });

    applyTheme();
    showCollapsed();
})();
