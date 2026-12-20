$ErrorActionPreference = 'Stop'
$runtime = Join-Path $PSScriptRoot 'work'

function Test-FinflowService([string]$Url) {
    try {
        $null = Invoke-RestMethod $Url -TimeoutSec 3
        return $true
    } catch {
        return $false
    }
}

function Start-FinflowService([string]$Binary, [string]$Arguments, [hashtable]$Variables) {
    $path = (Resolve-Path (Join-Path $runtime $Binary)).Path
    $options = [System.Diagnostics.ProcessStartInfo]::new($path, $Arguments)
    $options.WorkingDirectory = Split-Path $path
    $options.UseShellExecute = $false
    $options.CreateNoWindow = $true
    foreach ($key in $Variables.Keys) {
        $options.EnvironmentVariables[$key] = $Variables[$key]
    }
    $null = [System.Diagnostics.Process]::Start($options)
}

if (!(Test-FinflowService 'http://127.0.0.1:6333/collections')) {
    Start-FinflowService 'qdrant/qdrant.exe' '' @{
        QDRANT__SERVICE__HOST = '127.0.0.1'
        QDRANT__TELEMETRY_DISABLED = 'true'
    }
}
if (!(Test-FinflowService 'http://127.0.0.1:11434/api/tags')) {
    Start-FinflowService 'ollama/ollama.exe' 'serve' @{
        USERPROFILE = $runtime
        OLLAMA_HOST = '127.0.0.1:11434'
        OLLAMA_NO_CLOUD = '1'
        OLLAMA_MODELS = Join-Path $runtime 'models'
        CUDA_VISIBLE_DEVICES = '-1'
        OLLAMA_CONTEXT_LENGTH = '2048'
    }
}
for ($attempt = 0; $attempt -lt 25; $attempt++) {
    if ((Test-FinflowService 'http://127.0.0.1:11434/api/tags') -and (Test-FinflowService 'http://127.0.0.1:6333/collections')) {
        Write-Output 'Ollama and Qdrant are running.'
        return
    }
    Start-Sleep -Seconds 1
}
throw 'Local AI startup failed. Check the portable installations in work/.'
