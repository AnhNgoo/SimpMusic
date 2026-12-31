#Requires -RunAsAdministrator
[CmdletBinding(SupportsShouldProcess=$true)]
param(
    [Parameter(Mandatory)][string] $WifiInterface,
    [ValidateRange(1024,65535)][int] $Port = 48527,
    [switch] $AllowPublicWifi
)
$ErrorActionPreference = 'Stop'
$adapter = Get-NetAdapter -Physical | Where-Object { $_.Name -eq $WifiInterface -and $_.NdisPhysicalMedium -in 1,9 }
if (!$adapter) { throw "No physical Wi-Fi adapter named '$WifiInterface'." }
$profiles = if ($AllowPublicWifi) { @('Private','Public') } else { @('Private') }
$scope = @{
    Enabled = 'True'
    Direction = 'Inbound'
    Action = 'Allow'
    Profile = $profiles
    InterfaceAlias = $WifiInterface
    RemoteAddress = 'LocalSubnet'
    EdgeTraversalPolicy = 'Block'
}
$rules = @(
    @{ Name='AGPlayer-PairedSync-TCP'; LocalPort=$Port; Protocol='TCP'; DisplayName='AG Player Paired Sync TCP' }
    @{ Name='AGPlayer-PairedSync-UDP'; LocalPort=$Port; Protocol='UDP'; DisplayName='AG Player Paired Sync UDP' }
)
foreach ($rule in $rules) {
    if (Get-NetFirewallRule -Name $rule.Name -ErrorAction SilentlyContinue) {
        Write-Host "Firewall rule $($rule.Name) already exists — skipping."
        continue
    }
    if ($PSCmdlet.ShouldProcess($rule.DisplayName, "Allow LocalSubnet port $Port on Wi-Fi adapter $WifiInterface")) {
        New-NetFirewallRule @rule @scope | Select-Object Name, Enabled, Profile, LocalPort, Protocol
    }
}
