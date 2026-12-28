Set-StrictMode -Version Latest

# Fonctions communes des scripts PowerShell du depot. Seul ce module appelle
# Maven : par le Maven Wrapper verifie (mvnw.cmd ou mvnw), obligatoire en CI.

$script:RepositoryRoot = [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
$script:SelectedMavenByRoot = @{}

function Test-NexusContinuousIntegration {
    return (-not [string]::IsNullOrWhiteSpace($env:CI)) -or (-not [string]::IsNullOrWhiteSpace($env:GITHUB_ACTIONS))
}

function Get-NexusMavenWrapperPath {
    param([Parameter(Mandatory = $true)][string]$RepositoryRoot)

    if ($env:OS -eq 'Windows_NT') {
        return (Join-Path $RepositoryRoot 'mvnw.cmd')
    }
    return (Join-Path $RepositoryRoot 'mvnw')
}

function Select-NexusMavenCommand {
    param([Parameter(Mandatory = $true)][string]$RepositoryRoot)

    $wrapper = Get-NexusMavenWrapperPath -RepositoryRoot $RepositoryRoot
    $wrapperFailure = "Le Maven Wrapper est absent : $wrapper."
    if (Test-Path -LiteralPath $wrapper -PathType Leaf) {
        $previousErrorActionPreference = $ErrorActionPreference
        try {
            # Windows PowerShell 5.1 transforme le stderr natif redirige en
            # erreurs : le code de sortie du wrapper reste la source de verite.
            $ErrorActionPreference = 'Continue'
            $versionOutput = & $wrapper --version 2>&1
            $exitCode = $LASTEXITCODE
        }
        catch {
            $versionOutput = @()
            $exitCode = $null
            $wrapperFailure = "Le Maven Wrapper n'a pas pu telecharger Maven : $($_.Exception.Message)."
        }
        finally {
            $ErrorActionPreference = $previousErrorActionPreference
        }
        $versionOutput | ForEach-Object { Write-Host $_ }
        if ($exitCode -eq 0) {
            return $wrapper
        }
        if ($null -ne $exitCode) {
            $wrapperFailure = "Le Maven Wrapper est indisponible (code $exitCode)."
        }
    }

    # En CI, seul le Maven ancre par le wrapper verifie qualifie le build.
    if (Test-NexusContinuousIntegration) {
        throw "$wrapperFailure La CI (CI ou GITHUB_ACTIONS definie) exige le Maven Wrapper verifie : aucun repli sur le Maven du runner."
    }
    Write-Warning "$wrapperFailure Repli local sur le Maven installe (interdit en CI) : la version Maven n'est pas ancree."

    foreach ($candidate in @('mvn.cmd', 'mvn')) {
        $installed = Get-Command $candidate -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($null -ne $installed -and -not [string]::IsNullOrWhiteSpace($installed.Source)) {
            Write-Host "Maven systeme selectionne : $($installed.Source)"
            & $installed.Source --version 2>&1 | ForEach-Object { Write-Host $_ }
            if ($LASTEXITCODE -eq 0) {
                return $installed.Source
            }
        }
    }

    throw "Impossible d'executer Maven : le wrapper et Maven systeme sont indisponibles."
}

function Invoke-Maven {
    <#
    .SYNOPSIS
    Execute Maven par le wrapper verifie du depot.
    .DESCRIPTION
    En CI (CI ou GITHUB_ACTIONS definie), un wrapper absent ou en echec leve une
    exception, sans repli. Hors CI, le repli sur le Maven installe est averti.
    Un code de sortie Maven non nul leve une exception dont Data['ExitCode']
    porte ce code.
    #>
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)][string[]]$Arguments,
        [string]$RepositoryRoot = $script:RepositoryRoot
    )

    $root = [System.IO.Path]::GetFullPath($RepositoryRoot)
    if (-not $script:SelectedMavenByRoot.ContainsKey($root)) {
        $script:SelectedMavenByRoot[$root] = Select-NexusMavenCommand -RepositoryRoot $root
    }
    $maven = $script:SelectedMavenByRoot[$root]

    & $maven @Arguments
    $exitCode = $LASTEXITCODE
    if ($exitCode -ne 0) {
        $exception = New-Object System.Management.Automation.RuntimeException(
            "La commande Maven a echoue avec le code $exitCode : $maven $($Arguments -join ' ')")
        $exception.Data['ExitCode'] = $exitCode
        throw $exception
    }
}

function Resolve-AbsolutePath {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [string]$BasePath = $script:RepositoryRoot
    )

    if ([System.IO.Path]::IsPathRooted($Path)) {
        return [System.IO.Path]::GetFullPath($Path)
    }
    return [System.IO.Path]::GetFullPath((Join-Path $BasePath $Path))
}

