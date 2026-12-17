param(
  [switch]$RequireAll,
  [string]$Root = (Split-Path -Parent $PSScriptRoot)
)

# Verifies SHA-256 of the binary artifacts listed in ../CHECKSUMS.sha256.
# The artifacts are NOT part of this git repository. Missing files are reported
# as MISSING and are not treated as an error unless -RequireAll is given.
# Exit codes: 0 = no mismatch (missing allowed without -RequireAll),
#             1 = mismatch, or missing files with -RequireAll,
#             2 = checksum file not found.

$checksumFile = Join-Path $Root 'CHECKSUMS.sha256'
if (-not (Test-Path -LiteralPath $checksumFile -PathType Leaf)) {
  Write-Host "ERROR: checksum file not found: $checksumFile"
  exit 2
}

$present = 0
$missing = 0
$bad = 0

Get-Content -LiteralPath $checksumFile -Encoding UTF8 | ForEach-Object {
  $line = $_.Trim()
  if (-not $line -or $line.StartsWith('#')) { return }
  if ($line -notmatch '^([0-9a-fA-F]{64})\s+(.+)$') {
    Write-Host "SKIP malformed line: $line"
    return
  }
  $expected = $Matches[1].ToLowerInvariant()
  $relative = $Matches[2]
  $path = Join-Path $Root $relative
  if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
    $missing++
    Write-Host "MISSING (external, not in git): $relative"
    return
  }
  $present++
  $actual = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()
  if ($actual -ne $expected) {
    $bad++
    Write-Host "MISMATCH $relative"
  }
  else {
    Write-Host "OK $relative"
  }
}

Write-Host "Summary: present=$present missing=$missing mismatch=$bad"

if ($bad -gt 0) { exit 1 }
if ($RequireAll -and $missing -gt 0) {
  Write-Host 'ERROR: some artifacts are missing (-RequireAll).'
  exit 1
}
if ($present -eq 0) {
  Write-Host 'No artifacts present; SHA-256 values refer to artifacts stored outside git (see known-good/README.md).'
}
exit 0
