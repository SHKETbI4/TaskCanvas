/**
 * Модальное окно задачи (Task 07): создание, редактирование и удаление.
 *
 * Публичный интерфейс для календаря (Task 06) — ровно две функции:
 *   window.openCreateTaskModal(dateISO, timeHHmm)
 *   window.openEditTaskModal(task)
 *
 * Устройство:
 * - панель создаётся один раз (лениво, при первом открытии) и переиспользуется;
 * - фон затемнён, панель светлая, поля сгруппированы, основные действия — внизу;
 * - фокус удерживается внутри окна (Tab), Escape и «Отмена» закрывают без
 *   сохранения, фон кликом тоже закрывает окно;
 * - секция «Напоминания» видна только при редактировании существующей задачи.
 *
 * Даты. Значения `datetime-local` — это локальное «настенное» время браузера.
 * В API уходит ISO-8601 с локальным UTC-offset (раздел 4 CONTEXT.md), поэтому
 * `Date.toISOString()` не используется: он переводит дату в UTC. Значения,
 * полученные от backend (`OffsetDateTime`), преобразуются в локальное время
 * браузера штатным `Date`, а в поля формы попадают через локальные компоненты.
 *
 * Категории берутся из кэша календаря через `window.getCategories()`; повторный
 * `GET /api/categories` не выполняется. После успешного создания, изменения или
 * удаления вызывается `window.refreshCalendar()`.
 */
