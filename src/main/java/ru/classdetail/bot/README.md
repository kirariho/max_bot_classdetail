<h3>Шаги по запуску проекта: </h3>

>все команды выполнять в терминале

1) Чтобы запустить проект, нужно только скачать Docker с : https://www.docker.com/products/docker-desktop/
2) Нужно запустить Docker Swarm командой: ````docker swarm init````
3) После запуска докера, нужно создать окружение. Для этого в терминале нужно выполнить скрипт из папки \scripts\New-DockerSecrets.ps1
4) Скрипт предложит внести секреты, все, кроме ключа от бота, задаются самостоятельно. Ключ для webhook оставлен на будущее, его генерировать необязательно
5) Далее нужно запустить Docker Stack командами:
```python
 docker build -t classdetail/max-bot:0.0.1 . 
 docker stack deploy --resolve-image never -c docker-compose.yaml bot
```

<h3>Вспомогательные команды</h3>
1) Чтобы посмотреть логи контейнера приложения, нужна команда: 
```python
docker service logs bot_max_bot -f
```
2) Чтобы посмотреть имена всех контейнеров в стеке, нужна команда: 
```python
docker stack ps bot
```
3) Чтобы остановить стек, нужна команда: 
```python
 docker stack rm <имя_стека>
```

