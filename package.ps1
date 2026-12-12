# Team 7: Hao Yang, Zexuan Li, Haolin Chen.
# Build the user-approved files/ delivery. 中文：按 AGENTS.md 生成精简交付包。
param(
    [string]$Destination = (Join-Path $PSScriptRoot 'dist'),
    [string]$ReportPath = (Join-Path ([Environment]::GetFolderPath('Desktop')) 'project-report.docx'),
    [string]$BundlePath = (Join-Path ([Environment]::GetFolderPath('Desktop')) 'files.zip')
)
$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath $ReportPath -PathType Leaf)) {
    throw "Team report not found: $ReportPath. Supply -ReportPath; no placeholder report will be generated."
}
& (Join-Path $PSScriptRoot 'build.ps1')
if ($LASTEXITCODE -ne 0) { throw 'Build failed; packaging stopped.' }

$stage = Join-Path $PSScriptRoot ('out\package-' + [Guid]::NewGuid().ToString('N'))
$delivery = Join-Path $stage 'files'
New-Item -ItemType Directory -Path (Join-Path $delivery 'config\lib') -Force | Out-Null
$manifest = Join-Path $stage 'MANIFEST.MF'
@'
Manifest-Version: 1.0
Main-Class: mia.parking.app.ParkingApplication
Class-Path: config/lib/mysql-connector-j-9.7.0.jar
Implementation-Vendor: Team 7 - Hao Yang, Zexuan Li, Haolin Chen

'@ | Set-Content -LiteralPath $manifest -Encoding ascii
& jar --create --file (Join-Path $delivery 'project.jar') --manifest $manifest -C (Join-Path $PSScriptRoot 'out\classes') mia
if ($LASTEXITCODE -ne 0) { throw 'Executable JAR creation failed.' }

# Java sources only; retain src/ and package paths. 中文：只交付 src/ 下的 Java 源码。
$sourcesStage = Join-Path $stage 'sources'
$sourceRoot = Join-Path $PSScriptRoot 'src'
Get-ChildItem -LiteralPath $sourceRoot -File -Recurse -Filter '*.java' | ForEach-Object {
    $relative = $_.FullName.Substring($sourceRoot.Length).TrimStart([char[]]'\/')
    $target = Join-Path (Join-Path $sourcesStage 'src') $relative
    New-Item -ItemType Directory -Path (Split-Path -Parent $target) -Force | Out-Null
    Copy-Item -LiteralPath $_.FullName -Destination $target
}
Compress-Archive -LiteralPath (Join-Path $sourcesStage 'src') -DestinationPath (Join-Path $delivery 'sources.zip')

# Strict allowlist: no live credentials, examples, migrations or checkpoints.
# 中文：仅打包运行所需配置和驱动；个人凭据与运行状态不进入交付。
foreach ($name in @('mia.xml', 'regional.xml')) {
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot "config\$name") -Destination (Join-Path $delivery 'config')
}
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'config\database.properties.example') -Destination (Join-Path $delivery 'config\database.properties')
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'config\lib\mysql-connector-j-9.7.0.jar') -Destination (Join-Path $delivery 'config\lib')
foreach ($name in @('db.sql', 'README.txt', 'README_zh.txt', 'Project Introduction.md', 'Project Introduction_zh.md')) {
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot $name) -Destination $delivery
}
Copy-Item -LiteralPath $ReportPath -Destination (Join-Path $delivery 'project-report.docx')
if ((Get-FileHash -LiteralPath $ReportPath).Hash -ne
        (Get-FileHash -LiteralPath (Join-Path $delivery 'project-report.docx')).Hash) {
    throw 'Report copy verification failed.'
}

New-Item -ItemType Directory -Path $Destination -Force | Out-Null
$destinationRoot = (Resolve-Path -LiteralPath $Destination).Path
$deliveryTarget = [IO.Path]::GetFullPath((Join-Path $destinationRoot 'files'))
if ((Split-Path -Parent $deliveryTarget) -ne $destinationRoot) { throw 'Delivery path escaped destination.' }
if (Test-Path -LiteralPath $deliveryTarget) {
    # Preserve a previous generated delivery rather than merging stale artifacts.
    Move-Item -LiteralPath $deliveryTarget -Destination (Join-Path $stage 'previous-delivery')
}
Copy-Item -LiteralPath $delivery -Destination $deliveryTarget -Recurse
$bundleFullPath = [IO.Path]::GetFullPath($BundlePath)
New-Item -ItemType Directory -Path (Split-Path -Parent $bundleFullPath) -Force | Out-Null
Compress-Archive -LiteralPath $delivery -DestinationPath $bundleFullPath -Force
Write-Host "Delivery directory: $deliveryTarget"
Write-Host "Submission ZIP: $bundleFullPath"
Write-Warning 'DOCX copied unchanged. Complete/export project-report.pdf and add its Youku URL before final course submission.'
