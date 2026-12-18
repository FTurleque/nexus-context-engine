[CmdletBinding()]
param(
    [string]$Version = '',
    [string]$OutputRoot = '',
    [switch]$SkipVerify,
    [switch]$SkipTests
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if ($env:OS -ne 'Windows_NT') {
    throw 'The NEXUS Windows distribution must be built on Windows.'
}

# Authenticode material reaches this step only on signing runs. In CI it is captured, then
# removed from the process environment so that Maven, jpackage and the packaged CLI smoke
# never inherit it; only sign-windows-artifact.ps1 receives it, as parameters.
$signingPfxBase64 = [string]$env:NEXUS_WINDOWS_SIGNING_PFX_BASE64
$signingPfxPath = [string]$env:NEXUS_WINDOWS_SIGNING_PFX
$signingPfxPassword = [string]$env:NEXUS_WINDOWS_SIGNING_PFX_PASSWORD
if ($env:GITHUB_ACTIONS -eq 'true') {
    foreach ($name in @('NEXUS_WINDOWS_SIGNING_PFX_BASE64', 'NEXUS_WINDOWS_SIGNING_PFX', 'NEXUS_WINDOWS_SIGNING_PFX_PASSWORD')) {
        [Environment]::SetEnvironmentVariable($name, $null, 'Process')
    }
}

$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
Import-Module (Join-Path $PSScriptRoot '../lib/NexusScript.psm1') -Force
if ([string]::IsNullOrWhiteSpace($OutputRoot)) {
    $OutputRoot = Join-Path $repo 'target\dist'
}
$OutputRoot = [IO.Path]::GetFullPath($OutputRoot)

[xml]$pom = Get-Content -LiteralPath (Join-Path $repo 'pom.xml') -Raw
$projectVersion = [string]$pom.project.version
if ([string]::IsNullOrWhiteSpace($Version)) { $Version = $projectVersion }
if ($Version -ne $projectVersion) {
    throw "Requested version $Version does not match pom.xml version $projectVersion. Update the reactor version first."
}

$javaHome = $env:JAVA_HOME
if ([string]::IsNullOrWhiteSpace($javaHome)) {
    throw 'JAVA_HOME must point to a JDK 21 or newer installation.'
}
$java = Join-Path $javaHome 'bin\java.exe'
$jpackage = Join-Path $javaHome 'bin\jpackage.exe'
$jdeps = Join-Path $javaHome 'bin\jdeps.exe'
foreach ($tool in @($java, $jpackage, $jdeps)) {
    if (-not (Test-Path -LiteralPath $tool -PathType Leaf)) { throw "Required JDK tool not found: $tool" }
}

$previousPreference = $ErrorActionPreference
try {
    $ErrorActionPreference = 'Continue'
    $versionOutput = ((& $java -version 2>&1) | Out-String)
    $versionExit = $LASTEXITCODE
    $propertyOutput = @(& $java '-XshowSettings:properties' '-version' 2>&1 | ForEach-Object { $_.ToString() })
    $propertyExit = $LASTEXITCODE
}
finally { $ErrorActionPreference = $previousPreference }
if ($versionExit -ne 0 -or $versionOutput -notmatch 'version "(\d+)') {
    throw "Unable to determine JAVA_HOME runtime version: $versionOutput"
}
$javaMajor = [int]$Matches[1]
if ($javaMajor -lt 21) { throw "NEXUS Windows packaging requires JDK 21 or newer; found Java $javaMajor." }
if ($propertyExit -ne 0) {
    throw 'Unable to inspect the exact JAVA_HOME runtime version.'
}
$javaRuntimeVersion = $null
foreach ($line in $propertyOutput) {
    if ($line -match '^\s*java\.runtime\.version\s*=\s*(.+?)\s*$') {
        $javaRuntimeVersion = $Matches[1]
        break
    }
}
if ([string]::IsNullOrWhiteSpace($javaRuntimeVersion)) {
    throw 'JAVA_HOME did not expose java.runtime.version.'
}
$nativeAccessArgument = '--enable-native-access=ALL-UNNAMED'

Push-Location $repo
try {
    $mavenArgs = @('-B', 'clean')
    $mavenArgs += if ($SkipVerify) { 'package' } else { 'verify' }
    if ($SkipTests) {
        $mavenArgs += '-DskipTests'
    }
    Invoke-Maven -Arguments $mavenArgs -RepositoryRoot $repo
}
finally { Pop-Location }

$cliJar = Join-Path $repo "target\nexus-context-engine-$Version-cli.jar"
$mcpJar = Join-Path $repo "adapters\mcp-java\target\nexus-mcp-java-$Version-runner.jar"
$assistantJar = Join-Path $repo "adapters\assistant-clients\target\nexus-assistant-clients-$Version-runner.jar"
$restRoot = Join-Path $repo 'adapters\rest-quarkus\target\quarkus-app'
foreach ($artifact in @($cliJar, $mcpJar, $assistantJar, (Join-Path $restRoot 'quarkus-run.jar'))) {
    if (-not (Test-Path -LiteralPath $artifact -PathType Leaf)) { throw "Required NEXUS runtime artifact not found: $artifact" }
}
$dockerPayloadSources = @(
    (Join-Path $repo 'packaging\docker\docker-compose.yml.template'),
    (Join-Path $repo 'packaging\docker\Dockerfile.runtime'),
    (Join-Path $repo 'packaging\docker\Dockerfile.runtime.dockerignore'),
    (Join-Path $repo 'packaging\docker\nexus-container-entrypoint.sh'),
    (Join-Path $repo 'packaging\docker\nexus-container-healthcheck.sh')
)
foreach ($evidence in @(
    (Join-Path $repo 'LICENSE'),
    (Join-Path $repo 'target\licenses\THIRD_PARTY_NOTICES.txt'),
    (Join-Path $repo 'target\sbom\bom.json')
) + $dockerPayloadSources) {
    if (-not (Test-Path -LiteralPath $evidence -PathType Leaf)) { throw "Required distribution evidence not found: $evidence" }
}

function Get-JdepsModules([string]$Artifact) {
    $previous = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        $output = @(& $jdeps '--multi-release' '21' '--ignore-missing-deps' '--print-module-deps' $Artifact 2>&1 |
            ForEach-Object { $_.ToString().Trim() })
        $exit = $LASTEXITCODE
    }
    finally { $ErrorActionPreference = $previous }
    if ($exit -ne 0) { throw "jdeps failed for $Artifact`: $($output -join [Environment]::NewLine)" }
    $line = $output | Where-Object { $_ -match '^[A-Za-z0-9_.]+(?:,[A-Za-z0-9_.]+)*$' } | Select-Object -Last 1
    if ([string]::IsNullOrWhiteSpace($line)) { return @() }
    return @($line -split ',' | ForEach-Object { $_.Trim() } | Where-Object { $_ })
}