function Invoke-NexusJson {
    <#
    .SYNOPSIS
    Execute la CLI NEXUS et retourne sa sortie JSON desserialisee.
    #>
    param(
        [Parameter(Mandatory = $true)][string]$CliJar,
        [Parameter(Mandatory = $true)][string[]]$Arguments
    )

    $stdoutFile = [System.IO.Path]::GetTempFileName()
    $stderrFile = [System.IO.Path]::GetTempFileName()
    $previousErrorActionPreference = $ErrorActionPreference
    try {
        # Windows PowerShell 5.1 transforme parfois les warnings stderr des
        # processus natifs en NativeCommandError visuels. Le code de sortie
        # du processus Java reste la source de verite.
        $ErrorActionPreference = 'Continue'
        & java -jar $CliJar @Arguments 1> $stdoutFile 2> $stderrFile
        $exitCode = $LASTEXITCODE
    }
    finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }

    try {
        $stdout = Get-Content -Raw -Path $stdoutFile -ErrorAction SilentlyContinue
        $stderr = Get-Content -Raw -Path $stderrFile -ErrorAction SilentlyContinue
        if (-not [string]::IsNullOrWhiteSpace($stderr)) {
            Write-Host $stderr.TrimEnd()
        }
        if ($exitCode -ne 0) {
            throw "La CLI NEXUS a echoue avec le code $exitCode pour : $($Arguments -join ' ')"
        }
        if ([string]::IsNullOrWhiteSpace($stdout)) {
            throw "La CLI NEXUS n'a retourne aucune sortie JSON pour : $($Arguments -join ' ')"
        }
        return ($stdout | ConvertFrom-Json)
    }
    finally {
        Remove-Item -Force $stdoutFile, $stderrFile -ErrorAction SilentlyContinue
    }
}

