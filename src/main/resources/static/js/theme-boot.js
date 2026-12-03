/* Runs before the page is drawn: applies the saved colour choice (light, dark, or the device's own setting) and the
   narrow-menu choice, so the page never flashes the wrong colours. The choice itself is stored, not the result. */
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
        // Storage can be blocked; the device setting is used then.
    }
    var dark = pref === 'dark' || (pref === 'system' && window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches);
    root.setAttribute('data-theme', dark ? 'dark' : 'light');
    root.setAttribute('data-theme-pref', pref);
    // Inside the installed program's own window (not a browser): downloads and printing work differently there.
    if (navigator.userAgent.indexOf('HomeExpenseDesktop') >= 0) {
        root.classList.add('is-desktop');
    }
})();
