package com.coursework.calendar.model;

/**
 * POJO категории задачи (таблица {@code categories}).
 * <p>
 * Справочник фиксирован и заполняется SQL-файлом при создании схемы: приложение
 * только читает эти строки и не меняет их (Task 02). Отдельного DTO для ответа
 * не нужно — модель содержит ровно те поля, которые отдаются в JSON:
 * {@code id}, {@code name}, {@code color}.
 */
public class Category {

    private final long id;

    private final String name;

    /** Цвет в формате {@code #RRGGBB} (constraint {@code categories_color_format}). */
    private final String color;

    public Category(long id, String name, String color) {
        this.id = id;
        this.name = name;
        this.color = color;
    }

    public long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getColor() {
        return color;
    }

    @Override
    public String toString() {
        return "Category{id=" + id + ", name='" + name + "', color='" + color + "'}";
    }
}