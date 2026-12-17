package com.coursework.calendar.servlet;

import com.coursework.calendar.model.Task;
import com.coursework.calendar.model.TaskRequest;
import com.coursework.calendar.service.TaskService;
import com.coursework.calendar.util.ApiException;
import com.coursework.calendar.util.JsonUtil;
import com.coursework.calendar.util.SessionUtil;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.logging.Logger;

/**
 * Коллекция задач текущего пользователя (под защитой {@code AuthFilter}).
 * <ul>
 *   <li>{@code GET /api/tasks?from=ISO&to=ISO} — задачи, пересекающиеся с
 *       диапазоном {@code [from, to]}, в порядке {@code starts_at}; без
 *       {@code from}/{@code to} — {@code 400 VALIDATION_ERROR};</li>
 *   <li>{@code POST /api/tasks} — создание, {@code 201} + созданная задача.</li>
 * </ul>
 * Операции над конкретной задачей — в {@link TaskByIdServlet}
 * ({@code /api/tasks/{id}}).
 */
@WebServlet("/api/tasks")
public class TasksServlet extends BaseApiServlet {

    private static final long serialVersionUID = 1L;

    private static final Logger LOG = Logger.getLogger(TasksServlet.class.getName());

    private final TaskService taskService = new TaskService();

    @Override
    protected void handleGet(HttpServletRequest req, HttpServletResponse resp) {
        long userId = requireUserId(req);
        List<Task> tasks = taskService.findTasksInRange(userId, req.getParameter("from"),
                req.getParameter("to"));
        LOG.fine(() -> "Найдено задач в диапазоне: " + tasks.size());
        JsonUtil.writeData(resp, 200, tasks.stream().map(Task::toPublicMap).toList());
    }

    @Override
    protected void handlePost(HttpServletRequest req, HttpServletResponse resp) {
        long userId = requireUserId(req);
        TaskRequest body = readRequest(req);
        Task created = taskService.createTask(userId, body);
        JsonUtil.writeData(resp, 201, created.toPublicMap());
    }

    /** Тело запроса обязано быть JSON-объектом, а не литералом {@code null}. */
    static TaskRequest readRequest(HttpServletRequest req) {
        TaskRequest body = JsonUtil.readBody(req, TaskRequest.class);
        if (body == null) {
            throw new ApiException(400, "VALIDATION_ERROR", "Тело запроса должно быть JSON-объектом");
        }
        return body;
    }

    /**
     * id текущего пользователя из сессии. {@code AuthFilter} уже проверил
     * сессию; повторная проверка — страховка на случай изменения конфигурации
     * фильтра.
     */
    static long requireUserId(HttpServletRequest req) {
        Long userId = SessionUtil.getUserId(req);
        if (userId == null) {
            throw new ApiException(401, "UNAUTHORIZED", "Требуется аутентификация");
        }
        return userId;
    }
}
