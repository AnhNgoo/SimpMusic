#Requires -RunAsAdministrator
[CmdletBinding(SupportsShouldProcess=$true)]
param(
    [Parameter(Mandatory)][string] $WifiInterface,
    [ValidateRange(1024,65535)][int] $Port = 8444,
    [switch] $AllowPublicWifi
)
$ErrorActionPreference = 'Stop'
$adapter = Get-NetAdapter -Physical | Where-Object { $_.Name -eq $WifiInterface -and $_.NdisPhysicalMedium -in 1,9 }
if (!$adapter) { throw "No physical Wi-Fi adapter named '$WifiInterface'." }
$python = Join-Path $env:LOCALAPPDATA 'AGPlayer/lan-relay/venv/Scripts/python.exe'
if (!(Test-Path -LiteralPath $python)) { throw 'Register the relay for this Windows user first.' }
$basePython = & $python -c 'from pathlib import Path; import sys; print(Path(sys._base_executable).with_name("pythonw.exe"))'
if ($LASTEXITCODE -ne 0 -or !(Test-Path -LiteralPath $basePython -PathType Leaf)) { throw 'Cannot identify the scheduled relay executable.' }
$profiles = if ($AllowPublicWifi) { @('Private','Public') } else { @('Private') }
$scope = @{
    Enabled = 'True'
    Direction = 'Inbound'
    Action = 'Allow'
    Profile = $profiles
    Program = $basePython
    InterfaceAlias = $WifiInterface
    RemoteAddress = 'LocalSubnet'
    EdgeTraversalPolicy = 'Block'
}
$rules = @(
    @{ Name='AGPlayer-LanRelay-HTTPS'; LocalPort=$Port; Protocol='TCP'; DisplayName='AG Player Wi-Fi HTTPS' }
    @{ Name='AGPlayer-LanRelay-mDNS'; LocalPort=5353; Protocol='UDP'; DisplayName='AG Player Wi-Fi discovery' }
)
foreach ($rule in $rules) {
    if (Get-NetFirewallRule -Name $rule.Name -ErrorAction SilentlyContinue) {
        throw "Firewall rule $($rule.Name) already exists. Inspect it before changing its scope."
    }
}
foreach ($rule in $rules) {
    if ($PSCmdlet.ShouldProcess($rule.DisplayName, "Allow local subnet on Wi-Fi adapter $WifiInterface")) {
        New-NetFirewallRule @rule @scope | Select-Object Name, Enabled, Profile
    }
}
