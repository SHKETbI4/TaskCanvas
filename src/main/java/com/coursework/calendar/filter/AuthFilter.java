package com.coursework.calendar.filter;

import com.coursework.calendar.util.JsonUtil;
import com.coursework.calendar.util.SessionUtil;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.annotation.WebFilter;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.logging.Logger;

/**
 * Проверяет, что в сессии есть {@code userId}, иначе отдаёт
 * {@code 401 UNAUTHORIZED} в стандартном формате ошибки, не пропуская запрос
 * дальше по цепочке.
 * <p>
 * Под защитой — категории, задачи и напоминания. Аутентификация
 * ({@code /api/auth/*}) не защищена: иначе войти было бы невозможно.
 * <p>
 * Фильтр не завязан на один URL: защищаемые шаблоны заданы константами и
 * перечислены в {@code urlPatterns} аннотации. Чтобы защитить ещё один раздел
 * API, достаточно добавить константу и вписать её в аннотацию — логика
 * проверки сессии при этом не меняется.
 */
@WebFilter(urlPatterns = {
        AuthFilter.CATEGORIES_PATTERN,
        AuthFilter.TASKS_PATTERN,
        AuthFilter.REMINDERS_PATTERN
})
public class AuthFilter implements Filter {

    private static final Logger LOG = Logger.getLogger(AuthFilter.class.getName());

    /** Категории (Task 02) — требуют аутентификации. */
    static final String CATEGORIES_PATTERN = "/api/categories";

    /** Задачи (Task 03) — требуют аутентификации. */
    static final String TASKS_PATTERN = "/api/tasks/*";

    /** Напоминания (Task 04) — требуют аутентификации. */
    static final String REMINDERS_PATTERN = "/api/reminders/*";

    @Override
    public void init(FilterConfig filterConfig) {
        // Настройки не требуются.
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest req = (HttpServletRequest) request;
        HttpServletResponse resp = (HttpServletResponse) response;

        Long userId = SessionUtil.getUserId(req);
        if (userId == null) {
            LOG.fine(() -> "Отклонён неаутентифицированный запрос " + req.getMethod()
                    + " " + req.getRequestURI());
            JsonUtil.writeError(resp, 401, "UNAUTHORIZED", "Требуется аутентификация");
            return;
        }

        chain.doFilter(request, response);
    }

    @Override
    public void destroy() {
        // ресурсов нет
    }
}