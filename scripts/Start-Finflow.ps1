$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
Set-Location -LiteralPath $root
Add-Type -AssemblyName System.Security

function Test-FinflowPort([int]$Port) {
    $client = [Net.Sockets.TcpClient]::new()
    try { return $client.ConnectAsync('127.0.0.1', $Port).Wait(1000) -and $client.Connected }
    catch { return $false }
    finally { $client.Dispose() }
}

function Wait-FinflowUrl([string]$Url, $Process) {
    for ($i=0; $i -lt 90; $i++) {
        if ($Process.HasExited) { throw "Startup failed. Check the logs in work." }
        try {
            $response = Invoke-WebRequest -UseBasicParsing -Uri $Url -TimeoutSec 3
            if ($response.StatusCode -eq 200) { return }
        } catch { Start-Sleep -Seconds 1 }
    }
    throw "Timed out waiting for $Url. Check the logs in work."
}

# Use separate loopback ports so the sandbox server cannot receive these requests.
$site = 'http://127.0.0.1:5189'
$api = 'http://127.0.0.1:8097'
if ((Test-FinflowPort 5189) -or (Test-FinflowPort 8097)) {
    throw "Ports 5189 or 8097 already in use. If FINFLOW is running, open $site/dashboard."
}
$mailUser = ''
$mailPassword = ''
if (Test-Path -LiteralPath '.env') {
    foreach ($line in Get-Content -LiteralPath '.env') {
        $parts = $line -split '=', 2
        if ($parts.Length -ne 2) { continue }
        if ($parts[0].Trim() -eq 'FINFLOW_SMTP_USERNAME') { $mailUser = $parts[1].Trim() }
        $settingName = $parts[0].Trim()
        if ($settingName -in @('FINFLOW_INVESTMENT_STALE_HOURS','FINFLOW_INVESTMENT_RETENTION_DAYS','FINFLOW_INVESTMENT_CONCENTRATION_THRESHOLD')) {
            Set-Item -Path "Env:$settingName" -Value $parts[1].Trim()
        }
        if ($parts[0].Trim() -eq 'FINFLOW_SMTP_PASSWORD') { $mailPassword = $parts[1].Trim() -replace '\s', '' }
    }
}
if (!$mailUser -or !$mailPassword) {
    try {
        $gmail = Import-Clixml -LiteralPath 'work/finflow-gmail.xml'
        $mailUser = $gmail.UserName
        $mailPassword = $gmail.GetNetworkCredential().Password -replace '\s', ''
    } catch {
        Write-Warning 'Gmail needs setup. FINFLOW can start; save the Gmail app password in .env to enable OTP.'
        $mailUser = ''
        $mailPassword = ''
    }
}
$local = Get-Content work/finflow-local-runtime.json -Raw | ConvertFrom-Json
$java = (Get-Command java.exe).Source
$node = (Get-Command node.exe).Source
if (!(Test-FinflowPort 33326)) {
    $mysql = Start-Process -FilePath "$env:ProgramFiles\MySQL\MySQL Server 8.0\bin\mysqld.exe" -ArgumentList @(
        '--no-defaults', "--datadir=`"$root\work\mysql-phase1`"", '--port=33326', '--bind-address=127.0.0.1', '--mysqlx=OFF'
    ) -WindowStyle Hidden -PassThru
    for ($i=0; $i -lt 45 -and !(Test-FinflowPort 33326); $i++) {
        if ($mysql.HasExited) { throw 'Local MySQL startup failed.' }
        Start-Sleep -Seconds 1
    }
    if (!(Test-FinflowPort 33326)) { throw 'MySQL did not become ready.' }
}
try { & "$root\start-local-ai.ps1" } catch { Write-Warning 'Local AI fallback unavailable.' }

$env:FINFLOW_API_ORIGIN = $api
# The desktop Vite process uses its own FINFLOW_API_ORIGIN.
$web = Start-Process -FilePath $node -WorkingDirectory "$root\frontend" -ArgumentList 'node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5189 --strictPort --bypass-lock' -WindowStyle Hidden -PassThru -RedirectStandardError "$root\work\desktop-vite.err"
try {
    $env:FINFLOW_DB_USERNAME = 'finflow_workspace'
    $env:FINFLOW_DB_URL = 'jdbc:mysql://127.0.0.1:33326/finflow?allowPublicKeyRetrieval=true&useSSL=false'
    $env:FINFLOW_DB_PASSWORD = $local.Password
    $env:FINFLOW_AUTH_SECRET = $local.AuthSecret
    $env:FINFLOW_SECURE_COOKIE = 'false'
    $env:FINFLOW_FREE_DAILY_ENABLED = 'true'
    $env:SPRING_PROFILES_ACTIVE = 'dev,email'
    $env:FINFLOW_SMTP_HOST = 'smtp.gmail.com'
    $env:FINFLOW_SMTP_USERNAME = $mailUser
    $env:FINFLOW_SMTP_PASSWORD = $mailPassword
    $env:FINFLOW_RESET_EMAIL_FROM = $mailUser
    $env:SPRING_MAIL_TEST_CONNECTION = if ($mailUser -and $mailPassword) { 'true' } else { 'false' }
    $env:SERVER_PORT = '8097'
    $env:SERVER_ADDRESS = '127.0.0.1'
    $env:SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE = '4'
    $env:SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE = '0'
    # Email delivery is checked when requested, so an SMTP outage cannot stop startup.
    $env:SPRING_MAIL_TEST_CONNECTION = 'false'
    Write-Host 'Starting FINFLOW with Gmail delivery configured...'
    $apiJar = if (Test-Path -LiteralPath "$root\work\history-api.jar") { 'work/history-api.jar' } elseif (Test-Path -LiteralPath "$root\work\bills-ui-api.jar") { 'work/bills-ui-api.jar' } elseif (Test-Path -LiteralPath "$root\work\investments-api.jar") { 'work/investments-api.jar' } elseif (Test-Path -LiteralPath "$root\work\payments-api.jar") { 'work/payments-api.jar' } elseif (Test-Path -LiteralPath "$root\work\merchant-api.jar") { 'work/merchant-api.jar' } else { 'work/finflow-assistant.jar' }
    $backend = Start-Process -FilePath $java -ArgumentList "-jar $apiJar" -WorkingDirectory $root -WindowStyle Hidden -PassThru -RedirectStandardOutput "$root\work\desktop-api.log" -RedirectStandardError "$root\work\desktop-api.err"
} catch {
    if (!$web.HasExited) { $web.Kill() }
    throw
} finally {
    Remove-Item Env:FINFLOW_SMTP_PASSWORD,Env:FINFLOW_DB_PASSWORD,Env:FINFLOW_AUTH_SECRET -ErrorAction SilentlyContinue
}
try {
    Wait-FinflowUrl "$api/actuator/health" $backend
    Wait-FinflowUrl "$site/dashboard" $web
    Write-Host "FINFLOW is running. Open $site/dashboard"
    Write-Host 'Keep this window open. Press Enter to stop the desktop web and API servers.'
    try { Start-Process "$site/dashboard" } catch { Write-Warning "Open $site/dashboard manually in your browser." }
    $null = Read-Host
} finally {
    foreach ($server in @($web,$backend)) {
        if (!$server.HasExited) { $server.Kill() }
    }
}
