package com.coursework.calendar.dao;

import com.coursework.calendar.model.Task;
import com.coursework.calendar.util.ApiException;
import com.coursework.calendar.util.ConnectionManager;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Доступ к таблице {@code tasks} (см. раздел 5 CONTEXT.md).
 * <p>
 * Соединение открывается на каждый вызов через {@link ConnectionManager} и
 * закрывается в try-with-resources: пула соединений в проекте нет по условиям
 * задачи.
 * <p>
 * Кроме методов с самостоятельным соединением есть перегрузки, принимающие
 * готовое {@link Connection}. Они нужны сервису, который обновляет задачу и
 * пишет аудит в {@code task_history} в одной транзакции: все запросы такой
 * операции обязаны идти через одно соединение.
 * <p>
 * Все запросы по конкретной задаче фильтруют ещё и по {@code user_id}: задача
 * другого пользователя для вызывающего кода просто не существует, что и даёт
 * {@code 404 NOT_FOUND} вместо {@code 403} (см. критерии готовности Task 03).
 */
public class TaskDao {

    private static final Logger LOG = Logger.getLogger(TaskDao.class.getName());

    /** SQLSTATE нарушения внешнего ключа в PostgreSQL (foreign_key_violation). */
    private static final String FOREIGN_KEY_VIOLATION = "23503";

    private static final String COLUMNS =
            "id, user_id, category_id, title, description, starts_at, ends_at, status";

    private static final String INSERT_TASK =
            "INSERT INTO tasks (user_id, category_id, title, description, starts_at, ends_at, status) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING " + COLUMNS;

    /**
     * Задачи пользователя, пересекающиеся с диапазоном {@code [from, to]}:
     * условие пересечения интервалов — {@code starts_at <= to AND ends_at >= from}.
     * Порядок — по {@code starts_at}, затем по {@code id} (для стабильности при
     * одинаковом времени начала).
     */
    private static final String SELECT_BY_USER_AND_RANGE =
            "SELECT " + COLUMNS + " FROM tasks "
                    + "WHERE user_id = ? AND starts_at <= ? AND ends_at >= ? "
                    + "ORDER BY starts_at, id";

    private static final String SELECT_BY_ID_AND_USER =
            "SELECT " + COLUMNS + " FROM tasks WHERE id = ? AND user_id = ?";

    /** Обновляет все редактируемые поля разом; {@code user_id} не меняется. */
    private static final String UPDATE_TASK =
            "UPDATE tasks SET category_id = ?, title = ?, description = ?, "
                    + "starts_at = ?, ends_at = ?, status = ? WHERE id = ? AND user_id = ?";

    private static final String DELETE_TASK = "DELETE FROM tasks WHERE id = ? AND user_id = ?";

    /**
     * Создаёт задачу и возвращает её сохранённое состояние (с присвоенным
     * {@code id} и фактическими значениями колонок).
     *
     * @throws ApiException {@code 400 VALIDATION_ERROR}, если {@code category_id}
     *                      ссылается на несуществующую категорию
     */
    public Task create(Task task) {
        try (Connection conn = ConnectionManager.getConnection()) {
            return create(conn, task);
        } catch (SQLException e) {
            throw translate("Ошибка создания задачи", e);
        }
    }

