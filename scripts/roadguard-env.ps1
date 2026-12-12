# ROADGUARD GPS — Configurador portable de entorno Windows (JDK 17 + Android SDK)
# Uso recomendado en PowerShell (dot-sourcing para conservar variables en la sesión):
#   . .\scripts\roadguard-env.ps1

$ErrorActionPreference = "Stop"

function Resolve-Jdk17Home {
    if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
        return $env:JAVA_HOME
    }

    $candidates = @()
    $localToolsRoot = Join-Path $env:LOCALAPPDATA "RoadGuardTools\jdk17"
    if (Test-Path $localToolsRoot) {
        if (Test-Path (Join-Path $localToolsRoot "bin\java.exe")) {
            $candidates += $localToolsRoot
        }
        $candidates += Get-ChildItem -Path $localToolsRoot -Directory -Filter "jdk-17*" -ErrorAction SilentlyContinue |
            Sort-Object Name -Descending |
            ForEach-Object { $_.FullName }
        $candidates += Get-ChildItem -Path $localToolsRoot -Directory -ErrorAction SilentlyContinue |
            Where-Object { Test-Path (Join-Path $_.FullName "bin\java.exe") } |
            ForEach-Object { $_.FullName }
    }

    foreach ($progRoot in @("$env:ProgramFiles\Eclipse Adoptium", "$env:ProgramFiles\Java", "$env:ProgramFiles\Microsoft")) {
        if ($progRoot -and (Test-Path $progRoot)) {
            $candidates += Get-ChildItem -Path $progRoot -Directory -Filter "jdk-17*" -ErrorAction SilentlyContinue |
                Sort-Object Name -Descending |
                ForEach-Object { $_.FullName }
        }
    }

    foreach ($dir in ($candidates | Select-Object -Unique)) {
        if ($dir -and (Test-Path (Join-Path $dir "bin\java.exe"))) {
            return $dir
        }
    }

    $javaCmd = Get-Command java -ErrorAction SilentlyContinue
    if ($javaCmd) {
        $binDir = Split-Path -Parent $javaCmd.Source
        return Split-Path -Parent $binDir
    }

    return $null
}

function Resolve-AndroidSdkRoot {
    foreach ($existing in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT)) {
        if ($existing -and (Test-Path $existing)) {
            return $existing
        }
    }

    $defaultSdk = Join-Path $env:LOCALAPPDATA "Android\Sdk"
    if (Test-Path $defaultSdk) {
        return $defaultSdk
    }

    return $null
}

function Add-PathEntryIfMissing {
    param([string]$Entry)
    if (-not $Entry -or -not (Test-Path $Entry)) { return }
    $parts = $env:Path -split ";" | Where-Object { $_ }
    if ($parts -notcontains $Entry) {
        $env:Path = "$Entry;$env:Path"
    }
}

$resolvedJava = Resolve-Jdk17Home
if ($resolvedJava) {
    $env:JAVA_HOME = $resolvedJava
    Add-PathEntryIfMissing (Join-Path $resolvedJava "bin")
} else {
    Write-Warning "No se encontró JDK 17 automáticamente. Define JAVA_HOME o instala en $env:LOCALAPPDATA\RoadGuardTools\jdk17."
}

$resolvedSdk = Resolve-AndroidSdkRoot
if ($resolvedSdk) {
    $env:ANDROID_HOME = $resolvedSdk
    $env:ANDROID_SDK_ROOT = $resolvedSdk
    Add-PathEntryIfMissing (Join-Path $resolvedSdk "cmdline-tools\latest\bin")
    Add-PathEntryIfMissing (Join-Path $resolvedSdk "platform-tools")
} else {
    Write-Warning "No se encontró Android SDK automáticamente. Define ANDROID_HOME o instala en $env:LOCALAPPDATA\Android\Sdk."
}

$androidCliDir = Join-Path $env:LOCALAPPDATA "AndroidCLI"
Add-PathEntryIfMissing $androidCliDir
