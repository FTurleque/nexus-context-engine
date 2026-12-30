[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$Setup,
    [string]$Version = ''
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if ($env:OS -ne 'Windows_NT') { throw 'Installer smoke is Windows-only.' }
$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
[xml]$pom = Get-Content -LiteralPath (Join-Path $repo 'pom.xml') -Raw
if ([string]::IsNullOrWhiteSpace($Version)) { $Version = [string]$pom.project.version }
$Setup = [IO.Path]::GetFullPath($Setup)
if (-not (Test-Path -LiteralPath $Setup -PathType Leaf)) { throw "Setup not found: $Setup" }

function Assert-TextContains {
    param(
        [Parameter(Mandatory = $true)][string]$Text,
        [Parameter(Mandatory = $true)][string]$Needle,
        [Parameter(Mandatory = $true)][string]$Description
    )
    if ($Text.IndexOf($Needle, [StringComparison]::Ordinal) -lt 0) {
        throw "Windows installer contract missing: $Description"
    }
}

Write-Host '[contract] Docker Desktop bootstrap'
$installerTemplate = Join-Path $repo 'packaging\windows\nexus-installer.iss.template'
if (-not (Test-Path -LiteralPath $installerTemplate -PathType Leaf)) {
    throw "Installer template not found: $installerTemplate"
}
$installerSource = [IO.File]::ReadAllText($installerTemplate, [Text.Encoding]::UTF8)
Import-Module (Join-Path $PSScriptRoot '../lib/NexusScript.psm1') -Force
Assert-TextContains -Text $installerSource -Needle 'DockerPrereqPage' -Description 'Docker prerequisite wizard page'
Assert-TextContains -Text $installerSource -Needle 'DownloadTemporaryFile(' -Description 'runtime Docker Desktop download'
Assert-TextContains -Text $installerSource -Needle 'https://desktop.docker.com/win/main/amd64/{#NexusDockerDesktopBuild}/Docker%20Desktop%20Installer.exe' -Description 'template versioned Docker Desktop x64 URL'
Assert-TextContains -Text $installerSource -Needle 'Get-AuthenticodeSignature' -Description 'Authenticode verification'
Assert-TextContains -Text $installerSource -Needle 'CN=Docker Inc' -Description 'Docker Inc signer constraint'
Assert-TextContains -Text $installerSource -Needle 'install --user --backend=wsl-2 --quiet' -Description 'per-user WSL 2 Docker Desktop install command'
Assert-TextContains -Text $installerSource -Needle 'function PrepareToInstall' -Description 'post-Ready prerequisite bootstrap hook'
Assert-TextContains -Text $installerSource -Needle 'DockerDesktopInstalledDuringSetup' -Description 'Docker Desktop installation state tracking'
Assert-TextContains -Text $installerSource -Needle 'nexus-docker-up.cmd' -Description 'Docker runtime startup launcher'
if ($installerSource.IndexOf('--accept-license', [StringComparison]::Ordinal) -ge 0) {
    throw 'Windows installer must not accept the Docker Desktop license on behalf of the user.'
}

Write-Host '[contract] deterministic generated-source hardening'
$hardener = Join-Path $repo 'scripts\release\harden-windows-installer-source.ps1'
if (-not (Test-Path -LiteralPath $hardener -PathType Leaf)) { throw "Installer hardener not found: $hardener" }
. $hardener
$hardenedSource = Protect-NexusInstallerSource -Source $installerSource
Assert-TextContains -Text $hardenedSource -Needle 'function CmdEnvEscape(Value: String): String;' -Description 'cmd percent escaping helper'
Assert-TextContains -Text $hardenedSource -Needle 'function DotEnvQuoted(Value: String): String;' -Description 'Compose dotenv quoting helper'
Assert-TextContains -Text $hardenedSource -Needle 'function IsLoopbackRestHost(Value: String): Boolean;' -Description 'wizard loopback-only REST policy'
Assert-TextContains -Text $hardenedSource -Needle 'function VerifyFileSha256(FilePath: String; ExpectedSha256: String): Boolean;' -Description 'external prerequisite SHA-256 verifier'
# NEXUS_HOME is escaped and written as a LOCALAPPDATA/USERPROFILE reference; non-ASCII content is
# read under code page 65001.
foreach ($nativeFragment in @(
    'CmdEnvPathValue(RuntimePage.Values[0])',
    'function CmdEnvPathValue(Value: String): String;',
    'function CmdUtf8Frame(Body: String): String;',
    "Content := '@echo off' + #13#10 + CmdUtf8Frame("
)) {
    Assert-TextContains -Text $hardenedSource -Needle $nativeFragment -Description "native batch configuration: $nativeFragment"
}
Assert-TextContains -Text $hardenedSource -Needle "'NEXUS_HOME_BIND=nexus-data' + #13#10 +" -Description 'Docker home uses the named Compose volume'
Assert-TextContains -Text $hardenedSource -Needle 'DotEnvQuoted(OllamaPage.Values[0])' -Description 'Docker Ollama URL dotenv quoting'
Assert-TextContains -Text $hardenedSource -Needle 'NEXUS_REST_EXPOSURE_MODE=loopback-forward' -Description 'explicit Docker REST exposure mode'
if ($hardenedSource.IndexOf("'set `"NEXUS_HOME=' + RuntimePage.Values[0]", [StringComparison]::Ordinal) -ge 0) {
    throw 'Generated installer source still writes raw NEXUS_HOME into batch configuration.'
}

Write-Host '[contract] page validation boxes never wait in a silent install; a caret is accepted'
# /SUPPRESSMSGBOXES suppresses SuppressibleMsgBox only: a MsgBox would hold a silent install.
foreach ($routineHeader in @('function NextButtonClick\(CurPageID: Integer\): Boolean;',
        'procedure NotifyPortSelection\(Description: String; RequestedPort: Integer; SelectedPort: Integer\);')) {
    $routine = [regex]::Match($hardenedSource, "(?s)$routineHeader.*?\r?\nend;")
    if (-not $routine.Success) { throw "Hardened installer source is missing $routineHeader" }
    if ([regex]::IsMatch($routine.Value, '(?<!Suppressible)MsgBox\(')) {
        throw "Page validation must use SuppressibleMsgBox, never MsgBox: $routineHeader"
    }
    $boxes = @([regex]::Matches($routine.Value, 'SuppressibleMsgBox\('))
    if ($boxes.Count -eq 0) { throw "No SuppressibleMsgBox found in $routineHeader" }
    for ($i = 0; $i -lt $boxes.Count; $i++) {
        $end = if ($i + 1 -lt $boxes.Count) { $boxes[$i + 1].Index } else { $routine.Value.Length }
        $segment = $routine.Value.Substring($boxes[$i].Index, $end - $boxes[$i].Index)
        $close = [regex]::Match($segment, ',\s*(?<icon>mb\w+),\s*MB_OK,\s*IDOK\)')
        if (-not $close.Success) { throw "SuppressibleMsgBox without MB_OK, IDOK in $routineHeader`: $segment" }
        $after = $segment.Substring($close.Index + $close.Length)
        if ($close.Groups['icon'].Value -eq 'mbError' -and $after -notmatch '^;\s*Result := False;\s*exit;') {
            throw "A page validation refusal must be followed by Result := False; exit;: $segment"
        }
    }
}
if ([regex]::IsMatch($hardenedSource, "function ContainsUnsafeConfigChars\(Value: String\): Boolean;\s*begin[^;]*Pos\('\^'")) {
    throw 'ContainsUnsafeConfigChars must accept a caret: it is literal in nexus-native.env.cmd and docker\.env (AUD-QUA-29).'
}

Write-Host '[contract] external prerequisite provenance is immutable and fail-closed'
# Version, build and SHA-256 come from config/tool-integrity.properties only; the template carries
# the versioned URLs through Inno preprocessor defines and the hardener no longer pins anything.
$sha256Pattern = '^[0-9a-f]{64}$'
$dockerBuild = Get-NexusToolIntegrityValue -Key 'docker-desktop.build' -Pattern '^[0-9]+$'
$dockerSha256 = Get-NexusToolIntegrityValue -Key "docker-desktop.$dockerBuild.windows.sha256" -Pattern $sha256Pattern
$ollamaVersion = Get-NexusToolIntegrityValue -Key 'ollama.windows-setup.version' -Pattern '^[0-9]+\.[0-9]+\.[0-9]+$'
$ollamaSha256 = Get-NexusToolIntegrityValue -Key "ollama.$ollamaVersion.windows-setup.sha256" -Pattern $sha256Pattern
$dockerVersion = Get-NexusToolIntegrityValue -Key 'docker-desktop.version' -Pattern '^[0-9]+\.[0-9]+\.[0-9]+$'
$resolvedSource = $hardenedSource.
    Replace('@@DOCKER_DESKTOP_VERSION@@', $dockerVersion).
    Replace('@@DOCKER_DESKTOP_BUILD@@', $dockerBuild).
    Replace('@@DOCKER_DESKTOP_SHA256@@', $dockerSha256).
    Replace('@@OLLAMA_VERSION@@', $ollamaVersion).
    Replace('@@OLLAMA_SHA256@@', $ollamaSha256)
Assert-TextContains -Text $resolvedSource -Needle "#define NexusDockerDesktopBuild `"$dockerBuild`"" -Description 'qualified Docker Desktop build define'
Assert-TextContains -Text $resolvedSource -Needle "#define NexusDockerDesktopSha256 `"$dockerSha256`"" -Description 'qualified Docker Desktop SHA-256 define'
Assert-TextContains -Text $resolvedSource -Needle "#define NexusOllamaVersion `"$ollamaVersion`"" -Description 'qualified Ollama version define'
Assert-TextContains -Text $resolvedSource -Needle "#define NexusOllamaSha256 `"$ollamaSha256`"" -Description 'qualified Ollama SHA-256 define'
Assert-TextContains -Text $resolvedSource -Needle 'https://desktop.docker.com/win/main/amd64/{#NexusDockerDesktopBuild}/Docker%20Desktop%20Installer.exe' -Description 'versioned Docker Desktop URL'
Assert-TextContains -Text $resolvedSource -Needle 'https://github.com/ollama/ollama/releases/download/v{#NexusOllamaVersion}/OllamaSetup.exe' -Description 'versioned Ollama release URL'
if ($resolvedSource -match '@@(DOCKER_DESKTOP|OLLAMA)_[A-Z0-9_]+@@') {
    throw "Generated installer source keeps an unresolved prerequisite token: $($Matches[0])"
}
if ($installerSource.IndexOf('https://desktop.docker.com/win/main/amd64/Docker%20Desktop%20Installer.exe', [StringComparison]::Ordinal) -ge 0) {
    throw 'Installer template must not carry the mutable Docker Desktop latest URL.'
}
if ($installerSource.IndexOf('https://ollama.com/download/OllamaSetup.exe', [StringComparison]::Ordinal) -ge 0) {
    throw 'Installer template must not carry the mutable Ollama latest URL.'
}
foreach ($literal in @($dockerSha256, $ollamaSha256)) {
    if ($installerSource.IndexOf($literal, [StringComparison]::Ordinal) -ge 0 -or $hardenedSource.IndexOf($literal, [StringComparison]::Ordinal) -ge 0) {
        throw 'A prerequisite SHA-256 is copied into the template or the hardener: read it from config/tool-integrity.properties.'
    }
}

$dockerHashIdx = $resolvedSource.IndexOf("VerifyFileSha256(InstallerPath, '{#NexusDockerDesktopSha256}')", [StringComparison]::Ordinal)
$dockerVerifyIdx = $resolvedSource.IndexOf('VerifyDockerDesktopInstaller(InstallerPath)', [StringComparison]::Ordinal)
$dockerExecIdx = $resolvedSource.IndexOf("Exec(InstallerPath, 'install --user --backend=wsl-2 --quiet'", [StringComparison]::Ordinal)
if ($dockerHashIdx -lt 0 -or $dockerVerifyIdx -lt 0 -or $dockerExecIdx -lt 0 -or
    $dockerHashIdx -gt $dockerVerifyIdx -or $dockerVerifyIdx -gt $dockerExecIdx) {
    throw 'Docker Desktop must be SHA-256 verified, then Authenticode verified, BEFORE execution.'
}

$ollamaHashIdx = $resolvedSource.IndexOf("VerifyFileSha256(InstallerPath, '{#NexusOllamaSha256}')", [StringComparison]::Ordinal)
$ollamaVerifyIdx = $resolvedSource.IndexOf('VerifyOllamaInstaller(InstallerPath)', [StringComparison]::Ordinal)
$ollamaExecIdx = $resolvedSource.IndexOf("Exec(InstallerPath, '/S'", [StringComparison]::Ordinal)
if ($ollamaHashIdx -lt 0 -or $ollamaVerifyIdx -lt 0 -or $ollamaExecIdx -lt 0 -or
    $ollamaHashIdx -gt $ollamaVerifyIdx -or $ollamaVerifyIdx -gt $ollamaExecIdx) {
    throw 'Ollama must be SHA-256 verified, then Authenticode verified, BEFORE execution.'
}

Write-Host '[contract] template carries Docker runtime logic; build applies deterministic security/provenance hardening'
Assert-TextContains -Text $installerSource -Needle 'function DockerEngineReady(): Boolean;' -Description 'strict Docker engine detection lives in the template'
Assert-TextContains -Text $installerSource -Needle 'Source: "{#NexusSourceDir}\docker\*"' -Description 'full Docker payload staged from the template'
Assert-TextContains -Text $installerSource -Needle ':nexus_image_ready' -Description 'local-image/pull/build fallback lives in the template'
Assert-TextContains -Text $installerSource -Needle '"%DOCKER_EXE%" build --pull --file' -Description 'local runtime-image build fallback lives in the template'
$installerBuilder = Join-Path $repo 'scripts\release\build-windows-installer.ps1'
$builderSource = Get-Content -Raw -LiteralPath $installerBuilder
Assert-TextContains -Text $builderSource -Needle 'Protect-NexusInstallerSource' -Description 'deterministic generated-source hardening hook'
Assert-TextContains -Text $builderSource -Needle 'missing strict Docker engine readiness detection' -Description 'build-time integrity guard for Docker detector drift'
Assert-TextContains -Text $builderSource -Needle "VerifyFileSha256(InstallerPath, '{#NexusDockerDesktopSha256}')" -Description 'build-time integrity guard for qualified Docker SHA-256'
Assert-TextContains -Text $builderSource -Needle "VerifyFileSha256(InstallerPath, '{#NexusOllamaSha256}')" -Description 'build-time integrity guard for qualified Ollama SHA-256'
Assert-TextContains -Text $builderSource -Needle 'Get-NexusToolIntegrityValue' -Description 'prerequisite versions and SHA-256 read from the integrity file'

Write-Host '[contract] REST Bearer token uses a CSPRNG, not Random()'
Assert-TextContains -Text $installerSource -Needle 'BCryptGenRandom' -Description 'REST token generated via Windows CSPRNG'
if ($installerSource.IndexOf('Random(Length(Chars))', [StringComparison]::Ordinal) -ge 0) {
    throw 'REST token must not be generated with the non-cryptographic Random().'
}

Write-Host '[contract] Ollama endpoint is Docker-runtime aware'
Assert-TextContains -Text $installerSource -Needle 'function OllamaUrlForDocker' -Description 'Docker Ollama endpoint resolver'
Assert-TextContains -Text $installerSource -Needle 'host.docker.internal' -Description 'Docker loopback resolves to host gateway'

Write-Host '[contract] assistant MCP wiring writes clean JSON and reversible markers'
Assert-TextContains -Text $installerSource -Needle 'function Format-Json(' -Description 'clean 2-space JSON formatter helper'
Assert-TextContains -Text $installerSource -Needle 'Save-CleanJson $cfg $c' -Description 'client configurations written via the clean formatter'
foreach ($jsonFragment in @(
    "'function Read-ClientJson([string]`$Path) {'",
    '[System.IO.File]::ReadAllText($Path, [System.Text.UTF8Encoding]::new($false))',
    '[System.IO.File]::Replace($tmp, $Path, $candidate)',
    "'`$added = Add-NexusServerEntry @(`$mcp) ''servers'' `$e'",
    "'`$added = Add-NexusServerEntry `$cfgs ''mcpServers'' `$e'",
    "'Remove-NexusServerEntry @(`$mcp) ''servers''' + #13#10 +",
    "'Remove-NexusServerEntry `$cfgs ''mcpServers''' + #13#10 +",
    'procedure SavePowerShellScript(Path: String; Text: String);',
    'if not SaveStringsToUTF8File(Path, Lines, False) then'
)) {
    Assert-TextContains -Text $installerSource -Needle $jsonFragment -Description "client JSON read/write: $jsonFragment"
}
foreach ($scriptGuard in @("'`$ErrorActionPreference = ''Stop''' + #13#10 +",
        "'trap { Write-Host (''NEXUS: '' + `$_.Exception.Message); exit 1 }' + #13#10 +")) {
    if (([regex]::Matches($installerSource, [regex]::Escape($scriptGuard))).Count -lt 4) {
        throw "Every generated JSON client script must carry: $scriptGuard"
    }
}
# SaveStringToFile writes the ANSI code page with best-fit mapping (U+FF07 becomes an apostrophe).
if ($installerSource -match "SaveStringToFile\(Dir \+ '\\[\w-]+\.ps1'") {
    throw 'Generated PowerShell scripts must be written by SavePowerShellScript (UTF-8 with BOM).'
}
# Configuration files carry the profile or install folder: UTF-8 without BOM, never the ANSI code page.
foreach ($utf8Fragment in @(
    'procedure SaveUtf8TextFile(Path: String; Text: String);',
    'if not SaveStringsToUTF8FileWithoutBOM(Path, Lines, False) then',
    "SaveUtf8TextFile(ExpandConstant('{app}\config\nexus-native.env.cmd'), Content);",
    "SaveUtf8TextFile(ExpandConstant('{app}\docker\.env'), EnvContent);",
    "SaveUtf8TextFile(Dir + '\copilot-jetbrains.mcp.json', NativeMcpCommandJson('servers'));",
    "SaveUtf8TextFile(Dir + '\codex-desktop.mcp.toml', NativeCodexToml());",
    "SaveUtf8TextFile(Dir + '\generic-mcp.json', NativeMcpCommandJson('mcpServers'));"
)) {
    Assert-TextContains -Text $installerSource -Needle $utf8Fragment -Description "UTF-8 configuration writer: $utf8Fragment"
}
foreach ($source in @($installerSource, $hardenedSource)) {
    $ansiConfigWrites = @([regex]::Matches($source,
        "SaveStringToFile\([^;\r\n]*?(\.env|\.toml|\.json|nexus-native\.env\.cmd)'\)?\s*,") | ForEach-Object { $_.Value })
    if ($ansiConfigWrites.Count -gt 0) {
        throw "Configuration files must be written in UTF-8 without BOM by SaveUtf8TextFile: $($ansiConfigWrites -join '; ')"
    }
}
if ($installerSource -match 'Get-Content \$(mcp|cfg) -Raw \| ConvertFrom-Json') {
    throw 'Client configurations must be read by Read-ClientJson (UTF-8), not Get-Content.'
}
Assert-TextContains -Text $installerSource -Needle '# END NEXUS-MCP' -Description 'Codex block has a reversible END marker'

Write-Host '[contract] assistant client page runs a preflight and lists each client on its own row'
Assert-TextContains -Text $installerSource -Needle '\detect-assistant-clients.ps1"; Flags: dontcopy' -Description 'client detector embedded for the wizard preflight'
Assert-TextContains -Text $installerSource -Needle "ExtractTemporaryFile('detect-assistant-clients.ps1')" -Description 'client detector extracted before the page is shown'
foreach ($clientConnector in @('connect-copilot-cli.cmd', 'connect-copilot-jetbrains.cmd', 'connect-claude-cli.cmd', 'connect-claude-desktop.cmd', 'connect-codex-cli.cmd', 'connect-codex-desktop.cmd')) {
    Assert-TextContains -Text $installerSource -Needle ", '$clientConnector', '" -Description "client connector $clientConnector"
}

Write-Host '[contract] Claude Desktop is wired in every configuration folder present'
Assert-TextContains -Text $installerSource -Needle 'function ClaudeDesktopConfigsPs(): String;' -Description 'Claude Desktop configuration folders listed once'
Assert-TextContains -Text $installerSource -Needle "'if (`$cfgs.Count -eq 0) { exit 10 }'" -Description 'Claude Desktop connector loops over every configuration'

Write-Host '[contract] Claude Desktop configuration is only written while the app is closed'
foreach ($closedFragment in @(
    'function ClaudeDesktopClosedGuardPs(): String;',
    "RunWhileClaudeDesktopClosed(ExpandConstant('{app}\integrations\connect-claude-desktop.ps1'), RegistryName, False)",
    "RunWhileClaudeDesktopClosed(ExpandConstant('{app}\integrations\disconnect-claude-desktop.ps1'), '', True)",
    'mbConfirmation, MB_RETRYCANCEL) <> IDRETRY;'
)) {
    Assert-TextContains -Text $installerSource -Needle $closedFragment -Description "Claude Desktop closed guard: $closedFragment"
}

Write-Host '[contract] uninstall can remove every NEXUS entry, written or adopted'
foreach ($uninstallFragment in @(
    'procedure WriteDisconnectScripts;',
    'procedure AdoptConfiguredClients;',
    "SavePowerShellScript(Dir + '\disconnect-copilot-cli.ps1',",
    "ExpandConstant('{app}\integrations\disconnect-copilot-cli.ps1')"
)) {
    Assert-TextContains -Text $installerSource -Needle $uninstallFragment -Description "client uninstall: $uninstallFragment"
}

Write-Host '[contract] Docker data live in a named volume and the Ollama URL is resolved by NEXUS'
Assert-TextContains -Text $installerSource -Needle "'NEXUS_HOME_BIND=nexus-data' + #13#10 +" -Description 'Docker NEXUS_HOME uses the named volume, not a Windows bind mount'
Assert-TextContains -Text $installerSource -Needle "'NEXUS_OLLAMA_BASE_URL=' + OllamaPage.Values[0] + #13#10 +" -Description 'Docker receives the Ollama URL as entered; NEXUS adapts loopback after its policy check'
$composeTemplate = [IO.File]::ReadAllText((Join-Path $repo 'packaging\docker\docker-compose.yml.template'), [Text.Encoding]::UTF8)
Assert-TextContains -Text $composeTemplate -Needle 'name: "${NEXUS_DOCKER_DATA_VOLUME:-nexus-context-engine-data}"' -Description 'Compose declares the nexus-data named volume'

Write-Host '[contract] the image built on the workstation carries its version label'
Assert-TextContains -Text $composeTemplate -Needle 'NEXUS_IMAGE_VERSION: "${NEXUS_IMAGE_VERSION:-}"' -Description 'Compose passes the image version build argument'
Assert-TextContains -Text $composeTemplate -Needle 'NEXUS_IMAGE_REVISION: "${NEXUS_IMAGE_REVISION:-}"' -Description 'Compose passes the image revision build argument'
Assert-TextContains -Text $installerSource -Needle "EnvContent := EnvContent + 'NEXUS_IMAGE_VERSION={#NexusVersion}' + #13#10;" -Description 'installer writes the image version to .env'
Assert-TextContains -Text $installerSource -Needle "'--build-arg NEXUS_IMAGE_VERSION={#NexusVersion} '" -Description 'local image fallback passes the image version'
Assert-TextContains -Text $builderSource -Needle "`$iss.Replace('@@REVISION@@', `$revision)" -Description 'packaging resolves the revision token'

Write-Host '[contract] reinstalling keeps the managed container port and moves the official image to this version'
Assert-TextContains -Text $installerSource -Needle 'ManagedContainerPublishesPort(DockerPage.Values[1], DockerPage.Values[2], PortValue)' -Description 'managed NEXUS container port is not relocated on reinstall'
Assert-TextContains -Text $installerSource -Needle '(not IsOfficialNexusImage(Value)) then DockerPage.Values[0] := Value;' -Description 'saved official image does not override the image of the installed version'
Assert-TextContains -Text $installerSource -Needle "DockerPage.Values[0] := 'ghcr.io/fturleque/nexus-context-engine:{#NexusVersion}';" -Description 'default image follows the installer version'

Write-Host '[contract] post-install steps report their state on their own progress row'
foreach ($progressFragment in @(
    'procedure BuildSetupStepRows;',
    'Row.Bar.Style := npbstMarquee',
    'Row.Bar.State := npbsError;',
    'Row.Bar.State := npbsPaused;',
    "SetSetupStepState('config', 'running', '');",
    "SetSetupStepState(ClientSection(Index), 'failed', 'client introuvable')"
)) {
    Assert-TextContains -Text $installerSource -Needle $progressFragment -Description "post-install progress row: $progressFragment"
}
# Native connectors start the embedded java.exe directly, with the native configuration in the env
# of their entry: cmd.exe /s /c parses the launcher path unquoted, a space or a caret of the install
# folder breaks it.
foreach ($routineHeader in @('function McpEntryPsLiteral\(IncludeType: Boolean\): String;', 'function McpCommandArrayPs\(\): String;',
        'function NativeMcpCommandArrayPs\(\): String;')) {
    $routine = [regex]::Match($installerSource, "(?s)$routineHeader.*?\r?\nend;")
    if (-not $routine.Success) { throw "Installer source is missing $routineHeader" }
    if ($routine.Value -match "cmd\.exe|nexus-mcp\.cmd|''/s''") { throw "Native MCP entries must not go through cmd.exe: $routineHeader" }
}
foreach ($mcpFragment in @(
    "PowerShellSingleQuote(ExpandConstant('{app}\app\runtime\bin\java.exe'))",
    "''--enable-native-access=ALL-UNNAMED'', ''-jar'', '''",
    "PowerShellSingleQuote(ExpandConstant('{app}\lib\nexus-mcp.jar'))",
    "'''); env = ' + NativeMcpEnvPs() + ' }';",
    "Result := NativeMcpCommandArrayPs();",
    "Values[Count] := TrimTrailingBackslash(RuntimePage.Values[0]);",
    "'      `"env`": ' + NativeMcpEnvJson() + ',' + #13#10 +",
    "'env = ' + NativeMcpEnvToml() + #13#10 +",
    "'`$addArgs = @(''mcp'', ''add'', ''nexus'', ''--tools'', ''*'') + ' + McpEnvArgsPs('--env') + ' + @(''--'') + `$cmd'",
    "'`$addArgs = @(''mcp'', ''add'', ''--scope'', ''user'', ''nexus'') + ' + McpEnvArgsPs('-e') + ' + @(''--'') + `$cmd'",
    "'`$addArgs = @(''mcp'', ''add'', ''nexus'') + ' + McpEnvArgsPs('--env') + ' + @(''--'') + `$cmd'"
)) {
    Assert-TextContains -Text $installerSource -Needle $mcpFragment -Description "native MCP entry: $mcpFragment"
}
$detector = Join-Path $repo 'packaging\windows\detect-assistant-clients.ps1'
$detectorBytes = [IO.File]::ReadAllBytes($detector)
if (@($detectorBytes | Where-Object { $_ -gt 127 }).Count -gt 0) {
    throw 'detect-assistant-clients.ps1 must stay ASCII-only: Windows PowerShell 5.1 parses BOM-less scripts with the ANSI code page.'
}
$probeHome = Join-Path ([IO.Path]::GetTempPath()) ('nexus-client-probe-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path $probeHome | Out-Null
$savedProfile = @{ USERPROFILE = $env:USERPROFILE; APPDATA = $env:APPDATA; LOCALAPPDATA = $env:LOCALAPPDATA; PATH = $env:PATH }
try {
    # An empty profile and a PATH without client CLIs: every client must be reported absent.
    $env:USERPROFILE = $probeHome; $env:APPDATA = Join-Path $probeHome 'Roaming'; $env:LOCALAPPDATA = Join-Path $probeHome 'Local'
    $env:PATH = Join-Path $env:SystemRoot 'System32'
    $probeIni = Join-Path $probeHome 'preflight.ini'
    & (Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe') -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $detector -OutputPath $probeIni | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Client detector failed with exit code $LASTEXITCODE" }
    $probeText = [IO.File]::ReadAllText($probeIni, [Text.Encoding]::Unicode)
    foreach ($section in @('CopilotCli', 'CopilotJetBrains', 'ClaudeCode', 'ClaudeDesktop', 'CodexCli', 'CodexDesktop')) {
        if ($probeText -notmatch "(?ms)^\[$section\]\s*Available=0") { throw "Client detector reports $section on an empty profile." }
    }

    # Existing nexus entries: one launches NEXUS (adopted), one launches another tool (left alone).
    New-Item -ItemType Directory -Force -Path (Join-Path $probeHome 'Roaming\Claude'), (Join-Path $probeHome 'Local\github-copilot\intellij') | Out-Null
    Set-Content -LiteralPath (Join-Path $probeHome 'Roaming\Claude\claude_desktop_config.json') -Encoding ascii `
        -Value '{"mcpServers":{"nexus":{"command":"cmd.exe","args":["/d","/s","/c","C:\\NEXUS\\nexus-mcp.cmd"]}}}'
    Set-Content -LiteralPath (Join-Path $probeHome 'Local\github-copilot\intellij\mcp.json') -Encoding ascii `
        -Value '{"servers":{"nexus":{"type":"stdio","command":"other-tool","args":[]}}}'
    & (Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe') -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $detector -OutputPath $probeIni | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Client detector failed with exit code $LASTEXITCODE" }
    $probeText = [IO.File]::ReadAllText($probeIni, [Text.Encoding]::Unicode)
    if ($probeText -notmatch '(?ms)^\[ClaudeDesktop\]\s*Available=1\s*Configured=1\s*Owned=1') {
        throw 'Client detector does not adopt a nexus entry that launches nexus-mcp.cmd.'
    }
    if ($probeText -notmatch '(?ms)^\[CopilotJetBrains\]\s*Available=1\s*Configured=1\s*Owned=0') {
        throw 'Client detector adopts a nexus entry that launches another tool.'
    }

    # A leftover Microsoft Store folder without nexus beside the standard one: still to configure.
    New-Item -ItemType Directory -Force -Path (Join-Path $probeHome 'Local\Packages\Claude_probe\LocalCache\Roaming\Claude') | Out-Null
    & (Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe') -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $detector -OutputPath $probeIni | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Client detector failed with exit code $LASTEXITCODE" }
    $probeText = [IO.File]::ReadAllText($probeIni, [Text.Encoding]::Unicode)
    if ($probeText -notmatch '(?ms)^\[ClaudeDesktop\]\s*Available=1\s*Configured=0') {
        throw 'Client detector reports Claude Desktop configured while one of its configuration folders lacks nexus.'
    }
}
finally {
    foreach ($name in $savedProfile.Keys) { [Environment]::SetEnvironmentVariable($name, $savedProfile[$name], 'Process') }
    Remove-Item -LiteralPath $probeHome -Recurse -Force -ErrorAction SilentlyContinue
}
foreach ($rawDepth in @('ConvertTo-Json -Depth 5', 'ConvertTo-Json -Depth 10')) {
    if ($installerSource.IndexOf($rawDepth, [StringComparison]::Ordinal) -ge 0) {
        throw "Installer must not write MCP config JSON via raw '$rawDepth' (mangles indentation); use Save-CleanJson."
    }
}

Write-Host '[contract] client-only docker.exe must not suppress Docker Desktop bootstrap'
Assert-TextContains -Text $installerSource -Needle 'docker info >nul 2>nul' -Description 'real Docker engine reachability probe'
Assert-TextContains -Text $installerSource -Needle 'Result := DockerEngineReady() or (DockerDesktopExecutable() <> '''');' -Description 'Docker Desktop or working engine prerequisite semantics'

Write-Host '[contract] recommended native install keeps REST optional; every portable launcher remains hardened'
Assert-TextContains -Text $installerSource -Needle 'NativeOptionsPage.Values[2] := False;' -Description 'recommended native profile keeps REST optional'
Assert-TextContains -Text $installerSource -Needle 'Source: "{#NexusSourceDir}\nexus-rest.cmd"; DestDir: "{app}"; Flags: ignoreversion; Check: InstallNativeRest' -Description 'optional REST launcher remains installer-gated'
$distribution = Join-Path $repo "target\dist\nexus-context-engine-$Version-windows-x64"
foreach ($launcherName in @('nexus.cmd','nexus-mcp.cmd','nexus-rest.cmd','nexus-assistant-clients.cmd','nexus-docker.cmd','nexus-docker-mcp.cmd')) {
    $launcherPath = Join-Path $distribution $launcherName
    if (-not (Test-Path -LiteralPath $launcherPath -PathType Leaf)) {
        throw "Built NEXUS distribution is missing $launcherName"
    }
    $launcherSource = Get-Content -Raw -LiteralPath $launcherPath
    Assert-TextContains -Text $launcherSource -Needle 'setlocal DisableDelayedExpansion' -Description "$launcherName disables delayed expansion"
    # CRLF whatever the line endings of the checkout: cmd.exe looks labels up through the file.
    $launcherText = [Text.Encoding]::ASCII.GetString([IO.File]::ReadAllBytes($launcherPath))
    if ([regex]::IsMatch($launcherText, '(?<!\r)\n') -or [regex]::IsMatch($launcherText, '\r(?!\n)')) {
        throw "$launcherName must be written with CRLF line endings only."
    }
}

Write-Host '[smoke] native launchers load config\nexus-native.env.cmd from an install folder with a caret'
# CALL doubles a caret of its argument, even inside quotes: a launcher enters config by pushd and
# calls the file by a relative path, then gives the caller back its directory by popd.
$nativeLaunchers = @('nexus.cmd', 'nexus-mcp.cmd', 'nexus-assistant-clients.cmd', 'nexus-rest.cmd')
foreach ($launcherName in $nativeLaunchers) {
    $launcherSource = Get-Content -Raw -LiteralPath (Join-Path $distribution $launcherName)
    if ($launcherSource.IndexOf('call "%~dp0', [StringComparison]::Ordinal) -ge 0) {
        throw "$launcherName must not CALL a path under %~dp0: CALL doubles a caret of the install folder."
    }
    foreach ($fragment in @(
        'if not exist "%~dp0config\nexus-native.env.cmd" goto run',
        'pushd "%~dp0config" || goto configError',
        'call .\nexus-native.env.cmd',
        'popd',
        ':run',
        ':configError',
        'echo NEXUS: cannot load "%~dp0config\nexus-native.env.cmd" 1>&2'
    )) {
        Assert-TextContains -Text $launcherSource -Needle $fragment -Description "$launcherName native configuration loading: $fragment"
    }
    $programExit = $launcherSource.IndexOf('exit /b %ERRORLEVEL%', [StringComparison]::Ordinal)
    $errorLabel = $launcherSource.IndexOf(':configError', [StringComparison]::Ordinal)
    if ($programExit -lt 0 -or $errorLabel -lt $programExit -or
        $launcherSource.IndexOf('exit /b 1', $errorLabel, [StringComparison]::Ordinal) -lt 0) {
        throw "$launcherName must end with the :configError label, after the program exit, and leave with exit /b 1."
    }
}
$restLauncher = Get-Content -Raw -LiteralPath (Join-Path $distribution 'nexus-rest.cmd')
if ($restLauncher.IndexOf(':run', [StringComparison]::Ordinal) -gt $restLauncher.IndexOf('if "%NEXUS_REST_HOST%"=="" set "NEXUS_REST_HOST=127.0.0.1"', [StringComparison]::Ordinal) -or
    $restLauncher.IndexOf(':run', [StringComparison]::Ordinal) -gt $restLauncher.IndexOf('if "%NEXUS_REST_PORT%"=="" set "NEXUS_REST_PORT=8080"', [StringComparison]::Ordinal)) {
    throw 'nexus-rest.cmd must set its default host and port after :run, also without a configuration file.'
}

# Fixtures: the built launchers in <root>\in^st, <root>\in st and <root>\no^conf, with junctions to
# app, lib and rest of the distribution. Each launcher is started as a process from <root>\caller,
# without CALL, in code page 850, console visible then hidden.
$caretRoot = Join-Path $repo 'target\launcher-caret-smoke'
if (@($caretRoot.ToCharArray() | Where-Object { [int]$_ -gt 127 }).Count -gt 0) {
    throw "The launcher fixture writes an ASCII configuration file: move the repository to an ASCII path ($caretRoot)."
}
$caretInstall = Join-Path $caretRoot 'in^st'
$spaceInstall = Join-Path $caretRoot 'in st'
$portableInstall = Join-Path $caretRoot 'no^conf'
$caretHome = Join-Path $caretRoot 'h^ome\.nexus'
$decoyHome = Join-Path $caretRoot 'decoy-home'
$caller = Join-Path $caretRoot 'caller'
$fixtureTimeoutMs = 180000
# A junction is removed alone: a recursive removal would follow it into the distribution.
function Remove-LauncherFixtures {
    foreach ($folder in @($caretInstall, $spaceInstall, $portableInstall)) {
        foreach ($link in @('app', 'lib', 'rest')) {
            $linkPath = Join-Path $folder $link
            if ((Test-Path -LiteralPath $linkPath) -and
                ((Get-Item -LiteralPath $linkPath -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
                [IO.Directory]::Delete($linkPath, $false)
            }
        }
    }
    Remove-Item -LiteralPath $caretRoot -Recurse -Force -ErrorAction SilentlyContinue
}
function New-LauncherFixture([string]$Folder) {
    New-Item -ItemType Directory -Force -Path $Folder | Out-Null
    foreach ($name in $nativeLaunchers) {
        Copy-Item -LiteralPath (Join-Path $distribution $name) -Destination (Join-Path $Folder $name)
    }
    foreach ($link in @('app', 'lib', 'rest')) {
        New-Item -ItemType Junction -Path (Join-Path $Folder $link) -Target (Join-Path $distribution $link) | Out-Null
    }
}
$fixturePage = [Console]::OutputEncoding.CodePage
# Standard error of a run, without what the program itself logs: the SLF4J notice printed when no
# logging provider is bound, and java.util.logging records of com.nexus classes: a header line that
# names the class and the method (lambda$x$0 and <init> included), a LEVEL: message line, then the
# indented lines, Caused by: lines and exception lines of a stack trace. Such records come, for
# instance, from the ACL warning on a fixture folder that inherits the ACL of the checkout. What
# remains must be empty: a cmd.exe path error is localized, its text is not matched.
function Get-LauncherErrors([string]$Text) {
    $remaining = New-Object System.Collections.Generic.List[string]
    $inRecord = $false
    foreach ($line in @($Text -split "\r?\n")) {
        if ($line.Trim() -eq '' -or $line -match '^SLF4J\(\w\): ') { continue }
        if ($line -match '^\S.* com\.nexus\.[\w.$]+ [\w$<>]+$') { $inRecord = $true; continue }
        if ($inRecord -and ($line -match '^[A-Z]+: ' -or $line -match '^\s' -or $line -match '^Caused by: ' -or
                $line -match '^[a-z][\w$]*(\.[\w$]+)+(Exception|Error)\b')) { continue }
        $inRecord = $false
        $remaining.Add($line)
    }
    return ($remaining -join "`n")
}
$programLog = "SLF4J(W): No SLF4J providers were found.`r`nNov 14, 2026 8:13:11 PM com.nexus.security.PrivateStoragePolicy lambda`$enforce`$0`r`n" +
    "WARNING: storage may be readable`r`njava.io.IOException: denied`r`n`tat com.nexus.X.y(X.java:1)`r`nCaused by: java.lang.Error: z`r`n`t... 3 more`r`n"
if ((Get-LauncherErrors $programLog) -ne '' -or
    (Get-LauncherErrors ($programLog + "Le chemin d'acces specifie est introuvable.`r`n")) -ne "Le chemin d'acces specifie est introuvable.") {
    throw 'Get-LauncherErrors must drop the program log records and keep any other line.'
}
# Reads both output streams to the end and waits at most $fixtureTimeoutMs, then kills the process
# tree: a launcher that waits on its console must fail the smoke, not hang the job.
function Wait-FixtureProcess([Diagnostics.Process]$Process, [string]$Label) {
    $errorTask = $Process.StandardError.ReadToEndAsync()
    $outputTask = $Process.StandardOutput.ReadToEndAsync()
    if (-not $Process.WaitForExit($fixtureTimeoutMs)) {
        & taskkill.exe /PID $Process.Id /T /F | Out-Null
        throw "$Label did not exit within $($fixtureTimeoutMs / 1000) s."
    }
    $Process.WaitForExit()
    return [PSCustomObject]@{ ExitCode = $Process.ExitCode; Output = $outputTask.Result; Error = $errorTask.Result }
}
function Invoke-FixtureLauncher([string]$Launcher, [string]$Arguments, [bool]$Hidden) {
    $psi = New-Object System.Diagnostics.ProcessStartInfo($env:ComSpec,
        "/d /s /c `"chcp 850 >nul & `"$Launcher`" $Arguments`"")
    $psi.UseShellExecute = $false
    $psi.CreateNoWindow = $Hidden
    $psi.WorkingDirectory = $caller
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.StandardOutputEncoding = New-Object System.Text.UTF8Encoding($false)
    $psi.EnvironmentVariables['NEXUS_HOME'] = $decoyHome
    try { $result = Wait-FixtureProcess ([Diagnostics.Process]::Start($psi)) "$Launcher $Arguments" }
    finally { & $env:ComSpec /d /c "chcp $fixturePage >nul" }
    return $result
}
# Command line built from an argument array as Node (libuv), Rust, .NET and Java build it for
# CreateProcess: an argument with a space, a tab or a double quote is quoted, its double quotes and
# the backslashes before them are escaped. MCP clients start their servers this way.
function ConvertTo-WindowsArgument([string]$Argument) {
    if ($Argument.Length -gt 0 -and $Argument -notmatch '[\s"]') { return $Argument }
    $builder = New-Object System.Text.StringBuilder
    [void]$builder.Append('"')
    $backslashes = 0
    foreach ($ch in $Argument.ToCharArray()) {
        if ($ch -eq '\') { $backslashes++; continue }
        if ($ch -eq '"') { [void]$builder.Append([char]'\', 2 * $backslashes + 1); [void]$builder.Append('"'); $backslashes = 0; continue }
        if ($backslashes -gt 0) { [void]$builder.Append([char]'\', $backslashes); $backslashes = 0 }
        [void]$builder.Append($ch)
    }
    if ($backslashes -gt 0) { [void]$builder.Append([char]'\', 2 * $backslashes) }
    [void]$builder.Append('"')
    return $builder.ToString()
}
# Starts an MCP entry with that command line and the env of the entry, sends initialize and waits
# at most 60 s for the answer, then stops the server, which keeps running after its input ends.
# Standard streams are files, as in test-mcp-protocol.ps1: under Windows PowerShell 5.1 a
# StandardInput pipe does not deliver the input to the server.
function Invoke-McpEntry([string]$Command, [string[]]$Arguments, [hashtable]$Environment, [string]$Label,
        [string]$WorkingDirectory = $caller) {
    $work = Join-Path $repo 'target\mcp-entry-probe'
    Remove-Item -LiteralPath $work -Recurse -Force -ErrorAction SilentlyContinue
    New-Item -ItemType Directory -Force -Path $work | Out-Null
    $inFile = Join-Path $work 'in.jsonl'; $outFile = Join-Path $work 'out.jsonl'; $errFile = Join-Path $work 'err.log'
    [IO.File]::WriteAllText($inFile,
        '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05","capabilities":{},"clientInfo":{"name":"nexus-smoke","version":"1.0"}}}' + "`n",
        [Text.Encoding]::ASCII)
    $names = @(@('NEXUS_HOME') + @($Environment.Keys) | Select-Object -Unique)
    $saved = @{}
    foreach ($name in $names) { $saved[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
    function Read-SharedText([string]$Path) {
        try {
            $stream = [IO.File]::Open($Path, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::ReadWrite)
            try { return (New-Object IO.StreamReader($stream, (New-Object Text.UTF8Encoding($false)))).ReadToEnd() } finally { $stream.Dispose() }
        } catch { return '' }
    }
    try {
        [Environment]::SetEnvironmentVariable('NEXUS_HOME', $decoyHome, 'Process')
        foreach ($name in $Environment.Keys) { [Environment]::SetEnvironmentVariable($name, $Environment[$name], 'Process') }
        $process = Start-Process -FilePath $Command -WorkingDirectory $WorkingDirectory -PassThru -NoNewWindow `
            -ArgumentList (@($Arguments | ForEach-Object { ConvertTo-WindowsArgument $_ }) -join ' ') `
            -RedirectStandardInput $inFile -RedirectStandardOutput $outFile -RedirectStandardError $errFile
        $null = $process.Handle  # keeps ExitCode readable under Windows PowerShell 5.1
        $deadline = (Get-Date).AddSeconds(60)
        while ((Get-Date) -lt $deadline -and -not $process.HasExited -and -not (Test-McpInitialized (Read-SharedText $outFile))) {
            Start-Sleep -Milliseconds 300
        }
        if (-not $process.HasExited) { & taskkill.exe /PID $process.Id /T /F | Out-Null; $process.WaitForExit(10000) | Out-Null }
        return [PSCustomObject]@{ Output = (Read-SharedText $outFile); Error = (Read-SharedText $errFile) }
    }
    finally {
        foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $saved[$name], 'Process') }
        Remove-Item -LiteralPath $work -Recurse -Force -ErrorAction SilentlyContinue
    }
}
function Test-McpInitialized([string]$Output) {
    return [regex]::IsMatch($Output, '"id"\s*:\s*1\b') -and $Output.IndexOf('"serverInfo"', [StringComparison]::Ordinal) -ge 0
}
Remove-LauncherFixtures
try {
    New-LauncherFixture $caretInstall
    New-LauncherFixture $portableInstall
    New-Item -ItemType Directory -Force -Path (Join-Path $caretInstall 'config'), $caller, $decoyHome | Out-Null
    [IO.File]::WriteAllText((Join-Path $caretInstall 'config\nexus-native.env.cmd'),
        "@echo off`r`nset `"NEXUS_HOME=$caretHome`"`r`nset `"NEXUS_REST_PORT=9123`"`r`n", [Text.Encoding]::ASCII)
    $caretLauncher = Join-Path $caretInstall 'nexus.cmd'

    # A configuration folder that pushd cannot enter: exit 1, message naming the file, program not
    # started. Only the pushd target of a copy of the built nexus.cmd differs.
    $builtNexus = Get-Content -Raw -LiteralPath $caretLauncher
    $mutatedSource = $builtNexus.Replace('pushd "%~dp0config"', 'pushd "%~dp0config-missing"')
    if ($mutatedSource -ceq $builtNexus) { throw 'nexus.cmd has no pushd "%~dp0config" line to mutate.' }
    $mutatedLauncher = Join-Path $caretInstall 'nexus-config-missing.cmd'
    [IO.File]::WriteAllText($mutatedLauncher, $mutatedSource, [Text.Encoding]::ASCII)
    foreach ($hidden in @($false, $true)) {
        New-Item -ItemType Directory -Force -Path $caretHome | Out-Null
        $failed = Invoke-FixtureLauncher $mutatedLauncher 'project add . s15-caret-probe --json' $hidden
        if ($failed.ExitCode -ne 1 -or $failed.Error.IndexOf('NEXUS: cannot load', [StringComparison]::Ordinal) -lt 0 -or
            $failed.Error.IndexOf('config\nexus-native.env.cmd', [StringComparison]::Ordinal) -lt 0) {
            throw "A launcher whose config folder cannot be entered must exit 1 and name the file (hidden console=$hidden): exit $($failed.ExitCode), $($failed.Error)"
        }
        if ((Test-Path -LiteralPath (Join-Path $caretHome 'nexus.db')) -or (Test-Path -LiteralPath (Join-Path $decoyHome 'nexus.db'))) {
            throw "A launcher whose config folder cannot be entered started the program (hidden console=$hidden)."
        }
    }

    # The project path is relative to the caller: the JSON projection does not print project roots,
    # and project add fails on a folder that does not exist where the program runs.
    $callerProject = Join-Path $caller 'caret-caller-project'
    New-Item -ItemType Directory -Force -Path $callerProject | Out-Null
    'probe' | Set-Content -LiteralPath (Join-Path $callerProject 'README.md') -Encoding ascii
    foreach ($hidden in @($false, $true)) {
        Remove-Item -LiteralPath $caretHome -Recurse -Force -ErrorAction SilentlyContinue
        New-Item -ItemType Directory -Force -Path $caretHome | Out-Null
        $label = "nexus.cmd in $caretInstall (hidden console=$hidden)"
        foreach ($arguments in @('project add .\caret-caller-project s15-caret-probe --json', 'project list --json')) {
            $run = Invoke-FixtureLauncher $caretLauncher $arguments $hidden
            $runErrors = Get-LauncherErrors $run.Error
            if ($run.ExitCode -ne 0 -or $runErrors -ne '') {
                throw "$label $arguments failed (exit $($run.ExitCode)): $($run.Output) $runErrors"
            }
        }
        if (-not (Test-Path -LiteralPath (Join-Path $caretHome 'nexus.db') -PathType Leaf)) {
            throw "$label did not keep its database under the configured NEXUS_HOME $caretHome"
        }
        if (Test-Path -LiteralPath (Join-Path $decoyHome 'nexus.db')) {
            throw "$label used the inherited NEXUS_HOME instead of config\nexus-native.env.cmd."
        }
        if (@(($run.Output | ConvertFrom-Json).projects | Where-Object { $_.name -ceq 's15-caret-probe' }).Count -ne 1) {
            throw "$label project list does not return the project registered by a previous process: $($run.Output)"
        }
    }

    # Native MCP entries in an install folder with a caret, then with a space. The entry the installer
    # writes (embedded java.exe, runner jar, NEXUS_HOME in env) starts NEXUS as a client starts it;
    # the cmd.exe /d /s /c <folder>\nexus-mcp.cmd entry does not: cmd.exe parses the path unquoted.
    New-LauncherFixture $spaceInstall
    foreach ($mcpInstall in @($caretInstall, $spaceInstall)) {
        Remove-Item -LiteralPath $caretHome -Recurse -Force -ErrorAction SilentlyContinue
        New-Item -ItemType Directory -Force -Path $caretHome | Out-Null
        $label = "native MCP entry in $mcpInstall"
        $mcp = Invoke-McpEntry (Join-Path $mcpInstall 'app\runtime\bin\java.exe') `
            @('--enable-native-access=ALL-UNNAMED', '-jar', (Join-Path $mcpInstall 'lib\nexus-mcp.jar')) `
            @{ NEXUS_HOME = $caretHome } $label
        if (-not (Test-McpInitialized $mcp.Output) -or (Get-LauncherErrors $mcp.Error) -ne '') {
            throw "$label did not answer initialize: $($mcp.Output) $(Get-LauncherErrors $mcp.Error)"
        }
        if (-not (Test-Path -LiteralPath (Join-Path $caretHome 'nexus.db') -PathType Leaf) -or
            (Test-Path -LiteralPath (Join-Path $decoyHome 'nexus.db'))) {
            throw "$label did not open the NEXUS_HOME of its env, $caretHome"
        }
        # Negative control: the cmd.exe entry of the same folder fails, so the probe is not vacuous.
        $viaCmd = Invoke-McpEntry 'cmd.exe' @('/d', '/s', '/c', (Join-Path $mcpInstall 'nexus-mcp.cmd')) @{} "cmd.exe MCP entry in $mcpInstall"
        if (Test-McpInitialized $viaCmd.Output) {
            throw "MCP entry probe is vacuous: cmd.exe /d /s /c must fail on $mcpInstall."
        }
    }

    # No configuration file (portable distribution): defaults, no message.
    foreach ($hidden in @($false, $true)) {
        $portable = Invoke-FixtureLauncher (Join-Path $portableInstall 'nexus.cmd') '--version --json' $hidden
        if ($portable.ExitCode -ne 0 -or (Get-LauncherErrors $portable.Error) -ne '' -or ($portable.Output | ConvertFrom-Json).version -ne $Version) {
            throw "nexus.cmd without configuration failed in $portableInstall (hidden console=$hidden, exit $($portable.ExitCode)): $($portable.Output) $($portable.Error)"
        }
    }
}
finally {
    Remove-LauncherFixtures
}

$root = Join-Path $repo 'target\installer-smoke'
# Accented profile and install folder (AUD-QUA-28). The default NEXUS_HOME lives under the test
# profile, whose U+0141 is outside code pages 1252 and 850. The install folder keeps to characters
# of the ANSI code page: the embedded Java runtime does not start from a folder outside it, and
# the ANSI bytes of a folder such as this one are already invalid in strict UTF-8.
$install = Join-Path $root ('Inst' + [char]0x00E0 + 'll' + [char]0x00E9 + ' H' + [char]0x00E9 + 'l' + [char]0x00E8 + 'ne')
$smokeProfile = Join-Path $root ('H' + [char]0x00E9 + 'l' + [char]0x00E8 + 'ne ' + [char]0x0141 + 'ukasz')
$data = Join-Path $root 'nexus-home'
Remove-Item -LiteralPath $root -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $install, $data, $smokeProfile | Out-Null
$sentinel = Join-Path $data 'preserve-me.txt'
'preserve' | Set-Content -LiteralPath $sentinel -Encoding ascii

# USERPROFILE points to the test profile for the installer and every launcher it installs:
# config\nexus-native.env.cmd sets NEXUS_HOME from it.
$savedUserProfile = $env:USERPROFILE
try {
    $env:USERPROFILE = $smokeProfile
    Write-Host '[smoke] an install folder outside the ANSI code page is refused before any file is copied'
    $refusedInstall = Join-Path $root ('Inst' + [char]0x00E0 + 'll' + [char]0x00E9 + ' ' + [char]0x0141 + 'ukasz')
    $refusedLog = Join-Path $root 'refused-setup.log'
    $refusedArguments = @('/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART', '/CURRENTUSER',
        "/DIR=`"$refusedInstall`"", "/LOG=`"$refusedLog`"")
    # Bounded wait: a refusal that waits on a modal box must fail the smoke, not hang the job.
    $refused = Start-Process -FilePath $Setup -ArgumentList $refusedArguments -PassThru
    $null = $refused.Handle  # keeps ExitCode readable under Windows PowerShell 5.1
    if (-not $refused.WaitForExit(180000)) {
        & taskkill.exe /PID $refused.Id /T /F | Out-Null
        throw 'Setup did not exit within 180 s on an install folder outside the ANSI code page (modal box in a silent install?).'
    }
    if ($refused.ExitCode -eq 0 -or (Test-Path -LiteralPath (Join-Path $refusedInstall 'app\nexus.exe'))) {
        throw "Setup accepted an install folder outside the ANSI code page: $refusedInstall"
    }
    $refusedText = [IO.File]::ReadAllText($refusedLog)
    Assert-TextContains -Text $refusedText -Needle 'absent de la page de code ANSI de Windows' `
        -Description 'install-folder refusal names the ANSI code page limit'

    Write-Host '[smoke] a remote HTTP Ollama URL of the previous installation is refused, or written with its exception'
    # The smoke installer restores the provider and the URL from its own key: the Ollama page is
    # skipped, as in a silent reinstall of the recommended profile.
    $smokeKey = 'HKCU:\Software\FTurleque\NEXUS-Smoke'
    $savedInsecureOllama = $env:NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA
    function Install-WithOllamaUrl([string]$Folder, [string]$Url, [string]$Exception, [string]$Provider = 'ollama') {
        if (-not (Test-Path -LiteralPath $smokeKey)) { New-Item -Path $smokeKey -Force | Out-Null }
        Set-ItemProperty -LiteralPath $smokeKey -Name 'SemanticProvider' -Value $Provider
        Set-ItemProperty -LiteralPath $smokeKey -Name 'OllamaBaseUrl' -Value $Url
        [Environment]::SetEnvironmentVariable('NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA', $Exception, 'Process')
        $log = Join-Path $root 'ollama-setup.log'
        $setupProcess = Start-Process -FilePath $Setup -PassThru -ArgumentList @('/VERYSILENT', '/SUPPRESSMSGBOXES',
            '/NORESTART', '/CURRENTUSER', "/DIR=`"$Folder`"", "/LOG=`"$log`"")
        $null = $setupProcess.Handle  # keeps ExitCode readable under Windows PowerShell 5.1
        if (-not $setupProcess.WaitForExit(300000)) {
            & taskkill.exe /PID $setupProcess.Id /T /F | Out-Null
            throw 'Setup did not exit within 300 s with an Ollama URL (modal box in a silent install?).'
        }
        return [PSCustomObject]@{ ExitCode = $setupProcess.ExitCode; Log = [IO.File]::ReadAllText($log) }
    }
    # The three files of a native install that carry the Ollama settings, each in its own syntax: the
    # URL is there, and the exception is there with the value true, or absent.
    function Assert-OllamaSettings([string]$Folder, [string]$Url, [bool]$Exception) {
        foreach ($file in @(
            @('config\nexus-native.env.cmd', 'set "{0}={1}"'),
            @('integrations\codex-desktop.mcp.toml', '{0} = "{1}"'),
            @('integrations\generic-mcp.json', '"{0}": "{1}"')
        )) {
            $text = [IO.File]::ReadAllText((Join-Path $Folder $file[0]))
            Assert-TextContains -Text $text -Needle ($file[1] -f 'NEXUS_OLLAMA_BASE_URL', $Url) -Description "Ollama URL $Url in $($file[0])"
            if ($Exception) {
                Assert-TextContains -Text $text -Needle ($file[1] -f 'NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA', 'true') `
                    -Description "Ollama exception in $($file[0])"
            }
            elseif ($text.Contains('NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA')) { throw "The Ollama exception is written for $Url in $($file[0])." }
        }
    }
    try {
        $remoteUrl = 'http://192.168.1.20:11434'
        $ollamaRefused = Join-Path $root 'ollama-refused'
        $refusal = Install-WithOllamaUrl $ollamaRefused $remoteUrl ''
        if ($refusal.ExitCode -eq 0 -or (Test-Path -LiteralPath $ollamaRefused)) {
            throw "Setup accepted a remote HTTP Ollama URL without the exception (exit $($refusal.ExitCode))."
        }
        Assert-TextContains -Text $refusal.Log -Needle 'NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true' `
            -Description 'Ollama refusal logged with the name of the exception'
        if ($refusal.Log.Contains($remoteUrl)) { throw 'The Ollama refusal repeats the URL in the setup log.' }

        $ollamaInstall = Join-Path $root 'ollama-accepted'
        if ((Install-WithOllamaUrl $ollamaInstall $remoteUrl 'true').ExitCode -ne 0) {
            throw 'Setup refused a remote HTTP Ollama URL although the exception is set.'
        }
        Assert-OllamaSettings $ollamaInstall $remoteUrl $true
        # The exception stays set in the environment: a loopback URL does not need it.
        if ((Install-WithOllamaUrl $ollamaInstall 'http://127.0.0.1:11434' 'true').ExitCode -ne 0) {
            throw 'Setup refused a loopback Ollama URL.'
        }
        Assert-OllamaSettings $ollamaInstall 'http://127.0.0.1:11434' $false

        # Ollama off: the URL is not used, but a refused one would still reach the files, where a double
        # quote closes set "..." and runs a command at each launch.
        foreach ($unsafeUrl in @('http://localhost:11434" & echo NEXUS-INJECTED & rem "', $remoteUrl)) {
            $replaced = Install-WithOllamaUrl $ollamaInstall $unsafeUrl '' ''
            if ($replaced.ExitCode -ne 0) { throw 'Setup with Ollama off must not stop on the URL of the previous installation.' }
            Assert-TextContains -Text $replaced.Log -Needle 'par l''URL locale par d' -Description 'replaced Ollama URL logged'
            if ($replaced.Log.Contains($unsafeUrl)) { throw 'The replacement of the Ollama URL repeats it in the setup log.' }
            Assert-OllamaSettings $ollamaInstall 'http://127.0.0.1:11434' $false
            $storedUrl = (Get-ItemProperty -LiteralPath $smokeKey).OllamaBaseUrl
            if ($storedUrl -cne 'http://127.0.0.1:11434') { throw "A refused Ollama URL is kept in the registry: $storedUrl" }
        }

        $ollamaUninstaller = Get-ChildItem -LiteralPath $ollamaInstall -Filter 'unins*.exe' -File | Select-Object -First 1
        $removal = Start-Process -FilePath $ollamaUninstaller.FullName -Wait -PassThru `
            -ArgumentList @('/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART')
        if ($removal.ExitCode -ne 0) { throw "Uninstall of the Ollama smoke failed with exit code $($removal.ExitCode)" }
    }
    finally {
        [Environment]::SetEnvironmentVariable('NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA', $savedInsecureOllama, 'Process')
        Remove-ItemProperty -LiteralPath $smokeKey -Name 'SemanticProvider', 'OllamaBaseUrl' -ErrorAction SilentlyContinue
    }

    $arguments = @(
        '/VERYSILENT',
        '/SUPPRESSMSGBOXES',
        '/NORESTART',
        '/CURRENTUSER',
        "/DIR=`"$install`""
    )
    $process = Start-Process -FilePath $Setup -ArgumentList $arguments -Wait -PassThru
    if ($process.ExitCode -ne 0) { throw "Setup smoke install failed with exit code $($process.ExitCode)" }

    foreach ($required in @(
        'nexus.cmd',
        'nexus-mcp.cmd',
        'nexus-assistant-clients.cmd',
        'app\nexus.exe',
        'app\runtime\bin\java.exe',
        'lib\nexus-cli.jar',
        'lib\nexus-mcp.jar',
        'lib\nexus-assistant-clients.jar',
        'config\nexus-native.env.cmd',
        'LICENSE',
        'THIRD_PARTY_NOTICES.txt',
        'SBOM.cdx.json'
    )) {
        if (-not (Test-Path -LiteralPath (Join-Path $install $required) -PathType Leaf)) {
            throw "Installed NEXUS is missing $required"
        }
    }

    foreach ($launcherName in @('nexus.cmd','nexus-mcp.cmd','nexus-rest.cmd','nexus-assistant-clients.cmd','nexus-docker.cmd','nexus-docker-mcp.cmd')) {
        $launcherPath = Join-Path $install $launcherName
        if (Test-Path -LiteralPath $launcherPath) {
            $launcherSource = Get-Content -Raw -LiteralPath $launcherPath
            Assert-TextContains -Text $launcherSource -Needle 'setlocal DisableDelayedExpansion' -Description "$launcherName disables delayed expansion"
        }
    }

    $previousHome = $env:NEXUS_HOME
    # The NEXUS command-line tools write UTF-8: read their output as such, the accented install
    # folder appears in the generated client commands.
    $previousOutputEncoding = [Console]::OutputEncoding
    try {
        $env:NEXUS_HOME = $data
        [Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
        $json = & (Join-Path $install 'nexus.cmd') '--version' '--json' | Out-String
        if ($LASTEXITCODE -ne 0) { throw "Installed NEXUS CLI failed with exit code $LASTEXITCODE" }
        $parsed = $json | ConvertFrom-Json
        if ($parsed.version -ne $Version) { throw "Installed version mismatch: $($parsed.version) != $Version" }

        $assistant = Join-Path $install 'nexus-assistant-clients.cmd'
        $assistantUsage = & $assistant | Out-String
        if ($LASTEXITCODE -ne 0 -or $assistantUsage -notmatch 'Usage:') {
            throw 'Installed assistant integration runner smoke failed.'
        }
        if ($assistantUsage -notmatch 'claude-cli') {
            throw 'Installed assistant integration runner does not advertise Claude CLI.'
        }
        if ($assistantUsage -notmatch 'codex-desktop') {
            throw 'Installed assistant integration runner does not advertise Codex Desktop.'
        }

        $javaExe = Join-Path $install 'app\runtime\bin\java.exe'
        $mcpJar = Join-Path $install 'lib\nexus-mcp.jar'

        $mcpProtocolSmoke = Join-Path $PSScriptRoot 'test-mcp-protocol.ps1'
        & $mcpProtocolSmoke -Exe $javaExe -LaunchArgs @('-jar', $mcpJar) -NexusHome $env:NEXUS_HOME -Label 'Native'

        $claudeCommand = & $assistant 'claude-cli' 'native' $javaExe $mcpJar 'command' | Out-String
        if ($LASTEXITCODE -ne 0 -or $claudeCommand -notmatch 'claude mcp add --scope user nexus --') {
            throw 'Installed Claude CLI integration generation smoke failed.'
        }
        if ($claudeCommand -notmatch [regex]::Escape($javaExe)) {
            throw 'Claude CLI integration does not target the bundled Java runtime.'
        }

        $codexToml = & $assistant 'codex-desktop' 'native' $javaExe $mcpJar 'toml' | Out-String
        if ($LASTEXITCODE -ne 0 -or $codexToml -notmatch '\[mcp_servers\.nexus\]') {
            throw 'Installed Codex Desktop TOML generation smoke failed.'
        }
        if ($codexToml -notmatch 'nexus-mcp\.jar') {
            throw 'Codex Desktop TOML does not target the NEXUS MCP runner.'
        }
    }
    finally {
        $env:NEXUS_HOME = $previousHome
        [Console]::OutputEncoding = $previousOutputEncoding
    }

    Write-Host '[smoke] accented profile and install folder: UTF-8 configuration files, NEXUS_HOME seen by nexus.cmd'
    $strictUtf8 = New-Object System.Text.UTF8Encoding($false, $true)
    $nativeEnvBytes = [IO.File]::ReadAllBytes((Join-Path $install 'config\nexus-native.env.cmd'))
    if (@($nativeEnvBytes | Where-Object { $_ -gt 127 }).Count -gt 0) {
        throw 'config\nexus-native.env.cmd must stay ASCII for the default NEXUS_HOME under an accented profile.'
    }
    $nativeEnvText = [Text.Encoding]::ASCII.GetString($nativeEnvBytes)
    Assert-TextContains -Text $nativeEnvText -Needle 'set "NEXUS_HOME=%USERPROFILE%\.nexus"' `
        -Description 'default NEXUS_HOME written as a USERPROFILE reference'
    # nexus.cmd registers a project, then a second process lists it: Java opens NEXUS_HOME under
    # the profile with U+0141 and keeps its state there. Each line runs in code page 850 and gives
    # the console back its code page.
    $expectedHome = Join-Path $smokeProfile '.nexus'
    $probeProject = Join-Path $root 'probe-project'
    New-Item -ItemType Directory -Force -Path $probeProject | Out-Null
    'probe' | Set-Content -LiteralPath (Join-Path $probeProject 'README.md') -Encoding ascii
    $callerPage = [Console]::OutputEncoding.CodePage
    $nexusCmd = Join-Path $install 'nexus.cmd'
    function Invoke-NexusCmdIn850([string]$Arguments) {
        $psi = New-Object System.Diagnostics.ProcessStartInfo($env:ComSpec,
            "/d /c `"chcp 850 >nul & call `"$nexusCmd`" $Arguments`"")
        $psi.UseShellExecute = $false
        $psi.RedirectStandardOutput = $true
        $psi.RedirectStandardError = $true
        $psi.StandardOutputEncoding = New-Object System.Text.UTF8Encoding($false)
        $process = [Diagnostics.Process]::Start($psi)
        $errorTask = $process.StandardError.ReadToEndAsync()
        $output = $process.StandardOutput.ReadToEnd()
        $process.WaitForExit()
        $exitCode = $process.ExitCode
        & $env:ComSpec /d /c "chcp $callerPage >nul"
        if ($exitCode -ne 0) {
            throw "nexus.cmd $Arguments failed in code page 850 under an accented profile (exit $exitCode): $output $($errorTask.Result)"
        }
        return $output
    }
    Invoke-NexusCmdIn850 "project add `"$probeProject`" s14-accented-probe --json" | Out-Null
    $listed = Invoke-NexusCmdIn850 'project list --json'
    if ($listed.IndexOf('s14-accented-probe', [StringComparison]::Ordinal) -lt 0) {
        throw "nexus.cmd project list does not return the project registered by a previous process: $listed"
    }
    if (-not (Test-Path -LiteralPath (Join-Path $expectedHome 'nexus.db') -PathType Leaf)) {
        throw "nexus.cmd did not keep its database under $expectedHome"
    }
    $strayHomes = @(Get-ChildItem -LiteralPath $root -Recurse -Directory -Force -Filter '.nexus' |
        Where-Object { $_.FullName -ne $expectedHome })
    if ($strayHomes.Count -gt 0) { throw "NEXUS storage created under an altered folder: $($strayHomes.FullName -join '; ')" }
    # ANSI bytes read in an OEM code page: e9 e8 become U+00DA U+00DE, UTF-8 bytes in
    # code page 1252 or 850 give U+00C3, U+00C2 or box-drawing characters.
    $altered = @(Get-ChildItem -LiteralPath $root -Recurse -Directory -Force |
        Where-Object { $_.Name -match '[\u00C2\u00C3\u00DA\u00DE\u251C\u2500-\u257F?]' })
    if ($altered.Count -gt 0) { throw "Folder with an altered name under $root`: $($altered.FullName -join '; ')" }

    $javaExe = Join-Path $install 'app\runtime\bin\java.exe'
    $integrations = Join-Path $install 'integrations'
    foreach ($fragment in @('codex-desktop.mcp.toml', 'generic-mcp.json', 'connect-codex-desktop.ps1')) {
        if (-not (Test-Path -LiteralPath (Join-Path $integrations $fragment) -PathType Leaf)) {
            throw "Smoke installer did not write integrations\$fragment"
        }
    }
    function Read-StrictUtf8NoBom([string]$Path) {
        $bytes = [IO.File]::ReadAllBytes($Path)
        if ($bytes.Length -ge 3 -and $bytes[0] -eq 0xEF -and $bytes[1] -eq 0xBB -and $bytes[2] -eq 0xBF) {
            throw "$Path must be UTF-8 without BOM."
        }
        return $strictUtf8.GetString($bytes)
    }
    $tomlText = Read-StrictUtf8NoBom (Join-Path $integrations 'codex-desktop.mcp.toml')
    $tomlCommand = [regex]::Match($tomlText, '(?m)^command = "(?<value>(?:[^"\\]|\\.)*)"')
    if (-not $tomlCommand.Success -or $tomlCommand.Groups['value'].Value.Replace('\\', '\') -cne $javaExe) {
        throw "codex-desktop.mcp.toml does not designate $javaExe`: $tomlText"
    }
    $genericJson = (Read-StrictUtf8NoBom (Join-Path $integrations 'generic-mcp.json')) | ConvertFrom-Json
    if ($genericJson.mcpServers.nexus.command -cne $javaExe) {
        throw "generic-mcp.json does not designate $javaExe`: $($genericJson.mcpServers.nexus.command)"
    }
    # The native entry carries NEXUS_HOME in env (here the default under the accented profile) and
    # starts NEXUS as a client does, from the install folder with a space and accents.
    $tomlEnv = [regex]::Match($tomlText, '(?m)^env = \{ NEXUS_HOME = "(?<value>(?:[^"\\]|\\.)*)"(?:, \w+ = "(?:[^"\\]|\\.)*")* \}\r?$')
    if (-not $tomlEnv.Success -or $tomlEnv.Groups['value'].Value.Replace('\\', '\') -cne $expectedHome) {
        throw "codex-desktop.mcp.toml does not pass NEXUS_HOME=$expectedHome in env: $tomlText"
    }
    $genericEntry = $genericJson.mcpServers.nexus
    if ($genericEntry.env.NEXUS_HOME -cne $expectedHome) {
        throw "generic-mcp.json does not pass NEXUS_HOME=$expectedHome in env: $($genericEntry.env | ConvertTo-Json -Compress)"
    }
    $genericEnvironment = @{}
    foreach ($property in $genericEntry.env.PSObject.Properties) { $genericEnvironment[$property.Name] = [string]$property.Value }
    $installedMcp = Invoke-McpEntry $genericEntry.command @($genericEntry.args) $genericEnvironment 'generic-mcp.json native entry' $root
    if (-not (Test-McpInitialized $installedMcp.Output)) {
        throw "The native entry of generic-mcp.json did not answer initialize: $($installedMcp.Output) $(Get-LauncherErrors $installedMcp.Error)"
    }

    # connect-codex-desktop.ps1 under Windows PowerShell 5.1 appends the fragment to an existing
    # .codex\config.toml of a test profile.
    $codexProfile = Join-Path $root 'codex-profile'
    $codexConfig = Join-Path $codexProfile '.codex\config.toml'
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $codexConfig) | Out-Null
    [IO.File]::WriteAllText($codexConfig, "model = `"probe`"`r`n", (New-Object System.Text.UTF8Encoding($false)))
    $env:USERPROFILE = $codexProfile
    try {
        & (Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe') -NoProfile -NonInteractive -ExecutionPolicy Bypass `
            -File (Join-Path $integrations 'connect-codex-desktop.ps1') | Out-Null
        $codexExit = $LASTEXITCODE
    }
    finally {
        $env:USERPROFILE = $smokeProfile
    }
    if ($codexExit -ne 0) { throw "connect-codex-desktop.ps1 failed with exit code $codexExit" }
    $codexText = Read-StrictUtf8NoBom $codexConfig
    if ($codexText.IndexOf([char]0xFFFD) -ge 0 -or $codexText.IndexOf($javaExe.Replace('\', '\\'), [StringComparison]::Ordinal) -lt 0) {
        throw "connect-codex-desktop.ps1 did not write the embedded Java path intact: $codexText"
    }
    if (-not $codexText.StartsWith('model = "probe"', [StringComparison]::Ordinal)) {
        throw 'connect-codex-desktop.ps1 did not keep the existing configuration.'
    }
}
finally {
    $env:USERPROFILE = $savedUserProfile
}

Write-Host '[smoke] generated client scripts read and write UTF-8, never rewrite an unreadable file, back up before rewriting'
# The smoke installer writes nexus-json.ps1 and the disconnect scripts (connect scripts need a
# detected client). The connect scripts call Add-NexusServerEntry exactly as the probe below does;
# every script runs under Windows PowerShell 5.1, the interpreter the installer uses.
$integrations = Join-Path $install 'integrations'
$jsonHelper = Join-Path $integrations 'nexus-json.ps1'
foreach ($generated in @(Get-ChildItem -LiteralPath $integrations -Filter '*.ps1' -File)) {
    $head = [IO.File]::ReadAllBytes($generated.FullName)
    if ($head.Length -lt 3 -or $head[0] -ne 0xEF -or $head[1] -ne 0xBB -or $head[2] -ne 0xBF) {
        throw "integrations\$($generated.Name) must be UTF-8 with BOM: Windows PowerShell 5.1 reads a BOM-less script in the ANSI code page."
    }
}
foreach ($generated in @('nexus-json.ps1', 'disconnect-claude-desktop.ps1', 'disconnect-copilot-jetbrains.ps1')) {
    if (-not (Test-Path -LiteralPath (Join-Path $integrations $generated) -PathType Leaf)) {
        throw "Installed NEXUS is missing integrations\$generated"
    }
}
$ps51 = Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe'
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
$clientHome = Join-Path $root 'client-profile'
$probeScript = Join-Path $root 'client-probe.ps1'
[IO.File]::WriteAllText($probeScript, @'
param([string]$Helper, [string]$Paths, [string]$Section, [string]$Mode)
$ErrorActionPreference = 'Stop'
. $Helper
$list = @($Paths -split '\|')
if ($Mode -eq 'remove') { Remove-NexusServerEntry $list $Section | Out-Null; exit 0 }
$e = [PSCustomObject]@{ command = 'cmd.exe'; args = @('/d', '/s', '/c', 'C:\NEXUS\nexus-mcp.cmd') }
$added = Add-NexusServerEntry $list $Section $e
if ($added -eq 0) { exit 20 }
exit 0
'@, [Text.Encoding]::ASCII)

# A failing script writes its exception on stderr: under Windows PowerShell 5.1, redirecting it
# with ErrorActionPreference Stop would throw here instead of returning the exit code.
function Invoke-ClientProbe([string[]]$Paths, [string]$Section, [string]$Mode = 'add') {
    $ErrorActionPreference = 'Continue'
    & $ps51 -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $probeScript `
        -Helper $jsonHelper -Paths ($Paths -join '|') -Section $Section -Mode $Mode *> $null
    return $LASTEXITCODE
}
function Invoke-InstalledScript([string]$Name) {
    $ErrorActionPreference = 'Continue'
    $script:installedOutput = (& $ps51 -NoProfile -NonInteractive -ExecutionPolicy Bypass -File (Join-Path $integrations $Name) *>&1 | Out-String)
    return $LASTEXITCODE
}
function Write-ClientFile([string]$Path, [string]$Content) {
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $Path) | Out-Null
    [IO.File]::WriteAllText($Path, $Content, $utf8NoBom)
}
function Read-ClientFile([string]$Path) { return ([IO.File]::ReadAllText($Path, $utf8NoBom) | ConvertFrom-Json) }
function Assert-BytesUnchanged([string]$Path, [byte[]]$Expected, [string]$Description) {
    $actual = [IO.File]::ReadAllBytes($Path)
    if ([Convert]::ToBase64String($actual) -ne [Convert]::ToBase64String($Expected)) {
        throw "Client configuration rewritten: $Description"
    }
}
function Get-NexusSideFiles([string]$Path) {
    return @(Get-ChildItem -LiteralPath (Split-Path -Parent $Path) -File |
        Where-Object { $_.Name -like ((Split-Path -Leaf $Path) + '.nexus-*') })
}

$savedClientProfile = @{ APPDATA = $env:APPDATA; LOCALAPPDATA = $env:LOCALAPPDATA }
Remove-Item -LiteralPath $clientHome -Recurse -Force -ErrorAction SilentlyContinue
try {
    $env:APPDATA = Join-Path $clientHome 'Roaming'
    $env:LOCALAPPDATA = Join-Path $clientHome 'Local'
    $accented = 'C:\Users\H' + [char]0x00E9 + 'l' + [char]0x00E8 + 'ne\outil.exe'
    $outilJson = '{"mcpServers":{"outil":{"command":"' + $accented.Replace('\', '\\') + '","args":[]}}}'
    $claudeCfg = Join-Path $env:APPDATA 'Claude\claude_desktop_config.json'

    # UTF-8 without BOM, accented path in another entry: connect, then uninstall.
    Write-ClientFile $claudeCfg $outilJson
    $original = [IO.File]::ReadAllBytes($claudeCfg)
    if ((Invoke-ClientProbe @($claudeCfg) 'mcpServers') -ne 0) { throw 'Client connection failed on a valid UTF-8 configuration.' }
    $connected = Read-ClientFile $claudeCfg
    if ($connected.mcpServers.outil.command -cne $accented) { throw "Connection altered another entry: $($connected.mcpServers.outil.command)" }
    if ($null -eq $connected.mcpServers.PSObject.Properties['nexus']) { throw 'Connection did not add the nexus entry.' }
    $backups = @(Get-NexusSideFiles $claudeCfg)
    if ($backups.Count -ne 1 -or $backups[0].Name -notmatch '\.nexus-backup-\d{14}(-\d+)?$') { throw 'Connection did not keep exactly one dated backup.' }
    Assert-BytesUnchanged $backups[0].FullName $original 'the backup must hold the original bytes'
    if ((Invoke-ClientProbe @($claudeCfg) 'mcpServers') -ne 20) { throw 'A second connection must exit 20 without rewriting.' }
    if (@(Get-NexusSideFiles $claudeCfg).Count -ne 1) { throw 'An idempotent connection created another backup or a temporary file.' }
    if ((Invoke-InstalledScript 'disconnect-claude-desktop.ps1') -ne 0) { throw 'disconnect-claude-desktop.ps1 failed on a valid configuration.' }
    $disconnected = Read-ClientFile $claudeCfg
    if ($null -ne $disconnected.mcpServers.PSObject.Properties['nexus']) { throw 'Uninstall did not remove the nexus entry.' }
    if ($disconnected.mcpServers.outil.command -cne $accented) { throw "Uninstall altered another entry: $($disconnected.mcpServers.outil.command)" }

    # Invalid JSON: non-zero exit, original bytes, no backup or temporary file, on connect and uninstall.
    Remove-Item -LiteralPath $clientHome -Recurse -Force
    Write-ClientFile $claudeCfg '{"mcpServers": {'
    $invalid = [IO.File]::ReadAllBytes($claudeCfg)
    if ((Invoke-ClientProbe @($claudeCfg) 'mcpServers') -eq 0) { throw 'Connection must fail on invalid JSON.' }
    Assert-BytesUnchanged $claudeCfg $invalid 'invalid JSON on connect'
    if ((Invoke-InstalledScript 'disconnect-claude-desktop.ps1') -eq 0) { throw 'Uninstall must report invalid JSON.' }
    Assert-BytesUnchanged $claudeCfg $invalid 'invalid JSON on uninstall'
    if ($installedOutput.IndexOf("NEXUS: Invalid JSON: $claudeCfg", [StringComparison]::Ordinal) -lt 0) {
        throw "Uninstall does not name the unreadable file: $installedOutput"
    }
    foreach ($shape in @('{"mcpServers":[{"x":1}]}', '{"mcpServers":"text"}')) {
        Write-ClientFile $claudeCfg $shape
        $shapeBytes = [IO.File]::ReadAllBytes($claudeCfg)
        if ((Invoke-ClientProbe @($claudeCfg) 'mcpServers') -eq 0) { throw "Connection must fail on a non-object section: $shape" }
        Assert-BytesUnchanged $claudeCfg $shapeBytes "non-object section $shape"
    }
    if (@(Get-NexusSideFiles $claudeCfg).Count -ne 0) { throw 'A failed read left a backup or a temporary file.' }

    # Two Claude Desktop configurations, one invalid: connection checks both before writing either.
    $storeCfg = Join-Path $env:LOCALAPPDATA 'Packages\Claude_probe\LocalCache\Roaming\Claude\claude_desktop_config.json'
    Write-ClientFile $storeCfg '{"mcpServers": {'
    Write-ClientFile $claudeCfg '{"mcpServers":{"autre":{"command":"autre.exe","args":[]}}}'
    $storeBytes = [IO.File]::ReadAllBytes($storeCfg)
    $claudeBytes = [IO.File]::ReadAllBytes($claudeCfg)
    if ((Invoke-ClientProbe @($storeCfg, $claudeCfg) 'mcpServers') -eq 0) {
        throw 'Connection must fail when the first configuration is invalid.'
    }
    Assert-BytesUnchanged $storeCfg $storeBytes 'first configuration invalid'
    Assert-BytesUnchanged $claudeCfg $claudeBytes 'configuration following an invalid one'
    Write-ClientFile $storeCfg $outilJson
    Write-ClientFile $claudeCfg '{"mcpServers": {'
    $storeBytes = [IO.File]::ReadAllBytes($storeCfg)
    $claudeBytes = [IO.File]::ReadAllBytes($claudeCfg)
    if ((Invoke-ClientProbe @($storeCfg, $claudeCfg) 'mcpServers') -eq 0) {
        throw 'Connection must fail when the second configuration is invalid.'
    }
    Assert-BytesUnchanged $storeCfg $storeBytes 'valid configuration preceding an invalid one'
    Assert-BytesUnchanged $claudeCfg $claudeBytes 'second configuration invalid after a valid first one'

    # Uninstall goes past an unreadable configuration: the readable one loses its nexus entry.
    Write-ClientFile $storeCfg '{"mcpServers": {'
    Write-ClientFile $claudeCfg '{"mcpServers":{"nexus":{"command":"cmd.exe","args":[]},"autre":{"command":"autre.exe","args":[]}}}'
    $storeBytes = [IO.File]::ReadAllBytes($storeCfg)
    if ((Invoke-InstalledScript 'disconnect-claude-desktop.ps1') -eq 0) { throw 'Uninstall must report the unreadable configuration.' }
    Assert-BytesUnchanged $storeCfg $storeBytes 'unreadable configuration on uninstall'
    $remaining = Read-ClientFile $claudeCfg
    if ($null -ne $remaining.mcpServers.PSObject.Properties['nexus'] -or $remaining.mcpServers.autre.command -cne 'autre.exe') {
        throw 'Uninstall did not remove the nexus entry of the readable configuration that follows an unreadable one.'
    }

    # Copilot JetBrains: backup beside mcp.json, valid final JSON, removal by the uninstall script.
    $jetbrainsCfg = Join-Path $env:LOCALAPPDATA 'github-copilot\intellij\mcp.json'
    Write-ClientFile $jetbrainsCfg '{"servers":{"outil":{"type":"stdio","command":"outil.exe","args":[]}}}'
    $jetbrainsBytes = [IO.File]::ReadAllBytes($jetbrainsCfg)
    if ((Invoke-ClientProbe @($jetbrainsCfg) 'servers') -ne 0) { throw 'Copilot JetBrains connection failed.' }
    $jetbrainsBackups = @(Get-NexusSideFiles $jetbrainsCfg | Where-Object { $_.Name -match '\.nexus-backup-\d{14}(-\d+)?$' })
    if ($jetbrainsBackups.Count -ne 1) { throw 'Copilot JetBrains connection did not keep a backup of mcp.json.' }
    Assert-BytesUnchanged $jetbrainsBackups[0].FullName $jetbrainsBytes 'mcp.json backup'
    if ($null -eq (Read-ClientFile $jetbrainsCfg).servers.PSObject.Properties['nexus']) { throw 'mcp.json did not receive the nexus entry.' }
    if ((Invoke-InstalledScript 'disconnect-copilot-jetbrains.ps1') -ne 0) { throw 'disconnect-copilot-jetbrains.ps1 failed.' }
    $jetbrainsFinal = Read-ClientFile $jetbrainsCfg
    if ($null -ne $jetbrainsFinal.servers.PSObject.Properties['nexus'] -or $jetbrainsFinal.servers.outil.command -cne 'outil.exe') {
        throw 'Copilot JetBrains uninstall did not restore the other entries only.'
    }

    # A failed replacement (file held open without delete sharing) leaves the original in place.
    Write-ClientFile $jetbrainsCfg '{"servers":{}}'
    $lockedBytes = [IO.File]::ReadAllBytes($jetbrainsCfg)
    $lock = [IO.File]::Open($jetbrainsCfg, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::Read)
    try { $lockedExit = Invoke-ClientProbe @($jetbrainsCfg) 'servers' } finally { $lock.Dispose() }
    if ($lockedExit -eq 0) { throw 'Connection must fail when the configuration cannot be replaced.' }
    Assert-BytesUnchanged $jetbrainsCfg $lockedBytes 'failed replacement'
    if (@(Get-NexusSideFiles $jetbrainsCfg | Where-Object { $_.Name -like '*.tmp' }).Count -ne 0) {
        throw 'A failed replacement left its temporary file.'
    }
}
finally {
    foreach ($name in $savedClientProfile.Keys) { [Environment]::SetEnvironmentVariable($name, $savedClientProfile[$name], 'Process') }
    Remove-Item -LiteralPath $clientHome -Recurse -Force -ErrorAction SilentlyContinue
}

$uninstaller = Get-ChildItem -LiteralPath $install -Filter 'unins*.exe' -File | Select-Object -First 1
if ($null -eq $uninstaller) { throw 'Inno Setup uninstaller was not installed.' }
$uninstallProcess = Start-Process -FilePath $uninstaller.FullName -ArgumentList @('/VERYSILENT','/SUPPRESSMSGBOXES','/NORESTART') -Wait -PassThru
if ($uninstallProcess.ExitCode -ne 0) { throw "Setup smoke uninstall failed with exit code $($uninstallProcess.ExitCode)" }
Start-Sleep -Milliseconds 500
if (Test-Path -LiteralPath (Join-Path $install 'app\nexus.exe')) {
    throw 'NEXUS executable still exists after uninstall.'
}
if (-not (Test-Path -LiteralPath $sentinel -PathType Leaf)) {
    throw 'NEXUS_HOME user data was deleted by uninstall.'
}

Write-Host 'NEXUS Windows installer hardened source + pinned prerequisite provenance + install/CLI/MCP/Claude/Codex payload/uninstall smoke PASS' -ForegroundColor Green
Remove-Item -LiteralPath $root -Recurse -Force -ErrorAction SilentlyContinue
# The client smoke expects failing exit codes from the scripts it runs; GitHub's powershell shell
# ends the step with `exit $LASTEXITCODE`, so the script states its own success.
exit 0
