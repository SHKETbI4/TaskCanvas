/**
 * API-клиент приложения.
 *
 * Подключается обычным <script> до скриптов страниц и предоставляет глобальные
 * функции apiRequest/apiGet/apiPost/apiPut/apiDelete. Все frontend-файлы
 * используют один и тот же вариант подключения — обычные <script>, без ES-модулей
 * и сборщиков.
 *
 * Контракт ответов (см. docs/CONTEXT.md, раздел 4):
 *   успех:  { "data": ... }
 *   ошибка: { "error": { "code": "...", "message": "..." } }
 */
(function () {
    'use strict';

    /**
     * Префикс API. Страницы лежат в корне контекста приложения, поэтому
     * 'api/' от базового URL страницы даёт '/api' при развёртывании в корень
     * Tomcat и '/task-calendar/api' при развёртывании WAR как контекста
     * (см. README). Иначе абсолютный '/api' уходил бы мимо приложения.
     */
    var API_PREFIX = (function () {
        try {
            return new URL('api/', document.baseURI).pathname.replace(/\/+$/, '');
        } catch (e) {
            return '/api';
        }
    })();

    /** Общий текст ошибки, если тело ответа не JSON или в нём нет message. */
    var DEFAULT_ERROR_MESSAGE = 'Не удалось выполнить запрос. Попробуйте ещё раз.';

    /** Превращает текст ответа в JSON; null, если тела нет или оно не JSON. */
    function parseJson(text) {
        if (!text) {
            return null;
        }
        try {
            return JSON.parse(text);
        } catch (e) {
            return null;
        }
    }

    /**
     * Выполняет запрос к API.
     *
     * @param {string} method HTTP-метод
     * @param {string} path   путь относительно /api, например '/auth/login'
     * @param {object} [body] тело запроса; сериализуется в JSON
     * @returns {Promise<*>} значение поля data успешного ответа
     * @throws {Error} с message из error.message ответа (или общим текстом)
     */
    function apiRequest(method, path, body) {
        return fetch(API_PREFIX + path, {
            method: method,
            credentials: 'include',
            headers: { 'Content-Type': 'application/json' },
            body: body ? JSON.stringify(body) : undefined
        }).then(function (response) {
            return response.text().then(function (text) {
                var payload = parseJson(text);
                if (!response.ok) {
                    var apiError = payload && payload.error ? payload.error : null;
                    var error = new Error(
                        apiError && apiError.message ? apiError.message : DEFAULT_ERROR_MESSAGE
                    );
                    error.status = response.status;
                    error.code = apiError && apiError.code ? apiError.code : null;
                    throw error;
                }
                return payload ? payload.data : null;
            });
        });
    }

    function apiGet(path) {
        return apiRequest('GET', path);
    }

    function apiPost(path, body) {
        return apiRequest('POST', path, body);
    }

    function apiPut(path, body) {
        return apiRequest('PUT', path, body);
    }

    function apiDelete(path) {
        return apiRequest('DELETE', path);
    }

    window.apiRequest = apiRequest;
    window.apiGet = apiGet;
    window.apiPost = apiPost;
    window.apiPut = apiPut;
    window.apiDelete = apiDelete;
})();