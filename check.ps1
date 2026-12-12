# Team 7: Hao Yang, Zexuan Li, Haolin Chen.
# Run resource paths, core, tariff, recovery, simulation and offscreen Swing checks.
# 中文：运行资源路径、核心、计费、恢复、场景与 Swing 离屏检查。
$ErrorActionPreference = 'Stop'
$sourceFiles = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src') -Recurse -Filter '*.java' | ForEach-Object FullName)
$testSources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'tests') -Recurse -Filter '*.java' | ForEach-Object FullName)
$testOutput = Join-Path $PSScriptRoot 'out\checks'
New-Item -ItemType Directory -Path $testOutput -Force | Out-Null
& javac --release 21 -encoding UTF-8 -d $testOutput ($sourceFiles + $testSources)
if ($LASTEXITCODE -ne 0) { throw 'Check compilation failed.' }
# 中文：图片输出始终位于项目 out/checks，避免依赖调用者的工作目录。
Push-Location -LiteralPath $PSScriptRoot
try {
    & java '-Djava.awt.headless=true' -cp $testOutput mia.parking.infrastructure.config.ApplicationPathsChecks
    if ($LASTEXITCODE -ne 0) { throw 'Application path checks failed.' }
    $classPath = $testOutput + ';' + (Join-Path $PSScriptRoot 'config\lib\mysql-connector-j-9.7.0.jar')
    & java '-Djava.awt.headless=true' -cp $classPath mia.parking.app.StartupChecks --probe
    if ($LASTEXITCODE -ne 0) { throw 'Startup classpath checks failed.' }
    & java '-Djava.awt.headless=true' -cp $testOutput mia.parking.TariffChecks
    if ($LASTEXITCODE -ne 0) { throw 'B-module tariff checks failed.' }
    & java '-Djava.awt.headless=true' -cp $testOutput mia.parking.MembershipBillingChecks
    if ($LASTEXITCODE -ne 0) { throw 'Membership and billing integration checks failed.' }
    & java '-Djava.awt.headless=true' -cp $testOutput mia.parking.MonthlyRecoveryChecks
    if ($LASTEXITCODE -ne 0) { throw 'Employee monthly and independent device checks failed.' }
    & java '-Djava.awt.headless=true' -cp $testOutput mia.parking.ui.MonthlyViewChecks
    if ($LASTEXITCODE -ne 0) { throw 'Employee monthly page checks failed.' }
    & java '-Djava.awt.headless=true' -cp $testOutput mia.parking.ui.BusinessViewChecks
    if ($LASTEXITCODE -ne 0) { throw 'Business page checks failed.' }
    & java '-Djava.awt.headless=true' -cp $testOutput mia.parking.ui.BusinessIntegrationChecks
    if ($LASTEXITCODE -ne 0) { throw 'Main business navigation checks failed.' }
    & java '-Djava.awt.headless=true' -cp $testOutput mia.parking.ui.BusinessIntegrationChecks --memory config/regional.xml
    if ($LASTEXITCODE -ne 0) { throw 'Regional main business navigation checks failed.' }
    & java '-Djava.awt.headless=true' -cp $testOutput mia.parking.CoreChecks
    if ($LASTEXITCODE -ne 0) { throw 'A-module checks failed.' }
    # Verify XML-driven overview geometry, transformed clicks and vehicle animation.
    # 中文：验证 XML 总览几何、缩放点击及沿路车辆动画。
    & java '-Djava.awt.headless=true' -cp $testOutput mia.parking.ui.OverviewChecks
    if ($LASTEXITCODE -ne 0) { throw 'Overview layout checks failed.' }
    & java '-Djava.awt.headless=true' -cp $testOutput mia.parking.ui.OverviewSummaryChecks
    if ($LASTEXITCODE -ne 0) { throw 'Overview summary checks failed.' }
    & java '-Djava.awt.headless=true' -cp $testOutput mia.parking.ui.CompactFormChecks
    if ($LASTEXITCODE -ne 0) { throw 'Compact form checks failed.' }
    & java '-Djava.awt.headless=true' -cp $testOutput mia.parking.ui.NavigationChecks
    if ($LASTEXITCODE -ne 0) { throw 'Wrapping navigation checks failed.' }
    & java '-Djava.awt.headless=true' -cp $testOutput mia.parking.ui.DashboardRefreshChecks
    if ($LASTEXITCODE -ne 0) { throw 'Dashboard incremental refresh checks failed.' }
    & java '-Djava.awt.headless=true' -cp $testOutput mia.parking.CrashRecoveryChecks
    if ($LASTEXITCODE -ne 0) { throw 'Cross-process JVM recovery checks failed.' }
    & java '-Djava.awt.headless=true' -cp $testOutput mia.parking.ScenarioChecks
    if ($LASTEXITCODE -ne 0) { throw 'C-module checks failed.' }
} finally { Pop-Location }
