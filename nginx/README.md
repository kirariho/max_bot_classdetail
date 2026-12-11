# Публикация MAX-бота: nginx + Let's Encrypt

Документ описывает схему публикации приёмника webhook: что выбрано, почему
именно так, и пошаговый порядок действий на хостинге.

---

## 1. Архитектура

```
Интернет
   │  HTTPS 443 (webhook)  |  HTTP 80 (только ACME-challenge)
   ▼
[ nginx ]  ◄── /etc/letsencrypt (read-only, с хоста)
   │  http://max_bot:8080  (внутренняя сеть Swarm)
   ▼
[ Spring Boot bot ] ──► PostgreSQL, RabbitMQ ──► 1С (прокладка Node.js)
```

Внешне видны только порты 80 и 443 сервиса `nginx`. Spring-приложение,
PostgreSQL и RabbitMQ наружу не публикуются; AMQP и management UI RabbitMQ
слушают только `127.0.0.1` хоста.

---

## 2. Почему certbot на хосте, а не в контейнере

Это главное решение документа, и оно неочевидное. Рассматривались два
варианта.

**Вариант А — certbot отдельным сервисом в стеке.** Выглядит симметрично
(«всё в Docker»), но в Docker Swarm это заметно сложнее:

1. **Нет фиксированных имён контейнеров.** Задача называется
   `bot_nginx.1.<hash>`, хэш меняется при каждом обновлении. Из контейнера
   certbot нельзя надёжно выполнить `nginx -s reload` у нужной реплики:
   нужен либо supervisor-процесс внутри nginx-контейнера, либо `docker exec`
   с поиском имени задачи — оба варианта хрупкие.
2. **Общий том между сервисами.** Сертификат пришлось бы класть в именованный
   volume и монтировать в два сервиса. В Swarm том может «переехать» вместе
   с задачей на другую ноду, если кластер не single-node — дополнительная
   точка отказа.
3. **Продление требует перезапуска TLS-сервера.** Без перезапуска nginx
   продолжит отдавать старый сертификат до истечения. В Swarm это
   `docker service update --force`, то есть всё равно вызов с хоста.

**Вариант Б — certbot на хосте, nginx только читает файлы.** Выбран потому, что:

- **приватный ключ не попадает ни в образ, ни в docker secret, ни в volume.**
  Он лежит в `/etc/letsencrypt` с правами `0600` и владельцем `root` —
  единственное место, где его действительно стоит держать;
- **продление — обычный systemd-таймер.** Нет сервиса, который надо держать
  живым, и нет риска, что «контейнер обновления» упал и никто не заметил;
- **нет зависимости от топологии Swarm.** Работает и на single-node, и на
  кластере;
- **перезапуск nginx детерминирован:** `docker service update --force`
  пересоздаёт задачу с теми же параметрами, и она подхватывает новые файлы
  при старте процесса. Никаких сигналов через границу контейнера.

Цена выбора — одна дополнительная зависимость на хосте (`certbot`) и то, что
хост должен монтировать `/etc/letsencrypt` в контейнер. Для одного бота это
несопоставимо проще, чем поддерживать reload в Swarm.

---

## 3. Что изменено в проекте

| Файл | Назначение |
|---|---|
| `nginx/nginx.conf` (шаблон) | 80 — ACME-challenge + редирект; 443 — webhook; защита служебных путей |
| `nginx/Dockerfile` | свой образ: `envsubst` для рендера домена, healthcheck |
| `nginx/docker-entrypoint.d/10-render-config.sh` | подстановка `BOT_DOMAIN`/`BOT_UPSTREAM` в шаблон при старте |
| `docker-compose.yaml` | nginx с портами 80/443, монтирование `/etc/letsencrypt`, включённый webhook |
| `scripts/certbot-issue.sh` | первый выпуск сертификата |
| `scripts/certbot-renew.sh` | продление + перезапуск nginx |
| `scripts/certbot-renew.{service,timer}` | systemd-таймер продления |

Важное отличие от предыдущей версии: домен **больше не захардкожен**. Он
приходит в переменной `BOT_DOMAIN`, поэтому один и тот же образ работает для
любого окружения, а в git нет лишних адресов.


---

## 4. Подготовка хоста (один раз)

### 4.1. Требования

- Linux-хост с Docker Swarm (`docker swarm init`).
- Открыты входящие порты **80** и **443** (в firewall/security group).
- A-запись DNS: `bot.example.ru` → публичный IP хоста. Проверьте:

```bash
dig +short bot.example.ru
```

Должен вернуться именно IP хоста. Без этого Let's Encrypt не выпустит
сертификат — это самая частая причина первой неудачи.

### 4.2. Установка certbot

```bash
# Debian/Ubuntu
apt update && apt install -y certbot
# RHEL/Alma/Rocky
dnf install -y certbot
```

### 4.3. Каталоги

```bash
mkdir -p /opt/bot /var/www/certbot
cd /opt/bot
# скопируйте сюда содержимое проекта (или git clone)

# Каталог ./nginx/acme — это WEBROOT; симлинк на общесистемный:
ln -sfn /var/www/certbot /opt/bot/nginx/acme
```

### 4.4. Секреты Swarm

```bash
pwsh ./scripts/New-DockerSecrets.ps1   # Windows
# на Linux — тем же набором ключей через docker secret create
```

Список: `max.token`, `max.bot.webhook.secret`, `postgres.password`,
`spring.rabbitmq.password`, `rabbitmq.default.conf`, `ONE_C_AUTHORIZATION`.

`max.bot.webhook.secret` — это то же значение, которое MAX будет присылать
в заголовке `X-Max-Bot-Api-Secret`. Приложение подхватит его из configtree
как `max.webhook.secret`.

