package com.coursework.calendar.util;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Открывает соединения к PostgreSQL через {@link DriverManager}.
 * Параметры подключения читаются из {@code db.properties} в classpath.
 * Пула соединений нет сознательно (раздел 2 CONTEXT.md): соединение
 * открывается на время операции и закрывается в try-with-resources.
 */
public final class ConnectionManager {

    private static final Logger LOG = Logger.getLogger(ConnectionManager.class.getName());

    private static final String CONFIG_FILE = "db.properties";

    private static final String URL;
    private static final String USER;
    private static final String PASSWORD;

    static {
        Properties props = new Properties();
        try (InputStream in = ConnectionManager.class.getClassLoader().getResourceAsStream(CONFIG_FILE)) {
            if (in == null) {
                throw new IllegalStateException("Не найден " + CONFIG_FILE + " в classpath");
            }
            props.load(in);
        } catch (IOException e) {
            throw new IllegalStateException("Не удалось прочитать " + CONFIG_FILE, e);
        }

        URL = props.getProperty("url");
        USER = props.getProperty("user");
        PASSWORD = props.getProperty("password", "");

        if (URL == null || USER == null) {
            throw new IllegalStateException(CONFIG_FILE + " должен содержать свойства url и user");
        }

        // Драйвер регистрируется автоматически через ServiceLoader, но явная
        // загрузка делает поведение предсказуемым во всех контейнерах.
        try {
            Class.forName("org.postgresql.Driver");
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("JDBC-драйвер PostgreSQL не найден в classpath", e);
        }
    }

    private ConnectionManager() {
        // утилитарный класс
    }

    /**
     * Открывает новое соединение с БД. Вызывающий код обязан закрыть его
     * (try-with-resources).
     */
    public static Connection getConnection() throws SQLException {
        LOG.log(Level.FINE, "Открытие соединения с БД: {0}", URL);
        return DriverManager.getConnection(URL, USER, PASSWORD);
    }
}
