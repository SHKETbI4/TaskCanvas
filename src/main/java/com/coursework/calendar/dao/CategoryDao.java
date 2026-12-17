package com.coursework.calendar.dao;

import com.coursework.calendar.model.Category;
import com.coursework.calendar.util.ApiException;
import com.coursework.calendar.util.ConnectionManager;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Доступ к таблице {@code categories} (см. раздел 5 CONTEXT.md).
 * <p>
 * Справочник только читается: CRUD для категорий в задаче не предусмотрен.
 * Соединение открывается на каждый вызов через {@link ConnectionManager} и
 * закрывается в try-with-resources: пула соединений в проекте нет по условиям
 * задачи.
 */
public class CategoryDao {

    private static final Logger LOG = Logger.getLogger(CategoryDao.class.getName());

    private static final String SELECT_ALL = "SELECT id, name, color FROM categories ORDER BY id";

    /** Возвращает все категории в порядке возрастания {@code id}. */
    public List<Category> findAll() {
        try (Connection conn = ConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_ALL);
             ResultSet rs = ps.executeQuery()) {
            List<Category> categories = new ArrayList<>();
            while (rs.next()) {
                categories.add(mapRow(rs));
            }
            return categories;
        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "Ошибка чтения списка категорий", e);
            throw new ApiException(500, "INTERNAL_ERROR", "Внутренняя ошибка сервера", e);
        }
    }

    private Category mapRow(ResultSet rs) throws SQLException {
        return new Category(rs.getLong("id"), rs.getString("name"), rs.getString("color"));
    }
}