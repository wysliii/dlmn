<#
.SYNOPSIS
  RuoYi-LoadSim 双形态一键安全出包脚本（形态 A: 全源码 | 形态 B: 业务源码 + 核心混淆 Jar）
.EXAMPLE
  .\tools\release-pack.ps1 -Mode jar -Customer NMG001 -DeliveryId DLV-NMG001-20261126
  .\tools\release-pack.ps1 -Mode source -Customer SGCC01 -DeliveryId DLV-SGCC01-20261126
#>
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet("source", "jar")]
    [string]$Mode,

    [Parameter(Mandatory = $true)]
    [string]$Customer,

    [Parameter(Mandatory = $true)]
    [string]$DeliveryId,

    [string]$OutDir = ""
)

$ErrorActionPreference = "Stop"

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
if ([string]::IsNullOrWhiteSpace($OutDir)) {
    $OutDir = Join-Path $RepoRoot "tools\release-out"
}
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

$Stamp = Get-Date -Format "yyyyMMdd_HHmmss"
$PkgName = "ruoyi-loadsim-${Customer}-${Mode}-${Stamp}"
$StageParent = Join-Path $env:TEMP "loadsim_stage_${Stamp}"
$StageRoot = Join-Path $StageParent $PkgName
New-Item -ItemType Directory -Force -Path $StageRoot | Out-Null

Write-Host ">>> [1/5] 正在导出干净源码至构建沙箱: $StageRoot" -ForegroundColor Cyan

# 使用 robocopy 复制并自动排除所有敏感/构建产物目录与文件
$ExcludedDirs = @(
    ".git", ".idea", "backups", "tools", "target", "node_modules", "dist", "dist-ssr",
    ".npm-cache", ".venv", ".pytest_cache", "__pycache__",
    (Join-Path $RepoRoot "deploy\license"),
    (Join-Path $RepoRoot "deploy\license-state"),
    (Join-Path $RepoRoot "deploy\mysql_data")
)
$ExcludedFiles = @(
    "DEPLOY_PROD.md", "*.lic", "*.pem", "*.key", "license.state", "license.state.tmp",
    "proguard_map*.txt", "proguard-mapping*.txt", "*.log", "*.sql.gz"
)

$RoboArgs = @($RepoRoot, $StageRoot, "/E", "/NFL", "/NDL", "/NJH", "/NJS", "/NC", "/NS", "/NP", "/XD") + $ExcludedDirs + @("/XF") + $ExcludedFiles
& robocopy @RoboArgs | Out-Null
if ($LASTEXITCODE -ge 8) {
    throw "robocopy 复制失败，退出码: $LASTEXITCODE"
}

# 清空沙箱 local-repo 中可能残留的 jar
$StageLocalRepo = Join-Path $StageRoot "ruoyi-backend\local-repo"
if (Test-Path $StageLocalRepo) {
    Get-ChildItem -Path $StageLocalRepo -Recurse -File | Where-Object { $_.Name -ne ".gitkeep" } | Remove-Item -Force
    Get-ChildItem -Path $StageLocalRepo -Recurse -Directory | Sort-Object { $_.FullName.Length } -Descending | Remove-Item -Force -ErrorAction SilentlyContinue
}

Write-Host ">>> [2/5] 注入客户唯一交付标识 deliveryId=$DeliveryId" -ForegroundColor Cyan
$ManifestPath = Join-Path $StageRoot "loadsim-core\src\main\java\com\ruoyi\core\api\DeliveryManifest.java"
$ManifestContent = [System.IO.File]::ReadAllText($ManifestPath, [System.Text.Encoding]::UTF8)
$UpdatedManifest = $ManifestContent -replace 'DELIVERY_ID\s*=\s*"[^"]*"', ('DELIVERY_ID = "' + $DeliveryId + '"')
[System.IO.File]::WriteAllText($ManifestPath, $UpdatedManifest, (New-Object System.Text.UTF8Encoding($false)))

