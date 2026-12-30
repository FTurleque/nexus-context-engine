# Tests de non-régression des hooks Claude Code du projet.
# Usage : pwsh -NoProfile -File .claude/hooks/tests/Test-Hooks.ps1

$ErrorActionPreference = 'Stop'
$hooks = Split-Path -Parent $PSScriptRoot
$root = (Resolve-Path (Join-Path $hooks '../..')).Path
$env:CLAUDE_PROJECT_DIR = $root
$failures = 0

function Invoke-Hook([string] $script, [hashtable] $payload) {
    $json = $payload | ConvertTo-Json -Depth 5 -Compress
    $output = $json | pwsh -NoProfile -ExecutionPolicy Bypass -File (Join-Path $hooks $script)
    return ($output -join "`n")
}

function Get-Decision([string] $output) {
    if ([string]::IsNullOrWhiteSpace($output)) { return 'none' }
    return ($output | ConvertFrom-Json).hookSpecificOutput.permissionDecision
}

function Assert-Command([string] $command, [string] $expected) {
    $actual = Get-Decision (Invoke-Hook 'guard-command.ps1' @{ tool_name = 'Bash'; tool_input = @{ command = $command } })
    Assert-Equal "commande « $command »" $expected $actual
}

function Assert-Edit([string] $relativePath, [string] $expected) {
    $actual = Get-Decision (Invoke-Hook 'guard-edit.ps1' @{ tool_name = 'Edit'; tool_input = @{ file_path = (Join-Path $root $relativePath) } })
    Assert-Equal "édition $relativePath" $expected $actual
}

function Assert-Equal([string] $label, [string] $expected, [string] $actual) {
    if ($expected -ne $actual) {
        Write-Host "FAIL $label : attendu $expected, obtenu $actual" -ForegroundColor Red
        $script:failures++
    } else {
        Write-Host "ok   $label -> $actual"
    }
}

# guard-command
Assert-Command 'git push --force origin feature/x' 'deny'
Assert-Command 'git push -f origin feature/x' 'deny'
Assert-Command 'git push --force-with-lease origin feature/x' 'deny'
Assert-Command 'git push origin main' 'deny'
Assert-Command 'git push origin HEAD:main' 'deny'
Assert-Command 'git push origin refs/heads/main' 'deny'
Assert-Command 'git push -u origin chore/main-tooling' 'none'
Assert-Command 'git push origin fix/main-menu' 'none'
Assert-Command 'git commit --no-verify -m x' 'deny'
Assert-Command "git -c commit.gpgsign=false commit -m x" 'deny'
Assert-Command "git commit -F - <<'EOF'`nchore: x`n`nhooks blocking --no-verify and force-push`nEOF" 'none'
Assert-Command 'git rebase -i HEAD~3' 'deny'
Assert-Command 'gh pr merge 12 --merge' 'deny'
Assert-Command 'gh pr merge 12 --squash --match-head-commit abc' 'deny'
Assert-Command 'gh pr merge 12 --merge --match-head-commit abc' 'none'
Assert-Command 'mvn clean install' 'deny'
Assert-Command './mvnw -B clean install' 'none'
Assert-Command 'cd core && mvn test' 'deny'
Assert-Command "sed -i 's/a/b/' mvnw.cmd" 'deny'
Assert-Command "sed -i 's/a/b/' README.md" 'none'
Assert-Command 'git reset --hard origin/main' 'ask'
Assert-Command 'git status --short' 'none'
Assert-Command "gh pr create --body 'refuse ``sed -i`` sur ``.cmd``/``.ps1`` et ``mvn`` hors wrapper'" 'none'
Assert-Command "`$body = @'`n- hooks : refus de sed -i sur mvnw.cmd et de git push --force`n'@`ngh pr create --body `$body" 'none'
Assert-Command 'git fetch origin; git push origin main' 'deny'
Assert-Command 'git status | sed -i s/a/b/ x.ps1' 'deny'
Assert-Command 'rtk git push --force origin feature/x' 'deny'
Assert-Command 'rtk proxy mvn test' 'deny'
Assert-Command 'rtk git status' 'none'
Assert-Command 'git -C . push --force origin feature/x' 'deny'
Assert-Command 'git -C "a b" push origin main' 'deny'
Assert-Command 'git -C . push origin feature/x' 'none'
Assert-Command 'git -C . reset --hard' 'ask'
Assert-Command 'git push origin :main' 'deny'
Assert-Command 'git push --mirror origin' 'deny'
Assert-Command 'git push --all origin' 'deny'
Assert-Command 'gh pr merge 12 --merge --admin --match-head-commit abc' 'deny'
Assert-Command 'archgate init' 'deny'
Assert-Command 'archgate adr create' 'deny'
Assert-Command 'archgate check' 'none'

