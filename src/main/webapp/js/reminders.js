/**
 * Всплывающие напоминания (Task 07).
 *
 * Раз в 30 секунд запрашивает `GET /api/reminders/due` и показывает подошедшие
 * напоминания компактными карточками в правом верхнем углу страницы. Кнопка
 * «Скрыть» подтверждает напоминание через `POST /api/reminders/{id}/ack` и
 * убирает карточку из DOM; без подтверждения карточка не дублируется при
 * следующих опросах.
 *
 * Только периодический `fetch` (polling): WebSocket и SSE не используются.
 *
 * Дополнительно: один раз при загрузке страницы запрашивается разрешение
 * `Notification`, и при наличии разрешения сообщение дублируется системным
 * уведомлением. Если API недоступен или в разрешении отказано, карточки внутри
 * страницы продолжают работать, а ошибок в консоли не появляется.
 */
(function () {
    'use strict';

    /** Интервал опроса, мс. */
    var POLL_INTERVAL_MS = 30000;

    var LOCALE = 'ru-RU';

    var dateFormats = {
        dayMonth: new Intl.DateTimeFormat(LOCALE, { day: 'numeric', month: 'long' }),
        time: new Intl.DateTimeFormat(LOCALE, { hour: '2-digit', minute: '2-digit' })
    };

    var state = {
        /** Контейнер карточек; создаётся при инициализации. */
        container: null,
        /** Видимые неподтверждённые напоминания: { "12": true }. */
        visibleIds: {},
        /** Уже подтверждённые в этой сессии: ответ опроса, отправленного до
            ack, мог прийти позже и показать карточку снова. */
        acknowledgedIds: {},
        /** Уже показанные системные уведомления: { "12": true }. */
        notifiedIds: {},
        pollTimer: null,
        /** Опрос уже идёт — второй параллельный не запускается. */
        polling: false,
        /** Сессия истекла: дальнейшие опросы бессмысленны. */
        stopped: false
    };

    /* ---------------------------------------------------------------------
       Утилиты
       --------------------------------------------------------------------- */

    function element(tagName, className, text) {
        var node = document.createElement(tagName);
        if (className) {
            node.className = className;
        }
        if (text !== undefined && text !== null) {
            node.textContent = text;
        }
        return node;
    }

    function parseApiDateTime(value) {
        if (!value) {
            return null;
        }
        var parsed = new Date(value);
        return isNaN(parsed.getTime()) ? null : parsed;
    }

    function sameDay(first, second) {
        return first.getFullYear() === second.getFullYear()
            && first.getMonth() === second.getMonth()
            && first.getDate() === second.getDate();
    }

    /**
     * Момент начала задачи для текста карточки: время, если задача начинается
     * сегодня, иначе — ещё и дата, потому что напоминание может прийти заранее.
     */
    function formatStartsAt(value) {
        var date = parseApiDateTime(value);
        if (!date) {
            return '';
        }
        var time = dateFormats.time.format(date);
        if (sameDay(date, new Date())) {
            return time;
        }
        return dateFormats.dayMonth.format(date) + ', ' + time;
    }

    function reminderKey(reminder) {
        return String(reminder && reminder.reminderId !== undefined
            ? reminder.reminderId
            : reminder.id);
    }

    /* ---------------------------------------------------------------------
       Контейнер карточек
       --------------------------------------------------------------------- */

    function ensureContainer() {
        if (state.container) {
            return state.container;
        }

        var container = element('div', 'reminder-toasts');
        container.id = 'reminder-toasts';
        container.setAttribute('role', 'region');
        container.setAttribute('aria-label', 'Напоминания о задачах');
        container.setAttribute('aria-live', 'polite');
        document.body.append(container);

        state.container = container;
        return container;
    }

    /* ---------------------------------------------------------------------
       Карточки
       --------------------------------------------------------------------- */

    function showReminder(reminder) {
        if (!reminder) {
            return;
        }
        var key = reminderKey(reminder);
        if (!key || key === 'undefined') {
            return;
        }
        // Уже видимая неподтверждённая карточка повторно не показывается.
        if (state.visibleIds[key] || state.acknowledgedIds[key]) {
            return;
        }

        var container = ensureContainer();
        var title = typeof reminder.taskTitle === 'string' && reminder.taskTitle
            ? reminder.taskTitle
            : 'Без названия';
        var startsAt = formatStartsAt(reminder.startsAt);

        var card = element('article', 'reminder-toast');
        card.setAttribute('data-reminder-id', key);

        var text = element('p', 'reminder-toast__text',
            '\u201C' + title + '\u201D начинается в ' + startsAt);

        var actions = element('div', 'reminder-toast__actions');
        var hideButton = element('button', 'btn btn--secondary btn--sm', 'Скрыть');
        hideButton.type = 'button';
        hideButton.setAttribute('aria-label', 'Скрыть напоминание \u201C' + title + '\u201D');
        hideButton.addEventListener('click', function () {
            acknowledge(reminder, card, hideButton);
        });
        actions.append(hideButton);

        var error = element('p', 'reminder-toast__error');
        error.setAttribute('role', 'alert');
        error.hidden = true;

        card.append(text, error, actions);
        container.append(card);

        state.visibleIds[key] = true;
        notifySystem(key, title, startsAt);
    }

    /** Убирает карточку из DOM и забывает напоминание. */
    function removeReminderCard(key, card) {
        if (card && card.parentNode) {
            card.parentNode.removeChild(card);
        }
        delete state.visibleIds[key];
    }

    function acknowledge(reminder, card, button) {
        var key = reminderKey(reminder);
        var error = card.querySelector('.reminder-toast__error');

        button.disabled = true;
        button.textContent = 'Скрываем…';
        if (error) {
            error.hidden = true;
            error.textContent = '';
        }

        apiPost('/reminders/' + encodeURIComponent(key) + '/ack').then(function () {
            state.acknowledgedIds[key] = true;
            removeReminderCard(key, card);
        }, function (requestError) {
            button.disabled = false;
            button.textContent = 'Скрыть';
            if (error) {
                error.textContent = requestError && requestError.message
                    ? requestError.message
                    : 'Не удалось скрыть напоминание.';
                error.hidden = false;
            }
        });
    }

    /* ---------------------------------------------------------------------
       Опрос GET /api/reminders/due
       --------------------------------------------------------------------- */

    function poll() {
        if (state.polling || state.stopped) {
            return;
        }
        state.polling = true;

        var request;
        try {
            request = apiGet('/reminders/due');
        } catch (error) {
            state.polling = false;
            return;
        }
        request.then(function (data) {
            state.polling = false;
            if (state.stopped) {
                return;
            }
            var due = Array.isArray(data) ? data : [];
            due.forEach(showReminder);
        }, function (error) {
            state.polling = false;
            if (error && error.status === 401) {
                // Сессия истекла: страницу перенаправит календарь, а частые
                // 401 в консоли от опроса не нужны.
                state.stopped = true;
                stopPolling();
            }
        });
    }

    function startPolling() {
        if (state.pollTimer !== null) {
            return;
        }
        state.pollTimer = window.setInterval(poll, POLL_INTERVAL_MS);
        poll();
    }

    function stopPolling() {
        if (state.pollTimer !== null) {
            window.clearInterval(state.pollTimer);
            state.pollTimer = null;
        }
    }

    /* ---------------------------------------------------------------------
       Notification API (необязательное дополнение)
       --------------------------------------------------------------------- */

    /**
     * Просит разрешение на системные уведомления. Любая особенность браузера
     * (нет API, запрет, исключение) просто оставляет карточки внутри страницы.
     */
    function requestNotificationPermission() {
        if (!supportsNotifications()) {
            return;
        }
        try {
            if (window.Notification.permission === 'default') {
                var result = window.Notification.requestPermission(function () {});
                // Современные браузеры возвращают Promise; в старых значение
                // может быть undefined и переданный callback становится fallback.
                if (result && typeof result.catch === 'function') {
                    result.catch(function () {
                        // Отказ или запрет не влияет на карточки внутри страницы.
                    });
                }
            }
        } catch (e) {
            // Отсутствие разрешения не должно ломать показ карточек.
        }
    }

    function supportsNotifications() {
        return typeof window.Notification !== 'undefined' && window.Notification !== null;
    }

    function canNotify() {
        if (!supportsNotifications()) {
            return false;
        }
        try {
            return window.Notification.permission === 'granted';
        } catch (e) {
            return false;
        }
    }

    function notifySystem(key, title, startsAt) {
        if (!canNotify() || state.notifiedIds[key]) {
            return;
        }
        try {
            new window.Notification('Напоминание о задаче', {
                body: '\u201C' + title + '\u201D начинается в ' + startsAt,
                tag: 'task-reminder-' + key
            });
            state.notifiedIds[key] = true;
        } catch (e) {
            // Например, уведомления запрещены политикой или конструктор
            // недоступен в этом браузере — карточка на странице уже показана.
        }
    }

    /* ---------------------------------------------------------------------
       Инициализация
       --------------------------------------------------------------------- */

    function init() {
        // Без api.js опрос невозможен; страница при этом должна работать.
        if (typeof window.apiGet !== 'function') {
            return;
        }
        ensureContainer();
        requestNotificationPermission();
        startPolling();
        // Опрос прекращается вместе со страницей; обработчик нужен, чтобы
        // таймер не пережил уход со страницы в bfcache.
        window.addEventListener('pagehide', stopPolling);
        window.addEventListener('pageshow', function () {
            if (!state.stopped) {
                startPolling();
            }
        });
    }

    init();
})();
