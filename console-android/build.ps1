param([string]$Sdk = $env:ANDROID_HOME, [string]$Jdk = $env:JAVA_HOME)
$ErrorActionPreference = 'Stop'
if (!$Sdk -or !$Jdk) { throw 'Set ANDROID_HOME and JAVA_HOME or pass -Sdk and -Jdk.' }
$Sdk = (Resolve-Path -LiteralPath $Sdk).Path
$Jdk = (Resolve-Path -LiteralPath $Jdk).Path
$env:JAVA_HOME = $Jdk
$toolsDir = Join-Path $Sdk 'build-tools/35.0.0'
$jar = Join-Path $Sdk 'platforms/android-36/android.jar'
$out = Join-Path ([IO.Path]::GetTempPath()) ('milin-console-' + [Guid]::NewGuid().ToString('N'))
function Invoke-BuildTool([string]$Program,[string[]]$Arguments) {
    & $Program @Arguments
    if ($LASTEXITCODE) { throw "$Program failed: $LASTEXITCODE" }
}
# Keep old inner classes out of D8.
$null = New-Item -ItemType Directory -Force "$out/classes","$out/dex"
$sources = @(Get-ChildItem -LiteralPath $PSScriptRoot -Filter '*.java' | ForEach-Object FullName)
Invoke-BuildTool "$Jdk/bin/javac.exe" (@('-proc:none','-Xlint:all','-Werror','-encoding','UTF-8','--release','8','-classpath',$jar,'-d',"$out/classes") + $sources)
$classFiles = @(Get-ChildItem "$out/classes" -Filter '*.class' -Recurse | ForEach-Object FullName)
Invoke-BuildTool "$toolsDir/d8.bat" (@('--lib',$jar,'--min-api','26','--output',"$out/dex") + $classFiles)
$aaptArgs = @('package','-f','-M',"$PSScriptRoot/AndroidManifest.xml",'-S',"$PSScriptRoot/res",'-I',$jar,'-F',"$out/unsigned.apk")
# Android sh treats a trailing CR as an option character in "set -u".
Copy-Item -LiteralPath "$PSScriptRoot/assets" -Destination "$out/assets" -Recurse
$utf8 = [Text.UTF8Encoding]::new($false, $true)
$scripts = @{}
foreach ($name in 'milinos-install.sh','session-update.sh') {
    $scriptPath = "$out/assets/$name"
    $installer = [IO.File]::ReadAllText($scriptPath, $utf8).Replace("`r`n", "`n")
    if (!$installer.StartsWith('#!/system/bin/sh') -or $installer.Contains("`r")) { throw "Invalid $name" }
    [IO.File]::WriteAllText($scriptPath, $installer, $utf8)
    $scripts["assets/$name"] = $installer
}
$aaptArgs += @('-A', "$out/assets")
Invoke-BuildTool "$toolsDir/aapt.exe" $aaptArgs
Push-Location "$out/dex"
try { Invoke-BuildTool "$toolsDir/aapt.exe" @('add',"$out/unsigned.apk",'classes.dex') }
finally { Pop-Location }
Invoke-BuildTool "$toolsDir/zipalign.exe" @('-f','4',"$out/unsigned.apk","$out/aligned.apk")
Add-Type -AssemblyName System.IO.Compression.FileSystem
$apk = [IO.Compression.ZipFile]::OpenRead("$out/aligned.apk")
try {
    foreach ($key in $scripts.Keys) {
        $entry = $apk.GetEntry($key)
        if (!$entry) { throw "Missing $key" }
        $reader = [IO.StreamReader]::new($entry.Open(), $utf8, $false)
        try {
            if (!$reader.ReadToEnd().Equals($scripts[$key])) { throw "Packaged $key differs from LF source" }
        } finally { $reader.Dispose() }
    }
} finally { $apk.Dispose() }
Write-Output "$out/aligned.apk"
