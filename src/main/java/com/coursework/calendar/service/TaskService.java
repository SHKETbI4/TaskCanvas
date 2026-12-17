package com.coursework.calendar.service;

import com.coursework.calendar.dao.TaskDao;
import com.coursework.calendar.dao.TaskHistoryDao;
import com.coursework.calendar.model.Task;
import com.coursework.calendar.model.TaskRequest;
import com.coursework.calendar.util.ApiException;
import com.coursework.calendar.util.ConnectionManager;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Бизнес-логика задач (Task 03): валидация входных данных, CRUD и аудит
 * изменений в {@code task_history}.
 * <p>
 * Здесь, а не в сервлете, решается «что считать изменением»:
 * <ul>
 *   <li>изменилось {@code starts_at} и/или {@code ends_at} — одна строка
 *       {@code event_type='rescheduled'} только с этими двумя полями;</li>
 *   <li>изменился {@code status} — отдельная независимая строка
 *       {@code event_type='status_changed'} только со статусом;</li>
 *   <li>оба изменения в одном {@code PUT} дают две строки — это ожидаемое
 *       поведение, а не ошибка.</li>
 * </ul>
 * Обновление задачи и обе возможные записи аудита идут в одной транзакции
 * (ручное {@code setAutoCommit(false)} + commit/rollback, пула соединений в
 * проекте нет): частично сохранённого аудита быть не должно.
 * <p>
 * Валидация выполняется до обращения к БД, чтобы нарушения давали
 * {@code 400 VALIDATION_ERROR}, а не 500-ю ошибку от constraint-ов PostgreSQL.
 */
public class TaskService {

    private static final Logger LOG = Logger.getLogger(TaskService.class.getName());

    /** Тип события аудита: изменилось время начала/окончания. */
    private static final String EVENT_RESCHEDULED = "rescheduled";

    /** Тип события аудита: изменился статус. */
    private static final String EVENT_STATUS_CHANGED = "status_changed";

    /** Допустимые статусы задачи (constraint {@code tasks_valid_status}). */
    private static final Set<String> ALLOWED_STATUSES =
            Set.of(Task.STATUS_PLANNED, Task.STATUS_COMPLETED);

    private static final String NOT_FOUND_MESSAGE = "Задача не найдена";

    /** Ограничение колонки {@code tasks.title varchar(200)}. */
    private static final int MAX_TITLE_LENGTH = 200;

    /** Ограничение колонки {@code tasks.description varchar(2000)}. */
    private static final int MAX_DESCRIPTION_LENGTH = 2000;

    private final TaskDao taskDao = new TaskDao();

    private final TaskHistoryDao taskHistoryDao = new TaskHistoryDao();

    /**
     * Создаёт задачу текущего пользователя.
     * <p>
     * Если {@code status} не передан, задача создаётся со статусом
     * {@code planned} (значение по умолчанию в БД).
     *
     * @throws ApiException {@code 400 VALIDATION_ERROR} при неверных данных
     */
    public Task createTask(long userId, TaskRequest request) {
        String title = validateTitle(request.getTitle());
        String description = validateDescription(request.getDescription());
        OffsetDateTime startsAt = parseDate(request.getStartsAt(), "startsAt");
        OffsetDateTime endsAt = parseDate(request.getEndsAt(), "endsAt");
        validateInterval(startsAt, endsAt);
        String status = request.getStatus() == null
                ? Task.STATUS_PLANNED
                : validateStatus(request.getStatus());

        // id присваивает БД (generated always as identity), здесь он нулевой.
        Task task = new Task(0L, userId, request.getCategoryId(), title, description,
                startsAt, endsAt, status);
        Task created = taskDao.create(task);
        LOG.fine(() -> "Создана задача id=" + created.getId() + " у пользователя id=" + userId);
        return created;
    }

    /**
     * Задачи пользователя, пересекающиеся с диапазоном {@code [from, to]}
     * (условие {@code starts_at <= to AND ends_at >= from}), в порядке
     * {@code starts_at}.
     *
     * @throws ApiException {@code 400 VALIDATION_ERROR}, если {@code from}/{@code to}
     *                      не переданы или не являются ISO-8601 с offset
     */
    public List<Task> findTasksInRange(long userId, String rawFrom, String rawTo) {
        OffsetDateTime from = parseRangeBound(rawFrom, "from");
        OffsetDateTime to = parseRangeBound(rawTo, "to");
        return taskDao.findByUserAndRange(userId, from, to);
    }

