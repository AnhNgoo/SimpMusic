#requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string] $Stage,
    [Parameter(Mandatory)][string] $OutputMsix,
    [Parameter(Mandatory)][ValidatePattern('^[0-9A-Fa-f]{40}$')][string] $SigningThumbprint,
    [Parameter(Mandatory)][Version] $Version
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
if (!$IsWindows) { throw 'Build the Windows package on a Windows x64 host.' }
if ($Version.Major -lt 1 -or $Version.Revision -lt 0 -or ($Version.Major, $Version.Minor, $Version.Build, $Version.Revision | Where-Object { $_ -gt 65535 })) {
    throw 'Specify a four-part MSIX version with components from 0 to 65535 and a nonzero major.'
}
$stagePath = (Resolve-Path -LiteralPath $Stage).Path
$outputPath = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputMsix)
if ([IO.Path]::GetExtension($outputPath) -ne '.msix' -or (Test-Path -LiteralPath $outputPath) -or
    $outputPath.StartsWith($stagePath.TrimEnd('\') + '\', [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Use a new .msix output path outside the staging tree.'
}
$cert = Get-Item -LiteralPath "Cert:\CurrentUser\My\$SigningThumbprint"
if (!$cert.HasPrivateKey -or $cert.NotAfter -le (Get-Date) -or $cert.NotBefore -gt (Get-Date) -or
    $cert.EnhancedKeyUsageList.ObjectId -notcontains '1.3.6.1.5.5.7.3.3') {
    throw 'The selected current-user certificate must be currently valid and have an associated code signing key.'
}

foreach ($file in @('agplayer.exe', 'agplayer-mcp.exe', 'vcruntime140.dll', 'companion/lib/desktopServer.jar',
        'companion/runtime/bin/SimpMusic Server.exe', 'companion/mpv/libmpv-2.dll',
        'Assets/StoreLogo.png', 'Assets/Square150x150Logo.png', 'Assets/Square44x44Logo.png', 'licenses/SimpMusic-GPL-3.0.txt')) {
    if (!(Test-Path -LiteralPath (Join-Path $stagePath $file) -PathType Leaf)) { throw "Missing staged file $file" }
}
$sdk = Get-Item "${env:ProgramFiles(x86)}/Windows Kits/10/bin/*/x64/makeappx.exe" |
    Sort-Object { [Version] $_.Directory.Parent.Name } -Descending | Select-Object -First 1
if (!$sdk) { throw 'The Windows SDK MakeAppx tool is missing.' }
$signTool = Join-Path $sdk.DirectoryName 'signtool.exe'
if (!(Test-Path -LiteralPath $signTool -PathType Leaf)) { throw 'The Windows SDK SignTool is missing.' }

$manifestFile = Join-Path $stagePath 'AppxManifest.xml'
[xml]$manifest = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'AGPlayer.AppxManifest.xml') -Raw
$manifest.Package.Identity.Publisher = $cert.Subject
$manifest.Package.Identity.Version = $Version.ToString(4)
$manifest.Save($manifestFile)

# Keep a failed signing or verification attempt from appearing as a release file.
$pending = Join-Path (Split-Path -Parent $outputPath) ('.pending-' + [Guid]::NewGuid().ToString('N') + '.msix')
$candidate = Join-Path (Split-Path -Parent $outputPath) ('.verify-' + [Guid]::NewGuid().ToString('N') + '.msix')
try {
    & $sdk.FullName pack /d $stagePath /p $pending /h SHA256
    & $signTool sign /fd SHA256 /sha1 $cert.Thumbprint $pending
    # The signing provider can retain a shared write handle after signing. Verify a closed, byte-for-byte copy.
    $signed = [IO.File]::Open($pending, [IO.FileMode]::Open, [IO.FileAccess]::Read, ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete))
    try {
        $copy = [IO.File]::Open($candidate, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
        try { $signed.CopyTo($copy) } finally { $copy.Dispose() }
    } finally { $signed.Dispose() }
    Add-Type -AssemblyName System.Security.Cryptography.Pkcs
    $archive = [IO.Compression.ZipFile]::OpenRead($candidate)
    try {
        $signature = $archive.GetEntry('AppxSignature.p7x').Open()
        try {
            $contents = [IO.MemoryStream]::new()
            $signature.CopyTo($contents)
            $container = $contents.ToArray()
        } finally { $signature.Dispose() }
    } finally { $archive.Dispose() }
    if ($container.Length -le 4 -or [Text.Encoding]::ASCII.GetString($container, 0, 4) -cne 'PKCX') {
        throw 'The signed package has an invalid signature container.'
    }
    $cms = [Security.Cryptography.Pkcs.SignedCms]::new()
    $cms.Decode($container[4..($container.Length - 1)])
    if ($cms.SignerInfos.Count -ne 1 -or $cms.SignerInfos[0].Certificate.Thumbprint -ne $cert.Thumbprint) {
        throw 'The signed package has the wrong publisher certificate.'
    }
    $cms.CheckSignature($true)

    # Windows' package verifier also checks the signed content. A private publisher may still require machine trust.
    $PSNativeCommandUseErrorActionPreference = $false
    $verification = & $signTool verify /pa /v $candidate 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0) {
        $errors = [regex]::Matches($verification, 'SignTool Error:')
        if ($errors.Count -ne 1 -or ($verification -replace '\s+', ' ') -notmatch '0x800b0109|terminated in a root certificate which is not trusted') {
            throw $verification
        }
        Write-Warning 'MSIX signed by the expected publisher. Windows installation still requires trusting its public certificate.'
    }
    $PSNativeCommandUseErrorActionPreference = $true
    [IO.File]::Move($candidate, $outputPath)
    Get-FileHash -Algorithm SHA256 -LiteralPath $outputPath
} finally {
    foreach ($temp in $pending, $candidate) {
        if (Test-Path -LiteralPath $temp) { Remove-Item -LiteralPath $temp -ErrorAction SilentlyContinue }
    }
}
