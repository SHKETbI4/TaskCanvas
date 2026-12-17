package com.coursework.calendar.servlet;

import com.coursework.calendar.model.Credentials;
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
 * {@code POST /api/auth/login} — вход по email и паролю.
 * <p>
 * При неверных данных отдаётся единое сообщение {@code 401 UNAUTHORIZED}
 * («Неверный email или пароль»), без уточнения, что именно неверно.
 * При успехе создаётся {@link HttpSession} с атрибутом {@code userId}.
 */
@WebServlet("/api/auth/login")
public class LoginServlet extends BaseApiServlet {

    private static final long serialVersionUID = 1L;

    private static final Logger LOG = Logger.getLogger(LoginServlet.class.getName());

    private final AuthService authService = new AuthService();

    @Override
    protected void handlePost(HttpServletRequest req, HttpServletResponse resp) {
        Credentials credentials = JsonUtil.readBody(req, Credentials.class);
        if (credentials == null) {
            // Тело-литерал JSON null: это не объект с данными, а ошибка клиента.
            throw new ApiException(400, "VALIDATION_ERROR", "Тело запроса должно быть JSON-объектом");
        }

        Optional<User> user = authService.authenticate(credentials.getEmail(), credentials.getPassword());
        if (user.isEmpty()) {
            LOG.fine("Неудачная попытка входа");
            throw new ApiException(401, "UNAUTHORIZED", "Неверный email или пароль");
        }

        // Старую сессию (если была) отбрасываем — так исключается фиксация сессии.
        HttpSession oldSession = req.getSession(false);
        if (oldSession != null) {
            oldSession.invalidate();
        }
        HttpSession session = req.getSession(true);
        session.setAttribute(SessionUtil.USER_ID, user.get().getId());

        LOG.fine(() -> "Вход пользователя id=" + user.get().getId());
        JsonUtil.writeData(resp, 200, user.get().toPublicMap());
    }
}