[CmdletBinding(SupportsShouldProcess=$true)]
param(
    [ValidateRange(1024,65535)][int] $Port = 8444,
    [switch] $AllowPublicWifi,
    [switch] $Replace,
    [switch] $StartNow
)
$ErrorActionPreference = 'Stop'
$taskName = 'AG Player - Wi-Fi update discovery'
$existing = Get-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue
if ($existing -and !$Replace) {
    throw 'The relay task already exists. Use -Replace to update that task.'
}
if (!$PSCmdlet.ShouldProcess($taskName, 'Prepare the Wi-Fi relay and register it for the current Windows user')) { return }

$source = Join-Path $PSScriptRoot '../../server/personal-updates'
$runtime = Join-Path $env:LOCALAPPDATA 'AGPlayer/lan-relay'
$environment = Join-Path $runtime 'venv'
$null = New-Item -Path $runtime -ItemType Directory -Force
$python = Join-Path $environment 'Scripts/python.exe'
if (!(Test-Path -LiteralPath $python)) {
    $systemPython = (Get-Command python.exe -CommandType Application | Select-Object -First 1).Source
    & $systemPython -m venv $environment
    if ($LASTEXITCODE -ne 0) { throw 'Could not create the AG Player relay Python environment.' }
}
& $python -m pip --isolated install --disable-pip-version-check --index-url https://pypi.org/simple --only-binary=:all: -r (Join-Path $source 'requirements-lan.txt')
if ($LASTEXITCODE -ne 0) { throw 'Could not install the relay dependencies in its isolated environment.' }

if ($existing -and $existing.State -eq 'Running') { Stop-ScheduledTask -TaskName $taskName }
$script = Join-Path $runtime 'windows_lan_relay.py'
$log = Join-Path $runtime 'relay.log'
Copy-Item -LiteralPath (Join-Path $source 'windows_lan_relay.py') -Destination $script
$arguments = "-B `"$script`" --port $Port --log-file `"$log`""
if ($AllowPublicWifi) { $arguments += ' --allow-public-wifi' }
$action = New-ScheduledTaskAction -Execute (Join-Path $environment 'Scripts/pythonw.exe') -Argument $arguments -WorkingDirectory $runtime
$account = [System.Security.Principal.WindowsIdentity]::GetCurrent().Name
$trigger = New-ScheduledTaskTrigger -AtLogOn -User $account
$principal = New-ScheduledTaskPrincipal -UserId $account -LogonType Interactive -RunLevel Limited
$settings = New-ScheduledTaskSettingsSet -MultipleInstances IgnoreNew -ExecutionTimeLimit ([TimeSpan]::Zero) -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 1)
Register-ScheduledTask -TaskName $taskName -Action $action -Trigger $trigger -Principal $principal -Settings $settings -Force:$Replace | Out-Null
if ($StartNow) { Start-ScheduledTask -TaskName $taskName }
Get-ScheduledTask -TaskName $taskName | Select-Object TaskName, State
