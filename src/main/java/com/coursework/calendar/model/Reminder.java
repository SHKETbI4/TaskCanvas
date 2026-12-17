package com.coursework.calendar.model;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * POJO напоминания (таблица {@code reminders}, см. раздел 5 CONTEXT.md):
 * «напомнить за {@code minutesBeforeStart} минут до начала задачи».
 * <p>
 * Уникальность пары {@code (task_id, minutes_before_start)} гарантируется БД
 * (constraint {@code reminders_unique_offset}); неотрицательность смещения —
 * constraint-ом {@code reminders_nonnegative_offset}, но проверяется и в
 * сервлете, чтобы нарушение давало {@code 400 VALIDATION_ERROR}, а не 500-ю
 * ошибку от БД.
 * <p>
 * {@code readAt} — момент, когда напоминание было показано и подтверждено
 * пользователем ({@code POST /api/reminders/{id}/ack}); {@code null} — ещё не
 * прочитано. Именно по этому полю {@code GET /api/reminders/due} отбирает
 * неподтверждённые напоминания.
 * <p>
 * Наружу модель отдаётся через {@link #toPublicMap()}: Jackson без модуля
 * JSR-310 не сериализует {@code java.time}, поэтому дата форматируется в
 * ISO-8601 вручную — так же, как в {@code Task.toPublicMap()}.
 */
public class Reminder {

    private final long id;

    private final long taskId;

    /** За сколько минут до начала задачи напоминать; {@code >= 0}. */
    private final int minutesBeforeStart;

    /** Момент подтверждения напоминания; {@code null} — ещё не прочитано. */
    private final OffsetDateTime readAt;

    public Reminder(long id, long taskId, int minutesBeforeStart, OffsetDateTime readAt) {
        this.id = id;
        this.taskId = taskId;
        this.minutesBeforeStart = minutesBeforeStart;
        this.readAt = readAt;
    }

    public long getId() {
        return id;
    }

    public long getTaskId() {
        return taskId;
    }

    public int getMinutesBeforeStart() {
        return minutesBeforeStart;
    }

    public OffsetDateTime getReadAt() {
        return readAt;
    }

    /**
     * Представление напоминания для JSON-ответа: все поля модели, дата — строка
     * ISO-8601 с offset либо {@code null}, если напоминание не прочитано.
     */
    public Map<String, Object> toPublicMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", id);
        map.put("taskId", taskId);
        map.put("minutesBeforeStart", minutesBeforeStart);
        map.put("readAt", format(readAt));
        return map;
    }

    private static String format(OffsetDateTime value) {
        return value == null ? null : DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(value);
    }

    @Override
    public String toString() {
        return "Reminder{id=" + id + ", taskId=" + taskId
                + ", minutesBeforeStart=" + minutesBeforeStart + ", readAt=" + readAt + '}';
    }
}