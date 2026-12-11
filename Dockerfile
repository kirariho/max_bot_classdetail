# Р­С‚Р°Рї СЃР±РѕСЂРєРё (Build stage)
FROM gradle:9.8-jdk25-alpine AS build
WORKDIR /app
COPY build.gradle settings.gradle ./
COPY src ./src
COPY .openapi-generator-ignore ./.openapi-generator-ignore
COPY shema.yaml ./shema.yaml
RUN gradle bootJar --no-daemon

# Р­С‚Р°Рї РІС‹РїРѕР»РЅРµРЅРёСЏ (Run stage)
FROM eclipse-temurin:25-jre-alpine
WORKDIR /app

COPY certs/russian_trusted_root_ca_pem.crt /tmp/root.crt
COPY certs/russian_trusted_sub_ca_pem.crt /tmp/sub.crt

RUN keytool -importcert -noprompt \
      -alias russian_trusted_root \
      -file /tmp/root.crt \
      -keystore "$JAVA_HOME/lib/security/cacerts" \
      -storepass changeit \
 && keytool -importcert -noprompt \
      -alias russian_trusted_sub \
      -file /tmp/sub.crt \
      -keystore "$JAVA_HOME/lib/security/cacerts" \
      -storepass changeit \
 && rm /tmp/root.crt /tmp/sub.crt

# Приложение работает не от root: при публикации на хостинге это
# ограничивает последствия возможной уязвимости в коде бота.
RUN addgroup -S bot && adduser -S -G bot bot

COPY --from=build --chown=bot:bot /app/build/libs/bot-0.0.1-SNAPSHOT.jar app.jar

USER bot

EXPOSE 8080

# Ограничиваем heap явно: контейнеру выделено 1.5G в compose,
# и JVM не должна пытаться занять всю память хоста.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]