package com.coursework.calendar.util;

/**
 * Исключение уровня API: несёт HTTP-статус и машиночитаемый код ошибки
 * (см. раздел 4 CONTEXT.md). Наследуется от RuntimeException, чтобы его можно
 * было пробрасывать из сервисов без обязательного объявления в сигнатурах.
 */
public class ApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** HTTP-статус, который должен быть возвращён клиенту. */
    private final int status;

    /** Код ошибки из фиксированного списка: VALIDATION_ERROR, UNAUTHORIZED и т.д. */
    private final String code;

    public ApiException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public ApiException(int status, String code, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.code = code;
    }

    public int getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
