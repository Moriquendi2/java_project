# Team 7: Hao Yang, Zexuan Li, Haolin Chen.
# Build reviewable A/C integration artifacts; the final group report belongs to the team.
# 中文：生成可复核的 A/C 联调材料，小组最终报告由全组完成。
param([string]$Destination = (Join-Path $PSScriptRoot 'dist'))
$ErrorActionPreference = 'Stop'
& (Join-Path $PSScriptRoot 'build.ps1')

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
& jar --create --file (Join-Path $destinationRoot 'project.jar') --manifest $manifest -C (Join-Path $PSScriptRoot 'out') mia
if ($LASTEXITCODE -ne 0) { throw 'Executable JAR creation failed.' }

# Preserve package paths; exclude runtime checkpoints and local database credentials.
# 中文：保留 package 路径，排除运行检查点及个人数据库凭据。
Compress-Archive -LiteralPath @((Join-Path $PSScriptRoot 'src'), (Join-Path $PSScriptRoot 'tests')) -DestinationPath (Join-Path $destinationRoot 'sources.zip') -Force
$filesStage = Join-Path $stage 'files'
New-Item -ItemType Directory -Path $filesStage -Force | Out-Null
$filesRoot = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot 'files')).Path
Get-ChildItem -LiteralPath $filesRoot -File -Recurse | ForEach-Object {
    $relative = $_.FullName.Substring($filesRoot.Length).TrimStart([char[]]'\/')
    if ($relative -notmatch '^runtime[\\/]' -and $relative -ne 'database.properties') {
        $target = Join-Path $filesStage $relative
        New-Item -ItemType Directory -Path (Split-Path -Parent $target) -Force | Out-Null
        Copy-Item -LiteralPath $_.FullName -Destination $target
    }
}
$driverStage = Join-Path $filesStage 'lib'
New-Item -ItemType Directory -Path $driverStage -Force | Out-Null
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'lib\mysql-connector-j-9.7.0.jar') -Destination $driverStage
Compress-Archive -LiteralPath $filesStage -DestinationPath (Join-Path $destinationRoot 'files.zip') -Force
foreach ($name in @('db.sql', 'readme')) {
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot $name) -Destination (Join-Path $destinationRoot $name) -Force
}
Write-Host "Packaged A/C integration artifacts in $destinationRoot"
