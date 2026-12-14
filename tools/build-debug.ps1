param(
    [string]$Destination = (Join-Path ([Environment]::GetFolderPath("Desktop")) "Re-Dollars APK\Debug"),
    [switch]$ExportOnly
)
$ErrorActionPreference = "Stop"
Push-Location (Join-Path $PSScriptRoot "..")
try {
    if (!$ExportOnly) {
        & .\gradlew.bat testDebugUnitTest assembleDebug lintDebug
        if ($LASTEXITCODE) { throw "Build failed" }
    }
    $dir = "app\build\outputs\apk\debug"
    $meta = Get-Content "$dir\output-metadata.json" -Raw -Encoding UTF8 | ConvertFrom-Json
    $item = $meta.elements[0]
    if ($meta.applicationId -ne "mk.ry.redollars.debug" -or $item.versionName -notmatch '^[0-9.]+-测试版-debug[0-9]+$') {
        throw "Unexpected package or version"
    }
    $apk = Join-Path $dir $item.outputFile
    $sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { $env:ANDROID_SDK_ROOT }
    $signer = Get-ChildItem "$sdk\build-tools\*\apksigner.bat" | Sort-Object FullName -Descending | Select-Object -First 1
    $cert = & $signer.FullName verify --print-certs $apk
    if ($LASTEXITCODE -or !($cert -match 'SHA-256 digest: e2fd427098290c83a222c71e617671b30d29fd86f8df528fe1deac1e8da31e4b$')) {
        throw "Unexpected debug signing certificate"
    }
    New-Item -ItemType Directory -Force -Path $Destination | Out-Null
    $target = Join-Path $Destination ("re-dollars-v" + $item.versionName + ".apk")
    $hash = (Get-FileHash $apk).Hash
    if (!(Test-Path -LiteralPath $target)) { Copy-Item -LiteralPath $apk -Destination $target }
    if ((Get-FileHash -LiteralPath $target).Hash -ne $hash) { throw "Different APK exists or copy failed. Increment debug number." }
    Write-Output "$target $hash"
} finally {
    Pop-Location
}
