# Pipeline completa: download -> statistiche -> indice -> statistiche indice -> valutazione.
$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
Push-Location $Root
try {
    $Data = 'data\tables.tar.gz'
    $Index = 'index'
    $Out = 'results'

    & "$PSScriptRoot\download-dataset.ps1" data
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    & mvn -q package
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    & "$PSScriptRoot\jts.bat" stats       --data $Data --out $Out
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    & "$PSScriptRoot\jts.bat" index       --data $Data --index $Index --threads 4 --merge --out $Out
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    & "$PSScriptRoot\jts.bat" index-stats --index $Index --out $Out --top 50
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    & "$PSScriptRoot\jts.bat" eval        --index $Index --out $Out --queries 2000 --k 10 --min-size 5 `
                                          --warmup 100 --data $Data --subset 20000
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    Write-Output "Risultati in $Out\"
} finally {
    Pop-Location
}
