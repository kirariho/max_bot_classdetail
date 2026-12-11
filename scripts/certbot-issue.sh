#!/usr/bin/env bash
# Выпуск сертификата Let's Encrypt для webhook-приёмника и запуск nginx.
#
# Почему certbot живёт на ХОСТЕ, а не в контейнере:
#   * в Docker Swarm сервисы не имеют фиксированного имени контейнера,
#     поэтому из другого контейнера нельзя надёжно вызвать его reload
#     без обёртки-супервизора. Хостовый certbot проще и прозрачнее;
#   * приватный ключ не попадает ни в образ, ни в docker secret —
#     он остаётся в /etc/letsencrypt, где у него права 0600 и владелец root;
#   * продление — обычный systemd-таймер: нет отдельного сервиса,
#     который нужно держать живым.
#
# Порядок:
#   1. Проверяем DNS и доступность порта 80.
#   2. Поднимаем nginx (он сразу отдадит ACME-challenge).
#   3. certbot-webroot выпускает сертификат через порт 80.
#   4. Пересоздаём nginx, чтобы он подхватил сертификат.
#
# Использование:
#   BOT_DOMAIN=bot.example.ru STACK_NAME=bot ./scripts/certbot-issue.sh
#   (плюс EMAIL и, если нужно, STAGING=1 для тестового ЦС)

set -euo pipefail

: "${BOT_DOMAIN:?Задайте BOT_DOMAIN, например bot.example.ru}"
: "${STACK_NAME:=bot}"
: "${EMAIL:?Задайте EMAIL для уведомлений Let's Encrypt}"
: "${WEBROOT:=/var/www/certbot}"

LE_LIVE="/etc/letsencrypt/live/${BOT_DOMAIN}"

echo "== Проверка окружения =="
command -v docker >/dev/null || { echo "docker не установлен"; exit 1; }
command -v certbot >/dev/null || {
    echo "certbot не установлен. Установите:"
    echo "  Debian/Ubuntu: apt install certbot"
    echo "  RHEL/Alma:      dnf install certbot"
    exit 1
}

akun_args=(--agree-tos -m "$EMAIL")
if [ "${STAGING:-0}" = "1" ]; then
    akun_args+=(--staging)
    echo "ВНИМАНИЕ: используется staging-ЦС. Полученный сертификат НЕ доверенный."
fi

mkdir -p "$WEBROOT"

echo "== 1/3. Поднимаем nginx (по HTTP 80 он сразу отдаёт ACME-challenge) =="
# Если сервиса ещё нет, deploy создаст; если есть — обновит.
docker stack deploy --resolve-image never -c docker-compose.yaml "$STACK_NAME"

echo "== 2/3. Выпускаем сертификат (webroot) =="
# --keep-until-expiring: повторный запуск не перевыпускает без нужды,
# поэтому скрипт можно вызывать идемпотентно.
certbot certonly \
    --webroot \
    --webroot-path "$WEBROOT" \
    -d "$BOT_DOMAIN" \
    --non-interactive \
    --keep-until-expiring \
    --expand \
    "${akun_args[@]}"

echo "== 3/3. Перезапускаем nginx, чтобы он подхватил сертификат и ключ =="
# В Swarm нельзя «reload» конкретной задачи: файлы читаются при старте
# процесса. update --force пересоздаёт задачу без изменения спецификации.
docker service update --force "${STACK_NAME}_nginx"

echo
echo "Готово."
echo "  Сертификат:  ${LE_LIVE}/fullchain.pem"
echo "  Ключ:        ${LE_LIVE}/privkey.pem"
echo
echo "Проверка:"
echo "  curl -i https://${BOT_DOMAIN}/max/webhook -X POST -d '{}'   # ожидается 403"
echo "  curl -i https://${BOT_DOMAIN}/actuator                      # ожидается 403"
echo
echo "Продление: systemd-таймер из scripts/certbot-renew.service + .timer."