if ($Mode -eq "source") {
    Write-Host ">>> [3/5] 形态 A（全源码）处理：剔除混淆 Profile 并切换根聚合构建配置" -ForegroundColor Cyan
    $CorePomPath = Join-Path $StageRoot "loadsim-core\pom.xml"
    $CorePomText = [System.IO.File]::ReadAllText($CorePomPath, [System.Text.Encoding]::UTF8)
    $CorePomClean = [System.Text.RegularExpressions.Regex]::Replace($CorePomText, '(?s)\s*<profiles>.*?</profiles>', '')
    [System.IO.File]::WriteAllText($CorePomPath, $CorePomClean, (New-Object System.Text.UTF8Encoding($false)))

    $SrcDocker = Join-Path $StageRoot "deploy\Dockerfile.backend.source"
    $DstDocker = Join-Path $StageRoot "deploy\Dockerfile.backend"
    Move-Item -Force $SrcDocker $DstDocker

    $ComposePath = Join-Path $StageRoot "deploy\docker-compose.yml"
    $ComposeText = [System.IO.File]::ReadAllText($ComposePath, [System.Text.Encoding]::UTF8)
    $ComposeText = $ComposeText -replace 'context:\s*\.\./ruoyi-backend\s*\r?\n\s*dockerfile:\s*\.\./deploy/Dockerfile\.backend', "context: ..`n      dockerfile: deploy/Dockerfile.backend"
    [System.IO.File]::WriteAllText($ComposePath, $ComposeText, (New-Object System.Text.UTF8Encoding($false)))

    Write-Host ">>> [4/5] 验证形态 A 全源码离线聚合编译..." -ForegroundColor Cyan
    Push-Location $StageRoot
    try {
        mvn clean package -DskipTests -pl ruoyi-backend -am
        if ($LASTEXITCODE -ne 0) { throw "形态 A 聚合编译失败" }
        mvn clean
    } finally {
        Pop-Location
    }
} else {
    Write-Host ">>> [3/5] 形态 B（源码 + 混淆 Jar）处理：混淆 loadsim-core 并部署至 local-repo" -ForegroundColor Cyan
    $CorePomPath = Join-Path $StageRoot "loadsim-core\pom.xml"
    $RepoUri = ([System.Uri]($StageLocalRepo)).AbsoluteUri
    mvn -f $CorePomPath clean deploy -Pobfuscate "-DaltDeploymentRepository=loadsim-local-repo::default::$RepoUri"
    if ($LASTEXITCODE -ne 0) { throw "loadsim-core 混淆部署失败" }

    $MapSrc = Join-Path $StageRoot "loadsim-core\target\proguard_map.txt"
    if (Test-Path $MapSrc) {
        $MapArchive = Join-Path $OutDir "${PkgName}_proguard_map.txt"
        Copy-Item -Force $MapSrc $MapArchive
        Write-Host "    已归档 ProGuard 映射文件（厂商私有留存）: $MapArchive" -ForegroundColor Yellow
    }

    # 彻底删除核心源码、根聚合 pom 与形态 A Dockerfile 模板
    Remove-Item -Recurse -Force (Join-Path $StageRoot "loadsim-core")
    Remove-Item -Force (Join-Path $StageRoot "pom.xml")
    Remove-Item -Force (Join-Path $StageRoot "deploy\Dockerfile.backend.source") -ErrorAction SilentlyContinue

    Write-Host ">>> [4/5] 验证形态 B 业务源码脱离 loadsim-core 编译..." -ForegroundColor Cyan
    $StageBackend = Join-Path $StageRoot "ruoyi-backend"
    Push-Location $StageBackend
    try {
        mvn clean package -DskipTests
        if ($LASTEXITCODE -ne 0) { throw "形态 B 编译失败" }
        mvn clean
    } finally {
        Pop-Location
    }
}

Write-Host ">>> [5/5] 正在压缩生成交付包..." -ForegroundColor Cyan
$ZipOut = Join-Path $OutDir "${PkgName}.zip"
if (Test-Path $ZipOut) { Remove-Item -Force $ZipOut }
Compress-Archive -Path $StageRoot -DestinationPath $ZipOut -CompressionLevel Optimal
Remove-Item -Recurse -Force $StageParent

Write-Host "=========================================================================" -ForegroundColor Green
Write-Host "  出包完成 [$Mode]: $ZipOut" -ForegroundColor Green
Write-Host "=========================================================================" -ForegroundColor Green