function Measure-Quality {
    <#
    .SYNOPSIS
    Mesure la precision et le rappel au rang K d'un corpus de requetes via la CLI NEXUS.
    #>
    param(
        [Parameter(Mandatory = $true)][string]$CliJar,
        [Parameter(Mandatory = $true)][string]$ProjectName,
        [Parameter(Mandatory = $true)][object[]]$Queries,
        [Parameter(Mandatory = $true)][int]$TopK
    )

    $precisionSum = 0.0
    $recallSum = 0.0
    $details = @()

    foreach ($query in $Queries) {
        $search = Invoke-NexusJson -CliJar $CliJar -Arguments @("search", $ProjectName, $query.Query, "--limit", "20", "--json")
        if ($null -eq $search -or $null -eq $search.PSObject.Properties['results']) {
            throw "Measure-Quality : la reponse de recherche de '$ProjectName' ne porte pas la cle 'results' (requete : $($query.Query))"
        }
        $rankedPaths = @(
            $search.results |
                ForEach-Object { ([string]$_.path).Replace('\', '/') } |
                Select-Object -Unique
        )
        $topPaths = @($rankedPaths | Select-Object -First $TopK)
        $relevant = @($query.Relevant)
        $hits = @($relevant | Where-Object { $topPaths -contains $_ }).Count
        $precision = [double]$hits / [double]$TopK
        $recall = if ($relevant.Count -eq 0) { 0.0 } else { [double]$hits / [double]$relevant.Count }
        $precisionSum += $precision
        $recallSum += $recall
        $details += [pscustomobject]@{
            query = $query.Query
            relevant = $relevant
            topK = $topPaths
            precisionAtK = $precision
            recallAtK = $recall
        }
    }

    return [pscustomobject]@{
        corpusSize = $Queries.Count
        precisionAtK = $precisionSum / [double]$Queries.Count
        recallAtK = $recallSum / [double]$Queries.Count
        queries = $details
    }
}

function Get-JavaVersionText {
    <#
    .SYNOPSIS
    Retourne le texte de `java -version` (stderr puis stdout), ou $null si l'executable echoue ;
    -ExitCode recoit alors le code de sortie du processus.
    #>
    param(
        [Parameter(Mandatory = $true)][string]$JavaExecutable,
        [ref]$ExitCode
    )

    $processStartInfo = New-Object System.Diagnostics.ProcessStartInfo
    $processStartInfo.FileName = $JavaExecutable
    $processStartInfo.Arguments = "-version"
    $processStartInfo.UseShellExecute = $false
    $processStartInfo.RedirectStandardOutput = $true
    $processStartInfo.RedirectStandardError = $true
    $processStartInfo.CreateNoWindow = $true

    $process = New-Object System.Diagnostics.Process
    try {
        $process.StartInfo = $processStartInfo
        [void]$process.Start()
        $stdout = $process.StandardOutput.ReadToEnd()
        $stderr = $process.StandardError.ReadToEnd()
        $process.WaitForExit()

        if ($process.ExitCode -ne 0) {
            if ($null -ne $ExitCode) { $ExitCode.Value = $process.ExitCode }
            return $null
        }

        return (($stderr + [Environment]::NewLine + $stdout).Trim())
    }
    finally {
        $process.Dispose()
    }
}

function Get-JavaMajorVersion {
    <#
    .SYNOPSIS
    Retourne la version majeure lue dans un texte `java -version`, ou $null si le texte est mal forme.
    #>
    param([Parameter(Mandatory = $true)][string]$VersionText)

    if ($VersionText -notmatch 'version\s+"(?<version>[0-9]+)(?:\.[^"]*)?"') {
        return $null
    }
    return [int]$Matches['version']
}

function Remove-NexusBuildOutput {
    <#
    .SYNOPSIS
    Supprime la sortie d'une construction precedente et echoue si un element subsiste.
    .DESCRIPTION
    Un fichier verrouille ne se supprime pas : sans cette verification, la construction recopierait
    par-dessus un reste de la distribution precedente. L'exception nomme le premier chemin restant.
    #>
    param(
        [Parameter(Mandatory = $true)][string[]]$LiteralPath,
        [switch]$Recurse
    )

    foreach ($path in $LiteralPath) {
        if ($Recurse) {
            Remove-Item -LiteralPath $path -Recurse -Force -ErrorAction SilentlyContinue
        }
        else {
            Remove-Item -LiteralPath $path -Force -ErrorAction SilentlyContinue
        }
    }
    foreach ($path in $LiteralPath) {
        if (Test-Path -LiteralPath $path) {
            throw "Previous build output could not be removed: $path"
        }
    }
}

function Get-NexusToolIntegrityValue {
    <#
    .SYNOPSIS
    Lit une valeur de config/tool-integrity.properties, seule source des versions et empreintes epinglees.
    #>
    param(
        [Parameter(Mandatory = $true)][string]$Key,
        [string]$Pattern,
        [string]$Path = (Join-Path $script:RepositoryRoot 'config/tool-integrity.properties')
    )

    if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) {
        throw "Tool integrity file not found: $Path"
    }
    $prefix = "$Key="
    $line = Get-Content -LiteralPath $Path -Encoding UTF8 |
        Where-Object { $_.StartsWith($prefix, [StringComparison]::Ordinal) } |
        Select-Object -First 1
    if ($null -eq $line) {
        throw "Tool integrity key missing: $Key ($Path)"
    }
    $value = $line.Substring($prefix.Length).Trim()
    if ($PSBoundParameters.ContainsKey('Pattern') -and $value -cnotmatch $Pattern) {
        throw "Tool integrity value for $Key does not match $Pattern"
    }
    return $value
}

function Get-JavaRuntimeVersion {
    <#
    .SYNOPSIS
    Retourne la propriete java.runtime.version d'un executable Java, ou leve une exception si elle est illisible.
    #>
    param([Parameter(Mandatory = $true)][string]$JavaExecutable)

    $previousPreference = $ErrorActionPreference
    try {
        # Windows PowerShell 5.1 fait de chaque ligne de stderr un enregistrement d'erreur.
        $ErrorActionPreference = 'Continue'
        $output = @(& $JavaExecutable '-XshowSettings:properties' '-version' 2>&1 | ForEach-Object { $_.ToString() })
        $exit = $LASTEXITCODE
    }
    finally { $ErrorActionPreference = $previousPreference }
    if ($exit -ne 0) {
        throw "Unable to read java.runtime.version of ${JavaExecutable}: exit code $exit"
    }
    foreach ($line in $output) {
        if ($line -match '^\s*java\.runtime\.version\s*=\s*(.+?)\s*$') {
            return $Matches[1]
        }
    }
    throw "java.runtime.version not exposed by $JavaExecutable"
}

function Assert-NexusBundledJava {
    <#
    .SYNOPSIS
    Compare le Java embarque a java.runtime.version de config/tool-integrity.properties.
    .DESCRIPTION
    Un ecart leve une exception en CI et un avertissement sur le poste. Seule la version est comparee,
    pas le fournisseur du JDK.
    #>
    param(
        [Parameter(Mandatory = $true)][string]$JavaExecutable,
        [string]$IntegrityPath = (Join-Path $script:RepositoryRoot 'config/tool-integrity.properties')
    )

    $expected = Get-NexusToolIntegrityValue -Key 'java.runtime.version' -Path $IntegrityPath -Pattern '^21\.[0-9.]+\+[0-9]+-LTS$'
    $actual = Get-JavaRuntimeVersion -JavaExecutable $JavaExecutable
    if ($actual -ceq $expected) {
        return
    }
    $message = "Bundled Java is $actual, expected $expected (java.runtime.version of config/tool-integrity.properties)"
    if (Test-NexusContinuousIntegration) {
        throw $message
    }
    Write-Warning $message
}

Export-ModuleMember -Function Invoke-Maven, Resolve-AbsolutePath, Invoke-NexusJson, Measure-Quality, Get-JavaVersionText, Get-JavaMajorVersion, Remove-NexusBuildOutput, Get-NexusToolIntegrityValue, Get-JavaRuntimeVersion, Assert-NexusBundledJava
