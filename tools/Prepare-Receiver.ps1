# SPDX-License-Identifier: AGPL-3.0-or-later
[CmdletBinding()]
param([switch]$CheckOnly)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$source = Join-Path $root '.tooling\receiver-source'
$patch = Join-Path $root 'third_party\open-headunit\receiver.patch'
$origin = 'https://github.com/andreknieriem/open-headunit.git'
$revision = '4ee1d58f6cf7f39f7dc0a6ef93509553401ec6aa'
$expectedPatch = 'b0a3baf746643f57a3113f4b2f753e1159b25b5fed1468e8365614fdf68fe364'
$expectedFiles = 'c1aa7a7cad710519abad8ab411cff02dbaf4269ef16a19ecda7f21dd014c760d'

function Get-ReceiverDigest([string]$Text) {
    $stream = [IO.MemoryStream]::new([Text.Encoding]::UTF8.GetBytes($Text))
    try { (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash }
    finally { $stream.Dispose() }
}

function Invoke-ReceiverGit {
    & git --no-optional-locks -C $source -c core.autocrlf=false @args
    if ($LASTEXITCODE -ne 0) { throw "Receiver Git operation failed ($($args[0])). See docs/receiver-sources.md." }
}

# Ignore checkout line-ending differences without rewriting the patch or the sources.
$patchText = [IO.File]::ReadAllText($patch).Replace("`r`n", "`n")
if ((Get-ReceiverDigest $patchText) -ne $expectedPatch) {
    throw 'The receiver patch does not match the pinned version. Check the project sources.'
}

foreach ($dir in @((Split-Path -Parent $source), $source, (Join-Path $source '.git'))) {
    if ((Test-Path -LiteralPath $dir) -and
        ((Get-Item -Force -LiteralPath $dir).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw "Refusing a linked directory at $dir."
    }
}

if (-not (Test-Path -LiteralPath $source)) {
    if ($CheckOnly) { throw 'Receiver checkout is missing. Run Prepare-Receiver.ps1 to fetch it.' }
    New-Item -Path $source -ItemType Directory | Out-Null
    Invoke-ReceiverGit init
    Invoke-ReceiverGit remote add origin $origin
    Invoke-ReceiverGit fetch --depth=1 origin $revision
    Invoke-ReceiverGit checkout --detach $revision
}

if (-not (Test-Path -LiteralPath (Join-Path $source '.git') -PathType Container)) {
    throw "Existing folder is not a standalone receiver checkout. Preserved $source."
}
if ((Invoke-ReceiverGit config --get remote.origin.url) -cne $origin -or
    (Invoke-ReceiverGit rev-parse HEAD) -cne $revision) {
    throw "Unexpected receiver repository or commit. Preserved $source."
}

$changes = @(Invoke-ReceiverGit status --porcelain=v1 --untracked-files=all)
if ($changes.Count -eq 0) {
    if ($CheckOnly) { throw 'The receiver checkout is clean but the patch is missing.' }
    Invoke-ReceiverGit apply --ignore-space-change --check $patch
    Invoke-ReceiverGit apply --ignore-space-change $patch
    $changes = @(Invoke-ReceiverGit status --porcelain=v1 --untracked-files=all)
}

# Verify all 24 files, including the two new Kotlin sources. A reverse patch
# check alone could overlook edits outside its hunks. hash-object does not write.
$files = @(Invoke-ReceiverGit apply --numstat $patch | ForEach-Object { ($_ -split "`t")[2] })
if ($files.Count -ne $changes.Count -or ($changes | Where-Object {
    $_ -notmatch '^( M|\?\?) ' -or $_.Substring(3) -cnotin $files
})) {
    throw "Unexpected receiver changes. Preserved $source. See docs/receiver-sources.md."
}
$blobs = @(Invoke-ReceiverGit -c core.autocrlf=input -c core.safecrlf=false hash-object -- @files)
if ((Get-ReceiverDigest ($blobs -join ' ')) -ne $expectedFiles) {
    throw "Receiver contents differ from the pinned patch. Preserved $source."
}
Write-Output "Verified Open Headunit $revision and $($files.Count) patched files."
