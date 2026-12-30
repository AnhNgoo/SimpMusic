#requires -Version 5.1
<#
.SYNOPSIS
Install or register the personal AG Player native update channel.
.DESCRIPTION
Requires an independently known publisher and a trusted HTTPS endpoint; does not
change Windows trust, app volumes, execution policy or uninstall existing apps.
#>
[CmdletBinding(SupportsShouldProcess)]
param(
    [Parameter(Mandatory)][Uri] $InstallerUri,
    [Parameter(Mandatory)][ValidateNotNullOrEmpty()][string] $ExpectedPublisher
)
$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest
if ($env:OS -ne "Windows_NT") { throw "This installer runs on Windows only." }
if (!$InstallerUri.IsAbsoluteUri -or $InstallerUri.Scheme -ne "https" -or
    $InstallerUri.UserInfo -or $InstallerUri.Query -or $InstallerUri.Fragment -or
    $InstallerUri.AbsolutePath -cne "/ag-player.appinstaller") {
    throw "Use the trusted HTTPS endpoint /ag-player.appinstaller."
}
$temp = Join-Path ([IO.Path]::GetTempPath()) ("ag-player-" + [Guid]::NewGuid().ToString("n") + ".appinstaller")
try {
    Invoke-WebRequest -Uri $InstallerUri -UseBasicParsing -MaximumRedirection 0 -TimeoutSec 30 -OutFile $temp
    if ((Get-Item -LiteralPath $temp).Length -gt 65536) { throw "Unexpectedly large App Installer descriptor." }
    $settings = New-Object System.Xml.XmlReaderSettings
    $settings.DtdProcessing = [System.Xml.DtdProcessing]::Prohibit
    $settings.XmlResolver = $null
    $settings.MaxCharactersInDocument = 65536
    $reader = [System.Xml.XmlReader]::Create($temp,$settings)
    try {
        $xml = New-Object System.Xml.XmlDocument
        $xml.XmlResolver = $null
        $xml.Load($reader)
    } finally { $reader.Dispose() }
    $ns = New-Object System.Xml.XmlNamespaceManager($xml.NameTable)
    $ns.AddNamespace("a", "http://schemas.microsoft.com/appx/appinstaller/2021")
    $root = $xml.SelectSingleNode("/a:AppInstaller",$ns)
    $main = $xml.SelectSingleNode("/a:AppInstaller/a:MainPackage",$ns)
    if ($null -eq $root -or $null -eq $main -or $xml.SelectNodes("/a:AppInstaller/a:MainPackage",$ns).Count -ne 1) {
        throw "Invalid native installer descriptor."
    }
    if ([Uri]$root.GetAttribute("Uri") -ne $InstallerUri) { throw "Descriptor channel URL mismatch." }
    if ($main.GetAttribute("Name") -cne "AgPlayer" -or $main.GetAttribute("Publisher") -cne $ExpectedPublisher -or
        $main.GetAttribute("ProcessorArchitecture") -cne "x64") { throw "Personal package identity/publisher mismatch." }
    if ($main.GetAttribute("Version") -cnotmatch "\A[0-9]{1,5}(\.[0-9]{1,5}){3}\z") { throw "Expected a four-component package version." }
    $version = [Version]$main.GetAttribute("Version")
    if ([Version]$root.GetAttribute("Version") -ne $version) { throw "Descriptor package version mismatch." }
    $package = [Uri]$main.GetAttribute("Uri")
    if (!$package.IsAbsoluteUri -or $package.GetLeftPart([UriPartial]::Authority) -cne $InstallerUri.GetLeftPart([UriPartial]::Authority) -or
        $package.UserInfo -or $package.Query -or $package.Fragment -or
        $package.AbsolutePath -cnotmatch "\A/releases/[1-9][0-9]*/windows\.msix\z") {
        throw "Package must resolve to this channel's HTTPS versioned MSIX."
    }
    $unexpected = @($root.ChildNodes | Where-Object {
        $_.NodeType -eq [System.Xml.XmlNodeType]::Element -and
        ($_.NamespaceURI -cne $ns.LookupNamespace("a") -or $_.LocalName -cnotin @("MainPackage","UpdateSettings"))
    })
    if ($unexpected.Count -ne 0 -or $xml.SelectNodes("/a:AppInstaller/a:UpdateSettings",$ns).Count -ne 1 -or
        $null -ne $xml.SelectSingleNode("//a:ForceUpdateFromAnyVersion",$ns)) {
        throw "Unexpected package/dependency/update settings."
    }
    $update = $xml.SelectSingleNode("/a:AppInstaller/a:UpdateSettings",$ns)
    $launch = $update.SelectSingleNode("a:OnLaunch",$ns)
    $bg = $update.SelectSingleNode("a:AutomaticBackgroundTask",$ns)
    $updateElements = @($update.ChildNodes | Where-Object { $_.NodeType -eq [System.Xml.XmlNodeType]::Element })
    if ($null -eq $launch -or $null -eq $bg -or $updateElements.Count -ne 2 -or
        $launch.GetAttribute("ShowPrompt") -cne "false" -or
        $launch.GetAttribute("UpdateBlocksActivation") -cne "false" -or
        $launch.GetAttribute("HoursBetweenUpdateChecks") -cne "0") {
        throw "Unexpected update settings."
    }
    $installed = @(Get-AppxPackage -Name "AgPlayer")
    foreach ($item in $installed) {
        if ($item.Publisher -cne $ExpectedPublisher) { throw "An installed personal package has a different Publisher." }
        if ([Version]$item.Version -gt $version) { throw "Refusing to downgrade the installed personal app." }
    }
    if ($PSCmdlet.ShouldProcess("AG Player $version","Install/register signed MSIX update channel")) {
        # Let the Windows deployment service verify package signatures and manage updates.
        Add-AppxPackage -Path $temp -AppInstallerFile -ErrorAction Stop
        Write-Host "AG Player update channel registered. Open the app from Start."
    }
} catch {
    Write-Error "AG Player installation stopped without uninstalling any existing app: $($_.Exception.Message)"
} finally {
    if (Test-Path -LiteralPath $temp) { Remove-Item -LiteralPath $temp -Force }
}