(function () {
    'use strict';

    var CREATE_TITLE = 'Новая задача';
    var EDIT_TITLE = 'Редактирование задачи';

    /** Время начала по умолчанию, если календарь его не передал. */
    var DEFAULT_START_TIME = '09:00';

    /** Длительность задачи по умолчанию — один час. */
    var DEFAULT_DURATION_MINUTES = 60;

    /** Элементы, на которые переводится фокус при обходе Tab. */
    var FOCUSABLE_SELECTOR = 'button:not([disabled]), input:not([disabled]), '
        + 'select:not([disabled]), textarea:not([disabled]), a[href], '
        + '[tabindex]:not([tabindex="-1"])';

    /** Локальные форматы для названий опций и сообщений. */
    var REMINDER_NOT_LOADED = 'Загружаем напоминания…';
    var REMINDER_EMPTY = 'Напоминаний пока нет.';
    var GENERIC_ERROR = 'Не удалось выполнить запрос. Попробуйте ещё раз.';

    var state = {
        open: false,
        /** 'create' | 'edit' */
        mode: 'create',
        /** Редактируемая задача; null в режиме создания. */
        task: null,
        /** Идёт запрос сохранения/удаления задачи: повторное нажатие блокируется. */
        busy: false,
        reminders: [],
        remindersLoading: false,
        /** Загрузка напоминаний завершилась ошибкой: пустой список не показываем. */
        remindersError: false,
        /** Номер запроса напоминаний, чтобы отбросить ответы закрытого окна. */
        remindersSeq: 0,
        /** Элемент, на который вернётся фокус после закрытия. */
        lastFocused: null,
        ui: null
    };

    /* ---------------------------------------------------------------------
       Утилиты: локальные даты
       --------------------------------------------------------------------- */

    function pad2(value) {
        return value < 10 ? '0' + value : String(value);
    }

    function pad3(value) {
        return value < 10 ? '00' + value : (value < 100 ? '0' + value : String(value));
    }

    /** Локальная дата в формате YYYY-MM-DD. */
    function localDateKey(date) {
        return date.getFullYear() + '-' + pad2(date.getMonth() + 1) + '-' + pad2(date.getDate());
    }

    /** UTC-offset браузера для конкретного момента, например +03:00. */
    function formatOffset(date) {
        var offsetMinutes = -date.getTimezoneOffset();
        var sign = offsetMinutes >= 0 ? '+' : '-';
        var absolute = Math.abs(offsetMinutes);
        return sign + pad2(Math.floor(absolute / 60)) + ':' + pad2(absolute % 60);
    }

    /** Локальное значение для `datetime-local`: YYYY-MM-DDTHH:mm. */
    function toInputValue(date) {
        return localDateKey(date) + 'T' + pad2(date.getHours()) + ':' + pad2(date.getMinutes());
    }

    /**
     * Разбирает значение `datetime-local` как локальное время браузера.
     * Возвращает Date или null, если значение неполное или несуществующее
     * (например, 31 февраля).
     */
    function parseInputValue(value) {
        if (typeof value !== 'string') {
            return null;
        }
        var match = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?$/.exec(value.trim());
        if (!match) {
            return null;
        }
        var year = Number(match[1]);
        var month = Number(match[2]);
        var day = Number(match[3]);
        var hours = Number(match[4]);
        var minutes = Number(match[5]);
        var seconds = match[6] === undefined ? 0 : Number(match[6]);

        var date = new Date(year, month - 1, day, hours, minutes, seconds, 0);
        if (date.getFullYear() !== year
            || date.getMonth() !== month - 1
            || date.getDate() !== day
            || date.getHours() !== hours
            || date.getMinutes() !== minutes) {
            return null;
        }
        return date;
    }

    /** ISO-8601 с локальным UTC-offset — формат OffsetDateTime для API. */
    function toApiDateTime(date) {
        return localDateKey(date) + 'T' + pad2(date.getHours()) + ':' + pad2(date.getMinutes())
            + ':' + pad2(date.getSeconds()) + '.' + pad3(date.getMilliseconds())
            + formatOffset(date);
    }

    /** Разбирает дату от backend; в браузере она становится локальным временем. */
    function parseApiDateTime(value) {
        if (!value) {
            return null;
        }
        var parsed = new Date(value);
        return isNaN(parsed.getTime()) ? null : parsed;
    }

    function addMinutes(date, minutes) {
        return new Date(date.getTime() + minutes * 60000);
    }

    /** Время начала по умолчанию: сегодня в 09:00 локального времени. */
    function defaultStart() {
        var now = new Date();
        return parseInputValue(localDateKey(now) + 'T' + DEFAULT_START_TIME) || now;
    }

    /**
     * Начало создаваемой задачи: переданная дата и время из временной сетки,
     * иначе — сегодня и 09:00. Некорректные значения не ломают форму.
     */
    function createStart(dateISO, timeHHmm) {
        var date = typeof dateISO === 'string' ? dateISO.trim() : '';
        var time = typeof timeHHmm === 'string' ? timeHHmm.trim() : '';

        if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) {
            date = localDateKey(new Date());
        }
        if (!/^\d{2}:\d{2}$/.test(time)) {
            time = DEFAULT_START_TIME;
        }

        var parsed = parseInputValue(date + 'T' + time);
        if (parsed) {
            return parsed;
        }
        return parseInputValue(date + 'T' + DEFAULT_START_TIME) || defaultStart();
    }

    /* ---------------------------------------------------------------------
       Утилиты: DOM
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

    function createInput(type, id) {
        var input = element('input', 'input');
        input.type = type;
        input.id = id;
        return input;
    }

    /** Поле формы в общих стилях: подпись сверху, контрол снизу. */
    function createField(id, labelText, control) {
        var field = element('div', 'field');
        var label = element('label', 'field__label', labelText);
        label.setAttribute('for', id);
        field.append(label, control);
        return field;
    }

    function appendOption(select, value, label) {
        var option = document.createElement('option');
        option.value = value;
        option.textContent = label;
        select.append(option);
        return option;
    }

    /* ---------------------------------------------------------------------
       Категории из кэша календаря (Task 06)
       --------------------------------------------------------------------- */

    function getCachedCategories() {
        if (typeof window.getCategories !== 'function') {
            return [];
        }
        var list;
        try {
            list = window.getCategories();
        } catch (e) {
            return [];
        }
        return Array.isArray(list) ? list : [];
    }

    /**
     * Заполняет `<select>` категорий. Пустое значение — «Без категории».
     * Если у задачи категория, которой нет в кэше, она сохраняется отдельной
     * опцией: иначе сохранение формы молча сбросило бы категорию.
     */
    function populateCategories(select, selectedId) {
        select.textContent = '';
        appendOption(select, '', 'Без категории');

        var selectedKey = selectedId === null || selectedId === undefined
            ? ''
            : String(selectedId);
        var found = false;

        getCachedCategories().forEach(function (category) {
            if (!category || category.id === null || category.id === undefined) {
                return;
            }
            var key = String(category.id);
            appendOption(select, key, typeof category.name === 'string' ? category.name : key);
            if (key === selectedKey) {
                found = true;
            }
        });

        if (selectedKey && !found) {
            appendOption(select, selectedKey, 'Категория #' + selectedKey);
            found = true;
        }

        select.value = found ? selectedKey : '';
    }

    function parseCategoryId(value) {
        if (value === '' || value === null || value === undefined) {
            return null;
        }
        var id = Number(value);
        return isNaN(id) ? null : id;
    }

    /* ---------------------------------------------------------------------
       Построение модального окна
       --------------------------------------------------------------------- */

    function ensureModal() {
        if (state.ui) {
            return state.ui;
        }

        var backdrop = element('div', 'modal-backdrop');
        backdrop.id = 'task-modal-backdrop';
        backdrop.hidden = true;
        backdrop.setAttribute('data-task-modal', '');

        var modal = element('div', 'task-modal');
        modal.setAttribute('role', 'dialog');
        modal.setAttribute('aria-modal', 'true');
        modal.setAttribute('aria-labelledby', 'task-modal-title');

        var header = element('div', 'task-modal__header');
        var title = element('h2', 'task-modal__title');
        title.id = 'task-modal-title';
        var closeButton = element('button', 'task-modal__close', '×');
        closeButton.type = 'button';
        closeButton.setAttribute('aria-label', 'Закрыть окно');
        header.append(title, closeButton);

        var scroll = element('div', 'task-modal__scroll');

        var form = element('form', 'task-form');
        form.id = 'task-form';
        form.noValidate = true;

        var titleInput = createInput('text', 'task-title');
        titleInput.placeholder = 'Например, подготовить отчёт';
        titleInput.autocomplete = 'off';
        titleInput.setAttribute('maxlength', '200');
        form.append(createField('task-title', 'Заголовок', titleInput));

        var descriptionInput = document.createElement('textarea');
        descriptionInput.className = 'input task-form__textarea';
        descriptionInput.id = 'task-description';
        descriptionInput.rows = 3;
        descriptionInput.placeholder = 'Детали, ссылки, заметки';
        descriptionInput.setAttribute('maxlength', '2000');
        form.append(createField('task-description', 'Описание', descriptionInput));

        var startInput = createInput('datetime-local', 'task-start');
        var endInput = createInput('datetime-local', 'task-end');
        var times = element('div', 'task-form__grid');
        times.append(
            createField('task-start', 'Начало', startInput),
            createField('task-end', 'Окончание', endInput)
        );
        form.append(times);

        var categorySelect = element('select', 'input');
        categorySelect.id = 'task-category';

        var statusSelect = element('select', 'input');
        statusSelect.id = 'task-status';
        appendOption(statusSelect, 'planned', 'Запланировано');
        appendOption(statusSelect, 'completed', 'Выполнено');

        var statusField = createField('task-status', 'Статус', statusSelect);
        // Статус есть только у существующей задачи: при создании он planned.
        statusField.hidden = true;

        var selects = element('div', 'task-form__grid');
        selects.append(
            createField('task-category', 'Категория', categorySelect),
            statusField
        );
        form.append(selects);

        scroll.append(form);

        /* --- Секция напоминаний (только при редактировании) --- */

        var remindersSection = element('section', 'task-modal__section');
        remindersSection.id = 'task-reminders';
        remindersSection.hidden = true;
        remindersSection.setAttribute('aria-labelledby', 'task-reminders-title');

        var remindersTitle = element('h3', 'task-modal__section-title', 'Напоминания');
        remindersTitle.id = 'task-reminders-title';

        var remindersList = element('ul', 'task-reminders');
        var remindersNote = element('p', 'task-reminders__note');
        remindersNote.hidden = true;

        var reminderForm = element('form', 'task-reminder-form');
        reminderForm.noValidate = true;

        var minutesLabel = element('label', 'visually-hidden', 'За сколько минут напомнить');
        minutesLabel.setAttribute('for', 'task-reminder-minutes');
        var minutesInput = createInput('number', 'task-reminder-minutes');
        minutesInput.min = '0';
        minutesInput.step = '1';
        minutesInput.inputMode = 'numeric';
        minutesInput.placeholder = 'За сколько минут';

        var reminderAddButton = element('button', 'btn btn--secondary btn--sm', 'Добавить');
        reminderAddButton.type = 'submit';

        reminderForm.append(minutesLabel, minutesInput, reminderAddButton);

        var reminderError = element('p', 'form-error');
        reminderError.id = 'task-reminder-error';
        reminderError.setAttribute('role', 'alert');
        reminderError.hidden = true;

        remindersSection.append(
            remindersTitle,
            remindersList,
            remindersNote,
            reminderForm,
            reminderError
        );
        scroll.append(remindersSection);

        /* --- Подвал с действиями --- */

        var footer = element('div', 'task-modal__footer');
        var error = element('p', 'form-error');
        error.id = 'task-modal-error';
        error.setAttribute('role', 'alert');
        error.hidden = true;

        var actions = element('div', 'task-modal__actions');
        var deleteButton = element('button', 'btn btn--danger', 'Удалить');
        deleteButton.type = 'button';
        deleteButton.hidden = true;

        var spacer = element('span', 'task-modal__spacer');
        spacer.setAttribute('aria-hidden', 'true');

        var cancelButton = element('button', 'btn btn--secondary', 'Отмена');
        cancelButton.type = 'button';

        var saveButton = element('button', 'btn btn--primary', 'Сохранить');
        saveButton.type = 'submit';
        // Кнопка лежит вне <form>, но связана с ним атрибутом form: это
        // позволяет расположить секцию напоминаний между полями и действиями,
        // не вкладывая формы друг в друга.
        saveButton.setAttribute('form', 'task-form');

        actions.append(deleteButton, spacer, cancelButton, saveButton);
        footer.append(error, actions);
        modal.append(header, scroll, footer);
        backdrop.append(modal);
        document.body.append(backdrop);

        state.ui = {
            backdrop: backdrop,
            modal: modal,
            title: title,
            closeButton: closeButton,
            scroll: scroll,
            form: form,
            titleInput: titleInput,
            descriptionInput: descriptionInput,
            startInput: startInput,
            endInput: endInput,
            categorySelect: categorySelect,
            statusSelect: statusSelect,
            statusField: statusField,
            remindersSection: remindersSection,
            remindersList: remindersList,
            remindersNote: remindersNote,
            reminderForm: reminderForm,
            reminderMinutes: minutesInput,
            reminderAddButton: reminderAddButton,
            reminderError: reminderError,
            error: error,
            deleteButton: deleteButton,
            cancelButton: cancelButton,
            saveButton: saveButton
        };

        form.addEventListener('submit', handleSubmit);
        form.addEventListener('input', clearError);
        form.addEventListener('change', clearError);
        reminderForm.addEventListener('submit', handleAddReminder);
        cancelButton.addEventListener('click', close);
        closeButton.addEventListener('click', close);
        deleteButton.addEventListener('click', handleDelete);
        backdrop.addEventListener('mousedown', function (event) {
            if (event.target === backdrop) {
                close();
            }
        });
        // Escape и Tab обрабатываются на document: фокус может оказаться вне
        // панели (например, на фоне), и тогда событие до неё не дошло бы.
        document.addEventListener('keydown', handleKeydown);

        return state.ui;
    }

    /* ---------------------------------------------------------------------
       Открытие окна
       --------------------------------------------------------------------- */

    function showModal() {
        var ui = state.ui;
        ui.backdrop.hidden = false;
        ui.scroll.scrollTop = 0;
        // Пока окно открыто, фоновая страница не прокручивается.
        document.body.classList.add('is-modal-open');
        setBusy(false);
    }

    function openCreate(dateISO, timeHHmm) {
        var ui = ensureModal();
        var start = createStart(dateISO, timeHHmm);

        state.mode = 'create';
        state.task = null;
        state.open = true;
        state.busy = false;
        state.reminders = [];
        state.remindersLoading = false;
        state.remindersError = false;
        state.remindersSeq += 1;
        state.lastFocused = document.activeElement;

        ui.title.textContent = CREATE_TITLE;
        ui.deleteButton.hidden = true;
        ui.statusField.hidden = true;
        ui.remindersSection.hidden = true;
        ui.remindersList.textContent = '';
        ui.remindersNote.hidden = true;
        ui.reminderMinutes.value = '';
        clearReminderError();

        ui.titleInput.value = '';
        ui.descriptionInput.value = '';
        ui.startInput.value = toInputValue(start);
        ui.endInput.value = toInputValue(addMinutes(start, DEFAULT_DURATION_MINUTES));

        populateCategories(ui.categorySelect, null);
        ui.statusSelect.value = 'planned';

        clearError();
        showModal();
        ui.titleInput.focus();
    }

    function openEdit(task) {
        if (!task || task.id === null || task.id === undefined) {
            return;
        }

        var ui = ensureModal();

        state.mode = 'edit';
        state.task = task;
        state.open = true;
        state.busy = false;
        state.lastFocused = document.activeElement;

        ui.title.textContent = EDIT_TITLE;
        ui.deleteButton.hidden = false;
        ui.statusField.hidden = false;
        ui.remindersSection.hidden = false;
        ui.remindersList.textContent = '';
        ui.reminderMinutes.value = '';
        clearReminderError();

        ui.titleInput.value = typeof task.title === 'string' ? task.title : '';
        ui.descriptionInput.value = typeof task.description === 'string' ? task.description : '';

        var start = parseApiDateTime(task.startsAt) || defaultStart();
        var end = parseApiDateTime(task.endsAt);
        if (!end || end.getTime() <= start.getTime()) {
            end = addMinutes(start, DEFAULT_DURATION_MINUTES);
        }
        ui.startInput.value = toInputValue(start);
        ui.endInput.value = toInputValue(end);

        populateCategories(ui.categorySelect, task.categoryId);
        ui.statusSelect.value = task.status === 'completed' ? 'completed' : 'planned';

        clearError();
        showModal();
        loadReminders(task.id);
        ui.titleInput.focus();
    }

    /** Закрывает окно без сохранения; во время запроса закрытие блокируется. */
    function close() {
        if (!state.open || state.busy || !state.ui) {
            return;
        }
        state.open = false;
        state.busy = false;
        state.reminders = [];
        state.remindersLoading = false;
        state.remindersError = false;
        // Ответы уже отправленных запросов напоминаний больше не нужны.
        state.remindersSeq += 1;
        state.ui.backdrop.hidden = true;
        document.body.classList.remove('is-modal-open');

        var target = state.lastFocused;
        state.lastFocused = null;
        if (target && document.body.contains(target) && typeof target.focus === 'function') {
            target.focus();
        }
    }

    /* ---------------------------------------------------------------------
       Состояния: занятость и сообщения
       --------------------------------------------------------------------- */

    function setBusy(busy) {
        var ui = state.ui;
        if (!ui) {
            return;
        }
        state.busy = busy;

        ui.saveButton.disabled = busy;
        ui.saveButton.textContent = busy ? 'Сохраняем…' : 'Сохранить';
        ui.deleteButton.disabled = busy;
        if (!busy) {
            ui.deleteButton.textContent = 'Удалить';
        }
        ui.cancelButton.disabled = busy;
        ui.closeButton.disabled = busy;
        ui.form.setAttribute('aria-busy', busy ? 'true' : 'false');
    }

    function showError(message) {
        if (!state.ui) {
            return;
        }
        state.ui.error.textContent = message;
        state.ui.error.hidden = false;
    }

    function clearError() {
        if (!state.ui) {
            return;
        }
        state.ui.error.textContent = '';
        state.ui.error.hidden = true;
    }

    function showReminderError(message) {
        if (!state.ui) {
            return;
        }
        state.ui.reminderError.textContent = message;
        state.ui.reminderError.hidden = false;
    }

    function clearReminderError() {
        if (!state.ui) {
            return;
        }
        state.ui.reminderError.textContent = '';
        state.ui.reminderError.hidden = true;
    }

    /* ---------------------------------------------------------------------
       Сохранение и удаление задачи
       --------------------------------------------------------------------- */

    function handleSubmit(event) {
        if (event) {
            event.preventDefault();
        }
        if (!state.open || state.busy || !state.ui) {
            return;
        }

        var ui = state.ui;
        clearError();

        var title = ui.titleInput.value.trim();
        if (!title) {
            showError('Укажите название задачи');
            ui.titleInput.focus();
            return;
        }

        var start = parseInputValue(ui.startInput.value);
        if (!start) {
            showError('Укажите дату и время начала');
            ui.startInput.focus();
            return;
        }

        var end = parseInputValue(ui.endInput.value);
        if (!end) {
            showError('Укажите дату и время окончания');
            ui.endInput.focus();
            return;
        }
        if (end.getTime() <= start.getTime()) {
            showError('Время окончания должно быть позже времени начала');
            ui.endInput.focus();
            return;
        }

        var payload = {
            title: title,
            description: ui.descriptionInput.value.trim() || null,
            startsAt: toApiDateTime(start),
            endsAt: toApiDateTime(end),
            categoryId: parseCategoryId(ui.categorySelect.value)
        };
        if (state.mode === 'edit') {
            payload.status = ui.statusSelect.value;
        }

        setBusy(true);

        var request;
        try {
            request = state.mode === 'edit'
                ? apiPut('/tasks/' + encodeURIComponent(String(state.task.id)), payload)
                : apiPost('/tasks', payload);
        } catch (error) {
            setBusy(false);
            showError(error && error.message ? error.message : GENERIC_ERROR);
            return;
        }

        request.then(function () {
            setBusy(false);
            close();
            refreshCalendar();
        }, function (error) {
            // Введённые значения остаются в полях: пользователь исправляет
            // данные и повторяет отправку.
            setBusy(false);
            showError(error && error.message ? error.message : GENERIC_ERROR);
        });
    }

    function handleDelete() {
        if (!state.open || state.busy || !state.ui || state.mode !== 'edit' || !state.task) {
            return;
        }

        var ui = state.ui;
        var title = typeof state.task.title === 'string' && state.task.title
            ? state.task.title
            : 'эту задачу';

        // confirm() разрешён только здесь — перед удалением задачи.
        if (!window.confirm('Удалить задачу «' + title + '»?')) {
            return;
        }

        clearError();
        setBusy(true);
        ui.deleteButton.textContent = 'Удаляем…';

        var request;
        try {
            request = apiDelete('/tasks/' + encodeURIComponent(String(state.task.id)));
        } catch (error) {
            setBusy(false);
            showError(error && error.message ? error.message : GENERIC_ERROR);
            return;
        }
        request.then(function () {
            setBusy(false);
            close();
            refreshCalendar();
        }, function (error) {
            setBusy(false);
            showError(error && error.message ? error.message : GENERIC_ERROR);
        });
    }

    function refreshCalendar() {
        if (typeof window.refreshCalendar === 'function') {
            try {
                window.refreshCalendar();
            } catch (e) {
                // Ошибку обновления календаря показывает сам календарь.
            }
        }
    }

    /* ---------------------------------------------------------------------
       Напоминания задачи
       --------------------------------------------------------------------- */

    function sortReminders() {
        state.reminders.sort(function (first, second) {
            if (first.minutesBeforeStart !== second.minutesBeforeStart) {
                return first.minutesBeforeStart - second.minutesBeforeStart;
            }
            return String(first.id).localeCompare(String(second.id));
        });
    }

    function loadReminders(taskId) {
        var sequence = state.remindersSeq + 1;
        state.remindersSeq = sequence;
        state.reminders = [];
        state.remindersLoading = true;
        state.remindersError = false;
        clearReminderError();
        renderReminders();

        var request;
        try {
            request = apiGet('/tasks/' + encodeURIComponent(String(taskId)) + '/reminders');
        } catch (error) {
            state.remindersLoading = false;
            state.remindersError = true;
            renderReminders();
            showReminderError(error && error.message ? error.message : GENERIC_ERROR);
            return;
        }
        request.then(function (data) {
            if (sequence !== state.remindersSeq || !state.open) {
                return;
            }
            state.remindersLoading = false;
            state.remindersError = false;
            state.reminders = Array.isArray(data) ? data.slice() : [];
            sortReminders();
            renderReminders();
        }, function (error) {
            if (sequence !== state.remindersSeq || !state.open) {
                return;
            }
            state.remindersLoading = false;
            state.remindersError = true;
            state.reminders = [];
            renderReminders();
            showReminderError(error && error.message
                ? error.message
                : 'Не удалось загрузить напоминания.');
        });
    }

    function renderReminders() {
        var ui = state.ui;
        if (!ui) {
            return;
        }

        ui.remindersList.textContent = '';

        if (state.remindersLoading) {
            ui.remindersNote.textContent = REMINDER_NOT_LOADED;
            ui.remindersNote.hidden = false;
            return;
        }

        if (!state.reminders.length) {
            // При ошибке загрузки сообщение об ошибке уже показано отдельно.
            if (state.remindersError) {
                ui.remindersNote.hidden = true;
                return;
            }
            ui.remindersNote.textContent = REMINDER_EMPTY;
            ui.remindersNote.hidden = false;
            return;
        }

        ui.remindersNote.hidden = true;
        state.reminders.forEach(function (reminder) {
            ui.remindersList.append(createReminderRow(reminder));
        });
    }

    function createReminderRow(reminder) {
        var item = element('li', 'task-reminder');
        item.setAttribute('data-reminder-id', String(reminder.id));

        var text = element('span', 'task-reminder__text',
            'За ' + reminder.minutesBeforeStart + ' минут');

        var removeButton = element('button', 'btn btn--ghost btn--sm', 'Удалить');
        removeButton.type = 'button';
        removeButton.setAttribute('aria-label',
            'Удалить напоминание за ' + reminder.minutesBeforeStart + ' минут');
        removeButton.addEventListener('click', function () {
            removeReminder(reminder, removeButton);
        });

        item.append(text, removeButton);
        return item;
    }

    /** Минуты из числового поля: целое неотрицательное число либо null. */
    function parseMinutes(rawValue) {
        var value = typeof rawValue === 'string' ? rawValue.trim() : '';
        if (!/^\d+$/.test(value)) {
            return null;
        }
        var minutes = Number(value);
        return isFinite(minutes) ? minutes : null;
    }

    function handleAddReminder(event) {
        if (event) {
            event.preventDefault();
        }
        if (!state.open || state.busy || !state.ui || state.mode !== 'edit' || !state.task) {
            return;
        }

        var ui = state.ui;
        clearReminderError();

        var minutes = parseMinutes(ui.reminderMinutes.value);
        if (minutes === null) {
            showReminderError('Укажите количество минут целым неотрицательным числом.');
            ui.reminderMinutes.focus();
            return;
        }

        ui.reminderAddButton.disabled = true;
        ui.reminderAddButton.textContent = 'Добавляем…';

        var request;
        try {
            request = apiPost('/tasks/' + encodeURIComponent(String(state.task.id)) + '/reminders', {
                minutesBeforeStart: minutes
            });
        } catch (error) {
            ui.reminderAddButton.disabled = false;
            ui.reminderAddButton.textContent = 'Добавить';
            showReminderError(error && error.message ? error.message : GENERIC_ERROR);
            return;
        }
        request.then(function (created) {
            ui.reminderAddButton.disabled = false;
            ui.reminderAddButton.textContent = 'Добавить';
            if (created && created.id !== null && created.id !== undefined) {
                state.reminders.push(created);
                sortReminders();
            }
            ui.reminderMinutes.value = '';
            renderReminders();
            ui.reminderMinutes.focus();
        }, function (error) {
            ui.reminderAddButton.disabled = false;
            ui.reminderAddButton.textContent = 'Добавить';
            // Ошибка backend (в том числе CONFLICT) показывается текстом,
            // введённое значение остаётся в поле.
            showReminderError(error && error.message ? error.message : GENERIC_ERROR);
        });
    }

    function removeReminder(reminder, button) {
        if (!state.open || state.busy) {
            return;
        }

        clearReminderError();
        button.disabled = true;
        button.textContent = 'Удаляем…';

        var request;
        try {
            request = apiDelete('/reminders/' + encodeURIComponent(String(reminder.id)));
        } catch (error) {
            button.disabled = false;
            button.textContent = 'Удалить';
            showReminderError(error && error.message ? error.message : GENERIC_ERROR);
            return;
        }
        request.then(function () {
            state.reminders = state.reminders.filter(function (item) {
                return String(item.id) !== String(reminder.id);
            });
            renderReminders();
        }, function (error) {
            button.disabled = false;
            button.textContent = 'Удалить';
            showReminderError(error && error.message
                ? error.message
                : 'Не удалось удалить напоминание.');
        });
    }

    /* ---------------------------------------------------------------------
       Клавиатура и фокус
       --------------------------------------------------------------------- */

    function getFocusable() {
        var ui = state.ui;
        if (!ui) {
            return [];
        }
        var nodes = ui.modal.querySelectorAll(FOCUSABLE_SELECTOR);
        var focusable = [];
        Array.prototype.forEach.call(nodes, function (node) {
            if (node.closest('[hidden]')) {
                return;
            }
            if (node.getClientRects().length === 0) {
                return;
            }
            focusable.push(node);
        });
        return focusable;
    }

    function handleKeydown(event) {
        if (!state.open) {
            return;
        }

        if (event.key === 'Escape') {
            if (!state.busy) {
                event.preventDefault();
                close();
            }
            return;
        }

        if (event.key !== 'Tab') {
            return;
        }

        var focusable = getFocusable();
        if (!focusable.length) {
            return;
        }
        var first = focusable[0];
        var last = focusable[focusable.length - 1];

        if (event.shiftKey && document.activeElement === first) {
            event.preventDefault();
            last.focus();
        } else if (!event.shiftKey && document.activeElement === last) {
            event.preventDefault();
            first.focus();
        }
    }

    /* ---------------------------------------------------------------------
       Публичный интерфейс
       --------------------------------------------------------------------- */

    window.openCreateTaskModal = function (dateISO, timeHHmm) {
        openCreate(dateISO, timeHHmm);
    };

    window.openEditTaskModal = function (task) {
        openEdit(task);
    };
})();
