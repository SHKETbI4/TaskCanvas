# Task Calendar — интерактивный календарь задач
Курсовая работа. Backend — чистые Java-сервлеты (Servlet API 4.0) под Apache
Tomcat 9, сборка Maven, упаковка `war`, Java 17. Без Spring и других
web-фреймворков. Общий контракт проекта — [docs/CONTEXT.md](docs/CONTEXT.md).
## Быстрый запуск (скрипт)
Tomcat 9, Maven и локальный кластер PostgreSQL лежат в `.tools/`, поэтому
достаточно одной команды:
```bash
./run.sh
# затем открыть http://localhost:8080/task-calendar/
```
Скрипт делает ровно пять шагов: поднимает PostgreSQL, собирает
`target/task-calendar.war`, копирует его в Tomcat, запускает Tomcat и ждёт
ответа `GET /api/ping`, после чего печатает адрес приложения. Параметры
подключения к БД берутся из `src/main/resources/db.properties`
(сейчас база `task_calendar_qa`).

## Требования
- JDK 17+
- Apache Maven 3.9+
- Apache Tomcat 9.0.x (для локального запуска)
- PostgreSQL (нужен только задачам, работающим с БД; каркас собирается и
  стартует без запущенной БД)
## Сборка
```bash
mvn clean package
```
Результат — `target/task-calendar.war`.
## Локальный деплой в Tomcat 9
```bash
# 1. скопировать war в каталог развёртывания
cp target/task-calendar.war "$CATALINA_HOME/webapps/"
# 2. запустить Tomcat
"$CATALINA_HOME/bin/startup.sh"      # Linux/macOS
# %CATALINA_HOME%\bin\startup.bat    # Windows
```
Tomcat сам развернёт архив как контекст `/task-calendar`. Альтернатива без
копирования — указать каталог в `conf/Catalina/localhost/task-calendar.xml`
или подключить `target/task-calendar` как внешний `docBase`.
## Проверка
| Запрос | Ожидаемый ответ |
|---|---|
| `GET http://localhost:8080/task-calendar/api/ping` | `200`, тело `{"data":"pong"}` |
| `GET http://localhost:8080/task-calendar/` | `200`, заглушка `index.html` |
| `GET http://localhost:8080/task-calendar/api/unknown` | `404` — стандартная страница Tomcat |
```bash
curl -i http://localhost:8080/task-calendar/api/ping
```
## Настройка БД
Параметры подключения — в `src/main/resources/db.properties`
(`url`, `user`, `password`). В репозитории лежат только значения для
локальной разработки, реальных секретов нет.
## Структура
```
src/main/java/com/coursework/calendar/
├── servlet/   — HTTP-слой (BaseApiServlet, PingServlet)
├── filter/    — фильтры (аутентификация и т.п.)
├── service/   — бизнес-логика
├── dao/       — доступ к БД (JDBC)
├── model/     — POJO-модели
└── util/      — JsonUtil, ConnectionManager, ApiException
src/main/resources/db.properties
src/main/webapp/  — WEB-INF/web.xml, index.html, css/, js/
```
