package com.coursework.calendar.dao;

import com.coursework.calendar.model.Reminder;
import com.coursework.calendar.model.ReminderDue;
import com.coursework.calendar.util.ApiException;
import com.coursework.calendar.util.ConnectionManager;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Доступ к таблице {@code reminders} (см. раздел 5 CONTEXT.md).
 * <p>
 * Соединение открывается на каждый вызов через {@link ConnectionManager} и
 * закрывается в try-with-resources: пула соединений в проекте нет по условиям
 * задачи.
 * <p>
 * Проверка владения для {@link #delete(long, long)} и
 * {@link #ack(long, long)} выполняется <b>внутри SQL</b> ({@code USING tasks ...
 * WHERE tasks.user_id = ?}), а не Java-проверкой после выборки: так между
 * проверкой и изменением нет окна, в котором строку можно подменить, и чужое
 * напоминание невозможно изменить даже теоретически.
 * <p>
 * Отбор «подошедших» напоминаний ({@link #findDueForUser(long)}) — тоже один
 * SQL-запрос по требованию фронтенда. Фонового планировщика нет сознательно
 * (см. задачу 04): «что сейчас актуально» вычисляется на момент вызова.
 */
public class ReminderDao {

    private static final Logger LOG = Logger.getLogger(ReminderDao.class.getName());

    /** SQLSTATE нарушения уникальности в PostgreSQL (unique_violation). */
    private static final String UNIQUE_VIOLATION = "23505";

    private static final String COLUMNS = "id, task_id, minutes_before_start, read_at";

    private static final String INSERT_REMINDER =
            "INSERT INTO reminders (task_id, minutes_before_start) VALUES (?, ?) RETURNING " + COLUMNS;

    private static final String SELECT_BY_TASK =
            "SELECT " + COLUMNS + " FROM reminders WHERE task_id = ? ORDER BY minutes_before_start, id";

    /**
     * Удаление с проверкой владения в самом запросе: строка удаляется, только
     * если её задача принадлежит {@code userId}.
     */
    private static final String DELETE_REMINDER =
            "DELETE FROM reminders r USING tasks t "
                    + "WHERE r.id = ? AND r.task_id = t.id AND t.user_id = ?";

    /** Подтверждение прочтения с той же проверкой владения через {@code USING tasks}. */
    private static final String ACK_REMINDER =
            "UPDATE reminders r SET read_at = now() FROM tasks t "
                    + "WHERE r.id = ? AND r.task_id = t.id AND t.user_id = ?";

    /**
     * «Подошедшие» напоминания пользователя: ещё не прочитанные, у которых
     * момент «{@code starts_at} минус смещение» уже наступил, но сама задача
     * началась не раньше чем час назад.
     * <p>
     * Условие {@code starts_at > now() - interval '1 hour'} отсекает вечно
     * просроченные напоминания по давно прошедшим задачам: без него первое же
     * открытие календаря показывало бы все напоминания за всё время. Час —
     * компромисс: пользователь, вернувшийся в календарь вскоре после начала
     * задачи, ещё увидит уведомление.
     * <p>
     * {@code user_id} фильтруется по {@code tasks}, поэтому чужие напоминания в
     * выборку не попадают в принципе.
     */
    private static final String SELECT_DUE =
            "SELECT r.id AS reminder_id, r.task_id, t.title AS task_title, t.starts_at, "
                    + "r.minutes_before_start "
                    + "FROM reminders r JOIN tasks t ON t.id = r.task_id "
                    + "WHERE t.user_id = ? AND r.read_at IS NULL "
                    + "AND t.starts_at - (r.minutes_before_start || ' minutes')::interval <= now() "
                    + "AND t.starts_at > now() - interval '1 hour' "
                    + "ORDER BY t.starts_at, r.id";

    /**
     * Создаёт напоминание и возвращает его сохранённое состояние (с присвоенным
     * {@code id} и фактическими значениями колонок).
     * <p>
     * Проверка владения задачей — забота вызывающего кода (сервлета): он
     * убеждается, что задача принадлежит пользователю, и только потом создаёт
     * напоминание.
     *
     * @throws ApiException {@code 409 CONFLICT}, если у задачи уже есть
     *                      напоминание с таким же {@code minutesBeforeStart}
     *                      (constraint {@code reminders_unique_offset})
     */
    public Reminder create(long taskId, int minutesBeforeStart) {
        try (Connection conn = ConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(INSERT_REMINDER)) {
            ps.setLong(1, taskId);
            ps.setInt(2, minutesBeforeStart);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRow(rs);
                }
                throw new ApiException(500, "INTERNAL_ERROR", "Внутренняя ошибка сервера");
            }
        } catch (SQLException e) {
            if (UNIQUE_VIOLATION.equals(e.getSQLState())) {
                LOG.log(Level.FINE, "Напоминание за {0} мин уже есть у задачи id={1}",
                        new Object[]{minutesBeforeStart, taskId});
                throw new ApiException(409, "CONFLICT",
                        "Напоминание с таким смещением уже существует для этой задачи", e);
            }
            LOG.log(Level.SEVERE, "Ошибка создания напоминания для задачи id=" + taskId, e);
            throw new ApiException(500, "INTERNAL_ERROR", "Внутренняя ошибка сервера", e);
        }
    }

    /** Напоминания задачи в порядке возрастания смещения. */
    public List<Reminder> findByTask(long taskId) {
        try (Connection conn = ConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_BY_TASK)) {
            ps.setLong(1, taskId);
            try (ResultSet rs = ps.executeQuery()) {
                List<Reminder> reminders = new ArrayList<>();
                while (rs.next()) {
                    reminders.add(mapRow(rs));
                }
                return reminders;
            }
        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "Ошибка чтения напоминаний задачи id=" + taskId, e);
            throw new ApiException(500, "INTERNAL_ERROR", "Внутренняя ошибка сервера", e);
        }
    }

    /**
     * Удаляет напоминание, если его задача принадлежит пользователю.
     *
     * @return {@code true}, если строка удалена; {@code false}, если
     *         напоминания нет либо оно относится к чужой задаче
     */
    public boolean delete(long reminderId, long userId) {
        try (Connection conn = ConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(DELETE_REMINDER)) {
            ps.setLong(1, reminderId);
            ps.setLong(2, userId);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "Ошибка удаления напоминания id=" + reminderId, e);
            throw new ApiException(500, "INTERNAL_ERROR", "Внутренняя ошибка сервера", e);
        }
    }

    /**
     * Помечает напоминание прочитанным, если его задача принадлежит
     * пользователю.
     *
     * @return {@code true}, если строка обновлена; {@code false}, если
     *         напоминания нет либо оно относится к чужой задаче
     */
    public boolean ack(long reminderId, long userId) {
        try (Connection conn = ConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(ACK_REMINDER)) {
            ps.setLong(1, reminderId);
            ps.setLong(2, userId);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "Ошибка подтверждения напоминания id=" + reminderId, e);
            throw new ApiException(500, "INTERNAL_ERROR", "Внутренняя ошибка сервера", e);
        }
    }

    /**
     * Напоминания пользователя, которые «подошли» прямо сейчас: момент
     * «начало задачи минус смещение» уже прошёл, задача началась не более часа
     * назад, и напоминание ещё не подтверждено.
     */
    public List<ReminderDue> findDueForUser(long userId) {
        try (Connection conn = ConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_DUE)) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                List<ReminderDue> due = new ArrayList<>();
                while (rs.next()) {
                    due.add(new ReminderDue(
                            rs.getLong("reminder_id"),
                            rs.getLong("task_id"),
                            rs.getString("task_title"),
                            rs.getObject("starts_at", OffsetDateTime.class),
                            rs.getInt("minutes_before_start")));
                }
                return due;
            }
        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "Ошибка чтения подошедших напоминаний", e);
            throw new ApiException(500, "INTERNAL_ERROR", "Внутренняя ошибка сервера", e);
        }
    }

    private Reminder mapRow(ResultSet rs) throws SQLException {
        return new Reminder(
                rs.getLong("id"),
                rs.getLong("task_id"),
                rs.getInt("minutes_before_start"),
                rs.getObject("read_at", OffsetDateTime.class));
    }
}