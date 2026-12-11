<#
.SYNOPSIS
    Создаёт секреты Docker Swarm для MAX-бота.

.DESCRIPTION
    Объединённый скрипт: создаёт как обычные секреты, так и пару,
    связанную с RabbitMQ (конфиг брокера и пароль приложения).

    Значения вводятся интерактивно и в командную строку не попадают.
    Пароль RabbitMQ вводится один раз и используется в обоих секретах,
    поэтому спрашивать его дважды не нужно.

    Временные файлы удаляются даже при ошибке: docker secret create
    требует путь к файлу, а не строку.

.NOTES
    Требуется работающий Docker Swarm (обычно: docker swarm init).
    Запуск из терминала-хоста, не из контейнера.
#>

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$script:Utf8NoBom = [System.Text.UTF8Encoding]::new($false)
$script:TempFiles = [System.Collections.Generic.List[string]]::new()

function New-TempFile {
    <#
        Создаёт временный файл с заданным именем для передачи в docker secret.
        Путь регистрируется, чтобы гарантированно удалить его в finally.
    #>
    param(
        [Parameter(Mandatory = $true)][string]$Content,
        [Parameter(Mandatory = $true)][string]$Extension
    )

    $file = Join-Path $env:TEMP ("docker-secret-{0}.{1}" -f [guid]::NewGuid().ToString(), $Extension)
    [System.IO.File]::WriteAllText($file, $Content, $script:Utf8NoBom)
    $script:TempFiles.Add($file)

    return $file
}

function Remove-TempFiles {
    foreach ($file in $script:TempFiles) {
        Remove-Item -LiteralPath $file -Force -ErrorAction SilentlyContinue
    }

    $script:TempFiles.Clear()
}

function Read-PlainText {
    <#
        Читает значение в виде защищённой строки и возвращает обычный текст.
        BSTR освобождается в finally, чтобы пароль не оставался в памяти.
    #>
    param([Parameter(Mandatory = $true)][string]$Prompt)

    $secure = Read-Host $Prompt -AsSecureString
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)

    try {
        return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
    }
    finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
    }
}

function Test-SecretExists {
    param([Parameter(Mandatory = $true)][string]$Name)

    $existing = docker secret ls --format '{{.Name}}' 2>$null

    return $existing -contains $Name
}

function New-DockerSecret {
    <#
        Создаёт секрет с интерактивным вводом значения.

        Если секрет уже существует, Docker откажет с ошибкой. Чтобы
        повторный запуск скрипта не падал, такой секрет пропускается:
        старый пароль менять на ходу обычно не нужно, а при
        необходимости секрет удаляется вручную (docker secret rm).
    #>
    param(
        [Parameter(Mandatory = $true)][string]$Name,
        [Parameter(Mandatory = $true)][string]$Prompt
    )

    if (Test-SecretExists -Name $Name) {
        Write-Host "  секрет '$Name' уже существует - пропускаю" -ForegroundColor DarkGray
        return
    }

    $plain = Read-PlainText -Prompt $Prompt
    $file = New-TempFile -Content $plain -Extension 'txt'

    try {
        docker secret create $Name $file | Out-Null

        if ($LASTEXITCODE -ne 0) {
            throw "docker secret create '$Name' завершился с кодом $LASTEXITCODE"
        }

        Write-Host "  секрет '$Name' создан" -ForegroundColor Green
    }
    finally {
        Remove-TempFiles
    }
}

function New-RabbitMqSecrets {
    <#
        Создаёт пару секретов RabbitMQ из одного ввода пароля:
          - rabbitmq.default.conf - конфиг брокера (пользователь bot),
          - spring.rabbitmq.password - тот же пароль для приложения.
        Пароль должен совпадать, иначе бот не подключится к брокеру.
    #>
    if ((Test-SecretExists -Name 'rabbitmq.default.conf') -and
        (Test-SecretExists -Name 'spring.rabbitmq.password')) {
        Write-Host "  секреты RabbitMQ уже существуют - пропускаю" -ForegroundColor DarkGray
        return
    }

    $pass = Read-PlainText -Prompt 'RabbitMQ password (один пароль для конфига брокера и приложения)'

    # Конфиг брокера: пользователь bot и его пароль.
    $conf = "default_user = bot`ndefault_pass = $pass`nloopback_users.guest = false`n"
    $confFile = New-TempFile -Content $conf -Extension 'conf'

    # Тот же пароль для Spring: бот ходит в RabbitMQ под пользователем bot.
    $passFile = New-TempFile -Content $pass -Extension 'txt'

    try {
        docker secret create rabbitmq.default.conf $confFile | Out-Null

        if ($LASTEXITCODE -ne 0) {
            throw "docker secret create 'rabbitmq.default.conf' завершился с кодом $LASTEXITCODE"
        }

        Write-Host "  секрет 'rabbitmq.default.conf' создан" -ForegroundColor Green

        docker secret create spring.rabbitmq.password $passFile | Out-Null

        if ($LASTEXITCODE -ne 0) {
            throw "docker secret create 'spring.rabbitmq.password' завершился с кодом $LASTEXITCODE"
        }

        Write-Host "  секрет 'spring.rabbitmq.password' создан" -ForegroundColor Green
    }
    finally {
        Remove-TempFiles
    }
}

# --- Проверки окружения -----------------------------------------------------

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw "Docker не найден в PATH. Установите Docker Desktop и повторите запуск."
}

$swarmState = docker info --format '{{.Swarm.LocalNodeState}}' 2>$null

if ($swarmState -ne 'active') {
    throw "Docker Swarm не активен (состояние: $swarmState). Выполните: docker swarm init"
}

# --- Создание секретов ------------------------------------------------------

Write-Host ''
Write-Host 'Секреты MAX-бота' -ForegroundColor Cyan
Write-Host 'Значения вводятся скрытно и не отображаются на экране.' -ForegroundColor DarkGray
Write-Host ''

try {
    New-DockerSecret -Name 'max.token'                  -Prompt 'MAX token'
    New-DockerSecret -Name 'max.bot.webhook.secret'     -Prompt 'Webhook secret'
    New-DockerSecret -Name 'postgres.password'          -Prompt 'Postgres password'
    New-DockerSecret -Name 'ONE_C_AUTHORIZATION'        -Prompt '1C authorization'
    New-DockerSecret -Name 'spring.datasource.password' -Prompt 'Spring datasource password'
    New-DockerSecret -Name 'MAX_WEBHOOK_ENABLED' -Prompt 'MAX_WEBHOOK_ENABLED'
    New-DockerSecret -Name 'MAX_WEBHOOK_SUBSCRIBE' -Prompt 'MAX_WEBHOOK_SUBSCRIBE'


    New-RabbitMqSecrets
}
finally {
    Remove-TempFiles
}

Write-Host ''
Write-Host 'Готово. Текущий список секретов:' -ForegroundColor Cyan
docker secret ls

