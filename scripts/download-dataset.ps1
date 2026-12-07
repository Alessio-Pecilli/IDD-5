# Scarica il dataset "tables" del progetto Mentor (Git LFS, ~1 GB compresso, ~15 GB estratto).
# Uso: .\scripts\download-dataset.ps1 [cartella-destinazione]
param(
    [string]$Dest = 'data'
)
$ErrorActionPreference = 'Stop'

$Oid = '50f467d250a303df9e331828ffc10ddd97807277a5b6db99b5f6c20eaf5f0fd0'
$Size = 1037351407

New-Item -ItemType Directory -Force -Path $Dest | Out-Null
$Target = Join-Path $Dest 'tables.tar.gz'

if ((Test-Path $Target) -and ((Get-FileHash $Target -Algorithm SHA256).Hash.ToLower() -eq $Oid)) {
    Write-Output "Dataset già presente: $Target"
    exit 0
}

$Body = "{`"operation`":`"download`",`"transfers`":[`"basic`"],`"objects`":[{`"oid`":`"$Oid`",`"size`":$Size}]}"
$Resp = Invoke-RestMethod -Method Post `
    -Uri 'https://gitlab.com/Rm3UofA/Mentor/Datasets.git/info/lfs/objects/batch' `
    -Headers @{ Accept = 'application/vnd.git-lfs+json' } `
    -ContentType 'application/vnd.git-lfs+json' `
    -Body $Body
$Href = $Resp.objects[0].actions.download.href

Write-Output "Download di $Href ..."
& curl.exe -fL --progress-bar $Href -o $Target
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$Hash = (Get-FileHash $Target -Algorithm SHA256).Hash.ToLower()
if ($Hash -ne $Oid) {
    throw "SHA-256 non corrispondente: atteso $Oid, ottenuto $Hash"
}
Write-Output "OK: $Target (il programma lo legge direttamente, non serve estrarlo)"
