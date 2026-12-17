package com.coursework.calendar.servlet;

import com.coursework.calendar.util.JsonUtil;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.logging.Logger;

/**
 * Проверочный эндпоинт: подтверждает, что приложение развёрнуто и отвечает.
 * {@code GET /api/ping} → {@code 200 {"data":"pong"}}.
 */
@WebServlet("/api/ping")
public class PingServlet extends BaseApiServlet {

    private static final long serialVersionUID = 1L;

    private static final Logger LOG = Logger.getLogger(PingServlet.class.getName());

    @Override
    protected void handleGet(HttpServletRequest req, HttpServletResponse resp) {
        LOG.fine("GET /api/ping");
        JsonUtil.writeData(resp, 200, "pong");
    }
}
