package com.coursework.calendar.util;

import com.fasterxml.jackson.databind.ObjectMapper;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Обёртка над единственным статическим {@link ObjectMapper}.
 * Отвечает за единый формат JSON-ответов: {@code {"data": ...}} при успехе и
 * {@code {"error": {"code": ..., "message": ...}}} при ошибке (раздел 4 CONTEXT.md).
 */
public final class JsonUtil {

    private static final Logger LOG = Logger.getLogger(JsonUtil.class.getName());

    private static final String CONTENT_TYPE = "application/json; charset=UTF-8";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private JsonUtil() {
        // утилитарный класс
    }

    /**
     * Пишет успешный ответ: {@code {"data": <data>}} с указанным HTTP-статусом.
     */
    public static void writeData(HttpServletResponse resp, int status, Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("data", data);
        write(resp, status, body);
    }

    /**
     * Пишет ответ с ошибкой: {@code {"error": {"code": ..., "message": ...}}}.
     */
    public static void writeError(HttpServletResponse resp, int status, String code, String message) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", error);
        write(resp, status, body);
    }

    /**
     * Читает и парсит тело запроса в объект указанного типа.
     *
     * @throws ApiException {@code 400 VALIDATION_ERROR}, если тело пустое или JSON невалиден
     */
    public static <T> T readBody(HttpServletRequest req, Class<T> type) {
        try {
            return MAPPER.readValue(req.getInputStream(), type);
        } catch (IOException e) {
            LOG.log(Level.FINE, "Невалидное тело запроса: {0}", e.getMessage());
            throw new ApiException(400, "VALIDATION_ERROR", "Некорректный JSON в теле запроса", e);
        }
    }

    /**
     * Сериализует значение в JSON-строку тем же {@link ObjectMapper}, что и
     * ответы API. Нужен там, где JSON — это данные, а не HTTP-ответ: например,
     * для колонок {@code jsonb} в {@code task_history}.
     */
    public static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (IOException e) {
            throw new IllegalStateException("Не удалось сериализовать значение в JSON", e);
        }
    }

    private static void write(HttpServletResponse resp, int status, Object body) {
        resp.setStatus(status);
        resp.setContentType(CONTENT_TYPE);
        resp.setCharacterEncoding("UTF-8");
        try {
            resp.getWriter().write(MAPPER.writeValueAsString(body));
        } catch (IOException e) {
            // Клиент уже отключился либо ответ закоммичен — писать в ответ больше нечего.
            LOG.log(Level.WARNING, "Не удалось записать JSON-ответ", e);
        }
    }
}
