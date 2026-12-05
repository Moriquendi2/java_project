# Team 7: Hao Yang, Zexuan Li, Haolin Chen.
# Run dependency-free C-module integration checks and offscreen Swing renders.
# 中文：编译并运行无第三方依赖的 C 模块集成检查和 Swing 离屏渲染。
$ErrorActionPreference = 'Stop'
& (Join-Path $PSScriptRoot 'build.ps1')
$testSources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'tests') -Recurse -Filter '*.java' | ForEach-Object FullName)
$testOutput = Join-Path $PSScriptRoot 'out\checks'
New-Item -ItemType Directory -Path $testOutput -Force | Out-Null
& javac --release 21 -encoding UTF-8 -cp (Join-Path $PSScriptRoot 'out') -d $testOutput $testSources
if ($LASTEXITCODE -ne 0) { throw 'Check compilation failed.' }
# 中文：图片输出始终位于项目 out/checks，避免依赖调用者的工作目录。
Push-Location -LiteralPath $PSScriptRoot
try {
    & java '-Djava.awt.headless=true' -cp ((Join-Path $PSScriptRoot 'out') + ';' + $testOutput) mia.parking.ScenarioChecks
    if ($LASTEXITCODE -ne 0) { throw 'C-module checks failed.' }
} finally { Pop-Location }
