package com.coursework.calendar.model;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * POJO пользователя (таблица {@code users}).
 * <p>
 * Хэш пароля хранится в модели только для проверки при логине и наружу не
 * отдаётся: {@link #toPublicMap()} формирует представление без
 * {@code password_hash}, а геттер помечен {@link JsonIgnore} как страховка от
 * случайной сериализации модели целиком.
 */
public class User {

    private final long id;

    private final String email;

    /** Argon2-хэш пароля; в ответы API не попадает. */
    private final String passwordHash;

    public User(long id, String email, String passwordHash) {
        this.id = id;
        this.email = email;
        this.passwordHash = passwordHash;
    }

    public long getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    @JsonIgnore
    public String getPasswordHash() {
        return passwordHash;
    }

    /**
     * Представление пользователя для JSON-ответа: только {@code id} и
     * {@code email}, без {@code password_hash} (см. критерии готовности Task 01).
     */
    public Map<String, Object> toPublicMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", id);
        map.put("email", email);
        return map;
    }

    @Override
    public String toString() {
        // passwordHash намеренно не выводится даже в логи.
        return "User{id=" + id + ", email='" + email + "'}";
    }
}