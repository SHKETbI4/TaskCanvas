-- Run once while connected to an existing database, such as postgres.
-- Run this statement outside a transaction block.
CREATE DATABASE task_calendar
    WITH ENCODING = 'UTF8'
         TEMPLATE = template0;
