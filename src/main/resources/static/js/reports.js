/* Reports: find a worker or show one job. The total row then adds up only the rows shown, in exact paise. */
(function () {
    'use strict';
    var name = document.getElementById('reportName');
    var job = document.getElementById('reportJob');
    if (!name || !job) {
        return;
    }
    var rows = Array.prototype.slice.call(document.querySelectorAll('tr.salary-row'));
    var shownText = document.getElementById('reportShown');

    // Same format as the server: ₹1234.50, -₹20.00.
    function money(paise) {
        var negative = paise < 0;
        var abs = Math.abs(paise);
        var text = '₹' + Math.floor(abs / 100) + '.' + String(abs % 100).padStart(2, '0');
        return negative ? '-' + text : text;
    }

    function refresh() {
        var q = name.value.trim().toLowerCase();
        var j = job.value;
        var earned = 0;
        var paid = 0;
        var shown = 0;
        rows.forEach(function (row) {
            var match = row.getAttribute('data-name').indexOf(q) >= 0 && (j === '' || row.getAttribute('data-job') === j);
            row.hidden = !match;
            if (match) {
                shown += 1;
                earned += parseInt(row.getAttribute('data-earned'), 10);
                paid += parseInt(row.getAttribute('data-paid'), 10);
            }
        });
        var all = shown === rows.length;
        document.getElementById('totalLabel').textContent = all ? 'Total' : 'Total of the ' + shown + (shown === 1 ? ' worker shown' : ' workers shown');
        document.getElementById('totalEarned').textContent = money(earned);
        document.getElementById('totalPaid').textContent = money(paid);
        document.getElementById('totalToPay').textContent = money(earned - paid);
        shownText.textContent = all ? '' : (shown === 0 ? 'Nobody matches.' : 'Showing ' + shown + ' of ' + rows.length + '.');
    }

    name.addEventListener('input', refresh);
    job.addEventListener('change', refresh);
})();
