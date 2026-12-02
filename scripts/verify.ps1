$ErrorActionPreference = 'Stop'
$repositoryRoot = Split-Path -Parent $PSScriptRoot
$androidRoot = Join-Path $repositoryRoot 'android'
$isWindowsHost = [Environment]::OSVersion.Platform -eq [PlatformID]::Win32NT

git -C $repositoryRoot diff --check HEAD
if ($LASTEXITCODE -ne 0) {
    exit $LASTEXITCODE
}

if ($isWindowsHost) {
    $toolchainRoot = Join-Path $androidRoot 'work/toolchain'
    $localJavaHome = Join-Path $toolchainRoot 'jdk-21'
    $localSdkHome = Join-Path $toolchainRoot 'android-sdk'
    $localGradleHome = Join-Path $toolchainRoot 'gradle-home'

    if (-not $env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $localJavaHome 'bin/java.exe') -PathType Leaf)) {
        $env:JAVA_HOME = $localJavaHome
    }
    if (-not $env:ANDROID_HOME -and -not $env:ANDROID_SDK_ROOT -and (Test-Path -LiteralPath $localSdkHome -PathType Container)) {
        $env:ANDROID_HOME = $localSdkHome
        if (-not $env:ANDROID_USER_HOME) {
            $env:ANDROID_USER_HOME = (New-Item -ItemType Directory -Path (Join-Path $toolchainRoot 'android-user') -Force).FullName
        }
    }
    if (-not $env:GRADLE_USER_HOME -and (Test-Path -LiteralPath $localGradleHome -PathType Container)) {
        $env:GRADLE_USER_HOME = $localGradleHome
    }
    if ($env:JAVA_TOOL_OPTIONS -notmatch '-Djdk\.net\.unixdomain\.tmpdir=') {
        $socketDirectory = (New-Item -ItemType Directory -Path (Join-Path $androidRoot 'work/jvm-sockets') -Force).FullName
        $env:JAVA_TOOL_OPTIONS = ('{0} "-Djdk.net.unixdomain.tmpdir={1}"' -f $env:JAVA_TOOL_OPTIONS, $socketDirectory).Trim()
    }
}

$wrapper = if ($isWindowsHost) { '.\gradlew.bat' } else { './gradlew' }
$gradleArguments = @(':app:testDebugUnitTest', ':app:lintDebug', ':app:assembleDebug', '--continue')
if ($isWindowsHost -and $androidRoot -cmatch '[^\x00-\x7F]') {
    $gradleArguments += '-Pandroid.overridePathCheck=true'
}
Push-Location -LiteralPath $androidRoot
try {
    & $wrapper @gradleArguments
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
