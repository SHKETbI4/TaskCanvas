package com.coursework.calendar.servlet;

import com.coursework.calendar.model.User;
import com.coursework.calendar.service.AuthService;
import com.coursework.calendar.util.ApiException;
import com.coursework.calendar.util.JsonUtil;
import com.coursework.calendar.util.SessionUtil;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import java.util.Optional;
import java.util.logging.Logger;

/**
 * {@code GET /api/auth/me} — текущий пользователь по сессии.
 * <p>
 * Пользователь каждый раз подтягивается из БД по id, чтобы не отдавать
 * устаревшие данные (например, если пользователь удалён).
 */
@WebServlet("/api/auth/me")
public class MeServlet extends BaseApiServlet {

    private static final long serialVersionUID = 1L;

    private static final Logger LOG = Logger.getLogger(MeServlet.class.getName());

    private final AuthService authService = new AuthService();

    @Override
    protected void handleGet(HttpServletRequest req, HttpServletResponse resp) {
        Long userId = SessionUtil.getUserId(req);
        if (userId == null) {
            throw new ApiException(401, "UNAUTHORIZED", "Требуется аутентификация");
        }

        Optional<User> user = authService.findById(userId);
        if (user.isEmpty()) {
            // Пользователь удалён, а сессия осталась — она больше не валидна.
            HttpSession session = req.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            LOG.fine(() -> "Сессия ссылается на отсутствующего пользователя id=" + userId);
            throw new ApiException(401, "UNAUTHORIZED", "Требуется аутентификация");
        }

        JsonUtil.writeData(resp, 200, user.get().toPublicMap());
    }
}