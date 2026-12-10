# Team 7: Hao Yang, Zexuan Li, Haolin Chen.
# Build the course delivery artifacts; copy the final report when supplied by the team.
# 中文：生成课程交付材料；小组提供最终报告后将其一同打包。
param([string]$Destination = (Join-Path $PSScriptRoot 'dist'))
$ErrorActionPreference = 'Stop'
& (Join-Path $PSScriptRoot 'build.ps1')
if ($LASTEXITCODE -ne 0) { throw 'Build failed; packaging stopped.' }

# Prepare a fresh packaging workspace and the requested output directory.
# 中文：建立独立的临时打包目录和所需输出目录。
New-Item -ItemType Directory -Path $Destination -Force | Out-Null
$destinationRoot = (Resolve-Path -LiteralPath $Destination).Path
$stage = Join-Path $PSScriptRoot ('out\package-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $stage -Force | Out-Null
$manifest = Join-Path $stage 'MANIFEST.MF'
@'
Manifest-Version: 1.0
Main-Class: mia.parking.app.ParkingApplication
Class-Path: files/lib/mysql-connector-j-9.7.0.jar
Implementation-Vendor: Team 7 - Hao Yang, Zexuan Li, Haolin Chen

'@ | Set-Content -LiteralPath $manifest -Encoding ascii
& jar --create --file (Join-Path $destinationRoot 'project.jar') --manifest $manifest -C (Join-Path $PSScriptRoot 'out\classes') mia
if ($LASTEXITCODE -ne 0) { throw 'Executable JAR creation failed.' }

# Preserve package paths; exclude runtime checkpoints and local database credentials.
# 中文：保留 package 路径，排除运行检查点及个人数据库凭据。
$sourcesStage = Join-Path $stage 'sources'
foreach ($folder in @('src', 'tests')) {
    $sourceRoot = Join-Path $PSScriptRoot $folder
    Get-ChildItem -LiteralPath $sourceRoot -File -Recurse -Filter '*.java' | ForEach-Object {
        $relative = $_.FullName.Substring($sourceRoot.Length).TrimStart([char[]]'\/')
        $target = Join-Path (Join-Path $sourcesStage $folder) $relative
        New-Item -ItemType Directory -Path (Split-Path -Parent $target) -Force | Out-Null
        Copy-Item -LiteralPath $_.FullName -Destination $target
    }
}
Compress-Archive -LiteralPath @((Join-Path $sourcesStage 'src'), (Join-Path $sourcesStage 'tests')) -DestinationPath (Join-Path $destinationRoot 'sources.zip') -Force
$filesStage = Join-Path $stage 'files'
New-Item -ItemType Directory -Path $filesStage -Force | Out-Null
$filesRoot = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot 'files')).Path
Get-ChildItem -LiteralPath $filesRoot -File -Recurse | ForEach-Object {
    $relative = $_.FullName.Substring($filesRoot.Length).TrimStart([char[]]'\/')
    if ($relative -notmatch '^runtime(?:-[^\\/]+)?[\\/]' -and
            $relative -notmatch '\.snapshot(?:\.tmp)?$' -and
            $relative -notmatch '^database(?:-[^\\/]+)?\.properties$') {
        $target = Join-Path $filesStage $relative
        New-Item -ItemType Directory -Path (Split-Path -Parent $target) -Force | Out-Null
        Copy-Item -LiteralPath $_.FullName -Destination $target
    }
}
Compress-Archive -LiteralPath $filesStage -DestinationPath (Join-Path $destinationRoot 'files.zip') -Force
foreach ($name in @('db.sql', 'readme')) {
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot $name) -Destination (Join-Path $destinationRoot $name) -Force
}
# Never silently present an old or placeholder report as a complete submission.
# 中文：缺少真实报告时明确提示，不保留可能误交的旧报告或生成占位 PDF。
$report = Join-Path $PSScriptRoot 'docs\reports\project-report.pdf'
$reportTarget = Join-Path $destinationRoot 'project-report.pdf'
if (Test-Path -LiteralPath $report -PathType Leaf) {
    Copy-Item -LiteralPath $report -Destination $reportTarget -Force
} else {
    if (Test-Path -LiteralPath $reportTarget -PathType Leaf) { Remove-Item -LiteralPath $reportTarget -Force }
    Write-Warning 'Final report missing: add docs/reports/project-report.pdf. The sixth course delivery item is not ready.'
}
Write-Host "Packaged available course artifacts in $destinationRoot"
