# PowerShell wrapper script to build and launch kb-server. It builds the jar (skipping tests for a
# faster start) and runs it; extra arguments are forwarded to the application.
#
# The Spring profile chooses the MCP transport. Without SPRING_PROFILES_ACTIVE the server speaks
# MCP over stdio (what an MCP client starts as a subprocess). With SPRING_PROFILES_ACTIVE=local or
# dev it serves MCP over HTTP at /mcp instead.

$ErrorActionPreference = "Stop"

$ProjectDir = $PSScriptRoot
Set-Location $ProjectDir

# Build the project. Its output goes to stderr: over stdio, stdout belongs to the MCP protocol.
& "$ProjectDir\gradlew.bat" -q bootJar -x test | ForEach-Object { [Console]::Error.WriteLine($_) }

if ($LASTEXITCODE -ne 0) {
    Write-Error "Build failed"
    exit 1
}

# Find the Spring Boot executable jar (exclude the "-plain" classifier jar)
$JarFile = Get-ChildItem -Path "$ProjectDir\build\libs" -Filter "*-SNAPSHOT.jar" |
    Where-Object { $_.Name -notlike "*-plain*" } |
    Select-Object -First 1 -ExpandProperty FullName

if (-not $JarFile -or -not (Test-Path $JarFile)) {
    Write-Error "Failed to locate built jar in build/libs"
    exit 1
}

# Build arguments
$JavaArgs = @()
if ($env:JAVA_OPTS) {
    $JavaArgs += $env:JAVA_OPTS -split ' '
}
$JavaArgs += "-jar", $JarFile

if ($env:SPRING_PROFILES_ACTIVE) {
    $JavaArgs += "--spring.profiles.active=$($env:SPRING_PROFILES_ACTIVE)"
}

$JavaArgs += "--spring.main.banner-mode=off"
$JavaArgs += $args

# Execute
& java $JavaArgs
