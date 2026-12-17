package com.coursework.calendar.service;

import de.mkammerer.argon2.Argon2;
import de.mkammerer.argon2.Argon2Factory;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Обёртка над {@code argon2-jvm}: хэширование и проверка паролей.
 * <p>
 * Используется {@link Argon2Factory#create()} с параметрами Argon2 по
 * умолчанию (тип Argon2i, соль 16 байт, хэш 32 байта). Числа итераций, памяти
 * и параллелизма — рекомендованные значения Argon2 (t=3, m=64 МиБ, p=4),
 * отдельного тюнинга под нагрузку в курсовой не требуется.
 */
public class PasswordService {

    private static final Logger LOG = Logger.getLogger(PasswordService.class.getName());

    private static final int ITERATIONS = 3;

    /** Память в килобайтах: 64 МиБ. */
    private static final int MEMORY_KIB = 65536;

    private static final int PARALLELISM = 4;

    private final Argon2 argon2 = Argon2Factory.create();

    /** Возвращает Argon2-хэш пароля в формате {@code $argon2i$v=19$...}. */
    public String hash(String rawPassword) {
        char[] password = rawPassword.toCharArray();
        try {
            return argon2.hash(ITERATIONS, MEMORY_KIB, PARALLELISM, password);
        } finally {
            argon2.wipeArray(password);
        }
    }

    /**
     * Проверяет пароль по сохранённому хэшу. При повреждённом/чужом формате
     * хэша возвращает {@code false}, а не роняет запрос 500-й ошибкой.
     */
    public boolean verify(String hash, String rawPassword) {
        if (hash == null || rawPassword == null) {
            return false;
        }
        char[] password = rawPassword.toCharArray();
        try {
            return argon2.verify(hash, password);
        } catch (RuntimeException e) {
            LOG.log(Level.WARNING, "Не удалось проверить Argon2-хэш", e);
            return false;
        } finally {
            argon2.wipeArray(password);
        }
    }
}