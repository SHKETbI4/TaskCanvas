package com.coursework.calendar.dao;

import com.coursework.calendar.model.User;
import com.coursework.calendar.util.ApiException;
import com.coursework.calendar.util.ConnectionManager;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Доступ к таблице {@code users} (см. раздел 5 CONTEXT.md).
 * <p>
 * Соединение открывается на каждый вызов через {@link ConnectionManager} и
 * закрывается в try-with-resources: пула соединений в проекте нет по условиям
 * задачи.
 */
public class UserDao {

    private static final Logger LOG = Logger.getLogger(UserDao.class.getName());

    /** SQLSTATE нарушения уникальности в PostgreSQL (unique_violation). */
    private static final String UNIQUE_VIOLATION = "23505";

    private static final String SELECT_BY_EMAIL =
            "SELECT id, email, password_hash FROM users WHERE lower(email) = lower(?)";

    private static final String SELECT_BY_ID =
            "SELECT id, email, password_hash FROM users WHERE id = ?";

    private static final String INSERT_USER =
            "INSERT INTO users (email, password_hash) VALUES (?, ?) RETURNING id, email, password_hash";

    /**
     * Ищет пользователя по email без учёта регистра (уникальный индекс в БД
     * построен по {@code lower(email)}).
     */
    public Optional<User> findByEmail(String email) {
        try (Connection conn = ConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_BY_EMAIL)) {
            ps.setString(1, email);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "Ошибка поиска пользователя по email", e);
            throw new ApiException(500, "INTERNAL_ERROR", "Внутренняя ошибка сервера", e);
        }
    }

    /** Ищет пользователя по id; нужен {@code GET /api/auth/me} для актуализации данных. */
    public Optional<User> findById(long id) {
        try (Connection conn = ConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_BY_ID)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "Ошибка поиска пользователя по id", e);
            throw new ApiException(500, "INTERNAL_ERROR", "Внутренняя ошибка сервера", e);
        }
    }

    /**
     * Создаёт пользователя с уже посчитанным хэшем пароля.
     *
     * @throws ApiException {@code 409 CONFLICT}, если email уже занят
     *                      (нарушение уникального индекса {@code users_email_unique})
     */
    public User create(String email, String passwordHash) {
        try (Connection conn = ConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(INSERT_USER)) {
            ps.setString(1, email);
            ps.setString(2, passwordHash);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRow(rs);
                }
                throw new ApiException(500, "INTERNAL_ERROR", "Внутренняя ошибка сервера");
            }
        } catch (SQLException e) {
            if (UNIQUE_VIOLATION.equals(e.getSQLState())) {
                LOG.log(Level.FINE, "Регистрация на занятый email: {0}", email);
                throw new ApiException(409, "CONFLICT", "Пользователь с таким email уже существует", e);
            }
            LOG.log(Level.SEVERE, "Ошибка создания пользователя", e);
            throw new ApiException(500, "INTERNAL_ERROR", "Внутренняя ошибка сервера", e);
        }
    }

    private User mapRow(ResultSet rs) throws SQLException {
        return new User(rs.getLong("id"), rs.getString("email"), rs.getString("password_hash"));
    }
}