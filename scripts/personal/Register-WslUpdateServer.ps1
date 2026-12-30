# Run locally on Windows as the owner of the WSL distribution.
# Does not create a certificate, open a firewall, modify AppX volume or expose the server publicly.
[CmdletBinding(SupportsShouldProcess=$true)]
param(
    [Parameter(Mandatory)][ValidateNotNullOrEmpty()][string] $Distro,
    [Parameter(Mandatory)][string] $ServerScript,
    [Parameter(Mandatory)][string] $StoreRoot,
    [Parameter(Mandatory)][string] $TlsCert,
    [Parameter(Mandatory)][string] $TlsKey,
    [string] $ManifestPublicKey,
    [string] $BindAddress = '127.0.0.1',
    [ValidateRange(1024,65535)][int] $Port = 8443,
    [switch] $Replace,
    [switch] $StartNow
)
$ErrorActionPreference = 'Stop'
if ($env:OS -ne 'Windows_NT') { throw 'Run this on the Windows host, not inside WSL.' }
function Assert-PosixPath([string] $Path) {
    if (!$Path.StartsWith('/') -or $Path -match '["\r\n\x00]' -or $Path.EndsWith('/..')) {
        throw "Expected an absolute, safe WSL path: $Path"
    }
}
function Quote-TaskArgument([string] $Value) {
    if ($Value -match '["\r\n\x00]' -or $Value.EndsWith('\')) {
        throw 'Invalid scheduled-task argument.'
    }
    # WSL parses leading switches from the raw Windows command line.
    if ($Value -match '\s') { return '"' + $Value + '"' }
    return $Value
}
foreach ($path in @($ServerScript,$StoreRoot,$TlsCert,$TlsKey)) { Assert-PosixPath $path }
if ($ManifestPublicKey) { Assert-PosixPath $ManifestPublicKey }
if ($TlsKey -eq $StoreRoot -or $TlsKey.StartsWith($StoreRoot.TrimEnd('/') + '/')) {
    throw 'Keep the TLS key outside the served directory.'
}
$ip = [System.Net.IPAddress]::Parse($BindAddress)
if ($ip.AddressFamily -ne [System.Net.Sockets.AddressFamily]::InterNetwork) { throw 'Use a private IPv4 address.' }
$b = $ip.GetAddressBytes()
$private = ($b[0] -eq 10) -or ($b[0] -eq 172 -and $b[1] -ge 16 -and $b[1] -le 31) -or ($b[0] -eq 192 -and $b[1] -eq 168) -or ($BindAddress -eq '127.0.0.1')
if (!$private) { throw 'Bind only to a private LAN address or loopback, never a wildcard/public IP.' }
$wsl = (Get-Command wsl.exe -CommandType Application | Select-Object -First 1).Source
$taskName = 'AG Player - WSL update server'
if ((Get-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue) -and !$Replace) {
    throw 'Task already exists. Review it and use -Replace only when intentionally updating it.'
}
$files = @($ServerScript,$TlsCert,$TlsKey)
if ($ManifestPublicKey) { $files += $ManifestPublicKey }
foreach ($file in $files) {
    & $wsl --distribution $Distro --exec test -r $file
    if ($LASTEXITCODE -ne 0) { throw "Cannot read required WSL file: $file" }
}
& $wsl --distribution $Distro --exec test -d $StoreRoot
if ($LASTEXITCODE -ne 0) { throw "WSL store does not exist: $StoreRoot" }
$python = '/usr/bin/python3'
& $wsl --distribution $Distro --exec test -x $python
if ($LASTEXITCODE -ne 0) { throw "Install Python 3 in $Distro at $python." }
$argsList = @('--distribution',$Distro,'--cd','/','--exec',$python,'-B',$ServerScript,'--root',$StoreRoot,'--bind',$BindAddress,'--port',[string]$Port,'--cert',$TlsCert,'--key',$TlsKey)
if ($ManifestPublicKey) { $argsList += @('--manifest-public-key',$ManifestPublicKey) }
$arguments = ($argsList | ForEach-Object { Quote-TaskArgument $_ }) -join ' '
$identity = [System.Security.Principal.WindowsIdentity]::GetCurrent().Name
$action = New-ScheduledTaskAction -Execute $wsl -Argument $arguments
$trigger = New-ScheduledTaskTrigger -AtLogOn -User $identity
$principal = New-ScheduledTaskPrincipal -UserId $identity -LogonType Interactive -RunLevel Limited
$settings = New-ScheduledTaskSettingsSet -MultipleInstances IgnoreNew -ExecutionTimeLimit ([TimeSpan]::Zero) -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 1)
if ($PSCmdlet.ShouldProcess($taskName,'Register current-user WSL HTTPS server at logon')) {
    if ($Replace) {
        Register-ScheduledTask -TaskName $taskName -Action $action -Trigger $trigger -Principal $principal -Settings $settings -Force | Out-Null
    } else {
        Register-ScheduledTask -TaskName $taskName -Action $action -Trigger $trigger -Principal $principal -Settings $settings | Out-Null
    }
    if ($StartNow) { Start-ScheduledTask -TaskName $taskName }
    Get-ScheduledTask -TaskName $taskName | Select-Object TaskName, State
}
