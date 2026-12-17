package com.coursework.calendar.dao;

import com.coursework.calendar.util.ApiException;
import com.coursework.calendar.util.ConnectionManager;
import com.coursework.calendar.util.JsonUtil;
import org.postgresql.util.PGobject;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Запись журнала аудита изменений задачи (таблица {@code task_history}, см.
 * раздел 5 CONTEXT.md). Отдельного API для чтения истории нет: журнал служебный
 * и живёт только в БД.
 * <p>
 * Колонки {@code old_values}/{@code new_values} имеют тип {@code jsonb}, поэтому
 * значения передаются как {@link PGobject} с типом {@code jsonb}: драйвер
 * PostgreSQL не умеет автоматически превращать Java-строку в {@code jsonb} при
 * {@code setObject}. JSON строится через {@link JsonUtil} — тем же Jackson
 * {@code ObjectMapper}, что и ответы API.
 */
public class TaskHistoryDao {

    private static final Logger LOG = Logger.getLogger(TaskHistoryDao.class.getName());

    /** Имя типа PostgreSQL для jsonb-параметра. */
    private static final String JSONB_TYPE = "jsonb";

    private static final String INSERT_HISTORY =
            "INSERT INTO task_history (task_id, event_type, old_values, new_values) VALUES (?, ?, ?, ?)";

    /**
     * Пишет одну строку аудита в отдельном соединении (вне транзакции
     * вызывающего кода). Для аудита, который обязан быть атомарным с
     * изменением задачи, используйте
     * {@link #insert(Connection, long, String, Map, Map)}.
     */
    public void insert(long taskId, String eventType, Map<String, Object> oldValues,
                       Map<String, Object> newValues) {
        try (Connection conn = ConnectionManager.getConnection()) {
            insert(conn, taskId, eventType, oldValues, newValues);
        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "Ошибка записи истории задачи id=" + taskId, e);
            throw new ApiException(500, "INTERNAL_ERROR", "Внутренняя ошибка сервера", e);
        }
    }

    /**
     * Пишет одну строку аудита в переданном соединении — так запись попадает в
     * ту же транзакцию, что и изменение задачи.
     *
     * @param oldValues состояние до изменения; не {@code null} (constraint
     *                  {@code task_history_old_values_object})
     * @param newValues состояние после изменения; не {@code null}
     */
    public void insert(Connection conn, long taskId, String eventType, Map<String, Object> oldValues,
                       Map<String, Object> newValues) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(INSERT_HISTORY)) {
            ps.setLong(1, taskId);
            ps.setString(2, eventType);
            ps.setObject(3, jsonb(oldValues));
            ps.setObject(4, jsonb(newValues));
            ps.executeUpdate();
        }
    }

    /** Сериализует карту значений в {@link PGobject} типа {@code jsonb}. */
    private PGobject jsonb(Map<String, Object> values) throws SQLException {
        PGobject object = new PGobject();
        object.setType(JSONB_TYPE);
        object.setValue(JsonUtil.toJson(values));
        return object;
    }
}
