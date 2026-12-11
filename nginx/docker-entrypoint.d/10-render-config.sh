#!/bin/sh
# Рендерит шаблон /etc/nginx/templates/nginx.conf.template в рабочий
# конфиг /etc/nginx/nginx.conf, подставляя окружение контейнера.
#
# Зачем: домен и адрес сервиса бота не должны быть захардкожены в образе
# и в git. Один и тот же образ годится для dev, stage и prod; отличается
# только значение BOT_DOMAIN.
#
# Используется только envsubst с явным списком переменных: иначе nginx
# подставил бы и свои собственные $host / $uri, что ломает конфиг.

set -eu

TEMPLATE=/etc/nginx/templates/nginx.conf.template
TARGET=/etc/nginx/nginx.conf

: "${BOT_DOMAIN:?BOT_DOMAIN не задан — укажите домен, например bot.example.ru}"
: "${BOT_UPSTREAM:=max_bot:8080}"

echo "[nginx-entrypoint] Рендеринг конфигурации: BOT_DOMAIN=${BOT_DOMAIN}, BOT_UPSTREAM=${BOT_UPSTREAM}"

envsubst '${BOT_DOMAIN} ${BOT_UPSTREAM}' \
    < "$TEMPLATE" \
    > "$TARGET"

# Проверяем синтаксис до старта: контейнер не должен подняться
# с конфигом, который уронит nginx при первом же запросе.
nginx -t

# Сертификат проверяем отдельно. Его отсутствие — это не ошибка образа,
# а незавершённая подготовка хоста: certbot ещё не выпустил сертификат.
CERT="/etc/letsencrypt/live/${BOT_DOMAIN}/fullchain.pem"
if [ ! -f "$CERT" ]; then
    echo "[nginx-entrypoint] ВНИМАНИЕ: сертификат $CERT не найден."
    echo "[nginx-entrypoint] nginx запустится, но HTTPS будут отклонять."
    echo "[nginx-entrypoint] Выпустите сертификат: scripts/certbot-issue.sh"
fi
