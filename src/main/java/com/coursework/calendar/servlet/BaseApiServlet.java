package com.coursework.calendar.servlet;

import com.coursework.calendar.util.ApiException;
import com.coursework.calendar.util.JsonUtil;

import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Базовый сервлет для всех {@code /api/...} эндпоинтов.
 * <p>
 * Единообразно переводит исключения в JSON-ответы стандартного формата
 * (раздел 4 CONTEXT.md): {@link ApiException} — в свой HTTP-статус и код,
 * любые другие исключения — в {@code 500 INTERNAL_ERROR} без stacktrace в
 * теле ответа.
 * <p>
 * Наследники переопределяют {@code handleGet/handlePost/handlePut/handleDelete}
 * и не обязаны сами обрабатывать ошибки. Методы, которые наследник не
 * переопределил, отдают стандартный ответ Tomcat {@code 405}.
 */
public abstract class BaseApiServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    private static final Logger LOG = Logger.getLogger(BaseApiServlet.class.getName());

    private static final String INTERNAL_ERROR_MESSAGE = "Внутренняя ошибка сервера";

    @Override
    protected final void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        execute(req, resp, () -> handleGet(req, resp));
    }

    @Override
    protected final void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        execute(req, resp, () -> handlePost(req, resp));
    }

    @Override
    protected final void doPut(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        execute(req, resp, () -> handlePut(req, resp));
    }

    @Override
    protected final void doDelete(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        execute(req, resp, () -> handleDelete(req, resp));
    }

    /** Обработчик GET; по умолчанию метод не поддерживается. */
    protected void handleGet(HttpServletRequest req, HttpServletResponse resp) throws Exception {
        super.doGet(req, resp);
    }

    /** Обработчик POST; по умолчанию метод не поддерживается. */
    protected void handlePost(HttpServletRequest req, HttpServletResponse resp) throws Exception {
        super.doPost(req, resp);
    }

    /** Обработчик PUT; по умолчанию метод не поддерживается. */
    protected void handlePut(HttpServletRequest req, HttpServletResponse resp) throws Exception {
        super.doPut(req, resp);
    }

    /** Обработчик DELETE; по умолчанию метод не поддерживается. */
    protected void handleDelete(HttpServletRequest req, HttpServletResponse resp) throws Exception {
        super.doDelete(req, resp);
    }

    private void execute(HttpServletRequest req, HttpServletResponse resp, Handler handler) throws IOException {
        try {
            handler.handle();
        } catch (ApiException e) {
            LOG.log(Level.FINE, "Ошибка API {0} {1}: {2} {3}",
                    new Object[]{req.getMethod(), req.getRequestURI(), e.getStatus(), e.getMessage()});
            writeErrorIfPossible(resp, e.getStatus(), e.getCode(), e.getMessage());
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Необработанная ошибка " + req.getMethod() + " " + req.getRequestURI(), e);
            writeErrorIfPossible(resp, 500, "INTERNAL_ERROR", INTERNAL_ERROR_MESSAGE);
        }
    }

    /**
     * Пишет JSON-ошибку, если ответ ещё не закоммичен: иначе заголовки уже
     * отправлены и подменить тело нельзя.
     */
    private void writeErrorIfPossible(HttpServletResponse resp, int status, String code, String message)
            throws IOException {
        if (resp.isCommitted()) {
            LOG.warning("Ответ уже закоммичен, JSON-ошибка не записана: " + code);
            return;
        }
        JsonUtil.writeError(resp, status, code, message);
    }

    @FunctionalInterface
    private interface Handler {
        void handle() throws Exception;
    }
}
