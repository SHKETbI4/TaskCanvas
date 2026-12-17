package com.coursework.calendar.servlet;

import com.coursework.calendar.dao.ReminderDao;
import com.coursework.calendar.dao.TaskDao;
import com.coursework.calendar.model.Reminder;
import com.coursework.calendar.model.ReminderRequest;
import com.coursework.calendar.util.ApiException;
import com.coursework.calendar.util.JsonUtil;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.logging.Logger;

/**
 * Напоминания конкретной задачи (под защитой {@code AuthFilter}):
 * <ul>
 *   <li>{@code GET /api/tasks/{taskId}/reminders} — {@code 200} + список
 *       напоминаний задачи;</li>
 *   <li>{@code POST /api/tasks/{taskId}/reminders} — создание,
 *       {@code 201} + созданное напоминание.</li>
 * </ul>
 * Чужая задача для этих эндпоинтов не существует: {@code 404 NOT_FOUND}, а не
 * {@code 403}, чтобы не раскрывать факт её наличия (как в Task 03).
 * <p>
 * <b>Почему это не отдельный {@code @WebServlet}.</b> Servlet API допускает
 * только один path-паттерн на URL-пространство, а {@code /api/tasks/*} уже занят
 * {@link TaskByIdServlet}. Шаблон вида {@code /api/tasks/*&#47;reminders}
 * спецификацией не поддерживается: wildcard допустим только последним
 * сегментом. Поэтому {@link TaskByIdServlet} распознаёт вложенный путь и
 * передаёт обработку сюда.
 * <p>
 * Класс намеренно не наследует {@code HttpServlet}: контейнер его не
 * регистрирует, а запрос уже прошёл {@code AuthFilter} (паттерн
 * {@code /api/tasks/*}) и общий обработчик ошибок {@link BaseApiServlet}.
 * Ошибки, выброшенные отсюда, перехватывает вызывающий сервлет и превращает в
 * JSON стандартного формата.
 */
final class TaskRemindersApi {

    private static final Logger LOG = Logger.getLogger(TaskRemindersApi.class.getName());

    /** Сегмент пути вложенного ресурса: {@code /api/tasks/{taskId}/reminders}. */
    static final String REMINDERS_SEGMENT = "reminders";

    private static final String NOT_FOUND_MESSAGE = "Задача не найдена";

    private final TaskDao taskDao = new TaskDao();

    private final ReminderDao reminderDao = new ReminderDao();

    void handleGet(HttpServletRequest req, HttpServletResponse resp) {
        long userId = TasksServlet.requireUserId(req);
        long taskId = parseTaskId(req);
        requireOwnedTask(taskId, userId);

        List<Reminder> reminders = reminderDao.findByTask(taskId);
        LOG.fine(() -> "Напоминаний у задачи id=" + taskId + ": " + reminders.size());
        JsonUtil.writeData(resp, 200, reminders.stream().map(Reminder::toPublicMap).toList());
    }

    void handlePost(HttpServletRequest req, HttpServletResponse resp) {
        long userId = TasksServlet.requireUserId(req);
        long taskId = parseTaskId(req);

        ReminderRequest body = JsonUtil.readBody(req, ReminderRequest.class);
        if (body == null) {
            throw new ApiException(400, "VALIDATION_ERROR",
                    "Тело запроса должно быть JSON-объектом");
        }
        int minutesBeforeStart = requireMinutesBeforeStart(body.getMinutesBeforeStart());

        // Владение проверяем до вставки: иначе по коду ответа (409 вместо 404)
        // можно было бы узнать о существовании чужой задачи.
        requireOwnedTask(taskId, userId);

        Reminder created = reminderDao.create(taskId, minutesBeforeStart);
        LOG.fine(() -> "Создано напоминание id=" + created.getId() + " у задачи id=" + taskId);
        JsonUtil.writeData(resp, 201, created.toPublicMap());
    }

    /**
     * Проверяет, что путь запроса — вложенный ресурс напоминаний, то есть имеет
     * вид {@code /{taskId}/reminders}.
     */
    static boolean isRemindersPath(String pathInfo) {
        String[] segments = split(pathInfo);
        return segments.length == 2 && REMINDERS_SEGMENT.equals(segments[1]);
    }

    /**
     * Достаёт id задачи из пути {@code /api/tasks/{taskId}/reminders}.
     * <p>
     * Некорректный id трактуется как отсутствующая задача ({@code 404}): такой
     * путь не соответствует ни одной задаче пользователя. Минус перед числом
     * тоже отсекается: {@code Long.parseLong("-1")} вернул бы отрицательный id.
     */
    private long parseTaskId(HttpServletRequest req) {
        String[] segments = split(req.getPathInfo());
        if (segments.length != 2 || !REMINDERS_SEGMENT.equals(segments[1])) {
            throw new ApiException(404, "NOT_FOUND", NOT_FOUND_MESSAGE);
        }
        String rawId = segments[0];
        if (rawId.startsWith("-")) {
            throw new ApiException(404, "NOT_FOUND", NOT_FOUND_MESSAGE);
        }
        try {
            return Long.parseLong(rawId);
        } catch (NumberFormatException e) {
            LOG.fine(() -> "Некорректный id задачи в пути напоминаний: " + rawId);
            throw new ApiException(404, "NOT_FOUND", NOT_FOUND_MESSAGE);
        }
    }

    /**
     * {@code minutesBeforeStart} обязателен и не может быть отрицательным:
     * смещение меньше нуля означало бы напоминание после начала задачи.
     */
    private int requireMinutesBeforeStart(Integer minutesBeforeStart) {
        if (minutesBeforeStart == null) {
            throw new ApiException(400, "VALIDATION_ERROR",
                    "Укажите, за сколько минут напомнить (minutesBeforeStart)");
        }
        if (minutesBeforeStart < 0) {
            throw new ApiException(400, "VALIDATION_ERROR",
                    "minutesBeforeStart не может быть отрицательным");
        }
        return minutesBeforeStart;
    }

    /**
     * Задача должна принадлежать текущему пользователю, иначе
     * {@code 404 NOT_FOUND}. Переиспользуется {@code TaskDao.findByIdAndUser}
     * из Task 03.
     */
    private void requireOwnedTask(long taskId, long userId) {
        if (taskDao.findByIdAndUser(taskId, userId).isEmpty()) {
            throw new ApiException(404, "NOT_FOUND", NOT_FOUND_MESSAGE);
        }
    }

    /** Сегменты пути без пустых частей; {@code null} даёт пустой массив. */
    private static String[] split(String pathInfo) {
        if (pathInfo == null || pathInfo.isEmpty()) {
            return new String[0];
        }
        String trimmed = pathInfo.startsWith("/") ? pathInfo.substring(1) : pathInfo;
        return trimmed.isEmpty() ? new String[0] : trimmed.split("/");
    }
}