---

## 5. Первый выпуск сертификата

```bash
cd /opt/bot
export BOT_DOMAIN=bot.example.ru
export EMAIL=admin@example.ru      # для уведомлений об истечении

chmod +x scripts/*.sh
./scripts/certbot-issue.sh
```

Скрипт делает три вещи: поднимает стек (nginx по HTTP уже отдаёт
`/.well-known/acme-challenge/`), выпускает сертификат через webroot и
пересоздаёт задачу nginx.

Для отладки, чтобы не упереться в лимиты Let's Encrypt, сначала
прогоните с `STAGING=1` (сертификат будет недоверенным, но проверит,
что вся цепочка работает).

**Проверка:**

```bash
curl -i https://bot.example.ru/max/webhook -X POST -d '{}'
# 403 без заголовка — правильно: секрет не передан
curl -i https://bot.example.ru/actuator
# 403 — служебное закрыто
```

---

## 6. Автопродление

```bash
cp scripts/certbot-renew.service /etc/systemd/system/
cp scripts/certbot-renew.timer   /etc/systemd/system/

# поправьте путь и домен, если отличаются от /opt/bot и bot.example.ru
sed -i 's#bot.example.ru#YOUR_DOMAIN#' /etc/systemd/system/certbot-renew.service

systemctl daemon-reload
systemctl enable --now certbot-renew.timer
systemctl list-timers | grep certbot
```

Таймер срабатывает дважды в сутки со случайным разбросом. `certbot renew`
сам решает, нужно ли продлевать (за 30 дней до истечения), поэтому запуск
вхолостую безвреден.

Логи:

```bash
journalctl -u certbot-renew -n 100
```

Если сертификат обновился, `certbot-renew.sh` сам сделает

---

## 7. Переменные окружения

| Переменная | Где задаётся | Значение |
|---|---|---|
| `BOT_DOMAIN` | compose / `.env` хоста | `bot.example.ru` |
| `BOT_UPSTREAM` | nginx-сервис | `max_bot:8080` |
| `MAX_WEBHOOK_ENABLED` | compose | `true` |
| `MAX_WEBHOOK_URL` | compose | `https://${BOT_DOMAIN}/max/webhook` |
| `MAX_WEBHOOK_SUBSCRIBE` | compose | `true` — подписка при старте |

При `MAX_WEBHOOK_SUBSCRIBE=true` приложение при старте снимает прежние
подписки и регистрирует новую через `POST /subscriptions`. В логах должно
появиться:

```
Подписка MAX на Webhook зарегистрирована. url=https://bot.example.ru/max/webhook
Активен режим Webhook. Long Polling не запускается.
```

Проверить фактическую подписку:

```bash
curl -H "Authorization: <токен бота>" https://platform-api2.max.ru/subscriptions
```

---

## 8. Локальная отладка без домена

Публичный HTTPS нужен только для настоящей подписки MAX. Локально проще
всего туннель — он даёт доверенный сертификат без certbot:

```bash
cloudflared tunnel --url http://localhost:8080
# или
ngrok http 8080
```

Затем в Run Configuration:

```
MAX_WEBHOOK_ENABLED=true
MAX_WEBHOOK_URL=https://<туннель>/max/webhook
MAX_WEBHOOK_SUBSCRIBE=true
MAX_WEBHOOK_SECRET=<секрет, который вы задали в MAX>
```

Запускать nginx в этом режиме не нужно.

---

## 9. Частые проблемы

| Симптом | Причина | Что делать |
|---|---|---|
| `certbot: unauthorized / Invalid response` | DNS не указывает на хост, либо порт 80 закрыт | `dig +short`, проверить firewall |
| `certbot: too many failed authorizations` | исчерпан лимит неудачных попыток | подождать час, отлаживать со `STAGING=1` |
| nginx не стартует: `cannot load certificate` | сертификат не выпущен, либо домен не совпадает с `BOT_DOMAIN` | выпустить сертификат, сверить домен |
| браузер отдаёт `ERR_CERT_COMMON_NAME_INVALID` | сертификат выпущен на другое имя | `certbot certificates`, сверить пути |
| MAX пишет `webhook delivery failed` | nginx не отвечает корректно, либо подписка на старый URL | проверить `GET /subscriptions`, журналы nginx |
| после `renew` клиент видит старый сертификат | nginx не был пересоздан | `journalctl -u certbot-renew`, `docker service ps bot_nginx` |
| `BOT_DOMAIN не задан` в логах nginx | не передана переменная в compose | добавить в `.env` или environment |

---

## 10. Про сертификаты Минцифры

`certs/russian_trusted_root_ca_pem.crt` и
`certs/russian_trusted_sub_ca_pem.crt` к **входному** TLS отношения не имеют:
они нужны приложению, чтобы доверять российским корневым центрам при
**исходящих** запросах. Их импорт выполняется в `Dockerfile` приложения
через `keytool`.

Для входящего TLS используется сертификат Let's Encrypt — это стандартный
доверенный ЦС, и MAX принимает его без дополнительных действий. Держать
`fullchain.pem` и `privkey.pem` вручную в `nginx/ssl/` больше не нужно:
их роль полностью выполняет `/etc/letsencrypt` с хоста.

---

## 11. Аварийный откат на Long Polling

Если с webhook что-то не так, вернуться можно без пересборки:

```bash
docker service update --env-add MAX_WEBHOOK_ENABLED=false bot_max_bot
curl -X DELETE -H "Authorization: <токен>" https://platform-api2.max.ru/subscriptions
```

Второй запрос снимает подписку: MAX не допускает webhook и Long Polling
одновременно.

`docker service update --force bot_nginx`.
