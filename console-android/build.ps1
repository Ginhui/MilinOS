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
if (Test-Path "$PSScriptRoot/assets") { $aaptArgs += @('-A', "$PSScriptRoot/assets") }
Invoke-BuildTool "$toolsDir/aapt.exe" $aaptArgs
Push-Location "$out/dex"
try { Invoke-BuildTool "$toolsDir/aapt.exe" @('add',"$out/unsigned.apk",'classes.dex') }
finally { Pop-Location }
Invoke-BuildTool "$toolsDir/zipalign.exe" @('-f','4',"$out/unsigned.apk","$out/aligned.apk")
Write-Output "$out/aligned.apk"
