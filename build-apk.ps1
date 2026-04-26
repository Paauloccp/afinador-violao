$ErrorActionPreference = "Stop"

$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
$Sdk = $env:ANDROID_HOME
if (-not $Sdk) {
    throw "ANDROID_HOME nao esta definido."
}

$BuildToolsDir = Get-ChildItem -Path (Join-Path $Sdk "build-tools") -Directory |
    Sort-Object -Property Name -Descending |
    Select-Object -First 1
if (-not $BuildToolsDir) {
    throw "Android build-tools nao encontrado."
}

$Aapt2 = Join-Path $BuildToolsDir.FullName "aapt2.exe"
$D8 = Join-Path $BuildToolsDir.FullName "d8.bat"
$Zipalign = Join-Path $BuildToolsDir.FullName "zipalign.exe"
$Apksigner = Join-Path $BuildToolsDir.FullName "apksigner.bat"
$AndroidJar = Join-Path $Sdk "platforms\android-36\android.jar"

$Build = Join-Path $Root "build"
$Generated = Join-Path $Build "generated"
$Classes = Join-Path $Build "classes"
$Dex = Join-Path $Build "dex"
$Keystore = Join-Path $Root "afinador-debug.keystore"
$OutApk = Join-Path $Root "AfinadorViolao.apk"

function Assert-LastCommand($Name) {
    if ($LASTEXITCODE -ne 0) {
        throw "$Name falhou com codigo $LASTEXITCODE."
    }
}

if (Test-Path $Build) {
    Remove-Item -LiteralPath $Build -Recurse -Force
}
New-Item -ItemType Directory -Force $Generated, $Classes, $Dex | Out-Null

& $Aapt2 compile --dir (Join-Path $Root "res") -o (Join-Path $Build "compiled.zip")
Assert-LastCommand "aapt2 compile"
& $Aapt2 link `
    -o (Join-Path $Build "unsigned.apk") `
    -I $AndroidJar `
    --manifest (Join-Path $Root "AndroidManifest.xml") `
    --java $Generated `
    --min-sdk-version 23 `
    --target-sdk-version 36 `
    --version-code 2 `
    --version-name "1.1" `
    --auto-add-overlay `
    -R (Join-Path $Build "compiled.zip")
Assert-LastCommand "aapt2 link"

$Sources = @()
$Sources += Get-ChildItem -Path (Join-Path $Root "src") -Recurse -Filter "*.java" | ForEach-Object { $_.FullName }
$Sources += Get-ChildItem -Path $Generated -Recurse -Filter "*.java" | ForEach-Object { $_.FullName }

& javac -encoding UTF-8 -source 1.8 -target 1.8 -classpath $AndroidJar -d $Classes @Sources
Assert-LastCommand "javac"

$ClassFiles = Get-ChildItem -Path $Classes -Recurse -Filter "*.class" | ForEach-Object { $_.FullName }
& $D8 --release --min-api 23 --lib $AndroidJar --output $Dex @ClassFiles
Assert-LastCommand "d8"

& jar --update --file (Join-Path $Build "unsigned.apk") -C $Dex "classes.dex"
Assert-LastCommand "jar"
& $Zipalign -f 4 (Join-Path $Build "unsigned.apk") (Join-Path $Build "aligned.apk")
Assert-LastCommand "zipalign"

if (-not (Test-Path $Keystore)) {
    & keytool -genkeypair `
        -keystore $Keystore `
        -storepass android `
        -alias androiddebugkey `
        -keypass android `
        -dname "CN=Android Debug,O=Android,C=US" `
        -keyalg RSA `
        -keysize 2048 `
        -validity 10000 | Out-Null
    Assert-LastCommand "keytool"
}

if (Test-Path $OutApk) {
    Remove-Item -LiteralPath $OutApk -Force
}
& $Apksigner sign `
    --ks $Keystore `
    --ks-pass pass:android `
    --key-pass pass:android `
    --out $OutApk `
    (Join-Path $Build "aligned.apk")
Assert-LastCommand "apksigner sign"

& $Apksigner verify --verbose $OutApk
Assert-LastCommand "apksigner verify"
Write-Host "APK criado em: $OutApk"
