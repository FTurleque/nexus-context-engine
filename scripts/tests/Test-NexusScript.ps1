[CmdletBinding()]
param()

# Tests du module scripts/lib/NexusScript.psm1 sur des wrappers Maven factices :
# aucun Maven reel n'est telecharge ni execute.

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$modulePath = Join-Path $PSScriptRoot '..\lib\NexusScript.psm1'
Import-Module $modulePath -Force

$isWindowsHost = $env:OS -eq 'Windows_NT'
$workRoot = Join-Path ([System.IO.Path]::GetTempPath()) ("nexus-script-tests-" + [guid]::NewGuid().ToString('N'))
$failures = New-Object System.Collections.Generic.List[string]
$savedCi = $env:CI
$savedGithubActions = $env:GITHUB_ACTIONS
$savedPath = $env:PATH

function Write-FakeMaven {
    param(
        [Parameter(Mandatory = $true)][string]$Directory,
        [Parameter(Mandatory = $true)][string]$BaseName,
        [Parameter(Mandatory = $true)][int]$VersionExitCode,
        [Parameter(Mandatory = $true)][int]$RunExitCode
    )

    New-Item -ItemType Directory -Force -Path $Directory | Out-Null
    if ($isWindowsHost) {
        $lines = @(
            '@echo off',
            'if "%~1"=="--version" (',
            '  echo Apache Maven factice',
            "  exit /b $VersionExitCode",
            ')',
            "exit /b $RunExitCode"
        )
        $file = Join-Path $Directory "$BaseName.cmd"
        [System.IO.File]::WriteAllText($file, (($lines -join "`r`n") + "`r`n"), [System.Text.Encoding]::ASCII)
    }
    else {
        $lines = @(
            '#!/bin/sh',
            'if [ "$1" = "--version" ]; then',
            '  echo "Apache Maven factice"',
            "  exit $VersionExitCode",
            'fi',
            "exit $RunExitCode"
        )
        $file = Join-Path $Directory $BaseName
        [System.IO.File]::WriteAllText($file, (($lines -join "`n") + "`n"), [System.Text.Encoding]::ASCII)
        & chmod +x $file
    }
}

function Write-FakeJava {
    param(
        [Parameter(Mandatory = $true)][string]$Directory,
        [Parameter(Mandatory = $true)][int]$ExitCode,
        [string]$Setting = 'java.vendor = Example'
    )

    New-Item -ItemType Directory -Force -Path $Directory | Out-Null
    if ($isWindowsHost) {
        $lines = @('@echo off', "echo     $Setting 1>&2", 'echo openjdk version "21.0.4" 2024-07-16 1>&2', "exit /b $ExitCode")
        $file = Join-Path $Directory 'java.cmd'
        [System.IO.File]::WriteAllText($file, (($lines -join "`r`n") + "`r`n"), [System.Text.Encoding]::ASCII)
    }
    else {
        $lines = @('#!/bin/sh', "echo '    $Setting' 1>&2", 'echo "openjdk version \"21.0.4\" 2024-07-16" 1>&2', "exit $ExitCode")
        $file = Join-Path $Directory 'java'
        [System.IO.File]::WriteAllText($file, (($lines -join "`n") + "`n"), [System.Text.Encoding]::ASCII)
        & chmod +x $file
    }
    return $file
}

function Assert-Throws {
    param(
        [Parameter(Mandatory = $true)][scriptblock]$Body,
        [Parameter(Mandatory = $true)][string]$MessagePattern
    )

    $thrown = $null
    try {
        & $Body
    }
    catch {
        $thrown = $_.Exception.Message
    }
    if ($null -eq $thrown) {
        throw 'aucune exception levee'
    }
    if ($thrown -notmatch $MessagePattern) {
        throw "message inattendu : $thrown"
    }
}

function Set-ContinuousIntegration([bool]$Enabled) {
    if ($Enabled) {
        $env:CI = 'true'
    }
    else {
        Remove-Item Env:CI -ErrorAction SilentlyContinue
        Remove-Item Env:GITHUB_ACTIONS -ErrorAction SilentlyContinue
    }
}

function Invoke-TestCase {
    param(
        [Parameter(Mandatory = $true)][string]$Name,
        [Parameter(Mandatory = $true)][scriptblock]$Body
    )

    try {
        & $Body
        Write-Host "PASS $Name"
    }
    catch {
        $failures.Add("$Name : $($_.Exception.Message)")
        Write-Host "FAIL $Name : $($_.Exception.Message)"
    }
}

