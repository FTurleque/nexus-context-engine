[CmdletBinding()]
param([string]$IsccPath = '')

# Runs the Ollama URL rule of the Windows wizard on the table of cases that
# OllamaEndpointResolverTest applies to the runtime rule. The Pascal functions are extracted from
# the installer template and compiled into a probe that installs nothing: InitializeSetup writes
# the verdicts and stops the setup.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if ($env:OS -ne 'Windows_NT') { throw 'Ollama endpoint policy test is Windows-only.' }

$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
$template = Join-Path $repo 'packaging\windows\nexus-installer.iss.template'
$table = Join-Path $repo 'core\src\test\resources\ollama\endpoint-policy-cases.tsv'
if ([string]::IsNullOrWhiteSpace($IsccPath)) {
    $IsccPath = (& (Join-Path $PSScriptRoot 'ensure-inno-setup.ps1') | Select-Object -Last 1)
}
if (-not (Test-Path -LiteralPath $IsccPath -PathType Leaf)) { throw "ISCC.exe not found: $IsccPath" }

$utf8 = New-Object System.Text.UTF8Encoding($false)
$source = [IO.File]::ReadAllText($template, $utf8)
$ruleMatch = [regex]::Match($source,
    '(?s)function IsAsciiDigit\(C: Char\): Boolean;.*?function OllamaUrlRefusal\(Url: String; AllowInsecure: Boolean\): String;.*?\r?\nend;')
if (-not $ruleMatch.Success) { throw 'The installer template does not hold the Ollama URL rule (IsAsciiDigit to OllamaUrlRefusal).' }
$rule = $ruleMatch.Value

$rows = @([IO.File]::ReadAllLines($table, $utf8))
if ($rows[0] -cne "url`texception`tverdict") { throw "Unexpected header in ${table}: $($rows[0])" }
$cases = @($rows | Select-Object -Skip 1 | ForEach-Object {
    $columns = $_.Split("`t")
    if ($columns.Count -ne 3 -or $columns[1] -cnotmatch '^(true|false)$' -or $columns[2] -cnotmatch '^(accept|refuse)$') {
        throw "Malformed case in ${table}: $_"
    }
    [pscustomobject]@{ Url = $columns[0]; Exception = $columns[1]; Verdict = $columns[2] }
})
if ($cases.Count -eq 0) { throw "No case in $table" }

$work = Join-Path $repo 'target\ollama-endpoint-policy'
Remove-Item -LiteralPath $work -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $work | Out-Null

$probeHead = @'
[Setup]
AppId=NEXUS-Ollama-Endpoint-Policy-Probe
AppName=NEXUS Ollama endpoint policy probe
AppVersion=1.0
CreateAppDir=no
Uninstallable=no
PrivilegesRequired=lowest
DisableWelcomePage=yes
OutputDir=.
OutputBaseFilename=@@NAME@@

[Code]

'@
$probeTail = @'


function InitializeSetup(): Boolean;
var
  Cases, Results: TArrayOfString;
  I, Separator: Integer;
  Url, Refusal: String;
