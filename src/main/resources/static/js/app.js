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

    // ---------------------------------------------------------------- downloads inside the installed program's window

    /* The window's web view cannot save a file by itself. When the program's window offers its bridge, a download
       (Excel, PDF, CSV, a backup) is handed to it, and it asks where to save. In a browser nothing changes. */
    document.addEventListener('click', function (event) {
        var bridge = window.homeExpenseDesktop;
        var target = event.target instanceof Element ? event.target : null;
        var link = bridge && target ? target.closest('a[href]') : null;
        if (!link) {
            return;
        }
        var path = link.pathname || '';
        if (/\.(csv|xlsx|pdf)$/i.test(path) || path.indexOf('/backup/automatic/') === 0) {
            event.preventDefault();
            bridge.save(link.href, 'GET');
        }
    }, true);

    document.addEventListener('submit', function (event) {
        var form = event.target;
        if (!(form instanceof HTMLFormElement) || event.defaultPrevented) {
            return;
        }
        if (form.hasAttribute('data-download') && window.homeExpenseDesktop) {
            event.preventDefault();
            window.homeExpenseDesktop.save(form.action, 'POST');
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

/* Tasks and days. The simple view (tasks with 1x or 2x, and days) fills in the table; the table, opened with "More
   detailed task selection", is what is saved. Nothing is ticked to start with. On Add staff only a Maid is offered the
   default tasks. A task can be removed with its x (only from this person). */
(function () {
    'use strict';

    function columnOf(select) {
        return select.name.split('_').pop();
    }

    function chips(grid) {
        return Array.prototype.slice.call(grid.querySelectorAll('.task-chip'));
    }

    function chipOf(grid, column) {
        return chips(grid).filter(function (chip) {
            return chip.getAttribute('data-column') === column;
        })[0];
    }

    // What the simple view says for one cell: the task's times, when the task and the day are both ticked.
    function wanted(grid, day, column) {
        var chip = chipOf(grid, column);
        var dayBox = Array.prototype.filter.call(grid.querySelectorAll('[data-day-check]'), function (box) {
            return box.value === day;
        })[0];
        if (!chip || chip.hidden || !dayBox || !dayBox.checked) {
            return '';
        }
        // "–" in the times box means the task is not chosen.
        return chip.querySelector('[data-task-times]').value;
    }

    function ensureOption(select, value) {
        if (value !== '' && !Array.prototype.some.call(select.options, function (o) { return o.value === value; })) {
            var extra = document.createElement('option');
            extra.value = value;
            extra.textContent = value + '×';
            select.appendChild(extra);
        }
    }

    function fillTable(grid) {
        grid.querySelectorAll('tbody tr').forEach(function (row) {
            row.querySelectorAll('select').forEach(function (select) {
                var value = wanted(grid, row.getAttribute('data-day'), columnOf(select));
                ensureOption(select, value);
                select.value = value;
            });
        });
        refresh(grid);
    }

    // True when the table was changed by hand and no longer matches the simple view.
    function isCustom(grid) {
        return Array.prototype.some.call(grid.querySelectorAll('tbody tr'), function (row) {
            return Array.prototype.some.call(row.querySelectorAll('select'), function (select) {
                return select.value !== wanted(grid, row.getAttribute('data-day'), columnOf(select));
            });
        });
    }

    function refresh(grid) {
        var note = grid.querySelector('[data-custom-note]');
        if (note) {
            note.hidden = !isCustom(grid);
        }
        var none = grid.querySelector('[data-no-tasks]');
        if (none) {
            none.hidden = chips(grid).some(function (chip) {
                return !chip.hidden;
            });
        }
    }

    function clearError(grid) {
        var error = grid.querySelector('[data-grid-error]');
        if (error) {
            error.hidden = true;
        }
    }

    // Saving with nothing chosen: say so on the page. The form is not sent, so nothing typed is lost.
    document.addEventListener('submit', function (event) {
        var form = event.target;
        var grid = form.querySelector && form.querySelector('.task-grid');
        if (!grid) {
            return;
        }
        var block = grid.closest('#daysBlock');
        if (block && block.style.display === 'none') {
            return; // this pay type has no tasks table
        }
        var anyCell = Array.prototype.some.call(grid.querySelectorAll('tbody select'), function (select) {
            return select.value !== '';
        });
        if (anyCell) {
            return;
        }
        var ticked = chips(grid).some(function (chip) {
            return !chip.hidden && chip.querySelector('[data-task-check]').checked;
        });
        var message = !ticked
            ? 'No task is selected. Tick at least one task, or add your own, and the days it is done.'
            : 'No day is selected. Tick the days this person works.';
        event.preventDefault();
        var error = grid.querySelector('[data-grid-error]');
        error.textContent = message;
        error.hidden = false;
        error.scrollIntoView({ block: 'center', behavior: 'smooth' });
    });

    function setColumnHidden(grid, column, hidden) {
        grid.querySelectorAll('[data-column="' + column + '"]').forEach(function (cell) {
            cell.hidden = hidden;
        });
        var field = grid.querySelector('thead tr:first-child th[data-column="' + column + '"] input[name=taskNames]');
        if (field) {
            // A removed task has no name, so it is not saved. The place in the list is kept.
            field.value = hidden ? '' : (field.getAttribute('data-name') || field.value);
        }
    }

    function removeTask(grid, chip) {
        var column = chip.getAttribute('data-column');
        chip.querySelector('[data-task-check]').checked = false;
        chip.querySelector('[data-task-times]').value = '';
        setColumnHidden(grid, column, true);
        fillTable(grid);
    }

    // Add staff: only a Maid is offered the default tasks. They start unticked.
    function followJob(grid) {
        var select = document.getElementById(grid.getAttribute('data-job-select'));
        if (!select) {
            return;
        }
        var maid = select.options[select.selectedIndex].text.toLowerCase().indexOf('maid') >= 0;
        grid.querySelectorAll('.task-chip[data-default="true"]').forEach(function (chip) {
            chip.querySelector('[data-task-check]').checked = false;
            chip.querySelector('[data-task-times]').value = '';
            setColumnHidden(grid, chip.getAttribute('data-column'), !maid);
        });
        fillTable(grid);
    }

    function option(value, label) {
        var choice = document.createElement('option');
        choice.value = value;
        choice.textContent = label;
        return choice;
    }

    function addColumn(grid) {
        var input = grid.querySelector('[data-new-task]');
        var name = input.value.trim();
        var table = grid.querySelector('table');
        if (name === '') {
            input.focus();
            return;
        }
        var names = Array.prototype.map.call(table.querySelectorAll('thead tr:first-child input[name=taskNames]'), function (field) {
            return (field.getAttribute('data-name') || field.value).toLowerCase();
        });
        input.value = '';
        input.focus();
        var found = names.indexOf(name.toLowerCase());
        if (found >= 0) {
            // Already listed (perhaps removed): show it again, ticked.
            var again = chipOf(grid, String(found));
            setColumnHidden(grid, String(found), false);
            again.querySelector('[data-task-check]').checked = true;
            again.querySelector('[data-task-times]').value = '1';
            fillTable(grid);
            return;
        }
        var index = String(names.length);
        // the task in the simple view
        var chip = document.createElement('span');
        chip.className = 'task-chip';
        chip.setAttribute('data-column', index);
        chip.setAttribute('data-default', 'false');
        var pills = document.createElement('span');
        pills.className = 'days';
        var label = document.createElement('label');
        var box = document.createElement('input');
        box.type = 'checkbox';
        box.checked = true;
        box.setAttribute('data-task-check', '');
        var text = document.createElement('span');
        text.textContent = name;
        label.appendChild(box);
        label.appendChild(text);
        pills.appendChild(label);
        var caption = document.createElement('span');
        caption.className = 'meta';
        caption.textContent = 'Set all:';
        var times = document.createElement('select');
        times.className = 'chip-times';
        times.setAttribute('data-task-times', '');
        times.setAttribute('aria-label', name + ', times a day');
        times.appendChild(option('', '–'));
        for (var t = 1; t <= 10; t++) {
            times.appendChild(option(String(t), t + '×'));
        }
        times.value = '1';
        var remove = document.createElement('button');
        remove.type = 'button';
        remove.className = 'btn tiny';
        remove.setAttribute('data-remove-task', '');
        remove.setAttribute('aria-label', 'Remove ' + name);
        remove.textContent = '× Remove';
        chip.appendChild(pills);
        chip.appendChild(caption);
        chip.appendChild(times);
        chip.appendChild(remove);
        grid.querySelector('.task-chips').appendChild(chip);
        // the column of the table
        var head = document.createElement('th');
        head.scope = 'col';
        head.setAttribute('data-column', index);
        head.setAttribute('data-default', 'false');
        var title = document.createElement('span');
        title.textContent = name;
        var hiddenName = document.createElement('input');
        hiddenName.type = 'hidden';
        hiddenName.name = 'taskNames';
        hiddenName.value = name;
        hiddenName.setAttribute('data-name', name);
        head.appendChild(title);
        head.appendChild(hiddenName);
        table.querySelector('thead tr').appendChild(head);
        table.querySelectorAll('tbody tr').forEach(function (row) {
            var cell = document.createElement('td');
            cell.setAttribute('data-column', index);
            cell.setAttribute('data-default', 'false');
            var select = document.createElement('select');
            select.name = 'times_' + row.getAttribute('data-day') + '_' + index;
            select.setAttribute('aria-label', row.firstElementChild.textContent + ': ' + name + ', times a day');
            select.appendChild(option('', '–'));
            for (var n = 1; n <= 10; n++) {
                select.appendChild(option(String(n), n + '×'));
            }
            cell.appendChild(select);
            row.appendChild(cell);
        });
        fillTable(grid);
    }

    document.addEventListener('click', function (event) {
        var add = event.target.closest('[data-add-task]');
        var open = event.target.closest('[data-open-detail]');
        var close = event.target.closest('[data-close-detail]');
        var remove = event.target.closest('[data-remove-task]');
        if (add) {
            event.preventDefault();
            addColumn(add.closest('.task-grid'));
        } else if (remove) {
            event.preventDefault();
            removeTask(remove.closest('.task-grid'), remove.closest('.task-chip'));
        } else if (open) {
            event.preventDefault();
            var dialog = open.closest('.task-grid').querySelector('[data-detail-dialog]');
            if (dialog.showModal) {
                dialog.showModal();
            } else {
                dialog.setAttribute('open', '');
            }
        } else if (close) {
            event.preventDefault();
            var box = close.closest('dialog');
            if (box.close) {
                box.close();
            } else {
                box.removeAttribute('open');
            }
            refresh(close.closest('.task-grid'));
        }
    });

    document.addEventListener('change', function (event) {
        var target = event.target;
        var grid = target.closest && target.closest('.task-grid');
        if (grid && target.matches('[data-task-times]')) {
            // Choosing how many times a day chooses the task; "–" takes it off again.
            target.closest('.task-chip').querySelector('[data-task-check]').checked = target.value !== '';
        }
        if (grid && target.matches('[data-task-check]')) {
            // Ticking a task gives it once a day unless a number was already chosen; unticking clears it.
            var times = target.closest('.task-chip').querySelector('[data-task-times]');
            times.value = target.checked ? (times.value === '' ? '1' : times.value) : '';
        }
        if (grid) {
            clearError(grid);
        }
        if (grid && target.matches('[data-task-check], [data-task-times], [data-day-check]')) {
            fillTable(grid);
        } else if (grid && target.matches('select')) {
            refresh(grid);
        }
        // The job drop-down on Add staff decides whether the default tasks are offered.
        if (target.tagName === 'SELECT' && target.id) {
            document.querySelectorAll('.task-grid[data-job-select="' + target.id + '"]').forEach(followJob);
        }
    });

    // Enter in the task name adds the task instead of saving the whole form.
    document.addEventListener('keydown', function (event) {
        if (event.key === 'Enter' && event.target.matches && event.target.matches('[data-new-task]')) {
            event.preventDefault();
            addColumn(event.target.closest('.task-grid'));
        }
    });

    document.querySelectorAll('.task-grid').forEach(function (grid) {
        if (grid.getAttribute('data-job-select')) {
            followJob(grid);
        } else {
            refresh(grid);
        }
    });
})();

/* Pay sheet: "tick all", "tick the day", and sending only the cells that were changed. */
(function () {
    'use strict';

    function changed(form) {
        return Array.prototype.filter.call(form.querySelectorAll('select[data-old]'), function (select) {
            return select.value !== select.getAttribute('data-old');
        });
    }

    function refresh(form) {
        form.querySelectorAll('select[data-old]').forEach(function (select) {
            select.classList.toggle('changed', select.value !== select.getAttribute('data-old'));
        });
        var count = changed(form).length;
        var label = form.querySelector('[data-sheet-count]');
        if (label) {
            label.textContent = count === 0 ? '' : count + (count === 1 ? ' change not saved yet' : ' changes not saved yet');
        }
    }

    // Only blank cells that are expected are ticked. Crosses and saved ticks are left alone.
    function tick(scope) {
        scope.querySelectorAll('select[data-old][data-expected="true"]').forEach(function (select) {
            if (select.value === 'NONE') {
                // as many times as planned for that task that day
                select.value = 'DONE:' + (select.getAttribute('data-times') || '1');
            }
        });
    }

    document.addEventListener('click', function (event) {
        var all = event.target.closest('[data-tick-all]');
        var day = event.target.closest('[data-tick-day]');
        if (!all && !day) {
            return;
        }
        event.preventDefault();
        var form = event.target.closest('.js-sheet-form');
        tick(all ? form : day.closest('tr'));
        refresh(form);
    });

    document.addEventListener('change', function (event) {
        var form = event.target.closest && event.target.closest('.js-sheet-form');
        if (form) {
            refresh(form);
        }
    });

    document.addEventListener('submit', function (event) {
        var form = event.target;
        if (!form.classList || !form.classList.contains('js-sheet-form')) {
            return;
        }
        // Unchanged cells are not sent, so only real changes are saved.
        form.querySelectorAll('select[data-old]').forEach(function (select) {
            if (select.value === select.getAttribute('data-old')) {
                select.disabled = true;
            }
        });
    });
})();

/* Add work: type a timing and press Add (or Enter) to put it in the list; x takes it out. Saving needs a task name and
   at least one timing, and says so on the page without sending the form. */
(function () {
    'use strict';

    function names(form) {
        return Array.prototype.map.call(form.querySelectorAll('[data-timing-list] input[name=timing]'), function (field) {
            return field.value.toLowerCase();
        });
    }

    function refresh(form) {
        form.querySelector('[data-timing-none]').hidden = form.querySelector('[data-timing-list] input[name=timing]') !== null;
        form.querySelector('[data-timing-error]').hidden = true;
    }

    function add(form, text) {
        var name = text.trim();
        if (name === '' || names(form).indexOf(name.toLowerCase()) >= 0) {
            return;
        }
        var chip = document.createElement('span');
        chip.className = 'timing-chip';
        var label = document.createElement('span');
        label.textContent = name;
        var hidden = document.createElement('input');
        hidden.type = 'hidden';
        hidden.name = 'timing';
        hidden.value = name;
        var remove = document.createElement('button');
        remove.type = 'button';
        remove.className = 'btn tiny';
        remove.setAttribute('data-timing-remove', '');
        remove.setAttribute('aria-label', 'Remove ' + name);
        remove.textContent = '×';
        chip.appendChild(label);
        chip.appendChild(hidden);
        chip.appendChild(remove);
        form.querySelector('[data-timing-list]').appendChild(chip);
        refresh(form);
    }

    document.addEventListener('click', function (event) {
        var form = event.target.closest && event.target.closest('[data-timing-builder]');
        if (!form) {
            return;
        }
        var addButton = event.target.closest('[data-timing-add]');
        var quick = event.target.closest('[data-timing-quick]');
        var remove = event.target.closest('[data-timing-remove]');
        if (addButton) {
            event.preventDefault();
            var input = form.querySelector('[data-timing-input]');
            add(form, input.value);
            input.value = '';
            input.focus();
        } else if (quick) {
            event.preventDefault();
            add(form, quick.getAttribute('data-timing-quick'));
        } else if (remove) {
            event.preventDefault();
            remove.closest('.timing-chip').remove();
            refresh(form);
        }
    });

    document.addEventListener('keydown', function (event) {
        if (event.key === 'Enter' && event.target.matches && event.target.matches('[data-timing-input]')) {
            event.preventDefault();
            var form = event.target.closest('[data-timing-builder]');
            add(form, event.target.value);
            event.target.value = '';
        }
    });

    document.addEventListener('submit', function (event) {
        var form = event.target;
        if (!form.hasAttribute || !form.hasAttribute('data-timing-builder')) {
            return;
        }
        // a timing typed but not yet added still counts
        var input = form.querySelector('[data-timing-input]');
        if (input.value.trim() !== '') {
            add(form, input.value);
            input.value = '';
        }
        var problem = form.querySelector('[name=task]').value.trim() === '' ? 'Type the name of the work, for example Cook.'
            : (names(form).length === 0 ? 'Add at least one timing, for example Morning.' : '');
        if (problem !== '') {
            event.preventDefault();
            var error = form.querySelector('[data-timing-error]');
            error.textContent = problem;
            error.hidden = false;
        }
    });
})();

/* Attendance timing boxes: each tap moves to the next mark. Past days: empty → came → missed → holiday → empty.
   Days still to come: empty ↔ holiday. */
(function () {
    var names = { '': 'not saved', came: 'came', missed: 'missed', holiday: 'holiday' };

    function show(box) {
        var state = box.getAttribute('data-state') || '';
        box.querySelector('.slot-state').textContent = names[state];
        box.querySelector('input[type=hidden]').value = state;
    }

    document.querySelectorAll('.slot-cycle').forEach(function (box) {
        show(box);
        box.addEventListener('click', function () {
            var order = box.getAttribute('data-future') === 'true' ? ['', 'holiday'] : ['', 'came', 'missed', 'holiday'];
            var at = order.indexOf(box.getAttribute('data-state') || '');
            box.setAttribute('data-state', order[(at + 1) % order.length]);
            show(box);
        });
    });
})();

/* The "How to use" dialog in the sidebar. */
(function () {
    var dialog = document.getElementById('tutorialDialog');
    var open = document.querySelector('[data-tutorial-open]');
    if (!dialog || !open || !dialog.showModal) {
        return;
    }
    open.addEventListener('click', function () { dialog.showModal(); });
    dialog.querySelector('[data-tutorial-close]').addEventListener('click', function () { dialog.close(); });
    dialog.addEventListener('click', function (event) {
        if (event.target === dialog) {
            dialog.close();
        }
    });
})();
