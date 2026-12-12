# Team 7: Hao Yang, Zexuan Li, Haolin Chen.
# Explicit, non-resetting MySQL acceptance. 中文：显式指定独立测试库，不建库、不清库。
param([Parameter(Mandatory = $true)][string]$ConfigPath)
$ErrorActionPreference = 'Stop'
$config = (Resolve-Path -LiteralPath $ConfigPath).Path
$sourceFiles = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src') -Recurse -Filter '*.java' | ForEach-Object FullName)
$testSources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'tests') -Recurse -Filter '*.java' | ForEach-Object FullName)
$output = Join-Path $PSScriptRoot 'out\checks'
New-Item -ItemType Directory -Path $output -Force | Out-Null
& javac --release 21 -encoding UTF-8 -d $output ($sourceFiles + $testSources)
if ($LASTEXITCODE -ne 0) { throw 'JDBC check compilation failed.' }
$classPath = $output + ';' + (Join-Path $PSScriptRoot 'config\lib\mysql-connector-j-9.7.0.jar')
Push-Location -LiteralPath $PSScriptRoot
try {
    & java '-Djava.awt.headless=true' -cp $classPath mia.parking.MonthlyRecoveryChecks $config
    if ($LASTEXITCODE -ne 0) { throw 'MySQL employee monthly and device crash checks failed.' }
    & java '-Djava.awt.headless=true' -cp $classPath mia.parking.infrastructure.persistence.JdbcBusinessChecks $config
    if ($LASTEXITCODE -ne 0) { throw 'MySQL business checks failed.' }
    & java '-Djava.awt.headless=true' -cp $classPath mia.parking.ui.BusinessIntegrationChecks $config
    if ($LASTEXITCODE -ne 0) { throw 'MySQL main business navigation checks failed.' }
} finally { Pop-Location }
