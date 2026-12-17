package com.coursework.calendar.model;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * POJO задачи (таблица {@code tasks}, см. раздел 5 CONTEXT.md).
 * <p>
 * Поле {@code status} хранится строкой, допустимые значения зафиксированы
 * constraint-ом {@code tasks_valid_status} в БД и проверяются в
 * {@code TaskService} до обращения к БД.
 * <p>
 * Даты — {@link OffsetDateTime} (колонки {@code timestamptz}, формат ISO-8601 с
 * offset по разделу 4 CONTEXT.md). Наружу модель отдаётся через
 * {@link #toPublicMap()}: Jackson без модуля JSR-310 не умеет сериализовать
 * {@code java.time}, поэтому даты форматируются в ISO-строки вручную, как и
 * {@code User.toPublicMap()}.
 */
public class Task {

    /** Статус «запланирована» — значение по умолчанию в БД. */
    public static final String STATUS_PLANNED = "planned";

    /** Статус «выполнена». */
    public static final String STATUS_COMPLETED = "completed";

    private final long id;

    private final long userId;

    /** Категория задачи; {@code null} — задача без категории. */
    private final Long categoryId;

    private final String title;

    /** Описание; {@code null} — не задано. */
    private final String description;

    private final OffsetDateTime startsAt;

    private final OffsetDateTime endsAt;

    private final String status;

    public Task(long id, long userId, Long categoryId, String title, String description,
                OffsetDateTime startsAt, OffsetDateTime endsAt, String status) {
        this.id = id;
        this.userId = userId;
        this.categoryId = categoryId;
        this.title = title;
        this.description = description;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.status = status;
    }

    public long getId() {
        return id;
    }

    public long getUserId() {
        return userId;
    }

    public Long getCategoryId() {
        return categoryId;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public OffsetDateTime getStartsAt() {
        return startsAt;
    }

    public OffsetDateTime getEndsAt() {
        return endsAt;
    }

    public String getStatus() {
        return status;
    }

    /**
     * Представление задачи для JSON-ответа: все поля модели, даты — строки
     * ISO-8601 с offset ({@code 2026-12-10T14:30:00+03:00}).
     */
    public Map<String, Object> toPublicMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", id);
        map.put("userId", userId);
        map.put("categoryId", categoryId);
        map.put("title", title);
        map.put("description", description);
        map.put("startsAt", format(startsAt));
        map.put("endsAt", format(endsAt));
        map.put("status", status);
        return map;
    }

    private static String format(OffsetDateTime value) {
        return value == null ? null : DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(value);
    }

    @Override
    public String toString() {
        return "Task{id=" + id + ", userId=" + userId + ", categoryId=" + categoryId
                + ", title='" + title + "', startsAt=" + startsAt + ", endsAt=" + endsAt
                + ", status='" + status + "'}";
    }
}
