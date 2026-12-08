# Avvia la demo web interattiva (API REST Java/Lucene + frontend React statico).
# Uso:
#   .\scripts\web.ps1                       # usa 'index' se esiste, altrimenti costruisce 'toy-index'
#   .\scripts\web.ps1 -Index index -Port 8080
#   .\scripts\web.ps1 -Index toy-index -Port 8080 -Normalizer standard
param(
    [string]$Index = '',
    [int]$Port = 8080,
    [string]$HostAddr = '127.0.0.1',
    [string]$Normalizer = 'standard'
)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$Dist = Join-Path $Root 'frontend\dist'
$FrontendDir = Join-Path $Root 'frontend'

if ([string]::IsNullOrWhiteSpace($Index)) {
    if (Test-Path (Join-Path $Root 'index')) {
        $Index = Join-Path $Root 'index'
    } else {
        $Index = Join-Path $Root 'toy-index'
    }
}

if (-not (Test-Path $Index)) {
    Write-Output "Indice '$Index' non trovato: costruisco l'indice di esempio da src\test\resources\toy ..."
    & "$PSScriptRoot\jts.ps1" index --data (Join-Path $Root 'src\test\resources\toy') --index $Index --normalizer $Normalizer
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}

if (-not (Test-Path (Join-Path $Dist 'index.html'))) {
    Write-Output "Build frontend React in corso..."
    Push-Location $FrontendDir
    try {
        if (-not (Test-Path 'node_modules')) {
            & npm install
            if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        }
        & npm run build
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    } finally {
        Pop-Location
    }
}

Write-Output "Avvio demo web su http://${HostAddr}:${Port} (indice: $Index)..."
& "$PSScriptRoot\jts.ps1" serve --index $Index --port $Port --host $HostAddr --normalizer $Normalizer --static $Dist
exit $LASTEXITCODE
