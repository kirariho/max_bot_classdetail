# Нагрузочные тесты

Два независимых инструмента.

## 1. Gatling — HTTP-нагрузка на webhook

Каталог `src/gatling/java` — это отдельный source set плагина Gatling,
он не попадает ни в `test`, ни в основной код.

| Файл | Назначение |
|---|---|
| `GatlingConfig.java` | параметры прогона из системных свойств |
| `WebhookSimulation.java` | симуляция `POST /max/webhook` |

Запуск:

```bash
./gradlew gatlingRun -Dgatling.users=100 -Dgatling.ramp-seconds=20
```

Свойства: `gatling.base-url`, `gatling.webhook-secret`, `gatling.users`,
`gatling.ramp-seconds`, `gatling.duration-seconds`.

Приложение должно быть поднято с включённым webhook:

```bash
MAX_WEBHOOK_ENABLED=true MAX_WEBHOOK_SECRET=... ./gradlew bootRun
```

## 2. JUnit — состоянийные проверки

Каталог `src/test/java/ru/classdetail/bot/load`. Запуск: `./gradlew loadTest`.

Эти тесты проверяют то, чего Gatling не видит снаружи: отсутствие дублей
в БД, идемпотентность `requestId`, согласованность при сбое брокера.

| Класс | Сценарий |
|---|---|
| `RegistrationLoadTest` | старт диалога, повторный старт, полный путь регистрации |
| `OrderCreationLoadTest` | создание заказа, идемпотентность, сбой публикации |
| `WebhookIngressLoadTest` | приём событий напрямую, отказ без секрета |

## Замечания

Gatling требует `scala-library` в тестовом графе — это неизбежно,
инструмент написан на Scala. В коде проекта Scala не используется.

Версии Jackson и Logback принудительно выровнены на версии Spring BOM
(блок `configurations.configureEach` в `build.gradle`), иначе Gatling
откатил бы их на более старые.

Плагин Gatling берётся из Gradle Plugin Portal: в Maven Central его нет.
Версия плагина `3.16.1` — минимальная, совместимая с Gradle 9.8.1.