    /** Вариант {@link #create(Task)} для работы внутри чужой транзакции. */
    public Task create(Connection conn, Task task) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(INSERT_TASK)) {
            ps.setLong(1, task.getUserId());
            setNullableLong(ps, 2, task.getCategoryId());
            ps.setString(3, task.getTitle());
            ps.setString(4, task.getDescription());
            ps.setObject(5, task.getStartsAt());
            ps.setObject(6, task.getEndsAt());
            ps.setString(7, task.getStatus());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRow(rs);
                }
                throw new ApiException(500, "INTERNAL_ERROR", "Внутренняя ошибка сервера");
            }
        } catch (SQLException e) {
            throw translate("Ошибка создания задачи", e);
        }
    }

    /** Задачи пользователя, пересекающиеся с диапазоном {@code [from, to]}. */
    public List<Task> findByUserAndRange(long userId, OffsetDateTime from, OffsetDateTime to) {
        try (Connection conn = ConnectionManager.getConnection()) {
            return findByUserAndRange(conn, userId, from, to);
        } catch (SQLException e) {
            throw translate("Ошибка чтения задач за период", e);
        }
    }

    /** Вариант {@link #findByUserAndRange} для работы внутри чужой транзакции. */
    public List<Task> findByUserAndRange(Connection conn, long userId, OffsetDateTime from,
                                         OffsetDateTime to) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SELECT_BY_USER_AND_RANGE)) {
            ps.setLong(1, userId);
            ps.setObject(2, to);
            ps.setObject(3, from);
            try (ResultSet rs = ps.executeQuery()) {
                List<Task> tasks = new ArrayList<>();
                while (rs.next()) {
                    tasks.add(mapRow(rs));
                }
                return tasks;
            }
        } catch (SQLException e) {
            throw translate("Ошибка чтения задач за период", e);
        }
    }

    /** Задача по id, если она принадлежит указанному пользователю. */
    public Optional<Task> findByIdAndUser(long id, long userId) {
        try (Connection conn = ConnectionManager.getConnection()) {
            return findByIdAndUser(conn, id, userId);
        } catch (SQLException e) {
            throw translate("Ошибка поиска задачи", e);
        }
    }

    /**
     * Вариант {@link #findByIdAndUser} для работы внутри чужой транзакции.
     * <p>
     * Если нужна блокировка строки на время транзакции (сервис читает состояние
     * до UPDATE), используется {@link #findByIdAndUserForUpdate(Connection, long, long)}.
     */
    public Optional<Task> findByIdAndUser(Connection conn, long id, long userId) throws SQLException {
        return selectOne(conn, SELECT_BY_ID_AND_USER, id, userId);
    }

    /**
     * То же, что {@link #findByIdAndUser(Connection, long, long)}, но с
     * {@code FOR UPDATE}: строка блокируется до конца транзакции, поэтому
     * прочитанное «старое» состояние не может измениться параллельным
     * запросом до записи аудита.
     */
    public Optional<Task> findByIdAndUserForUpdate(Connection conn, long id, long userId)
            throws SQLException {
        return selectOne(conn, SELECT_BY_ID_AND_USER + " FOR UPDATE", id, userId);
    }

    /**
     * Обновляет все редактируемые поля задачи разом.
     *
     * @return {@code true}, если строка найдена и обновлена; {@code false},
     *         если задачи с таким {@code id} у пользователя нет
     */
    public boolean update(Task task) {
        try (Connection conn = ConnectionManager.getConnection()) {
            return update(conn, task);
        } catch (SQLException e) {
            throw translate("Ошибка обновления задачи", e);
        }
    }

    /** Вариант {@link #update(Task)} для работы внутри чужой транзакции. */
    public boolean update(Connection conn, Task task) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(UPDATE_TASK)) {
            setNullableLong(ps, 1, task.getCategoryId());
            ps.setString(2, task.getTitle());
            ps.setString(3, task.getDescription());
            ps.setObject(4, task.getStartsAt());
            ps.setObject(5, task.getEndsAt());
            ps.setString(6, task.getStatus());
            ps.setLong(7, task.getId());
            ps.setLong(8, task.getUserId());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw translate("Ошибка обновления задачи", e);
        }
    }

    /**
     * Удаляет задачу пользователя. Напоминания и записи аудита удаляются
     * каскадно внешними ключами БД.
     *
     * @return {@code true}, если строка удалена; {@code false}, если задачи с
     *         таким {@code id} у пользователя нет
     */
    public boolean delete(long id, long userId) {
        try (Connection conn = ConnectionManager.getConnection()) {
            return delete(conn, id, userId);
        } catch (SQLException e) {
            throw translate("Ошибка удаления задачи", e);
        }
    }

    /** Вариант {@link #delete(long, long)} для работы внутри чужой транзакции. */
    public boolean delete(Connection conn, long id, long userId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(DELETE_TASK)) {
            ps.setLong(1, id);
            ps.setLong(2, userId);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw translate("Ошибка удаления задачи", e);
        }
    }

    private Optional<Task> selectOne(Connection conn, String sql, long id, long userId)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            ps.setLong(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw translate("Ошибка поиска задачи", e);
        }
    }

    /** {@code category_id} nullable: {@code null} пишется как SQL NULL. */
    private void setNullableLong(PreparedStatement ps, int index, Long value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.BIGINT);
        } else {
            ps.setLong(index, value);
        }
    }

    private Task mapRow(ResultSet rs) throws SQLException {
        long categoryId = rs.getLong("category_id");
        Long nullableCategoryId = rs.wasNull() ? null : categoryId;
        return new Task(
                rs.getLong("id"),
                rs.getLong("user_id"),
                nullableCategoryId,
                rs.getString("title"),
                rs.getString("description"),
                rs.getObject("starts_at", OffsetDateTime.class),
                rs.getObject("ends_at", OffsetDateTime.class),
                rs.getString("status"));
    }

    /**
     * Переводит ошибку БД в {@link ApiException}. Нарушение внешнего ключа на
     * {@code category_id} означает несуществующую категорию — это ошибка
     * клиентских данных, а не сбой сервера.
     */
    private ApiException translate(String message, SQLException e) {
        if (FOREIGN_KEY_VIOLATION.equals(e.getSQLState())) {
            LOG.log(Level.FINE, "{0}: нарушение внешнего ключа", message);
            return new ApiException(400, "VALIDATION_ERROR", "Указана несуществующая категория", e);
        }
        LOG.log(Level.SEVERE, message, e);
        return new ApiException(500, "INTERNAL_ERROR", "Внутренняя ошибка сервера", e);
    }
}
