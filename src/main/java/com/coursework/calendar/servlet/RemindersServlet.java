package com.coursework.calendar.servlet;

import com.coursework.calendar.dao.ReminderDao;
import com.coursework.calendar.model.ReminderDue;
import com.coursework.calendar.util.ApiException;
import com.coursework.calendar.util.JsonUtil;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.logging.Logger;

/**
 * Напоминания текущего пользователя (под защитой {@code AuthFilter}):
 * <ul>
 *   <li>{@code GET /api/reminders/due} — {@code 200} + список «подошедших»
 *       напоминаний вместе с названием и временем начала задачи;</li>
 *   <li>{@code DELETE /api/reminders/{id}} — удаление,
 *       {@code 200 {"data": null}} или {@code 404};</li>
 *   <li>{@code POST /api/reminders/{id}/ack} — пометить прочитанным,
 *       {@code 200 {"data": null}} или {@code 404}.</li>
 * </ul>
 * Напоминание чужой задачи для этих эндпоинтов не существует:
 * {@code 404 NOT_FOUND}, а не {@code 403}, чтобы не раскрывать факт его наличия.
 * <p>
 * Напоминания конкретной задачи ({@code /api/tasks/{taskId}/reminders})
 * обслуживает {@link TaskRemindersApi} — через {@link TaskByIdServlet},
 * которому принадлежит URL-пространство {@code /api/tasks/*}.
 */
@WebServlet("/api/reminders/*")
public class RemindersServlet extends BaseApiServlet {

    private static final long serialVersionUID = 1L;

    private static final Logger LOG = Logger.getLogger(RemindersServlet.class.getName());

    /** Сегмент пути «подошедших» напоминаний: {@code /api/reminders/due}. */
    private static final String DUE_SEGMENT = "due";

    /** Сегмент пути подтверждения: {@code /api/reminders/{id}/ack}. */
    private static final String ACK_SEGMENT = "ack";

    private static final String NOT_FOUND_MESSAGE = "Напоминание не найдено";

    private final ReminderDao reminderDao = new ReminderDao();

    @Override
    protected void handleGet(HttpServletRequest req, HttpServletResponse resp) {
        long userId = TasksServlet.requireUserId(req);
        String[] segments = split(req.getPathInfo());

        if (segments.length == 1 && DUE_SEGMENT.equals(segments[0])) {
            List<ReminderDue> due = reminderDao.findDueForUser(userId);
            LOG.fine(() -> "Подошедших напоминаний: " + due.size());
            JsonUtil.writeData(resp, 200, due.stream().map(ReminderDue::toPublicMap).toList());
            return;
        }

        throw new ApiException(404, "NOT_FOUND", "Ресурс не найден");
    }

    @Override
    protected void handlePost(HttpServletRequest req, HttpServletResponse resp) {
        long userId = TasksServlet.requireUserId(req);
        String[] segments = split(req.getPathInfo());

        if (segments.length == 2 && ACK_SEGMENT.equals(segments[1])) {
            long reminderId = parseId(segments[0]);
            if (!reminderDao.ack(reminderId, userId)) {
                throw new ApiException(404, "NOT_FOUND", NOT_FOUND_MESSAGE);
            }
            LOG.fine(() -> "Напоминание id=" + reminderId + " помечено прочитанным");
            JsonUtil.writeData(resp, 200, null);
            return;
        }

        throw new ApiException(404, "NOT_FOUND", "Ресурс не найден");
    }

    @Override
    protected void handleDelete(HttpServletRequest req, HttpServletResponse resp) {
        long userId = TasksServlet.requireUserId(req);
        String[] segments = split(req.getPathInfo());

        if (segments.length != 1 || DUE_SEGMENT.equals(segments[0])) {
            throw new ApiException(404, "NOT_FOUND", "Ресурс не найден");
        }
        long reminderId = parseId(segments[0]);
        if (!reminderDao.delete(reminderId, userId)) {
            throw new ApiException(404, "NOT_FOUND", NOT_FOUND_MESSAGE);
        }
        LOG.fine(() -> "Удалено напоминание id=" + reminderId);
        JsonUtil.writeData(resp, 200, null);
    }

    /** Некорректный id означает отсутствующее напоминание ({@code 404}). */
    private long parseId(String rawId) {
        try {
            return Long.parseLong(rawId);
        } catch (NumberFormatException e) {
            LOG.fine(() -> "Некорректный id напоминания в пути: " + rawId);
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