# guard-edit
Assert-Edit 'core/src/main/resources/db/migration/V001__initial_schema.sql' 'deny'
Assert-Edit 'core/src/main/resources/db/migration/V999__future_migration.sql' 'none'
Assert-Edit 'docs/architecture/adr/DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md' 'ask'
Assert-Edit 'docs/architecture/adr/GEN-0095-tenir-le-registre-d-adr-au-format-archgate-avec-trois-gabarits.md' 'ask'
Assert-Edit 'docs/architecture/adr/BE-0087-projeter-le-voisinage-du-graphe-d-imports-a-la-demande.md' 'ask'
Assert-Edit 'docs/architecture/adr/GEN-9999-nouvelle-decision.md' 'none'
Assert-Edit 'docs/project/history/adr/0000-adopter-les-adr-madr.md' 'ask'
Assert-Edit 'docs/architecture/adr/README.md' 'none'
Assert-Edit 'docs/project/audits/archive/2026-09-14/rapport.md' 'ask'
Assert-Edit 'docs/project/history/mvp.md' 'ask'
Assert-Edit 'docs/project/governance/ROADMAP.md' 'none'
Assert-Edit '.env' 'deny'
Assert-Edit 'config/tool-integrity.properties' 'ask'
Assert-Edit 'core/src/main/java/com/nexus/application/NexusApplication.java' 'none'

# guard-edit, selon le statut : le registre peut n'avoir aucun ADR proposé, donc le dépôt est fabriqué
$repository = $root
$root = Join-Path ([System.IO.Path]::GetTempPath()) "nexus-hooks-$([guid]::NewGuid())"
$env:CLAUDE_PROJECT_DIR = $root
try {
    $registry = New-Item -ItemType Directory -Path (Join-Path $root 'docs/architecture/adr')
    foreach ($case in @(@('proposée', 'none'), @('acceptée', 'ask'))) {
        $status, $expected = $case
        Set-Content -LiteralPath (Join-Path $registry 'BE-9999-decision.md') -Encoding utf8 -Value "**Statut : $status (2026-01-01).**"
        Write-Host "ADR $status"
        Assert-Edit 'docs/architecture/adr/BE-9999-decision.md' $expected
    }
} finally {
    if (Test-Path -LiteralPath $root) { Remove-Item -LiteralPath $root -Recurse -Force }
    $root = $repository
    $env:CLAUDE_PROJECT_DIR = $root
}

# post-edit-reminders
$pom = Invoke-Hook 'post-edit-reminders.ps1' @{ tool_name = 'Edit'; tool_input = @{ file_path = (Join-Path $root 'pom.xml') } }
Assert-Equal 'rappel pom.xml' 'True' ([string]($pom -match 'contracts\.sh'))
$adr = Invoke-Hook 'post-edit-reminders.ps1' @{ tool_name = 'Edit'; tool_input = @{ file_path = (Join-Path $root 'docs/architecture/adr/DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md') } }
Assert-Equal 'rappel ADR' 'True' ([string]($adr -match 'archgate check'))
$instructions = Invoke-Hook 'post-edit-reminders.ps1' @{ tool_name = 'Edit'; tool_input = @{ file_path = (Join-Path $root 'CLAUDE.md') } }
Assert-Equal 'rappel instructions' 'True' ([string]($instructions -match 'self-smoke'))
$redactor = Invoke-Hook 'post-edit-reminders.ps1' @{ tool_name = 'Edit'; tool_input = @{ file_path = (Join-Path $root 'core/src/main/java/com/nexus/security/redaction/SensitiveContentRedactor.java') } }
Assert-Equal 'rappel redaction' 'True' ([string]($redactor -match 'POLICY_VERSION'))
$scanner = Invoke-Hook 'post-edit-reminders.ps1' @{ tool_name = 'Edit'; tool_input = @{ file_path = (Join-Path $root 'core/src/main/java/com/nexus/security/redaction/MultilineSecretScanner.java') } }
Assert-Equal 'rappel redaction, autre fichier du package' 'True' ([string]($scanner -match 'POLICY_VERSION'))
$guard = Invoke-Hook 'post-edit-reminders.ps1' @{ tool_name = 'Edit'; tool_input = @{ file_path = (Join-Path $root 'core/src/main/java/com/nexus/security/ProjectPathGuard.java') } }
Assert-Equal 'aucun rappel redaction hors du package' 'False' ([string]($guard -match 'POLICY_VERSION'))
$plain = Invoke-Hook 'post-edit-reminders.ps1' @{ tool_name = 'Edit'; tool_input = @{ file_path = (Join-Path $root 'core/src/main/java/com/nexus/cli/NexusCli.java') } }
Assert-Equal 'aucun rappel hors zones sensibles' 'True' ([string][string]::IsNullOrWhiteSpace($plain))

# session-context
$session = Invoke-Hook 'session-context.ps1' @{ hook_event_name = 'SessionStart' }
Assert-Equal 'contexte de session' 'True' ([string]($session -match 'branche courante'))

# instructions : en présence d'un CLAUDE.md, Claude Code ne lit AGENTS.md que par import
$claudeMd = Get-Content -LiteralPath (Join-Path $root 'CLAUDE.md') -Encoding utf8
Assert-Equal 'CLAUDE.md importe AGENTS.md' 'True' ([string]($claudeMd -ccontains '@AGENTS.md'))
$nexusIgnore = Get-Content -LiteralPath (Join-Path $root '.nexusignore') -Encoding utf8
Assert-Equal 'CLAUDE.md exclu de NEXUS' 'True' ([string]($nexusIgnore -ccontains '/CLAUDE.md'))
Assert-Equal 'second CLAUDE.md sous .claude' 'False' ([string](Test-Path -LiteralPath (Join-Path $root '.claude/CLAUDE.md')))

if ($failures -gt 0) {
    Write-Host "$failures échec(s)" -ForegroundColor Red
    exit 1
}
Write-Host 'Tous les tests de hooks passent.'
