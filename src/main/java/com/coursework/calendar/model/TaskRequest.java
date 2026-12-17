package com.coursework.calendar.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Тело запросов {@code POST /api/tasks} и {@code PUT /api/tasks/{id}}:
 * {@code {"categoryId":1,"title":"...","description":"...",
 * "startsAt":"2026-12-10T14:30:00+03:00","endsAt":"...","status":"planned"}}.
 * <p>
 * Отдельный DTO нужен потому, что даты приходят строками ISO-8601 с offset, а
 * разбор и валидация выполняются в сервисе: так ошибки формата дают
 * {@code 400 VALIDATION_ERROR}, а не ошибку Jackson. Незнакомые поля
 * игнорируются, чтобы {@code PUT} принимал и полный объект задачи, полученный
 * из {@code GET} (с {@code id} и {@code userId}).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class TaskRequest {

    private Long categoryId;

    private String title;

    private String description;

    private String startsAt;

    private String endsAt;

    private String status;

    public TaskRequest() {
        // нужен Jackson для десериализации
    }

    public Long getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(Long categoryId) {
        this.categoryId = categoryId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getStartsAt() {
        return startsAt;
    }

    public void setStartsAt(String startsAt) {
        this.startsAt = startsAt;
    }

    public String getEndsAt() {
        return endsAt;
    }

    public void setEndsAt(String endsAt) {
        this.endsAt = endsAt;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }
}
