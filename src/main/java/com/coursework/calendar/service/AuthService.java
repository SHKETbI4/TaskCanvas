package com.coursework.calendar.service;

import com.coursework.calendar.dao.UserDao;
import com.coursework.calendar.model.User;
import com.coursework.calendar.util.ApiException;

import java.util.Optional;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Бизнес-логика аутентификации: регистрация, проверка учётных данных и
 * получение актуального пользователя по id.
 * <p>
 * Валидация регистрационных данных выполняется до обращения к БД, чтобы
 * нарушения формата давали {@code 400 VALIDATION_ERROR}, а не ошибку
 * constraint-а PostgreSQL. Email проверяется тем же простым шаблоном, что и
 * constraint {@code users_email_format} в схеме БД.
 */
public class AuthService {

    private static final Logger LOG = Logger.getLogger(AuthService.class.getName());

    /**
     * Аналог regex-а constraint-а {@code users_email_format}, но с учётом
     * Unicode-пробелов ({@code \p{Z}}): иначе экзотический пробел прошёл бы
     * Java-валидацию и вернул 500 от constraint-а БД вместо 400.
     */
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[^\\s\\p{Z}@]+@[^\\s\\p{Z}@]+\\.[^\\s\\p{Z}@]+$");

    private static final int MIN_PASSWORD_LENGTH = 8;

    /** Ограничение колонки {@code users.email varchar(254)}. */
    private static final int MAX_EMAIL_LENGTH = 254;

    private final UserDao userDao = new UserDao();

    private final PasswordService passwordService = new PasswordService();

    /**
     * Валидирует данные и создаёт пользователя с Argon2-хэшем пароля.
     *
     * @throws ApiException {@code 400 VALIDATION_ERROR} при неверных email/пароле,
     *                      {@code 409 CONFLICT} при занятом email
     */
    public User register(String rawEmail, String rawPassword) {
        String email = validateEmail(rawEmail);
        validatePassword(rawPassword);

        User user = userDao.create(email, passwordService.hash(rawPassword));
        LOG.fine(() -> "Зарегистрирован пользователь id=" + user.getId());
        return user;
    }

    /**
     * Проверяет email и пароль. При любых неверных данных (в том числе пустых)
     * возвращает пустой {@link Optional} — вызывающий код отдаёт единое
     * сообщение {@code 401 UNAUTHORIZED}, не уточняя, что именно неверно.
     */
    public Optional<User> authenticate(String rawEmail, String rawPassword) {
        if (rawEmail == null || rawEmail.isBlank() || rawPassword == null || rawPassword.isEmpty()) {
            return Optional.empty();
        }
        return userDao.findByEmail(rawEmail.trim())
                .filter(user -> passwordService.verify(user.getPasswordHash(), rawPassword));
    }

    /** Актуальные данные пользователя по id — для {@code GET /api/auth/me}. */
    public Optional<User> findById(long id) {
        return userDao.findById(id);
    }

    /** Проверяет и нормализует email (обрезает пробелы по краям). */
    private String validateEmail(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) {
            throw new ApiException(400, "VALIDATION_ERROR", "Укажите email");
        }
        String email = rawEmail.trim();
        if (email.length() > MAX_EMAIL_LENGTH) {
            throw new ApiException(400, "VALIDATION_ERROR",
                    "Email слишком длинный: максимум " + MAX_EMAIL_LENGTH + " символа");
        }
        if (!EMAIL_PATTERN.matcher(email).matches()) {
            throw new ApiException(400, "VALIDATION_ERROR", "Некорректный формат email");
        }
        return email;
    }

    private void validatePassword(String password) {
        if (password == null || password.isEmpty()) {
            throw new ApiException(400, "VALIDATION_ERROR", "Укажите пароль");
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new ApiException(400, "VALIDATION_ERROR",
                    "Пароль должен содержать минимум " + MIN_PASSWORD_LENGTH + " символов");
        }
    }
}