try {
    Invoke-TestCase 'wrapper present : Maven execute par le wrapper' {
        $root = Join-Path $workRoot 'wrapper-ok'
        Write-FakeMaven -Directory $root -BaseName 'mvnw' -VersionExitCode 0 -RunExitCode 0
        Set-ContinuousIntegration $true
        Invoke-Maven -RepositoryRoot $root -Arguments @('-q', 'package')
    }

    Invoke-TestCase 'wrapper en echec avec CI definie : exception sans repli' {
        $root = Join-Path $workRoot 'wrapper-broken'
        Write-FakeMaven -Directory $root -BaseName 'mvnw' -VersionExitCode 7 -RunExitCode 0
        $fallbackBin = Join-Path $workRoot 'fallback-bin-ci'
        Write-FakeMaven -Directory $fallbackBin -BaseName 'mvn' -VersionExitCode 0 -RunExitCode 0
        $env:PATH = $fallbackBin + [System.IO.Path]::PathSeparator + $savedPath
        Set-ContinuousIntegration $true
        $thrown = $null
        try {
            Invoke-Maven -RepositoryRoot $root -Arguments @('package')
        }
        catch {
            $thrown = $_.Exception.Message
        }
        finally {
            $env:PATH = $savedPath
        }
        if ($null -eq $thrown) {
            throw 'aucune exception levee alors que le wrapper est en echec en CI'
        }
        if ($thrown -notmatch 'exige le Maven Wrapper verifie') {
            throw "message inattendu : $thrown"
        }
    }

    Invoke-TestCase 'code retour Maven non nul propage' {
        $root = Join-Path $workRoot 'maven-fails'
        Write-FakeMaven -Directory $root -BaseName 'mvnw' -VersionExitCode 0 -RunExitCode 3
        Set-ContinuousIntegration $true
        $exception = $null
        try {
            Invoke-Maven -RepositoryRoot $root -Arguments @('verify')
        }
        catch {
            $exception = $_.Exception
        }
        if ($null -eq $exception) {
            throw 'aucune exception levee pour un code Maven non nul'
        }
        if ($exception.Data['ExitCode'] -ne 3) {
            throw "code propage inattendu : $($exception.Data['ExitCode'])"
        }
        if ($exception.Message -notmatch 'code 3') {
            throw "message inattendu : $($exception.Message)"
        }
    }

    Invoke-TestCase 'wrapper absent hors CI : repli averti sur le Maven installe' {
        $root = Join-Path $workRoot 'wrapper-missing'
        New-Item -ItemType Directory -Force -Path $root | Out-Null
        $fallbackBin = Join-Path $workRoot 'fallback-bin-local'
        Write-FakeMaven -Directory $fallbackBin -BaseName 'mvn' -VersionExitCode 0 -RunExitCode 0
        $env:PATH = $fallbackBin + [System.IO.Path]::PathSeparator + $savedPath
        Set-ContinuousIntegration $false
        try {
            $warnings = $null
            Invoke-Maven -RepositoryRoot $root -Arguments @('package') -WarningVariable warnings -WarningAction SilentlyContinue
        }
        finally {
            $env:PATH = $savedPath
        }
        if (@($warnings | Where-Object { "$_" -match 'Repli local' }).Count -ne 1) {
            throw 'le repli local doit emettre un avertissement'
        }
    }

    Invoke-TestCase 'Resolve-AbsolutePath : chemin relatif resolu contre la base' {
        $base = [System.IO.Path]::GetFullPath($workRoot)
        $resolved = Resolve-AbsolutePath -Path 'a/b.json' -BasePath $base
        $expected = [System.IO.Path]::GetFullPath((Join-Path $base 'a/b.json'))
        if ($resolved -ne $expected) {
            throw "attendu $expected, obtenu $resolved"
        }
    }

    Invoke-TestCase 'Get-JavaMajorVersion : versions 21, 17, 24 et ancien format 1.8' {
        if ((Get-JavaMajorVersion -VersionText 'openjdk version "21.0.4" 2024-07-16') -ne 21) { throw 'Java 21 non reconnu' }
        if ((Get-JavaMajorVersion -VersionText 'openjdk version "17.0.9" 2023-10-17') -ne 17) { throw 'Java 17 non reconnu' }
        if ((Get-JavaMajorVersion -VersionText 'openjdk version "24" 2025-03-18') -ne 24) { throw 'Java 24 non reconnu' }
        if ((Get-JavaMajorVersion -VersionText 'java version "1.8.0_392"') -ne 1) { throw 'ancien format 1.8 non lu' }
    }

    Invoke-TestCase 'Get-JavaMajorVersion : texte mal forme rend $null' {
        if ($null -ne (Get-JavaMajorVersion -VersionText 'aucune version ici')) { throw 'attendu $null' }
        if ($null -ne (Get-JavaMajorVersion -VersionText 'openjdk version abc')) { throw 'attendu $null' }
    }

    Invoke-TestCase 'Get-JavaVersionText : texte de java -version, ou $null si l executable echoue' {
        $okJava = Write-FakeJava -Directory (Join-Path $workRoot 'java-ok') -ExitCode 0
        $text = Get-JavaVersionText -JavaExecutable $okJava
        if ($text -notmatch 'openjdk version "21\.0\.4"') { throw "texte inattendu : $text" }
        if ((Get-JavaMajorVersion -VersionText $text) -ne 21) { throw 'version majeure inattendue' }
        $failingJava = Write-FakeJava -Directory (Join-Path $workRoot 'java-ko') -ExitCode 3
        $exitCode = 0
        if ($null -ne (Get-JavaVersionText -JavaExecutable $failingJava -ExitCode ([ref]$exitCode))) { throw 'attendu $null pour un code de sortie non nul' }
        if ($exitCode -ne 3) { throw "code de sortie attendu 3, obtenu $exitCode" }
    }

    Invoke-TestCase 'Measure-Quality : reponse sans cle results, echec explicite qui nomme la cle' {
        $fakeJar = Join-Path $workRoot 'fake-cli.jar'
        Set-Content -LiteralPath $fakeJar -Value 'x'
        $queries = @([pscustomobject]@{ Query = 'q'; Relevant = @('a.md') })
        $fakeDirectory = Join-Path $workRoot 'java-json'
        New-Item -ItemType Directory -Force -Path $fakeDirectory | Out-Null
        if ($isWindowsHost) {
            $lines = @('@echo off', 'echo {"command":"search"}', 'exit /b 0')
            [System.IO.File]::WriteAllText((Join-Path $fakeDirectory 'java.cmd'), (($lines -join "`r`n") + "`r`n"), [System.Text.Encoding]::ASCII)
        }
        else {
            $lines = @('#!/bin/sh', 'echo ''{"command":"search"}''', 'exit 0')
            $file = Join-Path $fakeDirectory 'java'
            [System.IO.File]::WriteAllText($file, (($lines -join "`n") + "`n"), [System.Text.Encoding]::ASCII)
            & chmod +x $file
        }
        $previousPath = $env:PATH
        try {
            $env:PATH = $fakeDirectory + [System.IO.Path]::PathSeparator + $previousPath
            Assert-Throws -MessagePattern "cle 'results'" -Body {
                Measure-Quality -CliJar $fakeJar -ProjectName 'p' -Queries $queries -TopK 3
            }
        }
        finally {
            $env:PATH = $previousPath
        }
    }

    Invoke-TestCase 'Remove-NexusBuildOutput : chemin absent et dossier supprimable' {
        $absent = Join-Path $workRoot 'output-absent'
        Remove-NexusBuildOutput -LiteralPath $absent -Recurse
        $directory = Join-Path $workRoot 'output-removable'
        New-Item -ItemType Directory -Force -Path (Join-Path $directory 'sub') | Out-Null
        Set-Content -LiteralPath (Join-Path $directory 'sub/file.txt') -Value 'x'
        $single = Join-Path $workRoot 'output-removable.zip'
        Set-Content -LiteralPath $single -Value 'x'
        Remove-NexusBuildOutput -LiteralPath $directory -Recurse
        Remove-NexusBuildOutput -LiteralPath $single
        if ((Test-Path -LiteralPath $directory) -or (Test-Path -LiteralPath $single)) { throw 'sortie non supprimee' }
    }

    if ($isWindowsHost) {
        Invoke-TestCase 'Remove-NexusBuildOutput : fichier verrouille dans un dossier, echec qui nomme le chemin' {
            $directory = Join-Path $workRoot 'output-locked-dir'
            New-Item -ItemType Directory -Force -Path $directory | Out-Null
            $locked = Join-Path $directory 'previous.zip'
            $stream = [System.IO.File]::Open($locked, [System.IO.FileMode]::Create, [System.IO.FileAccess]::ReadWrite, [System.IO.FileShare]::None)
            try {
                Assert-Throws -MessagePattern ([regex]::Escape('Previous build output could not be removed: ' + $directory)) -Body {
                    Remove-NexusBuildOutput -LiteralPath $directory -Recurse
                }
            }
            finally {
                $stream.Dispose()
            }
            Remove-NexusBuildOutput -LiteralPath $directory -Recurse
        }

        Invoke-TestCase 'Remove-NexusBuildOutput : fichier verrouille seul, echec qui nomme le fichier' {
            $locked = Join-Path $workRoot 'previous-setup.exe'
            $stream = [System.IO.File]::Open($locked, [System.IO.FileMode]::Create, [System.IO.FileAccess]::ReadWrite, [System.IO.FileShare]::None)
            try {
                Assert-Throws -MessagePattern ([regex]::Escape('Previous build output could not be removed: ' + $locked)) -Body {
                    Remove-NexusBuildOutput -LiteralPath $locked
                }
            }
            finally {
                $stream.Dispose()
            }
            Remove-NexusBuildOutput -LiteralPath $locked
        }
    }

    Invoke-TestCase 'Get-NexusToolIntegrityValue : valeur lue, cle absente, valeur mal formee' {
        $file = Join-Path $workRoot 'tool-integrity.properties'
        New-Item -ItemType Directory -Force -Path $workRoot | Out-Null
        $hash = ('ab' * 32)
        Set-Content -LiteralPath $file -Value @('# commentaire', "tool.1.0.sha256=$hash", 'tool.2.0.sha256=NOT-A-HASH')
        $pattern = '^[0-9a-f]{64}$'
        if ((Get-NexusToolIntegrityValue -Key 'tool.1.0.sha256' -Path $file -Pattern $pattern) -ne $hash) { throw 'valeur inattendue' }
        Assert-Throws -MessagePattern 'Tool integrity key missing: tool\.9\.9\.sha256' -Body {
            Get-NexusToolIntegrityValue -Key 'tool.9.9.sha256' -Path $file -Pattern $pattern
        }
        Assert-Throws -MessagePattern 'Tool integrity value for tool\.2\.0\.sha256 does not match' -Body {
            Get-NexusToolIntegrityValue -Key 'tool.2.0.sha256' -Path $file -Pattern $pattern
        }
        Assert-Throws -MessagePattern 'Tool integrity file not found' -Body {
            Get-NexusToolIntegrityValue -Key 'tool.1.0.sha256' -Path (Join-Path $workRoot 'absent.properties')
        }
    }

    Invoke-TestCase 'Get-NexusToolIntegrityValue : le fichier du depot porte les empreintes epinglees des installateurs' {
        $pattern = '^[0-9a-f]{64}$'
        foreach ($key in @('docker-desktop.236216.windows.sha256', 'ollama.0.33.3.windows-setup.sha256')) {
            [void](Get-NexusToolIntegrityValue -Key $key -Pattern $pattern)
        }
    }

    Invoke-TestCase 'Assert-NexusBundledJava : version declaree acceptee, autre version refusee en CI, avertie sur le poste' {
        $directory = Join-Path $workRoot 'bundled-java'
        New-Item -ItemType Directory -Force -Path $directory | Out-Null
        $integrity = Join-Path $directory 'tool-integrity.properties'
        Set-Content -LiteralPath $integrity -Value 'java.runtime.version=21.0.13.1+2-LTS'
        $declared = Write-FakeJava -Directory (Join-Path $directory 'declared') -ExitCode 0 -Setting 'java.runtime.version = 21.0.13.1+2-LTS'
        $other = Write-FakeJava -Directory (Join-Path $directory 'other') -ExitCode 0 -Setting 'java.runtime.version = 21.0.12.1+1-LTS'
        $silent = Write-FakeJava -Directory (Join-Path $directory 'silent') -ExitCode 0

        Set-ContinuousIntegration $true
        Assert-NexusBundledJava -JavaExecutable $declared -IntegrityPath $integrity
        Assert-Throws -MessagePattern 'Bundled Java is 21\.0\.12\.1\+1-LTS, expected 21\.0\.13\.1\+2-LTS' -Body {
            Assert-NexusBundledJava -JavaExecutable $other -IntegrityPath $integrity
        }
        Assert-Throws -MessagePattern 'java\.runtime\.version not exposed by' -Body {
            Assert-NexusBundledJava -JavaExecutable $silent -IntegrityPath $integrity
        }

        Set-ContinuousIntegration $false
        $warnings = @(Assert-NexusBundledJava -JavaExecutable $other -IntegrityPath $integrity 3>&1)
        if ($warnings.Count -ne 1 -or "$($warnings[0])" -notmatch 'Bundled Java is 21\.0\.12\.1\+1-LTS') {
            throw 'avertissement attendu hors CI'
        }
    }

    Invoke-TestCase 'mode strict : une propriete absente d un objet leve une exception' {
        Assert-Throws -MessagePattern '.' -Body {
            Set-StrictMode -Version Latest
            $payload = '{"a": 1}' | ConvertFrom-Json
            [void]$payload.metadata
        }
    }
}
finally {
    $env:CI = $savedCi
    $env:GITHUB_ACTIONS = $savedGithubActions
    $env:PATH = $savedPath
    Remove-Item -Recurse -Force -LiteralPath $workRoot -ErrorAction SilentlyContinue
}

if ($failures.Count -gt 0) {
    Write-Host "$($failures.Count) test(s) NexusScript en echec."
    exit 1
}
Write-Host 'Tests NexusScript : tous PASS.'
exit 0
