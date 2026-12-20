param(
    [Parameter(Mandatory=$true)][string]$ToolsDir,
    [string]$JavaBin = (Join-Path $env:JAVA_HOME 'bin'),
    [switch]$WithVendor
)

$ErrorActionPreference = 'Stop'
$RepoRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$Java = Join-Path $JavaBin 'java.exe'
$Keytool = Join-Path $JavaBin 'keytool.exe'
$Ecj = Join-Path $ToolsDir 'ecj.jar'
$R8 = Join-Path $ToolsDir 'r8.jar'
$Apksig = Join-Path $ToolsDir 'apksig.jar'
$AndroidJar = Join-Path $ToolsDir 'android-23.jar'
$Aapt2 = Join-Path $ToolsDir 'aapt2\aapt2.exe'

$BuildDir = Join-Path $RepoRoot ('build/' + [guid]::NewGuid().ToString('N'))
$DistDir = Join-Path $RepoRoot 'dist'
$GenDir = Join-Path $BuildDir 'gen'
$ObjDir = Join-Path $BuildDir 'classes'
$DexDir = Join-Path $BuildDir 'dex'
$ResFlat = Join-Path $BuildDir 'res.zip'
$UnsignedApk = Join-Path $BuildDir 'unsigned.apk'
$SignedApk = Join-Path $DistDir 'MoleculeStudio-RFID-debug.apk'
if ($WithVendor) { $SignedApk = Join-Path $DistDir 'MoleculeStudio-RFID-vendor-debug.apk' }
$Keystore = Join-Path $BuildDir 'debug.p12'

New-Item -ItemType Directory -Force -Path $GenDir, $ObjDir, $DexDir, $DistDir | Out-Null

Write-Host "[1/6] Compiling resources with aapt2..."
& $Aapt2 compile --dir "$RepoRoot\app\src\main\res" -o $ResFlat
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host "[2/6] Linking resources and manifest with aapt2..."
& $Aapt2 link -o $UnsignedApk `
    -I $AndroidJar `
    --manifest "$RepoRoot\app\src\main\AndroidManifest.xml" `
    --java $GenDir `
    --min-sdk-version 21 `
    --target-sdk-version 23 `
    -R $ResFlat `
    --auto-add-overlay
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/6] Compiling Java 8 sources with ECJ against Android 6.0 (API 23)..."
$JavaFiles = @(Get-ChildItem "$RepoRoot\app\src\main\java" -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
$JavaFiles += @(Get-ChildItem $GenDir -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
$ArgFile = Join-Path $BuildDir 'sources.txt'
[System.IO.File]::WriteAllLines($ArgFile, [string[]]($JavaFiles | ForEach-Object { '"' + $_ + '"' }))

& $Java -jar $Ecj -source 1.8 -target 1.8 -encoding UTF-8 -nowarn -classpath $AndroidJar -d $ObjDir "@$ArgFile"
if ($LASTEXITCODE -ne 0) { throw "ECJ Java compilation failed" }

Write-Host "[4/6] Converting bytecode to classes.dex with D8 (min-api 21)..."
$ClassFiles = @(Get-ChildItem $ObjDir -Recurse -Filter '*.class' | ForEach-Object { $_.FullName })
$D8Args = @('--min-api', '21', '--lib', $AndroidJar, '--output', $DexDir) + $ClassFiles
& $Java -cp $R8 com.android.tools.r8.D8 @D8Args
if ($LASTEXITCODE -ne 0) { throw "D8 dexing failed" }

Write-Host "[5/6] Packaging app and requested drivers..."
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open($UnsignedApk, [System.IO.Compression.ZipArchiveMode]::Update)
try {
    function Add-ZipEntry($Archive, $FilePath, $EntryName, $Compression) {
        $existing = $Archive.GetEntry($EntryName)
        if ($existing) { $existing.Delete() }
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($Archive, $FilePath, $EntryName, $Compression) | Out-Null
    }
    Add-ZipEntry $zip (Join-Path $DexDir 'classes.dex') 'classes.dex' ([System.IO.Compression.CompressionLevel]::Optimal)
    if ($WithVendor) {
        Add-ZipEntry $zip (Join-Path $RepoRoot 'vendor\classes2.dex') 'classes2.dex' ([System.IO.Compression.CompressionLevel]::Optimal)
        Add-ZipEntry $zip (Join-Path $RepoRoot 'vendor\jniLibs\armeabi\libUHFRdAPI.so') 'lib/armeabi/libUHFRdAPI.so' ([System.IO.Compression.CompressionLevel]::Optimal)
        Add-ZipEntry $zip (Join-Path $RepoRoot 'vendor\jniLibs\mips\libModuleAPI_Android.so') 'lib/mips/libModuleAPI_Android.so' ([System.IO.Compression.CompressionLevel]::Optimal)
    }
} finally {
    $zip.Dispose()
}

Write-Host "[6/6] Signing APK (v1 JAR + v2 for Android 6.0 compatibility)..."
$env:MS_DEBUG_SIGN_PASS = [guid]::NewGuid().ToString('N')
try {
    & $Keytool -genkeypair -keystore $Keystore -storetype PKCS12 -storepass:env MS_DEBUG_SIGN_PASS -keypass:env MS_DEBUG_SIGN_PASS -alias debug -keyalg RSA -keysize 2048 -validity 3650 -dname 'CN=Android Debug'
    if ($LASTEXITCODE -ne 0) { throw 'debug key generation failed' }
$ToolClasses = Join-Path $BuildDir 'tool_classes'
New-Item -ItemType Directory -Force -Path $ToolClasses | Out-Null
& $Java -jar $Ecj -source 1.8 -target 1.8 -encoding UTF-8 -nowarn -classpath $Apksig -d $ToolClasses "$RepoRoot\tools\ApkSignerTool.java"
if ($LASTEXITCODE -ne 0) { throw "ApkSignerTool compile failed" }

& $Java -cp "$ToolClasses;$Apksig" ApkSignerTool $UnsignedApk $SignedApk $Keystore debug
if ($LASTEXITCODE -ne 0) { throw "APK signing failed" }
} finally {
    Remove-Item Env:MS_DEBUG_SIGN_PASS -ErrorAction SilentlyContinue
}
Write-Host "Built $SignedApk"
