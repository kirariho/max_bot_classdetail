-- Очистка данных регистрации перед каждым нагрузочным тестом.
-- Порядок важен: сначала зависимые таблицы, потом bot_user.
delete from bot_files;
delete from stored_file;
delete from bot_order;
delete from bot_user;
