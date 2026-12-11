#!/usr/bin/env bash
# Продление сертификата Let's Encrypt и перезапуск nginx.
#
# Запускается systemd-таймером дважды в сутки. certbot сам решает,
# нужно ли продлевать (за 30 дней до истечения), поэтому скрипт
# можно вызывать как угодно часто — он дешёвый в простое.
#
# Если сертификат обновлён, пересоздаём задачу nginx: в Swarm нет
# надёжного способа отправить ему SIGHUP, а update --force делает это
# детерминированно и с сохранением спецификации сервиса.

set -euo pipefail

: "${BOT_DOMAIN:?Задайте BOT_DOMAIN, например bot.example.ru}"
: "${STACK_NAME:=bot}"

LE_LIVE="/etc/letsencrypt/live/${BOT_DOMAIN}"
BEFORE_MTIME=0
if [ -f "${LE_LIVE}/fullchain.pem" ]; then
    BEFORE_MTIME=$(stat -c %Y "${LE_LIVE}/fullchain.pem")
fi

echo "== Попытка продления сертификата для ${BOT_DOMAIN} =="
certbot renew --webroot --webroot-path /var/www/certbot --quiet

AFTER_MTIME=0
if [ -f "${LE_LIVE}/fullchain.pem" ]; then
    AFTER_MTIME=$(stat -c %Y "${LE_LIVE}/fullchain.pem")
fi

if [ "$AFTER_MTIME" != "$BEFORE_MTIME" ]; then
    echo "Сертификат обновлён, перезапускаем nginx."
    docker service update --force "${STACK_NAME}_nginx"
else
    echo "Сертификат не изменился, перезапуск не нужен."
fi
