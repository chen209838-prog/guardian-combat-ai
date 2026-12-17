$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if (-not (Get-Command java -ErrorAction SilentlyContinue)) { throw 'Java 21 JDK is required.' }
$version = '9.2.1'
$cache = Join-Path $env:LOCALAPPDATA 'GuardianCombatAI-build'
$gradle = Join-Path $cache "gradle-$version\bin\gradle.bat"
if (-not (Test-Path $gradle)) {
    New-Item -ItemType Directory -Force -Path $cache | Out-Null
    $url = "https://services.gradle.org/distributions/gradle-$version-bin.zip"
    $zip = Join-Path $cache "gradle-$version-bin.zip"
    Invoke-WebRequest -Uri $url -OutFile $zip
    $expected = (Invoke-RestMethod -Uri "$url.sha256").Trim().Split(' ')[0].ToLowerInvariant()
    $actual = (Get-FileHash -Algorithm SHA256 $zip).Hash.ToLowerInvariant()
    if ($actual -ne $expected) { Remove-Item $zip; throw 'Gradle SHA256 mismatch.' }
    Expand-Archive -Path $zip -DestinationPath $cache -Force
    Remove-Item $zip
}
& $gradle --no-daemon build
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Write-Host 'Build complete: build\libs\'
