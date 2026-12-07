# Wrapper PowerShell della CLI con le opzioni JVM consigliate per Lucene.
# Uso: .\scripts\jts.ps1 <comando> [opzioni]   (vedi: .\scripts\jts.ps1 help)
$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$Jar = Join-Path $Root 'target\jts.jar'

if (-not (Test-Path $Jar)) {
    Push-Location $Root
    try {
        & mvn -q -DskipTests package
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    } finally {
        Pop-Location
    }
}

$JvmOpts = if ($env:JTS_JAVA_OPTS) { $env:JTS_JAVA_OPTS -split '\s+' } else { @('-Xmx6g') }
$JavaArgs = @()
$JavaArgs += $JvmOpts
$JavaArgs += '--enable-native-access=ALL-UNNAMED'
$JavaArgs += '--add-modules'
$JavaArgs += 'jdk.incubator.vector'
$JavaArgs += '-Djava.util.logging.config.file=NUL'
$JavaArgs += '-jar'
$JavaArgs += $Jar
$JavaArgs += $args

& java @JavaArgs
exit $LASTEXITCODE
