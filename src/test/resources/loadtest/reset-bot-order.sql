-- Очистка данных заказов перед каждым нагрузочным тестом.
-- Порядок отражает зависимости внешних ключей:
-- bot_files -> stored_file -> bot_order -> bot_user.
delete from bot_files;
delete from stored_file;
delete from bot_order;
delete from bot_user;
