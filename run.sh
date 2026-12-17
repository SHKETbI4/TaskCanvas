#!/usr/bin/env bash
#
# Запуск приложения: поднять PostgreSQL, собрать war, запустить Tomcat.
# После запуска открыть http://localhost:8080/task-calendar/
#
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"

TC="$ROOT/.tools/apache-tomcat-9.0.125"     # Tomcat 9
MVN="$ROOT/.tools/apache-maven-3.9.16/bin/mvn"
M2="$ROOT/.tools/m2"                        # локальный репозиторий Maven
PGDATA="$ROOT/.tools/pgdata"                # локальный кластер PostgreSQL
PGSOCK="$ROOT/.tools/pgsock"
PROPS="src/main/resources/db.properties"

# параметры БД из db.properties
DB_URL="$(sed -n 's/^url=//p' "$PROPS")"
DB_USER="$(sed -n 's/^user=//p' "$PROPS")"
DB_PASS="$(sed -n 's/^password=//p' "$PROPS" || true)"
DB_NAME="${DB_URL##*/}"

echo "==> PostgreSQL"
if pg_isready -h 127.0.0.1 -p 5432 >/dev/null 2>&1; then
    echo "    уже запущен на 127.0.0.1:5432"
else
    # убрать следы аварийного завершения
    if [ -f "$PGDATA/postmaster.pid" ] && ! kill -0 "$(head -1 "$PGDATA/postmaster.pid")" 2>/dev/null; then
        rm -f "$PGDATA/postmaster.pid"
    fi
    mkdir -p "$PGSOCK"
    pg_ctl -D "$PGDATA" -l "$ROOT/.tools/pg.log" -w \
        -o "-k $PGSOCK -p 5432 -c listen_addresses=127.0.0.1" start >/dev/null
    echo "    запущен на 127.0.0.1:5432"
fi

psql_admin() { PGPASSWORD="$DB_PASS" psql -h 127.0.0.1 -p 5432 -U "$DB_USER" -q "$@"; }

echo "==> Проверка базы $DB_NAME"
if psql_admin -d "$DB_NAME" -tAc "select to_regclass('public.users')" 2>/dev/null | grep -q users; then
    echo "    база и схема на месте"
else
    if ! psql_admin -d "$DB_NAME" -tAc 'select 1' >/dev/null 2>&1; then
        echo "    создаю базу $DB_NAME"
        psql_admin -d postgres -c \
            "CREATE DATABASE \"$DB_NAME\" WITH ENCODING = 'UTF8' TEMPLATE = template0;" \
            || { echo "Не удалось создать базу $DB_NAME (проверьте доступ к PostgreSQL)"; exit 1; }
    fi
    echo "    применяю схему 001_create_calendar_schema.sql"
    psql_admin -d "$DB_NAME" -v ON_ERROR_STOP=1 -f 001_create_calendar_schema.sql \
        || { echo "Не удалось применить схему 001_create_calendar_schema.sql"; exit 1; }
fi

echo "==> Сборка war"
[ -x "$MVN" ] || { echo "нет Maven в $MVN"; exit 1; }
"$MVN" -q -o -Dmaven.repo.local="$M2" clean package \
    || "$MVN" -q -Dmaven.repo.local="$M2" clean package

echo "==> Развёртывание в Tomcat"
rm -rf "$TC/webapps/task-calendar" "$TC/webapps/task-calendar.war"
cp target/task-calendar.war "$TC/webapps/"

echo "==> Запуск Tomcat"
# если Tomcat уже работает, catalina.sh start вернёт ошибку — это не повод падать
CATALINA_HOME="$TC" CATALINA_BASE="$TC" "$TC/bin/catalina.sh" start >/dev/null || true

echo "==> Ожидание ответа приложения"
for i in $(seq 1 60); do
    if curl -fsS --max-time 2 http://localhost:8080/task-calendar/api/ping >/dev/null 2>&1; then
        echo
        echo "Готово: http://localhost:8080/task-calendar/"
        echo "База:   $DB_URL"
        exit 0
    fi
    sleep 1
done

echo "Приложение не ответило за 60 с, лог: $TC/logs/catalina.out"
exit 1