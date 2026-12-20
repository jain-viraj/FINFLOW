$ErrorActionPreference = 'Stop'
$folder = Join-Path $HOME '.finflow'
$file = Join-Path $folder 'gemini.dpapi'
Add-Type -AssemblyName System.Security
$secret = Read-Host 'Paste your Gemini API key and press Enter' -AsSecureString
try {
    $key = [System.Net.NetworkCredential]::new('', $secret).Password.Trim()
    if ($key.Length -lt 20 -or $key.Length -gt 500 -or $key -match '\s') {
        throw 'Unexpected key format. Copy only the key from Google AI Studio.'
    }
    [System.IO.Directory]::CreateDirectory($folder) | Out-Null
    $encrypted = [System.Security.Cryptography.ProtectedData]::Protect(
        [Text.Encoding]::UTF8.GetBytes($key), $null, [System.Security.Cryptography.DataProtectionScope]::CurrentUser)
    [System.IO.File]::WriteAllBytes($file, $encrypted)
    Write-Host 'Saved. Refresh FINFLOW AI and select Use Gemini for this question.'
} finally {
    $secret.Dispose()
    Remove-Variable key -ErrorAction SilentlyContinue
}
