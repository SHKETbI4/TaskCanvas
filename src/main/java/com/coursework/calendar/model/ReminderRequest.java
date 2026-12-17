package com.coursework.calendar.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Тело запроса {@code POST /api/tasks/{taskId}/reminders}:
 * {@code {"minutesBeforeStart": 10}}.
 * <p>
 * Поле объявлено как {@link Integer}, а не {@code int}: так отличаются
 * «поле не передано» ({@code null}) и «передан 0» — оба случая валидируются в
 * сервлете и дают {@code 400 VALIDATION_ERROR} либо корректное значение.
 * Незнакомые поля игнорируются.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ReminderRequest {

    private Integer minutesBeforeStart;

    public ReminderRequest() {
        // нужен Jackson для десериализации
    }

    public Integer getMinutesBeforeStart() {
        return minutesBeforeStart;
    }

    public void setMinutesBeforeStart(Integer minutesBeforeStart) {
        this.minutesBeforeStart = minutesBeforeStart;
    }
}