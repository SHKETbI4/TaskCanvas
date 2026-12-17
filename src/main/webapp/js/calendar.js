/**
 * Недельный календарь с почасовой сеткой.
 *
 * Реализует основное рабочее пространство (Task 06): навигацию по неделям,
 * загрузку задач за видимый диапазон, фильтры категорий, раскладку
 * пересекающихся задач по дорожкам и линию текущего времени. Модальные окна
 * задачи открывает Task 07 через публичные функции window.openCreateTaskModal /
 * window.openEditTaskModal; до его подключения работают временные заглушки.
 *
 * Контракты backend: GET /api/tasks?from=&to= (Task 02) и GET /api/categories
 * (Task 03). Даты — ISO-8601 с локальным UTC-offset, см. раздел 4 CONTEXT.md.
 *
 * Клиентская проверка сессии не заменяет AuthFilter: сервер всё равно отвечает
 * 401 на защищённые эндпоинты без валидной сессии.
 */
(function () {
    'use strict';

    /* ---------------------------------------------------------------------
       Константы
       --------------------------------------------------------------------- */

    var AUTH_URL = 'auth.html';

    var MINUTES_PER_DAY = 24 * 60;

    /** Шаг округления времени при клике по сетке. */
    var SNAP_MINUTES = 15;

    /** До этой длительности карточка показывается в одну строку. */
    var COMPACT_EVENT_MAX_MINUTES = 40;

    /** Нейтральное оформление задач без категории (и неизвестной категории). */
    var NEUTRAL_CATEGORY_COLOR = '#98A2B3';

    /** Час, к которому прокручивается сетка, если текущего дня нет в неделе. */
    var DEFAULT_SCROLL_HOUR = 8;

    /** Как часто обновляется линия «сейчас» (мс). */
    var NOW_UPDATE_INTERVAL_MS = 30000;

    var LOCALE = 'ru-RU';

    /* ---------------------------------------------------------------------
       Ссылки на элементы страницы
       --------------------------------------------------------------------- */

    var elements = {
        root: document.getElementById('calendar-root'),
        filters: document.getElementById('category-filters'),
        email: document.getElementById('current-user-email'),
        logoutButton: document.getElementById('logout-button'),
        logoutError: document.getElementById('logout-error')
    };

    /* ---------------------------------------------------------------------
       Форматирование дат
       --------------------------------------------------------------------- */

    var dateFormats = {
        weekdayShort: new Intl.DateTimeFormat(LOCALE, { weekday: 'short' }),
        weekdayLong: new Intl.DateTimeFormat(LOCALE, { weekday: 'long' }),
        dayMonth: new Intl.DateTimeFormat(LOCALE, { day: 'numeric', month: 'long' }),
        dayMonthYear: new Intl.DateTimeFormat(LOCALE, {
            day: 'numeric',
            month: 'long',
            year: 'numeric'
        }),
        dateTime: new Intl.DateTimeFormat(LOCALE, {
            day: 'numeric',
            month: 'long',
            hour: '2-digit',
            minute: '2-digit'
        })
    };

    /* ---------------------------------------------------------------------
       Состояние приложения
       --------------------------------------------------------------------- */

    var state = {
        /** Понедельник отображаемой недели, локальная полночь. */
        weekStart: startOfWeek(new Date()),
        /** Задачи загруженной недели (полный набор, без учёта фильтров). */
        tasks: [],
        /** Ключ диапазона успешно загруженной недели; null — данных нет. */
        loadedKey: null,
        loading: false,
        /** Ошибка загрузки задач: Error или null. */
        error: null,

        categories: [],
        categoriesLoaded: false,
        categoriesError: null,
        /** Promise единственного запроса справочника. */
        categoriesPromise: null,
        /** id выключенных категорий: { "1": true }. */
        hiddenCategoryIds: {},

        /** Номер последнего запроса, чтобы игнорировать ответы устаревших. */
        requestSeq: 0,
        /** Диапазон и промис выполняющегося запроса — защита от дублей. */
        pendingKey: null,
        pendingPromise: null,

        hasAutoScrolled: false,
        scrollTop: 0,

        /** Ссылки на созданные узлы календаря. */
        ui: null,
        nowTimer: null
    };

    /* ---------------------------------------------------------------------
       Утилиты: даты
       --------------------------------------------------------------------- */

    function pad2(value) {
        return value < 10 ? '0' + value : String(value);
    }

    function pad3(value) {
        return value < 10 ? '00' + value : (value < 100 ? '0' + value : String(value));
    }

    function startOfDay(date) {
        return new Date(date.getFullYear(), date.getMonth(), date.getDate(), 0, 0, 0, 0);
    }

    function endOfDay(date) {
        return new Date(date.getFullYear(), date.getMonth(), date.getDate(), 23, 59, 59, 999);
    }

    /** Локальная полночь через amount дней; корректно переносит месяц/год и DST. */
    function addDays(date, amount) {
        var result = new Date(date.getFullYear(), date.getMonth(), date.getDate());
        result.setDate(result.getDate() + amount);
        return result;
    }

    function startOfWeek(date) {
        var day = startOfDay(date);
        var shift = (day.getDay() + 6) % 7; // понедельник — первый день недели
        return addDays(day, -shift);
    }

    function sameDay(first, second) {
        return first.getFullYear() === second.getFullYear()
            && first.getMonth() === second.getMonth()
            && first.getDate() === second.getDate();
    }

    /**
     * Минуты от начала суток по локальным часам и минутам. Считается именно
     * настенное время, а не прошедшие миллисекунды: в день перехода на летнее
     * время сутки длятся 23 или 25 часов, а сетка всегда показывает 00:00–24:00.
     */
    function clockMinutes(date) {
        return date.getHours() * 60 + date.getMinutes()
            + date.getSeconds() / 60 + date.getMilliseconds() / 60000;
    }

    /** Локальная дата в формате YYYY-MM-DD (без перевода в UTC). */
    function localDateKey(date) {
        return date.getFullYear() + '-' + pad2(date.getMonth() + 1) + '-' + pad2(date.getDate());
    }

    /** UTC-offset браузера для конкретной даты, например +03:00. */
    function formatOffset(date) {
        var offsetMinutes = -date.getTimezoneOffset();
        var sign = offsetMinutes >= 0 ? '+' : '-';
        var absolute = Math.abs(offsetMinutes);
        return sign + pad2(Math.floor(absolute / 60)) + ':' + pad2(absolute % 60);
    }

    /** Локальные дата и время с offset — формат OffsetDateTime для API. */
    function toApiDateTime(date) {
        return date.getFullYear() + '-' + pad2(date.getMonth() + 1) + '-' + pad2(date.getDate())
            + 'T' + pad2(date.getHours()) + ':' + pad2(date.getMinutes())
            + ':' + pad2(date.getSeconds()) + '.' + pad3(date.getMilliseconds())
            + formatOffset(date);
    }

    function parseApiDate(value) {
        var parsed = new Date(value);
        return isNaN(parsed.getTime()) ? null : parsed;
    }

    function capitalize(text) {
        return text ? text.charAt(0).toUpperCase() + text.slice(1) : text;
    }

    /** Метка диапазона недели: «7 – 13 декабря 2026 г.». */
    function formatWeekRange(start, end) {
        if (start.getFullYear() === end.getFullYear() && start.getMonth() === end.getMonth()) {
            return start.getDate() + ' – ' + dateFormats.dayMonthYear.format(end);
        }
        if (start.getFullYear() === end.getFullYear()) {
            return dateFormats.dayMonth.format(start) + ' – '
                + dateFormats.dayMonthYear.format(end);
        }
        return dateFormats.dayMonthYear.format(start) + ' – '
            + dateFormats.dayMonthYear.format(end);
    }

    function formatDayTitle(date) {
        return capitalize(dateFormats.weekdayLong.format(date)) + ', '
            + dateFormats.dayMonthYear.format(date);
    }

    /** Время суток по минутам от начала дня; 1440 отображается как 24:00. */
    function formatClock(totalMinutes) {
        var minutes = Math.round(totalMinutes);
        if (minutes >= MINUTES_PER_DAY) {
            return '24:00';
        }
        if (minutes < 0) {
            minutes = 0;
        }
        return pad2(Math.floor(minutes / 60)) + ':' + pad2(minutes % 60);
    }

    function formatHour(hour) {
        return pad2(hour) + ':00';
    }

    /* ---------------------------------------------------------------------
       Утилиты: DOM, цвета и категории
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

    function closest(node, selector) {
        while (node && node !== document) {
            if (node.nodeType === 1 && node.matches(selector)) {
                return node;
            }
            node = node.parentNode;
        }
        return null;
    }

    /** Приводит цвет категории к #RRGGBB; иначе — нейтральный серый. */
    function normalizeColor(color) {
        return typeof color === 'string' && /^#[0-9a-fA-F]{6}$/.test(color)
            ? color
            : NEUTRAL_CATEGORY_COLOR;
    }

    function colorWithAlpha(color, alpha) {
        var normalized = normalizeColor(color);
        var value = parseInt(normalized.slice(1), 16);
        var red = (value >> 16) & 255;
        var green = (value >> 8) & 255;
        var blue = value & 255;
        return 'rgba(' + red + ', ' + green + ', ' + blue + ', ' + alpha + ')';
    }

    function findCategory(categoryId) {
        if (categoryId === null || categoryId === undefined || categoryId === '') {
            return null;
        }
        var key = String(categoryId);
        for (var index = 0; index < state.categories.length; index += 1) {
            if (String(state.categories[index].id) === key) {
                return state.categories[index];
            }
        }
        return null;
    }

    function getCategoryColor(categoryId) {
        var category = findCategory(categoryId);
        return category ? normalizeColor(category.color) : NEUTRAL_CATEGORY_COLOR;
    }

    function isCategoryHidden(categoryId) {
        return state.hiddenCategoryIds[String(categoryId)] === true;
    }

    /* ---------------------------------------------------------------------
       Каркас календаря
       --------------------------------------------------------------------- */

    function buildShell() {
        elements.root.textContent = '';

        var toolbar = element('div', 'cal-toolbar');
        var heading = element('div', 'cal-toolbar__heading');
        var title = element('h1', 'cal-toolbar__title');
        var status = element('span', 'cal-status');
        status.setAttribute('role', 'status');
        status.setAttribute('aria-live', 'polite');
        status.hidden = true;
        heading.append(title, status);

        var actions = element('div', 'cal-toolbar__actions');
        var previousButton = createNavButton('← Пред.', 'Предыдущая неделя');
        var todayButton = createNavButton('Сегодня', 'Перейти к текущей неделе');
        var nextButton = createNavButton('След. →', 'Следующая неделя');
        actions.append(previousButton, todayButton, nextButton);
        toolbar.append(heading, actions);

        var scroll = element('div', 'cal-scroll');
        scroll.setAttribute('tabindex', '0');
        scroll.setAttribute('aria-label', 'Сетка недели');

        var canvas = element('div', 'cal-canvas');
        var header = element('div', 'cal-header');
        var body = element('div', 'cal-body');
        canvas.append(header, body);
        scroll.append(canvas);

        elements.root.append(toolbar, scroll);

        state.ui = {
            title: title,
            status: status,
            previousButton: previousButton,
            todayButton: todayButton,
            nextButton: nextButton,
            scroll: scroll,
            header: header,
            body: body,
            grid: null,
            nowLine: null,
            todayIndex: -1
        };

        previousButton.addEventListener('click', function () {
            moveWeek(-7);
        });
        todayButton.addEventListener('click', function () {
            goToToday();
        });
        nextButton.addEventListener('click', function () {
            moveWeek(7);
        });
        body.addEventListener('click', handleCalendarClick);
    }

    function createNavButton(label, ariaLabel) {
        var button = element('button', 'btn btn--secondary btn--sm', label);
        button.type = 'button';
        button.setAttribute('aria-label', ariaLabel);
        return button;
    }

    function setStatus(message) {
        if (!state.ui) {
            return;
        }
        state.ui.status.textContent = message || '';
        state.ui.status.hidden = !message;
    }

    function setLoading(loading) {
        state.loading = loading;
        if (elements.root) {
            elements.root.setAttribute('aria-busy', loading ? 'true' : 'false');
        }
    }

    function moveWeek(days) {
        state.weekStart = addDays(state.weekStart, days);
        loadWeek(false);
    }

    function goToToday() {
        state.weekStart = startOfWeek(new Date());
        loadWeek(false);
    }

    /* ---------------------------------------------------------------------
       Заголовки дней недели
       --------------------------------------------------------------------- */

    function renderHeader() {
        if (!state.ui) {
            return;
        }

        var weekEnd = addDays(state.weekStart, 6);
        state.ui.title.textContent = formatWeekRange(state.weekStart, weekEnd);
        state.ui.title.title = 'Неделя ' + formatWeekRange(state.weekStart, weekEnd);

        var header = state.ui.header;
        header.textContent = '';

        var gutter = element('div', 'cal-header__gutter', 'UTC' + formatOffset(new Date()));
        gutter.title = 'Часовой пояс браузера';
        gutter.setAttribute('aria-hidden', 'true');
        header.append(gutter);

        var today = new Date();
        for (var index = 0; index < 7; index += 1) {
            var date = addDays(state.weekStart, index);
            var cell = element('div', 'cal-header__day');
            if (sameDay(date, today)) {
                cell.classList.add('is-today');
                cell.setAttribute('aria-current', 'date');
            }
            cell.title = formatDayTitle(date);
            cell.setAttribute('aria-label', formatDayTitle(date));

            var weekday = element('span', 'cal-header__weekday',
                capitalize(dateFormats.weekdayShort.format(date)));
            weekday.setAttribute('aria-hidden', 'true');
            var number = element('span', 'cal-header__date', String(date.getDate()));
            number.setAttribute('aria-hidden', 'true');

            cell.append(weekday, number);
            header.append(cell);
        }
    }

    /* ---------------------------------------------------------------------
       Загрузка задач
       --------------------------------------------------------------------- */

    function rangeKey() {
        return localDateKey(state.weekStart) + '..' + localDateKey(addDays(state.weekStart, 6));
    }

    function tasksPath() {
        var from = toApiDateTime(addDays(state.weekStart, 0)); // понедельник 00:00:00.000
        var to = toApiDateTime(endOfDay(addDays(state.weekStart, 6)));
        return '/tasks?from=' + encodeURIComponent(from) + '&to=' + encodeURIComponent(to);
    }

    /**
     * Загружает задачи текущей недели.
     *
     * @param {boolean} force true — перезапросить даже тот же диапазон
     *                        (refreshCalendar, повтор после ошибки)
     * @returns {Promise<Array>}
     */
    function loadWeek(force) {
        var key = rangeKey();
        if (!force && state.loadedKey === key && !state.error) {
            setStatus('');
            return Promise.resolve(state.tasks);
        }
        if (!force && state.pendingKey === key && state.pendingPromise) {
            return state.pendingPromise;
        }

        // Новый диапазон: старые задачи к нему не относятся, поэтому сразу
        // показываем пустую сетку, а не данные прошлой недели.
        state.error = null;
        if (state.loadedKey !== key) {
            state.tasks = [];
            state.loadedKey = null;
            renderGrid();
        }

        var sequence = state.requestSeq + 1;
        state.requestSeq = sequence;
        setLoading(true);
        setStatus('Загружаем задачи…');
        renderHeader();

        var request = apiGet(tasksPath()).then(function (data) {
            if (sequence !== state.requestSeq) {
                return state.tasks; // ответ устаревшего запроса
            }
            setLoading(false);
            state.tasks = Array.isArray(data) ? data : [];
            state.loadedKey = key;
            state.error = null;
            setStatus('');
            renderGrid();
            return state.tasks;
        }).catch(function (error) {
            if (sequence !== state.requestSeq) {
                return state.tasks;
            }
            setLoading(false);
            if (error && error.status === 401) {
                redirectToAuth();
                return state.tasks;
            }
            state.tasks = [];
            state.loadedKey = null;
            state.error = error || new Error('Не удалось загрузить задачи.');
            setStatus('');
            renderError(state.error);
            return state.tasks;
        });

        state.pendingKey = key;
        state.pendingPromise = request;
        var clearPending = function () {
            if (state.pendingPromise === request) {
                state.pendingKey = null;
                state.pendingPromise = null;
            }
        };
        request.then(clearPending, clearPending);
        return request;
    }

    /* ---------------------------------------------------------------------
       Загрузка категорий (один раз за страницу)
       --------------------------------------------------------------------- */

    function loadCategories() {
        if (state.categoriesPromise) {
            return state.categoriesPromise;
        }

        state.categoriesPromise = apiGet('/categories').then(function (data) {
            state.categories = (Array.isArray(data) ? data : []).filter(function (category) {
                return category
                    && category.id !== null
                    && category.id !== undefined
                    && typeof category.name === 'string'
                    && typeof category.color === 'string';
            });
            state.categoriesLoaded = true;
            state.categoriesError = null;
            renderFilters();
            // Перекрашиваем уже отрисованные задачи, если они успели загрузиться
            // раньше справочника.
            renderGrid();
            return state.categories;
        }).catch(function (error) {
            if (error && error.status === 401) {
                redirectToAuth();
                return [];
            }
            state.categoriesLoaded = true;
            state.categoriesError = error;
            renderFilters();
            return [];
        });

        return state.categoriesPromise;
    }

    /* ---------------------------------------------------------------------
       Фильтры категорий
       --------------------------------------------------------------------- */

    function renderFilters() {
        if (!elements.filters) {
            return;
        }
        elements.filters.textContent = '';
        elements.filters.setAttribute('role', 'group');
        elements.filters.setAttribute('aria-label', 'Фильтры категорий');

        if (!state.categoriesLoaded) {
            elements.filters.append(element('p', 'cal-filters-note', 'Загружаем категории…'));
            return;
        }

        if (!state.categories.length) {
            var message = state.categoriesError
                ? 'Не удалось загрузить категории.'
                : 'Категории не найдены.';
            var note = element('p', 'cal-filters-note cal-filters-note--error', message);
            note.setAttribute('role', 'alert');
            elements.filters.append(note);
            return;
        }

        state.categories.forEach(function (category) {
            var color = normalizeColor(category.color);
            var label = element('label', 'cal-filter');

            var input = document.createElement('input');
            input.type = 'checkbox';
            input.className = 'cal-filter__input';
            input.checked = !isCategoryHidden(category.id);
            input.value = String(category.id);
            input.setAttribute('aria-label', category.name);

            var marker = element('span', 'cal-filter__marker');
            marker.style.setProperty('--filter-color', color);
            marker.setAttribute('aria-hidden', 'true');

            var name = element('span', 'cal-filter__name', category.name);

            input.addEventListener('change', function () {
                if (input.checked) {
                    delete state.hiddenCategoryIds[String(category.id)];
                } else {
                    state.hiddenCategoryIds[String(category.id)] = true;
                }
                // Фильтрация только на клиенте: новый API-запрос не нужен.
                renderGrid();
            });

            label.append(input, marker, name);
            elements.filters.append(label);
        });
    }

    /* ---------------------------------------------------------------------
       Раскладка задач по дням и дорожкам
       --------------------------------------------------------------------- */

    function isTaskVisible(task) {
        if (task.categoryId === null || task.categoryId === undefined) {
            return true; // задача без категории видна всегда
        }
        return !isCategoryHidden(task.categoryId);
    }

    /**
     * Режет задачи на сегменты по дням недели.
     *
     * @returns {Array<Array<object>>} семь массивов сегментов, с понедельника
     */
    function buildSegments() {
        var days = [];
        var index;
        for (index = 0; index < 7; index += 1) {
            days.push([]);
        }

        state.tasks.forEach(function (task) {
            if (!task || !isTaskVisible(task)) {
                return;
            }
            var start = parseApiDate(task.startsAt);
            var end = parseApiDate(task.endsAt);
            if (!start || !end || end <= start) {
                return;
            }

            for (var dayIndex = 0; dayIndex < 7; dayIndex += 1) {
                var dayStart = addDays(state.weekStart, dayIndex);
                var dayEnd = addDays(state.weekStart, dayIndex + 1);
                if (start >= dayEnd || end <= dayStart) {
                    continue;
                }

                var visibleStartMinute = start.getTime() <= dayStart.getTime()
                    ? 0
                    : clockMinutes(start);
                var visibleEndMinute = end.getTime() >= dayEnd.getTime()
                    ? MINUTES_PER_DAY
                    : clockMinutes(end);
                if (visibleEndMinute <= visibleStartMinute) {
                    // Перевод часов назад в день перехода на зимнее время:
                    // настенные часы окончания могут быть меньше начала.
                    // В этом редком случае используем фактические минуты.
                    visibleStartMinute = (Math.max(start, dayStart) - dayStart) / 60000;
                    visibleEndMinute = (Math.min(end, dayEnd) - dayStart) / 60000;
                }
                days[dayIndex].push({
                    task: task,
                    dayIndex: dayIndex,
                    startMinute: visibleStartMinute,
                    endMinute: visibleEndMinute,
                    continuedBefore: start < dayStart,
                    continuedAfter: end > dayEnd,
                    lane: 0,
                    columns: 1
                });
            }
        });

        return days;
    }

    function compareSegments(first, second) {
        if (first.startMinute !== second.startMinute) {
            return first.startMinute - second.startMinute;
        }
        if (first.endMinute !== second.endMinute) {
            return second.endMinute - first.endMinute; // длинные задачи первыми
        }
        return String(first.task.id).localeCompare(String(second.task.id));
    }

    /**
     * Раскладывает сегменты одного дня по горизонтальным дорожкам.
     *
     * Дорожка занимается задачей до её окончания; следующая задача может
     * использовать освободившуюся дорожку. Ширина карточек определяется
     * максимальным числом одновременно идущих задач в группе пересечений.
     */
    function layoutSegments(segments) {
        segments.sort(compareSegments);

        var laneEnds = [];
        segments.forEach(function (segment) {
            var lane = 0;
            while (lane < laneEnds.length && laneEnds[lane] > segment.startMinute) {
                lane += 1;
            }
            if (lane === laneEnds.length) {
                laneEnds.push(segment.endMinute);
            } else {
                laneEnds[lane] = segment.endMinute;
            }
            segment.lane = lane;
        });

        // Группа пересечений — цепочка сегментов, где каждый следующий
        // начинается раньше максимального окончания предыдущих.
        var group = [];
        var groupEnd = -Infinity;
        var flush = function () {
            if (!group.length) {
                return;
            }
            var columns = 1;
            group.forEach(function (segment) {
                columns = Math.max(columns, segment.lane + 1);
            });
            group.forEach(function (segment) {
                segment.columns = columns;
            });
            group = [];
            groupEnd = -Infinity;
        };

        segments.forEach(function (segment) {
            if (group.length && segment.startMinute >= groupEnd) {
                flush();
            }
            group.push(segment);
            groupEnd = Math.max(groupEnd, segment.endMinute);
        });
        flush();
    }

    /* ---------------------------------------------------------------------
       Отрисовка сетки и карточек
       --------------------------------------------------------------------- */

    function indexOfDayInWeek(date) {
        for (var index = 0; index < 7; index += 1) {
            if (sameDay(addDays(state.weekStart, index), date)) {
                return index;
            }
        }
        return -1;
    }

    function rememberScroll() {
        if (state.ui && state.ui.scroll) {
            state.scrollTop = state.ui.scroll.scrollTop;
        }
    }

    function renderGrid() {
        if (!state.ui || state.error) {
            return;
        }
        rememberScroll();

        var ui = state.ui;
        var grid = element('div', 'cal-grid');
        grid.setAttribute('role', 'group');
        grid.setAttribute('aria-label', 'Неделя ' + formatWeekRange(
            state.weekStart, addDays(state.weekStart, 6)));

        var timeGutter = element('div', 'cal-time-gutter');
        timeGutter.setAttribute('aria-hidden', 'true');
        for (var hour = 0; hour <= 24; hour += 1) {
            var label = element('span', 'cal-time-label', formatHour(hour));
            label.style.top = (hour / 24 * 100) + '%';
            if (hour === 0) {
                label.classList.add('cal-time-label--first');
            } else if (hour === 24) {
                label.classList.add('cal-time-label--last');
            }
            timeGutter.append(label);
        }
        grid.append(timeGutter);

        var todayIndex = indexOfDayInWeek(new Date());
        var segmentsByDay = buildSegments();
        for (var dayIndex = 0; dayIndex < 7; dayIndex += 1) {
            var date = addDays(state.weekStart, dayIndex);
            var column = element('div', 'cal-day');
            column.setAttribute('data-date', localDateKey(date));
            column.setAttribute('data-day-index', String(dayIndex));
            column.setAttribute('aria-label', formatDayTitle(date));
            if (dayIndex === todayIndex) {
                column.classList.add('is-today');
            }

            var segments = segmentsByDay[dayIndex];
            layoutSegments(segments);
            segments.forEach(function (segment) {
                column.append(createEventCard(segment));
            });
            grid.append(column);
        }

        ui.body.textContent = '';
        ui.body.append(grid);
        ui.grid = grid;
        ui.nowLine = null;
        ui.todayIndex = todayIndex;

        if (todayIndex !== -1) {
            var nowLine = element('div', 'cal-now');
            nowLine.setAttribute('aria-hidden', 'true');
            nowLine.style.setProperty('--today-index', String(todayIndex));
            ui.nowLine = nowLine;
            grid.append(nowLine);
            updateNowLine();
        }

        restoreScroll();
    }

    function createEventCard(segment) {
        var task = segment.task;
        var color = getCategoryColor(task.categoryId);
        var completed = task.status === 'completed';
        var duration = segment.endMinute - segment.startMinute;

        var card = element('button', 'cal-event');
        card.type = 'button';
        card.setAttribute('data-task-id', String(task.id));
        card.setAttribute('data-day-index', String(segment.dayIndex));
        card.setAttribute('data-lane', String(segment.lane));
        card.setAttribute('data-columns', String(segment.columns));
        card.setAttribute('data-start-minute', String(Math.round(segment.startMinute)));
        card.setAttribute('data-end-minute', String(Math.round(segment.endMinute)));

        if (completed) {
            card.classList.add('cal-event--completed');
        }
        if (duration < COMPACT_EVENT_MAX_MINUTES) {
            card.classList.add('cal-event--compact');
        }
        if (segment.continuedBefore) {
            card.classList.add('cal-event--continued-before');
        }
        if (segment.continuedAfter) {
            card.classList.add('cal-event--continued-after');
        }

        var topPercent = segment.startMinute / MINUTES_PER_DAY * 100;
        var heightPercent = duration / MINUTES_PER_DAY * 100;
        var laneWidth = 100 / segment.columns;
        card.style.top = topPercent.toFixed(4) + '%';
        card.style.height = 'calc(' + heightPercent.toFixed(4) + '% - 2px)';
        card.style.left = 'calc(' + (segment.lane * laneWidth).toFixed(4) + '% + 2px)';
        card.style.width = 'calc(' + laneWidth.toFixed(4) + '% - 4px)';
        card.style.setProperty('--event-accent', color);
        card.style.setProperty('--event-bg', colorWithAlpha(color, 0.12));
        card.style.setProperty('--event-border', colorWithAlpha(color, 0.38));

        var head = element('span', 'cal-event__head');
        if (completed) {
            var check = element('span', 'cal-event__check', '✓');
            check.setAttribute('aria-hidden', 'true');
            head.append(check);
        }
        head.append(element('span', 'cal-event__title', task.title || 'Без названия'));

        var time = element('span', 'cal-event__time',
            formatClock(segment.startMinute) + '–' + formatClock(segment.endMinute));
        card.append(head, time);

        var interval = taskIntervalLabel(task);
        var accessibleLabel = (task.title || 'Без названия')
            + ', ' + interval
            + (completed ? ', выполнена' : '');
        card.setAttribute('aria-label', accessibleLabel);
        card.title = (task.title || 'Без названия')
            + '\n' + interval
            + (completed ? '\nВыполнена' : '');

        card.addEventListener('click', function (event) {
            event.stopPropagation();
            openTaskEditor(task);
        });

        return card;
    }

    function taskIntervalLabel(task) {
        var start = parseApiDate(task.startsAt);
        var end = parseApiDate(task.endsAt);
        if (!start || !end) {
            return '';
        }
        return dateFormats.dateTime.format(start) + ' — ' + dateFormats.dateTime.format(end);
    }

    function restoreScroll() {
        var ui = state.ui;
        if (!ui || !ui.grid) {
            return;
        }
        if (!state.hasAutoScrolled) {
            state.hasAutoScrolled = true;
            var now = new Date();
            var todayIndex = indexOfDayInWeek(now);
            var minutes = todayIndex === -1
                ? DEFAULT_SCROLL_HOUR * 60
                : now.getHours() * 60 + now.getMinutes() - 120;
            minutes = Math.max(0, Math.min(MINUTES_PER_DAY - 1, minutes));
            var height = ui.grid.offsetHeight;
            ui.scroll.scrollTop = minutes / MINUTES_PER_DAY * height;
            return;
        }
        ui.scroll.scrollTop = state.scrollTop;
    }

    function updateNowLine() {
        if (!state.ui || !state.ui.nowLine) {
            return;
        }
        var now = new Date();
        var minutes = now.getHours() * 60 + now.getMinutes() + now.getSeconds() / 60;
        state.ui.nowLine.style.top = (minutes / MINUTES_PER_DAY * 100).toFixed(4) + '%';
        state.ui.nowLine.hidden = false;
    }

    function startNowTicker() {
        var lastDayKey = localDateKey(new Date());
        state.nowTimer = window.setInterval(function () {
            var dayKey = localDateKey(new Date());
            if (dayKey !== lastDayKey) {
                // Наступил новый день: обновляем выделение без запроса к API.
                lastDayKey = dayKey;
                renderHeader();
                renderGrid();
            }
            updateNowLine();
        }, NOW_UPDATE_INTERVAL_MS);
    }

    function renderError(error) {
        if (!state.ui) {
            return;
        }
        rememberScroll();
        var ui = state.ui;
        ui.body.textContent = '';
        ui.grid = null;
        ui.nowLine = null;
        ui.todayIndex = -1;

        var panel = element('div', 'cal-state cal-state--error');
        panel.setAttribute('role', 'alert');
        panel.append(element('p', 'cal-state__title', 'Не удалось загрузить задачи'));
        panel.append(element('p', 'cal-state__text',
            error && error.message ? error.message : 'Попробуйте ещё раз.'));

        var retry = element('button', 'btn btn--secondary btn--sm', 'Повторить');
        retry.type = 'button';
        retry.setAttribute('data-cal-retry', '');
        panel.append(retry);

        ui.body.append(panel);
    }

    /* ---------------------------------------------------------------------
       Взаимодействия
       --------------------------------------------------------------------- */

    function handleCalendarClick(event) {
        if (closest(event.target, '[data-cal-retry]')) {
            loadWeek(true);
            return;
        }

        var card = closest(event.target, '.cal-event');
        if (card) {
            // Клик по карточке обрабатывает сама карточка (openEditTaskModal).
            return;
        }

        var column = closest(event.target, '.cal-day');
        if (!column) {
            return;
        }

        var rect = column.getBoundingClientRect();
        if (!rect.height) {
            return;
        }
        var offsetY = Math.min(Math.max(event.clientY - rect.top, 0), rect.height);
        var minutes = Math.round(offsetY / rect.height * MINUTES_PER_DAY / SNAP_MINUTES)
            * SNAP_MINUTES;
        if (minutes >= MINUTES_PER_DAY) {
            minutes = MINUTES_PER_DAY - SNAP_MINUTES;
        }

        window.openCreateTaskModal(column.getAttribute('data-date'), formatClock(minutes));
    }

    function openTaskEditor(task) {
        window.openEditTaskModal(task);
    }

    /* ---------------------------------------------------------------------
       Публичный интерфейс для Task 07
       --------------------------------------------------------------------- */

    window.getCategories = function () {
        return state.categories.map(function (category) {
            return { id: category.id, name: category.name, color: category.color };
        });
    };

    window.getCategoryColor = function (categoryId) {
        return getCategoryColor(categoryId);
    };

    window.refreshCalendar = function () {
        return loadWeek(true);
    };

    // Временные заглушки до подключения Task 07. Если taskModal.js уже
    // определил эти функции, они не перезаписываются.
    if (typeof window.openCreateTaskModal !== 'function') {
        window.openCreateTaskModal = function (dateISO, timeHHmm) {
            console.log('[calendar] openCreateTaskModal', dateISO, timeHHmm);
        };
    }
    if (typeof window.openEditTaskModal !== 'function') {
        window.openEditTaskModal = function (task) {
            console.log('[calendar] openEditTaskModal', task);
        };
    }

    /* ---------------------------------------------------------------------
       Сессия и выход
       --------------------------------------------------------------------- */

    function redirectToAuth() {
        window.location.replace(AUTH_URL);
    }

    function showLogoutError(message) {
        if (!elements.logoutError) {
            return;
        }
        elements.logoutError.textContent = message;
        elements.logoutError.hidden = false;
    }

    function clearLogoutError() {
        if (!elements.logoutError) {
            return;
        }
        elements.logoutError.textContent = '';
        elements.logoutError.hidden = true;
    }

    function loadCurrentUser() {
        apiGet('/auth/me')
            .then(function (user) {
                var email = user && user.email ? user.email : '';
                elements.email.textContent = email || 'Пользователь';
                elements.email.title = email;
            })
            .catch(function (error) {
                if (error.status === 401) {
                    redirectToAuth();
                    return;
                }
                elements.email.textContent = 'Не удалось загрузить';
                showLogoutError(error.message);
            });
    }

    function initLogout() {
        if (!elements.logoutButton) {
            return;
        }
        elements.logoutButton.addEventListener('click', function () {
            clearLogoutError();
            elements.logoutButton.disabled = true;
            elements.logoutButton.textContent = 'Выходим…';

            apiPost('/auth/logout')
                .then(function () {
                    redirectToAuth();
                })
                .catch(function (error) {
                    // Сессия могла уже истечь — тогда всё равно возвращаем на вход.
                    if (error.status === 401) {
                        redirectToAuth();
                        return;
                    }
                    elements.logoutButton.disabled = false;
                    elements.logoutButton.textContent = 'Выйти';
                    showLogoutError(error.message);
                });
        });
    }

    /* ---------------------------------------------------------------------
       Инициализация
       --------------------------------------------------------------------- */

    buildShell();
    renderHeader();
    renderFilters();
    renderGrid();
    startNowTicker();
    loadCategories();
    loadWeek(true);
    loadCurrentUser();
    initLogout();
})();