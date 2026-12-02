$ErrorActionPreference = 'Stop'

$planCoreRoot = Split-Path -Parent $PSScriptRoot
$sourceRoot = Join-Path $planCoreRoot '03-plan-starter-parent\src\main\java'
if (-not (Test-Path -LiteralPath $sourceRoot -PathType Container)) {
    throw "Plan Core Java source directory was not found: $sourceRoot"
}

$violations = [System.Collections.Generic.List[string]]::new()
$schoolTerms = [regex]::new('\b(teacher|school|lesson|classroom)\b',
    [System.Text.RegularExpressions.RegexOptions]::IgnoreCase)
$ortoolsImport = [regex]::new('^\s*import\s+(?:static\s+)?com\.google\.ortools\.',
    [System.Text.RegularExpressions.RegexOptions]::Multiline)
$timefoldImport = [regex]::new('^\s*import\s+(?:static\s+)?ai\.timefold\.',
    [System.Text.RegularExpressions.RegexOptions]::Multiline)
$cpSatPackageImport = [regex]::new('^\s*import\s+(?:static\s+)?eu\.isygoit\.solver\.cpsat(?:\.[A-Za-z0-9_*]+)?\s*;',
    [System.Text.RegularExpressions.RegexOptions]::Multiline)
$timefoldPackageImport = [regex]::new('^\s*import\s+(?:static\s+)?eu\.isygoit\.solver\.timefold(?:\.[A-Za-z0-9_*]+)?\s*;',
    [System.Text.RegularExpressions.RegexOptions]::Multiline)
$comments = [regex]::new('(?s)/\*.*?\*/|//[^\r\n]*')

Get-ChildItem -LiteralPath $sourceRoot -Filter '*.java' -File -Recurse | ForEach-Object {
    $relativePath = $_.FullName.Substring($sourceRoot.Length).TrimStart('\', '/')
    $normalizedPath = $relativePath.Replace('\', '/')
    $content = Get-Content -LiteralPath $_.FullName -Raw

    if ($ortoolsImport.IsMatch($content) -and $normalizedPath -notmatch '(^|/)solver/cpsat/') {
        $violations.Add("$relativePath imports OR-Tools outside solver/cpsat")
    }
    if ($timefoldImport.IsMatch($content) -and $normalizedPath -notmatch '(^|/)solver/timefold/') {
        $violations.Add("$relativePath imports Timefold outside solver/timefold")
    }
    if ($normalizedPath -match '(^|/)solver/cpsat/' -and $timefoldPackageImport.IsMatch($content)) {
        $violations.Add("$relativePath imports the Timefold implementation from CP-SAT")
    }
    if ($normalizedPath -match '(^|/)solver/timefold/' -and $cpSatPackageImport.IsMatch($content)) {
        $violations.Add("$relativePath imports the CP-SAT implementation from Timefold")
    }
    if ($normalizedPath -match '(^|/)solver/(spi|family|index|check|diag)/' -and ($cpSatPackageImport.IsMatch($content) -or $timefoldPackageImport.IsMatch($content))) {
        $violations.Add("$relativePath imports an engine implementation from engine-neutral code")
    }

    $code = $comments.Replace($content, '')
    if ($schoolTerms.IsMatch($code)) {
        $violations.Add("$relativePath contains an EDYRA-specific school-domain term")
    }
}

if ($violations.Count -gt 0) {
    $violations | ForEach-Object { Write-Error $_ -ErrorAction Continue }
    exit 1
}

Write-Output 'Plan Core package boundaries are clean.'