    /**
     * Задача по id в пределах пользователя.
     *
     * @throws ApiException {@code 404 NOT_FOUND}, если задачи нет или она
     *                      принадлежит другому пользователю
     */
    public Task getTask(long userId, long taskId) {
        return taskDao.findByIdAndUser(taskId, userId)
                .orElseThrow(() -> new ApiException(404, "NOT_FOUND", NOT_FOUND_MESSAGE));
    }

    /**
     * Обновляет задачу и пишет аудит изменений — всё в одной транзакции.
     * <p>
     * Семантика полей запроса: {@code title}, {@code startsAt}, {@code endsAt}
     * обязательны; {@code categoryId} и {@code description} при отсутствии
     * очищаются (PUT заменяет редактируемое состояние задачи целиком);
     * {@code status} при отсутствии сохраняет текущее значение.
     *
     * @throws ApiException {@code 400 VALIDATION_ERROR} при неверных данных,
     *                      {@code 404 NOT_FOUND}, если задачи нет или она чужая
     */
    public Task updateTask(long userId, long taskId, TaskRequest request) {
        // Валидация — до обращения к БД.
        String title = validateTitle(request.getTitle());
        String description = validateDescription(request.getDescription());
        OffsetDateTime startsAt = parseDate(request.getStartsAt(), "startsAt");
        OffsetDateTime endsAt = parseDate(request.getEndsAt(), "endsAt");
        validateInterval(startsAt, endsAt);
        String requestedStatus = request.getStatus() == null
                ? null
                : validateStatus(request.getStatus());

        try (Connection conn = ConnectionManager.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Task existing = taskDao.findByIdAndUser(conn, taskId, userId)
                        .orElseThrow(() -> new ApiException(404, "NOT_FOUND", NOT_FOUND_MESSAGE));

                String status = requestedStatus == null ? existing.getStatus() : requestedStatus;
                Task updated = new Task(taskId, userId, request.getCategoryId(), title,
                        description, startsAt, endsAt, status);

                if (!taskDao.update(conn, updated)) {
                    throw new ApiException(404, "NOT_FOUND", NOT_FOUND_MESSAGE);
                }
                insertHistory(conn, existing, updated);

                conn.commit();
                LOG.fine(() -> "Обновлена задача id=" + taskId + " у пользователя id=" + userId);
                return updated;
            } catch (RuntimeException | SQLException e) {
                rollbackQuietly(conn);
                throw toApiException(e);
            } finally {
                restoreAutoCommit(conn);
            }
        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "Ошибка обновления задачи id=" + taskId, e);
            throw new ApiException(500, "INTERNAL_ERROR", "Внутренняя ошибка сервера", e);
        }
    }

    /**
     * Удаляет задачу пользователя. Напоминания и записи аудита удаляются
     * каскадно внешними ключами БД.
     *
     * @throws ApiException {@code 404 NOT_FOUND}, если задачи нет или она чужая
     */
    public void deleteTask(long userId, long taskId) {
        if (!taskDao.delete(taskId, userId)) {
            throw new ApiException(404, "NOT_FOUND", NOT_FOUND_MESSAGE);
        }
        LOG.fine(() -> "Удалена задача id=" + taskId + " у пользователя id=" + userId);
    }

    /**
     * Пишет в {@code task_history} до двух независимых строк — по одной на
     * каждый тип изменения. В {@code old_values}/{@code new_values} попадают
     * только поля своего события.
     */
    private void insertHistory(Connection conn, Task existing, Task updated) throws SQLException {
        boolean rescheduled = !existing.getStartsAt().toInstant().equals(updated.getStartsAt().toInstant())
                || !existing.getEndsAt().toInstant().equals(updated.getEndsAt().toInstant());
        if (rescheduled) {
            Map<String, Object> oldValues = new LinkedHashMap<>();
            oldValues.put("starts_at", format(existing.getStartsAt()));
            oldValues.put("ends_at", format(existing.getEndsAt()));

            Map<String, Object> newValues = new LinkedHashMap<>();
            newValues.put("starts_at", format(updated.getStartsAt()));
            newValues.put("ends_at", format(updated.getEndsAt()));

            taskHistoryDao.insert(conn, updated.getId(), EVENT_RESCHEDULED, oldValues, newValues);
        }

        boolean statusChanged = !existing.getStatus().equals(updated.getStatus());
        if (statusChanged) {
            Map<String, Object> oldValues = new LinkedHashMap<>();
            oldValues.put("status", existing.getStatus());

            Map<String, Object> newValues = new LinkedHashMap<>();
            newValues.put("status", updated.getStatus());

            taskHistoryDao.insert(conn, updated.getId(), EVENT_STATUS_CHANGED, oldValues, newValues);
        }
    }

    /** Откатывает транзакцию, не подменяя исходную ошибку ошибкой отката. */
    private void rollbackQuietly(Connection conn) {
        try {
            conn.rollback();
        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "Не удалось откатить транзакцию обновления задачи", e);
        }
    }

    /** Возвращает соединению исходный режим автокоммита перед закрытием. */
    private void restoreAutoCommit(Connection conn) {
        try {
            conn.setAutoCommit(true);
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "Не удалось вернуть autocommit соединению", e);
        }
    }

    /**
     * Приводит исключение к {@link ApiException}: {@code ApiException} из DAO
     * пробрасывается как есть, остальное — {@code 500 INTERNAL_ERROR}.
     */
    private RuntimeException toApiException(Exception e) {
        if (e instanceof ApiException apiException) {
            return apiException;
        }
        LOG.log(Level.SEVERE, "Ошибка обновления задачи", e);
        return new ApiException(500, "INTERNAL_ERROR", "Внутренняя ошибка сервера", e);
    }

    private String validateTitle(String rawTitle) {
        if (rawTitle == null || rawTitle.isBlank()) {
            throw new ApiException(400, "VALIDATION_ERROR", "Укажите название задачи");
        }
        String title = rawTitle.trim();
        if (title.length() > MAX_TITLE_LENGTH) {
            throw new ApiException(400, "VALIDATION_ERROR",
                    "Название задачи слишком длинное: максимум " + MAX_TITLE_LENGTH + " символов");
        }
        return title;
    }

    /**
     * Описание необязательно. Длина проверяется до записи в БД, иначе нарушение
     * {@code varchar(2000)} вернуло бы 500 вместо {@code 400 VALIDATION_ERROR}.
     */
    private String validateDescription(String rawDescription) {
        if (rawDescription == null) {
            return null;
        }
        if (rawDescription.length() > MAX_DESCRIPTION_LENGTH) {
            throw new ApiException(400, "VALIDATION_ERROR",
                    "Описание слишком длинное: максимум " + MAX_DESCRIPTION_LENGTH + " символов");
        }
        return rawDescription;
    }

    private String validateStatus(String status) {
        if (!ALLOWED_STATUSES.contains(status)) {
            throw new ApiException(400, "VALIDATION_ERROR",
                    "Недопустимый статус задачи: ожидается planned или completed");
        }
        return status;
    }

    /** {@code ends_at} должен быть строго позже {@code starts_at}. */
    private void validateInterval(OffsetDateTime startsAt, OffsetDateTime endsAt) {
        if (!endsAt.isAfter(startsAt)) {
            throw new ApiException(400, "VALIDATION_ERROR",
                    "Время окончания должно быть позже времени начала");
        }
    }

    /** Обязательная граница диапазона {@code GET /api/tasks}. */
    private OffsetDateTime parseRangeBound(String rawValue, String paramName) {
        if (rawValue == null || rawValue.isBlank()) {
            throw new ApiException(400, "VALIDATION_ERROR",
                    "Параметр " + paramName + " обязателен");
        }
        return parseDate(rawValue, paramName);
    }

    /**
     * Разбирает дату ISO-8601 с offset ({@code 2026-12-10T14:30:00+03:00}).
     *
     * @throws ApiException {@code 400 VALIDATION_ERROR}, если значение пустое или
     *                      не является корректной датой с часовым поясом
     */
    private OffsetDateTime parseDate(String rawValue, String fieldName) {
        if (rawValue == null || rawValue.isBlank()) {
            throw new ApiException(400, "VALIDATION_ERROR",
                    "Укажите дату в поле " + fieldName);
        }
        try {
            return OffsetDateTime.parse(rawValue.trim());
        } catch (DateTimeParseException e) {
            LOG.log(Level.FINE, "Невалидная дата в поле {0}: {1}", new Object[]{fieldName, rawValue});
            throw new ApiException(400, "VALIDATION_ERROR",
                    "Поле " + fieldName + " должно быть датой ISO-8601 с часовым поясом", e);
        }
    }

    /** Значения в {@code task_history} пишутся в том же ISO-формате, что и в API. */
    private static String format(OffsetDateTime value) {
        return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(value);
    }
}
