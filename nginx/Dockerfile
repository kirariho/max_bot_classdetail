# Образ nginx для приёма webhook MAX.
#
# Зачем свой образ вместо nginx:alpine напрямую:
#   * шаблон конфига рендерится из переменной BOT_DOMAIN, поэтому
#     один образ годится для любого окружения;
#   * в образ добавлен gettext (envsubst) — в alpine он не входит;
#   * healthcheck проверяет, что порт 443 реально слушается.
#
# Образ не содержит сертификатов и приватного ключа: /etc/letsencrypt
# монтируется из хоста (см. docker-compose.yaml и nginx/README.md).

FROM nginx:1.29-alpine

# envsubst для рендеринга шаблона.
RUN apk add --no-cache gettext

# Шаблон монтируется в /etc/nginx/templates/nginx.conf.template,
# рендер выполняется скриптом из /docker-entrypoint.d.
COPY docker-entrypoint.d/10-render-config.sh /docker-entrypoint.d/
RUN chmod +x /docker-entrypoint.d/10-render-config.sh

# Каталог для ACME-challenge (наполняет certbot на хосте).
RUN mkdir -p /var/www/certbot

EXPOSE 80 443

HEALTHCHECK --interval=30s --timeout=5s --start-period=15s --retries=3 \
    CMD nc -z 127.0.0.1 443 || exit 1
