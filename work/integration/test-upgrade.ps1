# Runs the real upgrade preflight against disposable manifests only. No instance input.
$ErrorActionPreference = 'Stop'
$parent = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\')
$root = Join-Path $parent ('mozu-check-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $root | Out-Null
$script = Join-Path (Split-Path -Parent $PSScriptRoot) 'install-stage2.ps1'
$params = @{
    PackageRoot = (Join-Path $root 'candidate')
    PreviousPackageRoot = (Join-Path $root 'old')
    InstanceRoot = (Join-Path $root 'fixture')
    PreflightOnly = $true
}
function Write-Fixture([string]$base,[string]$rel,[string]$text) {
    $file = Join-Path $base $rel
    [IO.Directory]::CreateDirectory((Split-Path -Parent $file)) | Out-Null
    [IO.File]::WriteAllText($file,$text)
}
function Invoke-PreflightCase([string]$expected,[bool]$keep=$true) {
    $failure = $null
    try {
        $result = & $script @params -PreserveMatchingTranslations:$keep | ConvertFrom-Json
    } catch { $failure = $_.Exception.Message }
    if ($expected) {
        if (!$failure -or !$failure.Contains($expected)) { throw "Expected '$expected', found '$failure'" }
    } elseif ($failure -or $result.status -ne 'preflight_passed' -or $result.existingTranslations -ne 1 -or $result.changedFiles -ne 1) {
        throw "Expected one preserved translation and one planned write, found '$failure'"
    }
    if (Test-Path -LiteralPath (Join-Path $params.PackageRoot '安装记录.json')) { throw 'Preflight created an installation record' }
    Write-Output "OK $expected"
}
try {
    $lang = 'kubejs/assets/create/lang/zh_cn.json'
    $reg = 'kubejs/startup_scripts/expedition_items.js'
    $old = $params.PreviousPackageRoot
    $new = $params.PackageRoot
    $fixture = $params.InstanceRoot
    $payload = Join-Path $new '安装内容'
    Write-Fixture $old '文件清单.json' '{"version":"before","files":[]}'
    Write-Fixture $payload $lang '{}'
    $code = 'event.create("expedition_steelwoven_fiber")'
    Write-Fixture $payload $reg $code
    $rows = @(
        @{path=$lang;modules=@('localization_zh_cn');sha256=(Get-FileHash -LiteralPath (Join-Path $payload $lang)).Hash}
        @{path=$reg;modules=@('steelwoven_fiber');sha256=(Get-FileHash -LiteralPath (Join-Path $payload $reg)).Hash}
    )
    Write-Fixture $new '文件清单.json' (@{version='after';files=$rows} | ConvertTo-Json -Depth 5)
    Write-Fixture $fixture $lang '{}'
    Invoke-PreflightCase '重名' $false
    Invoke-PreflightCase ''
    Write-Fixture $fixture $lang '{"custom":true}'
    Invoke-PreflightCase '重名'
    Write-Fixture $fixture $lang '{}'
    $nested = 'kubejs/startup_scripts/subdir/overlay.js'
    Write-Fixture $fixture $nested "e.create( 'kubejs:expedition_steelwoven_fiber' )"
    Invoke-PreflightCase '重复注册'
    Write-Fixture $fixture $nested 'event.create("other_item")'
    Invoke-PreflightCase ''
    if (Test-Path -LiteralPath (Join-Path $fixture $reg)) { throw 'Preflight wrote a script' }
    Write-Fixture $fixture $reg $code
    Invoke-PreflightCase '重名'
    $rows[0].modules=@('another_module')
    Write-Fixture $new '文件清单.json' (@{version='after';files=$rows} | ConvertTo-Json -Depth 5)
    Invoke-PreflightCase 'zh_cn.json'
} finally {
    $resolved = (Resolve-Path -LiteralPath $root).Path
    if ($resolved -ne $root -or (Split-Path -Parent $resolved) -ne $parent -or (Split-Path -Leaf $resolved) -notmatch '^mozu-check-[a-f0-9]{32}$') {
        throw 'Unexpected fixture directory'
    }
    Remove-Item -LiteralPath $resolved -Recurse -Force
}
