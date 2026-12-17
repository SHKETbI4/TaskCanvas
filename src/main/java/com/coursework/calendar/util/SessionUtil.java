package com.coursework.calendar.util;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;

/**
 * Работа с атрибутами {@link HttpSession}, общими для фильтра и сервлетов.
 * <p>
 * Единая точка истины для имени атрибута {@code userId} (раздел 4 CONTEXT.md):
 * иначе фильтр и сервлеты дублировали бы строковый литерал.
 */
public final class SessionUtil {

    /** Имя атрибута сессии с id текущего пользователя (Long). */
    public static final String USER_ID = "userId";

    private SessionUtil() {
        // утилитарный класс
    }

    /**
     * Возвращает id пользователя из сессии.
     *
     * @return id пользователя или {@code null}, если сессии/атрибута нет
     *         либо в атрибуте лежит значение неожиданного типа
     */
    public static Long getUserId(HttpServletRequest req) {
        HttpSession session = req.getSession(false);
        if (session == null) {
            return null;
        }
        Object value = session.getAttribute(USER_ID);
        return value instanceof Long ? (Long) value : null;
    }
}