begin
  Result := False;
  if not LoadStringsFromFile(ExpandConstant('{param:cases}'), Cases) then exit;
  SetArrayLength(Results, GetArrayLength(Cases));
  for I := 0 to GetArrayLength(Cases) - 1 do
  begin
    Separator := Pos(#9, Cases[I]);
    Url := Copy(Cases[I], 1, Separator - 1);
    Refusal := OllamaUrlRefusal(Url, Copy(Cases[I], Separator + 1, Length(Cases[I])) = 'true');
    if Refusal = '' then Results[I] := 'accept' else Results[I] := 'refuse' + #9 + Refusal;
  end;
  SaveStringsToUTF8FileWithoutBOM(ExpandConstant('{param:results}'), Results, False);
end;
'@

# Returns one 'accept' or 'refuse<TAB>message' line per case.
function Get-WizardVerdict([string]$Name, [string]$Rule) {
    $script = Join-Path $work "$Name.iss"
    [IO.File]::WriteAllText($script, $probeHead.Replace('@@NAME@@', $Name) + $Rule + $probeTail, $utf8)
    $compilation = & $IsccPath /Qp $script 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0) { throw "ISCC failed on ${Name}: $compilation" }
    $casesFile = Join-Path $work "$Name.cases"
    $resultsFile = Join-Path $work "$Name.results"
    [IO.File]::WriteAllLines($casesFile, [string[]]@($cases | ForEach-Object { "$($_.Url)`t$($_.Exception)" }), $utf8)
    $process = Start-Process -FilePath (Join-Path $work "$Name.exe") -Wait -PassThru -ArgumentList @(
        '/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART', '/CURRENTUSER',
        "`"/cases=$casesFile`"", "`"/results=$resultsFile`"")
    # 1: InitializeSetup returned False, so nothing was installed.
    if ($process.ExitCode -ne 1) { throw "Probe $Name returned $($process.ExitCode) instead of 1." }
    if (-not (Test-Path -LiteralPath $resultsFile -PathType Leaf)) { throw "Probe $Name wrote no verdict." }
    $verdicts = @([IO.File]::ReadAllLines($resultsFile, $utf8))
    if ($verdicts.Count -ne $cases.Count) { throw "Probe $Name wrote $($verdicts.Count) verdicts for $($cases.Count) cases." }
    return $verdicts
}

function Get-PolicyDivergence([string[]]$Verdicts) {
    for ($i = 0; $i -lt $cases.Count; $i++) {
        $actual = $Verdicts[$i].Split("`t")[0]
        if ($actual -cne $cases[$i].Verdict) {
            "$($cases[$i].Url) (exception $($cases[$i].Exception)): runtime $($cases[$i].Verdict), wizard $actual"
        }
    }
}

try {
    $verdicts = @(Get-WizardVerdict 'wizard' $rule)
    $divergences = @(Get-PolicyDivergence $verdicts)
    if ($divergences.Count -gt 0) {
        throw "The wizard and the runtime disagree on an Ollama URL:`n$($divergences -join "`n")"
    }

    # A refusal never repeats the URL, which may hold a password; the refusal the exception lifts
    # names HTTPS and the variable.
    for ($i = 0; $i -lt $cases.Count; $i++) {
        if ($cases[$i].Verdict -ceq 'accept') { continue }
        $message = $verdicts[$i].Split("`t")[1]
        $lifted = @($cases | Where-Object {
            $_.Url -ceq $cases[$i].Url -and $_.Exception -ceq 'true' -and $_.Verdict -ceq 'accept' }).Count -gt 0
        $authority = $cases[$i].Url -replace '^[A-Za-z]+://', ''
        if ($message.Contains('FAKE') -or ($authority -and $message.Contains($authority))) {
            throw "The refusal of $($cases[$i].Url) repeats the URL: $message"
        }
        if ($lifted -ne ($message.Contains('HTTPS') -and $message.Contains('NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true'))) {
            throw "The refusal of $($cases[$i].Url) must name HTTPS and the variable only when the exception lifts it: $message"
        }
    }

    # Negative control: the loopback rule that accepts any host starting with 127. is reported.
    $faulty = $rule.Replace("((Copy(Host, 1, 4) = '127.') and IsIpv4Address(Host))", "(Copy(Host, 1, 4) = '127.')")
    if ($faulty -ceq $rule) { throw 'Policy mutation did not apply: loopback IPv4 check.' }
    $reported = @(Get-PolicyDivergence @(Get-WizardVerdict 'faulty' $faulty))
    if (@($reported | Where-Object { $_ -like 'http://127.evil.example (exception false)*' }).Count -ne 1) {
        throw "Policy comparison is vacuous: the faulty rule must be reported on http://127.evil.example. Reported: $($reported -join '; ')"
    }

    Write-Host "NEXUS Ollama endpoint policy: wizard and runtime agree on $($cases.Count) cases PASS" -ForegroundColor Green
}
finally {
    Remove-Item -LiteralPath $work -Recurse -Force -ErrorAction SilentlyContinue
}