function New-PortableZip {
    param(
        [Parameter(Mandatory = $true)][string]$SourceDirectory,
        [Parameter(Mandatory = $true)][string]$DestinationPath,
        [Parameter(Mandatory = $true)][string]$RootEntryName
    )

    Add-Type -AssemblyName System.IO.Compression
    $source = [IO.Path]::GetFullPath($SourceDirectory).TrimEnd([char[]]@('\', '/'))
    $destination = [IO.Path]::GetFullPath($DestinationPath)
    $files = @(Get-ChildItem -LiteralPath $source -Recurse -File | Sort-Object FullName)
    if ($files.Count -eq 0) {
        throw "Cannot create an empty Windows distribution ZIP from $source"
    }

    $output = [IO.File]::Open($destination, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
    try {
        $archive = [IO.Compression.ZipArchive]::new($output, [IO.Compression.ZipArchiveMode]::Create, $false)
        try {
            foreach ($file in $files) {
                $relative = $file.FullName.Substring($source.Length).TrimStart([char[]]@('\', '/')).Replace('\', '/')
                if ([string]::IsNullOrWhiteSpace($relative) -or $relative.Contains('\')) {
                    throw "Invalid portable ZIP relative path: $relative"
                }
                $entryName = "$RootEntryName/$relative"
                $entry = $archive.CreateEntry($entryName, [IO.Compression.CompressionLevel]::Optimal)
                $input = [IO.File]::OpenRead($file.FullName)
                $entryStream = $entry.Open()
                try {
                    $input.CopyTo($entryStream)
                }
                finally {
                    $entryStream.Dispose()
                    $input.Dispose()
                }
            }
        }
        finally {
            $archive.Dispose()
        }
    }
    finally {
        $output.Dispose()
    }

    # Fail locally if a future change reintroduces Windows separators in ZIP
    # entry names. PKZIP uses '/' independently of the producer OS.
    $inputZip = [IO.File]::OpenRead($destination)
    try {
        $archive = [IO.Compression.ZipArchive]::new($inputZip, [IO.Compression.ZipArchiveMode]::Read, $false)
        try {
            $entries = @($archive.Entries)
            if ($entries.Count -eq 0) {
                throw "Portable ZIP contains no entries: $destination"
            }
            $expectedPrefix = "$RootEntryName/"
            foreach ($entry in $entries) {
                if ($entry.FullName.Contains('\') -or -not $entry.FullName.StartsWith($expectedPrefix, [StringComparison]::Ordinal)) {
                    throw "Non-portable ZIP entry detected: $($entry.FullName)"
                }
            }
        }
        finally {
            $archive.Dispose()
        }
    }
    finally {
        $inputZip.Dispose()
    }
}

# The REST adapter is a Quarkus fast-jar that jdeps does not resolve through quarkus-run.jar: its
# runtime modules are listed here and proven by the REST smoke below. jdk.zipfs serves the jar:
# file system Quarkus opens at boot, jdk.management serves the GC metrics.
$modules = @('java.se', 'jdk.crypto.ec', 'jdk.management', 'jdk.unsupported', 'jdk.zipfs')
foreach ($artifact in @($cliJar, $mcpJar, $assistantJar)) { $modules += Get-JdepsModules $artifact }
$modules = @($modules | Sort-Object -Unique)
$moduleList = $modules -join ','
Write-Host "NEXUS packaged runtime roots: $moduleList" -ForegroundColor Cyan

$stage = Join-Path $OutputRoot '.jpackage-input'
$appImages = Join-Path $OutputRoot '.jpackage-output'
$distributionName = "nexus-context-engine-$Version-windows-x64"
$distribution = Join-Path $OutputRoot $distributionName
$zip = Join-Path $OutputRoot "$distributionName.zip"
$checksum = "$zip.sha256"

# A locked file of the previous distribution must stop the build, never ship in the new ZIP.
Remove-NexusBuildOutput -LiteralPath $stage, $appImages, $distribution -Recurse
Remove-NexusBuildOutput -LiteralPath $zip, $checksum
New-Item -ItemType Directory -Force -Path $stage, $appImages, $distribution | Out-Null
Copy-Item -LiteralPath $cliJar -Destination (Join-Path $stage 'nexus-cli.jar')

$appVersion = ($Version -split '[-+]')[0]
$jlinkOptions = '--strip-debug --no-man-pages --no-header-files'
& $jpackage @(
    '--type', 'app-image',
    '--name', 'nexus',
    '--app-version', $appVersion,
    '--description', 'NEXUS Context Engine',
    '--input', $stage,
    '--main-jar', 'nexus-cli.jar',
    '--main-class', 'com.nexus.cli.NexusCli',
    '--add-modules', $moduleList,
    '--jlink-options', $jlinkOptions,
    '--java-options', $nativeAccessArgument,
    '--dest', $appImages,
    '--win-console'
)
if ($LASTEXITCODE -ne 0) { throw "jpackage app-image failed with exit code $LASTEXITCODE" }

$appImage = Join-Path $appImages 'nexus'
$launcher = Join-Path $appImage 'nexus.exe'
$runtimeJava = Join-Path $appImage 'runtime\bin\java.exe'
foreach ($required in @($launcher, $runtimeJava)) {
    if (-not (Test-Path -LiteralPath $required -PathType Leaf)) { throw "Invalid NEXUS app-image; missing $required" }
}

Move-Item -LiteralPath $appImage -Destination (Join-Path $distribution 'app')
New-Item -ItemType Directory -Force -Path (Join-Path $distribution 'lib'), (Join-Path $distribution 'rest'), (Join-Path $distribution 'docker') | Out-Null
Copy-Item -LiteralPath $cliJar -Destination (Join-Path $distribution 'lib\nexus-cli.jar')
Copy-Item -LiteralPath $mcpJar -Destination (Join-Path $distribution 'lib\nexus-mcp.jar')
Copy-Item -LiteralPath $assistantJar -Destination (Join-Path $distribution 'lib\nexus-assistant-clients.jar')
Copy-Item -Path (Join-Path $restRoot '*') -Destination (Join-Path $distribution 'rest') -Recurse
foreach ($dockerPayload in $dockerPayloadSources) {
    Copy-Item -LiteralPath $dockerPayload -Destination (Join-Path $distribution ('docker\' + [IO.Path]::GetFileName($dockerPayload)))
}
Copy-Item -LiteralPath (Join-Path $repo 'LICENSE') -Destination (Join-Path $distribution 'LICENSE')
Copy-Item -LiteralPath (Join-Path $repo 'target\licenses\THIRD_PARTY_NOTICES.txt') -Destination (Join-Path $distribution 'THIRD_PARTY_NOTICES.txt')
Copy-Item -LiteralPath (Join-Path $repo 'target\sbom\bom.json') -Destination (Join-Path $distribution 'SBOM.cdx.json')
Copy-Item -LiteralPath (Join-Path $repo 'distribution\README.md') -Destination (Join-Path $distribution 'README.md')
$Version | Set-Content -LiteralPath (Join-Path $distribution 'VERSION') -Encoding ascii
$moduleList | Set-Content -LiteralPath (Join-Path $distribution 'RUNTIME-MODULES.txt') -Encoding ascii

# Launchers are written in CRLF whatever the line endings of the checkout: cmd.exe looks a
# goto label up through the file, and an LF-only file depends on its size and layout.
function Write-NexusLauncher([string]$Name, [string]$Text) {
    $crlf = ($Text -replace "\r?\n", "`r`n") + "`r`n"
    [IO.File]::WriteAllText((Join-Path $distribution $Name), $crlf, [Text.Encoding]::ASCII)
}

Write-NexusLauncher 'nexus.cmd' @'
@echo off
setlocal DisableDelayedExpansion
if not exist "%~dp0config\nexus-native.env.cmd" goto run
pushd "%~dp0config" || goto configError
call .\nexus-native.env.cmd
popd
:run
"%~dp0app\nexus.exe" %*
exit /b %ERRORLEVEL%
:configError
echo NEXUS: cannot load "%~dp0config\nexus-native.env.cmd" 1>&2
exit /b 1
'@

Write-NexusLauncher 'nexus-mcp.cmd' @'
@echo off
setlocal DisableDelayedExpansion
if not exist "%~dp0config\nexus-native.env.cmd" goto run
pushd "%~dp0config" || goto configError
call .\nexus-native.env.cmd
popd
:run
"%~dp0app\runtime\bin\java.exe" --enable-native-access=ALL-UNNAMED -jar "%~dp0lib\nexus-mcp.jar" %*
exit /b %ERRORLEVEL%
:configError
echo NEXUS: cannot load "%~dp0config\nexus-native.env.cmd" 1>&2
exit /b 1
'@

Write-NexusLauncher 'nexus-assistant-clients.cmd' @'
@echo off
setlocal DisableDelayedExpansion
if not exist "%~dp0config\nexus-native.env.cmd" goto run
pushd "%~dp0config" || goto configError
call .\nexus-native.env.cmd
popd
:run
"%~dp0app\runtime\bin\java.exe" --enable-native-access=ALL-UNNAMED -jar "%~dp0lib\nexus-assistant-clients.jar" %*
exit /b %ERRORLEVEL%
:configError
echo NEXUS: cannot load "%~dp0config\nexus-native.env.cmd" 1>&2
exit /b 1
'@

Write-NexusLauncher 'nexus-rest.cmd' @'
@echo off
setlocal DisableDelayedExpansion
if not exist "%~dp0config\nexus-native.env.cmd" goto run
pushd "%~dp0config" || goto configError
call .\nexus-native.env.cmd
popd
:run
if "%NEXUS_REST_HOST%"=="" set "NEXUS_REST_HOST=127.0.0.1"
if "%NEXUS_REST_PORT%"=="" set "NEXUS_REST_PORT=8080"
"%~dp0app\runtime\bin\java.exe" --enable-native-access=ALL-UNNAMED "-Dquarkus.http.host=%NEXUS_REST_HOST%" "-Dquarkus.http.port=%NEXUS_REST_PORT%" -jar "%~dp0rest\quarkus-run.jar" %*
exit /b %ERRORLEVEL%
:configError
echo NEXUS: cannot load "%~dp0config\nexus-native.env.cmd" 1>&2
exit /b 1
'@

Write-NexusLauncher 'nexus-docker-mcp.cmd' @'
@echo off
setlocal DisableDelayedExpansion
if exist "%~dp0docker\.env" for /f "usebackq tokens=1,* delims==" %%A in ("%~dp0docker\.env") do if /I "%%A"=="NEXUS_DOCKER_CONTAINER" set "NEXUS_DOCKER_CONTAINER=%%B"
if "%NEXUS_DOCKER_CONTAINER%"=="" set "NEXUS_DOCKER_CONTAINER=nexus"
docker exec -i "%NEXUS_DOCKER_CONTAINER%" java --enable-native-access=ALL-UNNAMED -jar /opt/nexus/lib/nexus-mcp.jar %*
exit /b %ERRORLEVEL%
'@

Write-NexusLauncher 'nexus-docker.cmd' @'
@echo off
setlocal DisableDelayedExpansion
if exist "%~dp0docker\.env" for /f "usebackq tokens=1,* delims==" %%A in ("%~dp0docker\.env") do if /I "%%A"=="NEXUS_DOCKER_CONTAINER" set "NEXUS_DOCKER_CONTAINER=%%B"
if "%NEXUS_DOCKER_CONTAINER%"=="" set "NEXUS_DOCKER_CONTAINER=nexus"
docker exec -i "%NEXUS_DOCKER_CONTAINER%" java --enable-native-access=ALL-UNNAMED -jar /opt/nexus/lib/nexus-cli.jar %*
exit /b %ERRORLEVEL%
'@

$signer = Join-Path $PSScriptRoot 'sign-windows-artifact.ps1'
if (-not (Test-Path -LiteralPath $signer -PathType Leaf)) {
    throw "Windows signing helper missing: $signer"
}
& $signer -Path (Join-Path $distribution 'app\nexus.exe') `
    -PfxBase64 $signingPfxBase64 `
    -PfxPath $signingPfxPath `
    -PfxPassword $signingPfxPassword
$signingPfxBase64 = $null
$signingPfxPassword = $null

$sbomAugmenter = Join-Path $PSScriptRoot 'augment-windows-sbom.ps1'
if (-not (Test-Path -LiteralPath $sbomAugmenter -PathType Leaf)) {
    throw "Windows SBOM helper missing: $sbomAugmenter"
}
& $sbomAugmenter `
    -DistributionRoot $distribution `
    -SbomPath (Join-Path $distribution 'SBOM.cdx.json') `
    -ProjectVersion $Version `
    -JavaVersion $javaRuntimeVersion

$smokeHome = Join-Path $OutputRoot '.distribution-smoke-home'
Remove-Item -LiteralPath $smokeHome -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $smokeHome | Out-Null
$previousHome = $env:NEXUS_HOME
try {
    $env:NEXUS_HOME = $smokeHome
    $versionJson = & (Join-Path $distribution 'nexus.cmd') '--version' '--json' | Out-String
    if ($LASTEXITCODE -ne 0) { throw "Packaged NEXUS launcher failed with exit code $LASTEXITCODE" }
    $parsed = $versionJson | ConvertFrom-Json
    if ($parsed.version -ne $Version) { throw "Packaged NEXUS version mismatch: expected $Version, got $($parsed.version)" }

    $assistantUsage = & (Join-Path $distribution 'nexus-assistant-clients.cmd') | Out-String
    if ($LASTEXITCODE -ne 0 -or $assistantUsage -notmatch 'Usage:') { throw 'Packaged assistant integration runner smoke failed.' }
}
finally {
    $env:NEXUS_HOME = $previousHome
    Remove-Item -LiteralPath $smokeHome -Recurse -Force -ErrorAction SilentlyContinue
}

$runtimeModules = @(& (Join-Path $distribution 'app\runtime\bin\java.exe') '--list-modules' 2>&1 | ForEach-Object { $_.ToString().Trim() })
foreach ($requiredModule in @('java.base', 'java.sql', 'java.net.http', 'jdk.management', 'jdk.unsupported', 'jdk.zipfs')) {
    if (-not ($runtimeModules | Where-Object { $_ -match "^$([regex]::Escape($requiredModule))@" })) {
        throw "Packaged runtime is missing required module $requiredModule"
    }
}

# The REST adapter must boot on the jlinked runtime that ships with the distribution, not on the
# build JDK: a missing module only shows at Quarkus startup. Same command line as nexus-rest.cmd,
# on two free loopback ports, with an isolated NEXUS_HOME.
function Get-FreeLoopbackPort {
    $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
    try {
        $listener.Start()
        return ([Net.IPEndPoint]$listener.LocalEndpoint).Port
    }
    finally { $listener.Stop() }
}

function Invoke-NexusRestRuntimeSmoke([string]$DistributionRoot, [string]$WorkRoot) {
    $restPort = Get-FreeLoopbackPort
    $managementPort = Get-FreeLoopbackPort
    while ($managementPort -eq $restPort) { $managementPort = Get-FreeLoopbackPort }
    $restHome = Join-Path $WorkRoot 'home'
    $stdout = Join-Path $WorkRoot 'rest.out.log'
    $stderr = Join-Path $WorkRoot 'rest.err.log'
    Remove-Item -LiteralPath $WorkRoot -Recurse -Force -ErrorAction SilentlyContinue
    New-Item -ItemType Directory -Force -Path $restHome | Out-Null

    $saved = @{}
    foreach ($name in @('NEXUS_HOME', 'NEXUS_REST_TRUST_LOCAL', 'NEXUS_REST_API_TOKEN')) {
        $saved[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
    }
    $process = $null
    try {
        $env:NEXUS_HOME = $restHome
        $env:NEXUS_REST_TRUST_LOCAL = 'true'
        Remove-Item Env:NEXUS_REST_API_TOKEN -ErrorAction SilentlyContinue
        $arguments = @(
            '--enable-native-access=ALL-UNNAMED',
            '-Dquarkus.http.host=127.0.0.1',
            "-Dquarkus.http.port=$restPort",
            "-Dquarkus.management.port=$managementPort",
            '-jar', (Join-Path $DistributionRoot 'rest\quarkus-run.jar')
        )
        $process = Start-Process -FilePath (Join-Path $DistributionRoot 'app\runtime\bin\java.exe') `
            -ArgumentList $arguments -PassThru -NoNewWindow `
            -RedirectStandardOutput $stdout -RedirectStandardError $stderr

        $live = "http://127.0.0.1:$managementPort/q/health/live"
        $ready = $false
        for ($attempt = 0; $attempt -lt 120 -and -not $ready; $attempt++) {
            if ($process.HasExited) { break }
            try {
                $ready = (Invoke-WebRequest -Uri $live -UseBasicParsing -TimeoutSec 2).StatusCode -eq 200
            }
            catch { Start-Sleep -Milliseconds 500 }
        }
        if (-not $ready) {
            $log = (Get-Content -LiteralPath $stdout, $stderr -Tail 40 -ErrorAction SilentlyContinue) -join [Environment]::NewLine
            $state = if ($process.HasExited) { $process.ExitCode } else { 'running' }
            throw "Packaged REST adapter did not become live on the jlinked runtime (exit: $state).$([Environment]::NewLine)$log"
        }

        $projects = Invoke-WebRequest -Uri "http://127.0.0.1:$restPort/api/v1/projects" -UseBasicParsing -TimeoutSec 10
        if ($projects.StatusCode -ne 200) { throw "Packaged REST adapter answered $($projects.StatusCode) on /api/v1/projects." }

        $metricsResponse = Invoke-WebRequest -Uri "http://127.0.0.1:$managementPort/q/metrics" -UseBasicParsing -TimeoutSec 10
        # The OpenMetrics content type makes Content a byte array: read the raw stream as text.
        $metrics = [IO.StreamReader]::new($metricsResponse.RawContentStream, [Text.Encoding]::UTF8).ReadToEnd()
        if ($metrics -notmatch '(?m)^jvm_gc_') {
            throw 'Packaged REST adapter exposes no jvm_gc_* metric: the jlinked runtime lacks jdk.management.'
        }

        $log = (Get-Content -LiteralPath $stdout, $stderr -Raw -ErrorAction SilentlyContinue) -join [Environment]::NewLine
        foreach ($forbidden in @('jar scheme', 'ProviderNotFoundException')) {
            if ($log.Contains($forbidden)) { throw "Packaged REST adapter logged '$forbidden' on the jlinked runtime." }
        }
    }
    finally {
        if ($process -and -not $process.HasExited) {
            Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
            [void]$process.WaitForExit(5000)
        }
        foreach ($name in $saved.Keys) { [Environment]::SetEnvironmentVariable($name, $saved[$name], 'Process') }
        Remove-Item -LiteralPath $WorkRoot -Recurse -Force -ErrorAction SilentlyContinue
    }
}

Invoke-NexusRestRuntimeSmoke -DistributionRoot $distribution -WorkRoot (Join-Path $OutputRoot '.distribution-rest-smoke')

New-PortableZip -SourceDirectory $distribution -DestinationPath $zip -RootEntryName $distributionName
$hash = (Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash.ToLowerInvariant()
"$hash  $([IO.Path]::GetFileName($zip))" | Set-Content -LiteralPath $checksum -Encoding ascii

Write-Host ''
Write-Host 'NEXUS Windows self-contained distribution SUCCESS' -ForegroundColor Green
Write-Host "Distribution : $distribution"
Write-Host "ZIP          : $zip"
Write-Host "SHA-256      : $hash"
Write-Host "Bundled Java : $javaRuntimeVersion"
Write-Host 'SBOM         : Maven dependencies + signed/runtime file inventory'
Write-Host 'Docker       : compose + runtime Dockerfile + entrypoint + healthcheck are canonical payload'
Write-Host 'Surfaces     : CLI + MCP STDIO + REST + assistant integrations + Docker launchers'
Write-Output $distribution