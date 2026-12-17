package com.coursework.calendar.servlet;

import com.coursework.calendar.util.JsonUtil;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import java.util.logging.Logger;

/**
 * {@code POST /api/auth/logout} — выход: инвалидирует текущую сессию.
 * Ответ: {@code 200 {"data": null}}.
 */
@WebServlet("/api/auth/logout")
public class LogoutServlet extends BaseApiServlet {

    private static final long serialVersionUID = 1L;

    private static final Logger LOG = Logger.getLogger(LogoutServlet.class.getName());

    @Override
    protected void handlePost(HttpServletRequest req, HttpServletResponse resp) {
        HttpSession session = req.getSession(false);
        if (session != null) {
            session.invalidate();
            LOG.fine("Сессия инвалидирована");
        }
        JsonUtil.writeData(resp, 200, null);
    }
}