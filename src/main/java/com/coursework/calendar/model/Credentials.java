package com.coursework.calendar.model;

/**
 * Тело запросов {@code POST /api/auth/register} и {@code POST /api/auth/login}:
 * {@code {"email":"...","password":"..."}}.
 * <p>
 * Отдельный DTO, чтобы не парсить JSON вручную и не смешивать входные данные
 * с моделью {@link User}.
 */
public class Credentials {

    private String email;

    private String password;

    public Credentials() {
        // нужен Jackson для десериализации
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }
}