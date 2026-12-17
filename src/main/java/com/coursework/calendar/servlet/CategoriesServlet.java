package com.coursework.calendar.servlet;

import com.coursework.calendar.dao.CategoryDao;
import com.coursework.calendar.util.JsonUtil;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.logging.Logger;

/**
 * {@code GET /api/categories} — справочник категорий (только чтение).
 * <p>
 * Ответ: {@code 200 {"data": [{"id": ..., "name": ..., "color": ...}, ...]}}.
 * Аутентификация проверяется фильтром {@code AuthFilter}, который защищает
 * {@code /api/categories}. Другие HTTP-методы намеренно не реализованы
 * (Task 02): обработчики POST/PUT/DELETE не переопределяются.
 */
@WebServlet("/api/categories")
public class CategoriesServlet extends BaseApiServlet {

    private static final long serialVersionUID = 1L;

    private static final Logger LOG = Logger.getLogger(CategoriesServlet.class.getName());

    private final CategoryDao categoryDao = new CategoryDao();

    @Override
    protected void handleGet(HttpServletRequest req, HttpServletResponse resp) {
        LOG.fine("GET /api/categories");
        JsonUtil.writeData(resp, 200, categoryDao.findAll());
    }
}