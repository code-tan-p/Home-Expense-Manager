/* Runs before the page is drawn: applies the saved colour choice (light, dark, or the phone's own setting) and the
   narrow-menu choice, so the page never flashes the wrong colours. Same as the computer program's theme-boot.js. */
(function () {
    'use strict';
    var root = document.documentElement;
    var pref = 'system';
    try {
        pref = localStorage.getItem('hem-theme') || 'system';
        if (localStorage.getItem('hem-sidebar') === 'narrow') {
            root.classList.add('sb-collapsed');
        }
    } catch (e) {
        // Storage can be blocked; the phone's setting is used then.
    }
    var dark = pref === 'dark' || (pref === 'system' && window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches);
    root.setAttribute('data-theme', dark ? 'dark' : 'light');
    root.setAttribute('data-theme-pref', pref);
    root.classList.add('is-phone-app');
})();
