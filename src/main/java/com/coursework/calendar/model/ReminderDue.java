package com.coursework.calendar.model;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * «Подошедшее» напоминание вместе с данными своей задачи — результат
 * {@code ReminderDao.findDueForUser(long)} и ответа {@code GET /api/reminders/due}.
 * <p>
 * Поля задачи склеены с напоминанием в одном SQL-запросе (join
 * {@code reminders} + {@code tasks}), поэтому фронтенду для показа уведомления
 * не нужен дополнительный запрос: {@code reminderId}, {@code taskId},
 * {@code taskTitle}, {@code startsAt}, {@code minutesBeforeStart}.
 * <p>
 * Реализован как {@code record}: это неизменяемый снимок строки результата без
 * собственного поведения, кроме форматирования в JSON ({@link #toPublicMap()}).
 */
public record ReminderDue(
        long reminderId,
        long taskId,
        String taskTitle,
        OffsetDateTime startsAt,
        int minutesBeforeStart) {

    /**
     * Представление для JSON-ответа: {@code startsAt} — строка ISO-8601 с
     * offset (раздел 4 CONTEXT.md).
     */
    public Map<String, Object> toPublicMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("reminderId", reminderId);
        map.put("taskId", taskId);
        map.put("taskTitle", taskTitle);
        map.put("startsAt", startsAt == null
                ? null
                : DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(startsAt));
        map.put("minutesBeforeStart", minutesBeforeStart);
        return map;
    }
}