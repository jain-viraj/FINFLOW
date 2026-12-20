$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$credentialPath = Join-Path $root 'work\finflow-gmail.xml'
$configPath = Join-Path $root '.env'
try {
    $gmail = Import-Clixml -LiteralPath $credentialPath
    $appPassword = $gmail.GetNetworkCredential().Password -replace '\s', ''
    if (!$gmail.UserName -or !$appPassword) { throw 'Credentials unavailable' }
    $settings = if (Test-Path -LiteralPath $configPath) { [IO.File]::ReadAllText($configPath) } else { '' }
    # Retain every unrelated entry, including the existing Gemini key.
    $lines = @($settings -split '\r?\n' | Where-Object {
        $_ -notmatch '^\s*FINFLOW_SMTP_(USERNAME|PASSWORD)\s*='
    })
    $lines += "FINFLOW_SMTP_USERNAME=$($gmail.UserName)"
    $lines += "FINFLOW_SMTP_PASSWORD=$appPassword"
    [IO.File]::WriteAllText($configPath, ($lines -join [Environment]::NewLine) + [Environment]::NewLine)
    Write-Host 'Gmail settings restored. FINFLOW reads them on the next OTP request.'
} catch {
    Write-Host 'The old Gmail credential cannot be opened from this Windows account.'
    Write-Host 'Open .env in VS Code and enter a Google app password once in FINFLOW_SMTP_PASSWORD.'
    exit 1
} finally {
    Remove-Variable appPassword,settings,gmail,lines -ErrorAction SilentlyContinue
}
