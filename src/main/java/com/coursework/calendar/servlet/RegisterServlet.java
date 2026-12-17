package com.coursework.calendar.servlet;

import com.coursework.calendar.model.Credentials;
import com.coursework.calendar.model.User;
import com.coursework.calendar.service.AuthService;
import com.coursework.calendar.util.ApiException;
import com.coursework.calendar.util.JsonUtil;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.logging.Logger;

/**
 * {@code POST /api/auth/register} — регистрация пользователя.
 * Тело: {@code {"email":"...","password":"..."}}.
 * Ответ: {@code 201 {"data": {"id": ..., "email": "..."}}}.
 */
@WebServlet("/api/auth/register")
public class RegisterServlet extends BaseApiServlet {

    private static final long serialVersionUID = 1L;

    private static final Logger LOG = Logger.getLogger(RegisterServlet.class.getName());

    private final AuthService authService = new AuthService();

    @Override
    protected void handlePost(HttpServletRequest req, HttpServletResponse resp) {
        Credentials credentials = JsonUtil.readBody(req, Credentials.class);
        if (credentials == null) {
            // Тело-литерал JSON null: это не объект с данными, а ошибка клиента.
            throw new ApiException(400, "VALIDATION_ERROR", "Тело запроса должно быть JSON-объектом");
        }
        User user = authService.register(credentials.getEmail(), credentials.getPassword());
        LOG.fine(() -> "Зарегистрирован пользователь id=" + user.getId());
        JsonUtil.writeData(resp, 201, user.toPublicMap());
    }
}