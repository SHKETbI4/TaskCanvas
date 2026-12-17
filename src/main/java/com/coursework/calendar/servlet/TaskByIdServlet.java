package com.coursework.calendar.servlet;

import com.coursework.calendar.model.Task;
import com.coursework.calendar.model.TaskRequest;
import com.coursework.calendar.service.TaskService;
import com.coursework.calendar.util.ApiException;
import com.coursework.calendar.util.JsonUtil;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.logging.Logger;

/**
 * Операции над одной задачей текущего пользователя (под защитой
 * {@code AuthFilter}):
 * <ul>
 *   <li>{@code GET /api/tasks/{id}} — {@code 200} + задача;</li>
 *   <li>{@code PUT /api/tasks/{id}} — обновление, {@code 200} + задача;</li>
 *   <li>{@code DELETE /api/tasks/{id}} — удаление, {@code 200 {"data": null}}.</li>
 * </ul>
 * Задача другого пользователя для этих эндпоинтов не существует:
 * {@code 404 NOT_FOUND}, а не {@code 403}, чтобы не раскрывать факт её наличия.
 * <p>
 * Здесь же обслуживается вложенный ресурс напоминаний
 * {@code /api/tasks/{taskId}/reminders} (Task 04): Servlet API разрешает только
 * один path-паттерн на URL-пространство, а {@code /api/tasks/*} уже занят этим
 * сервлетом. Работа делегируется в {@link TaskRemindersApi} изнутри
 * обработчиков, поэтому запрос остаётся под {@code AuthFilter} и под общим
 * обработчиком ошибок {@link BaseApiServlet}.
 */
@WebServlet("/api/tasks/*")
public class TaskByIdServlet extends BaseApiServlet {

    private static final long serialVersionUID = 1L;

    private static final Logger LOG = Logger.getLogger(TaskByIdServlet.class.getName());

    private final TaskService taskService = new TaskService();

    /** Обработчик вложенного ресурса {@code /api/tasks/{taskId}/reminders} (Task 04). */
    private final TaskRemindersApi taskRemindersApi = new TaskRemindersApi();

    @Override
    protected void handleGet(HttpServletRequest req, HttpServletResponse resp) {
        if (TaskRemindersApi.isRemindersPath(req.getPathInfo())) {
            taskRemindersApi.handleGet(req, resp);
            return;
        }
        long userId = TasksServlet.requireUserId(req);
        Task task = taskService.getTask(userId, parseId(req));
        JsonUtil.writeData(resp, 200, task.toPublicMap());
    }

    @Override
    protected void handlePut(HttpServletRequest req, HttpServletResponse resp) {
        long userId = TasksServlet.requireUserId(req);
        long taskId = parseId(req);
        TaskRequest body = TasksServlet.readRequest(req);
        Task updated = taskService.updateTask(userId, taskId, body);
        JsonUtil.writeData(resp, 200, updated.toPublicMap());
    }

    /**
     * {@code POST} поддерживается только для вложенного ресурса напоминаний
     * ({@code POST /api/tasks/{taskId}/reminders}). Для остальных путей
     * вызывается {@code BaseApiServlet.handlePost}, который отдаёт стандартный
     * {@code 405} контейнера — прежнее поведение этого сервлета.
     * <p>
     * Вызывать {@code super.doPost} здесь нельзя: {@code BaseApiServlet.doPost}
     * снова вызвал бы этот (переопределённый) {@code handlePost}, и запрос ушёл
     * бы в бесконечную рекурсию.
     */
    @Override
    protected void handlePost(HttpServletRequest req, HttpServletResponse resp) throws Exception {
        if (TaskRemindersApi.isRemindersPath(req.getPathInfo())) {
            taskRemindersApi.handlePost(req, resp);
            return;
        }
        super.handlePost(req, resp);
    }

    @Override
    protected void handleDelete(HttpServletRequest req, HttpServletResponse resp) {
        long userId = TasksServlet.requireUserId(req);
        taskService.deleteTask(userId, parseId(req));
        JsonUtil.writeData(resp, 200, null);
    }

    /**
     * Достаёт id задачи из пути {@code /api/tasks/{id}}.
     * <p>
     * Некорректный или отсутствующий id трактуется как отсутствующая задача
     * ({@code 404 NOT_FOUND}): такой путь не соответствует ни одной задаче
     * пользователя.
     */
    private long parseId(HttpServletRequest req) {
        String pathInfo = req.getPathInfo();
        if (pathInfo == null) {
            throw new ApiException(404, "NOT_FOUND", "Задача не найдена");
        }
        String rawId = pathInfo.startsWith("/") ? pathInfo.substring(1) : pathInfo;
        if (rawId.isEmpty() || rawId.indexOf('/') >= 0) {
            throw new ApiException(404, "NOT_FOUND", "Задача не найдена");
        }
        try {
            return Long.parseLong(rawId);
        } catch (NumberFormatException e) {
            LOG.fine(() -> "Некорректный id задачи в пути: " + rawId);
            throw new ApiException(404, "NOT_FOUND", "Задача не найдена");
        }
    }
}
