param(
    [string]$Version = "v0.1.0",
    [string]$SdkDir = "",
    [string]$NdkDir = "",
    [switch]$SkipNative
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path -Parent $PSScriptRoot
$OutDir = Join-Path $PSScriptRoot "build\dist"
$StageDir = Join-Path $PSScriptRoot "build\stage"

if (-not $SdkDir) {
    foreach ($cand in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk")) {
        if ($cand -and (Test-Path $cand)) { $SdkDir = $cand; break }
    }
}
if (-not $SdkDir) { throw "Android SDK not found. Pass -SdkDir or set ANDROID_HOME." }

Write-Host "[1/4] Building :zygisk-module:agent fat jar..."
Push-Location $RepoRoot
try {
    & .\gradlew.bat :zygisk-module:agent:test :zygisk-module:agent:agentFatJar
    if ($LASTEXITCODE -ne 0) { throw "Gradle agent build failed" }
} finally {
    Pop-Location
}

$FatJar = Get-ChildItem (Join-Path $PSScriptRoot "agent\build\libs\tanukisms-agent*-all.jar") | Select-Object -First 1
if (-not $FatJar) { throw "Agent fat jar not found!" }

Write-Host "[2/4] Converting agent fat jar -> agent.dex via d8..."
$BuildTools = Get-ChildItem (Join-Path $SdkDir "build-tools") | Sort-Object Name -Descending | Select-Object -First 1
$D8 = Join-Path $BuildTools.FullName "d8.bat"
$PlatformJar = Get-ChildItem (Join-Path $SdkDir "platforms\android-*\android.jar") | Sort-Object FullName -Descending | Select-Object -First 1

New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
if (Test-Path $StageDir) { Remove-Item -Recurse -Force $StageDir }
New-Item -ItemType Directory -Force -Path $StageDir, (Join-Path $StageDir "zygisk") | Out-Null

& $D8 --min-api 30 --release --lib $PlatformJar.FullName --output $StageDir $FatJar.FullName
if ($LASTEXITCODE -ne 0) { throw "d8 conversion failed" }
Move-Item (Join-Path $StageDir "classes.dex") (Join-Path $StageDir "agent.dex") -Force
Write-Host "  -> agent.dex size: $((Get-Item (Join-Path $StageDir 'agent.dex')).Length) bytes"

if (-not $SkipNative) {
    if (-not $NdkDir -and (Test-Path (Join-Path $SdkDir "ndk"))) {
        $NdkDir = (Get-ChildItem (Join-Path $SdkDir "ndk") | Sort-Object Name -Descending | Select-Object -First 1).FullName
    }
    if ($NdkDir -and (Test-Path $NdkDir)) {
        Write-Host "[3/4] Building native libtanukisms_zygisk.so (arm64-v8a) with NDK $NdkDir..."
        $CmakeBin = Get-ChildItem (Join-Path $SdkDir "cmake\*\bin\cmake.exe") -ErrorAction SilentlyContinue | Sort-Object FullName -Descending | Select-Object -First 1
        $NinjaBin = Get-ChildItem (Join-Path $SdkDir "cmake\*\bin\ninja.exe") -ErrorAction SilentlyContinue | Sort-Object FullName -Descending | Select-Object -First 1
        $CmakeExe = if ($CmakeBin) { $CmakeBin.FullName } else { "cmake" }
        $NativeBuild = Join-Path $PSScriptRoot "native\build\arm64-v8a"
        $CmakeArgs = @(
            "-S", (Join-Path $PSScriptRoot "native"),
            "-B", $NativeBuild,
            "-DCMAKE_TOOLCHAIN_FILE=$NdkDir\build\cmake\android.toolchain.cmake",
            "-DANDROID_ABI=arm64-v8a",
            "-DANDROID_PLATFORM=android-30",
            "-DCMAKE_BUILD_TYPE=Release",
            "-DCMAKE_POLICY_VERSION_MINIMUM=3.5"
        )
        if ($NinjaBin) {
            $CmakeArgs += @("-G", "Ninja", "-DCMAKE_MAKE_PROGRAM=$($NinjaBin.FullName)")
        }
        & $CmakeExe @CmakeArgs
        if ($LASTEXITCODE -ne 0) { throw "CMake configure failed" }
        & $CmakeExe --build $NativeBuild --parallel
        if ($LASTEXITCODE -ne 0) { throw "CMake build failed" }
        Copy-Item (Join-Path $NativeBuild "libtanukisms_zygisk.so") (Join-Path $StageDir "zygisk\arm64-v8a.so") -Force
    } else {
        Write-Warning "[3/4] Android NDK not installed under $SdkDir\ndk; skipping .so build (agent.dex-only staging)."
    }
} else {
    Write-Host "[3/4] Skipping native build (-SkipNative)."
}

Write-Host "[4/4] Packaging Magisk/KernelSU module zip..."
Copy-Item (Join-Path $PSScriptRoot "template\*") $StageDir -Recurse -Force
Get-ChildItem -Path $StageDir -Filter ".gitkeep" -Recurse | Remove-Item -Force -ErrorAction SilentlyContinue
Copy-Item (Join-Path $RepoRoot "Docs_and_Specs\default_rules_preset.json") (Join-Path $StageDir "default_rules_preset.json") -Force

# Ensure LF line endings for shell scripts, module.prop, and sepolicy.rule on Android
Get-ChildItem -Path $StageDir -Include *.sh,module.prop,sepolicy.rule -File | ForEach-Object {
    $text = [System.IO.File]::ReadAllText($_.FullName) -replace "`r`n", "`n"
    [System.IO.File]::WriteAllText($_.FullName, $text, [System.Text.UTF8Encoding]::new($false))
}

$ZipPath = Join-Path $OutDir "TanukiSMS-Zygisk-$Version.zip"
if (Test-Path $ZipPath) { Remove-Item -Force $ZipPath }

# Use POSIX forward slashes in zip entries (Compress-Archive writes '\' on Windows PowerShell 5.1)
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open($ZipPath, [System.IO.Compression.ZipArchiveMode]::Create)
try {
    $stageRootLen = $StageDir.TrimEnd('\', '/').Length + 1
    Get-ChildItem -Path $StageDir -File -Recurse | ForEach-Object {
        $entryName = $_.FullName.Substring($stageRootLen).Replace('\', '/')
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
            $zip, $_.FullName, $entryName, [System.IO.Compression.CompressionLevel]::Optimal
        ) | Out-Null
    }
} finally {
    $zip.Dispose()
}
Write-Host "DONE: $ZipPath"
