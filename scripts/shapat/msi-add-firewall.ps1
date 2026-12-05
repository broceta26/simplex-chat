# Shapat: adds the Windows Firewall rule for "Link a mobile" to the MSI that jpackage built.
#
# The phone links to the computer only over the local Wi-Fi/LAN. Shapat.exe (the jpackage launcher, which hosts
# the JVM and the chat core) listens on an automatic TCP port while "Link a mobile" is open, so the rule is
# per program, inbound TCP, remote address LocalSubnet only, on every profile (home Wi-Fi is often "Public").
#
# Install / upgrade / repair: first delete every rule for Shapat.exe (ours from an earlier version, and the
#   ones Windows creates from the "Windows Defender Firewall has blocked some features" prompt, which allow
#   any remote address or block the app), then add the one local-network rule. So there is never a duplicate.
# Uninstall (also the old version's uninstall during a major upgrade): delete every rule for Shapat.exe.
#
# The Compose plugin clears the jpackage resource dir before packaging, so main.wxs can not be overridden;
# the custom actions are added to the finished MSI with the Windows Installer API instead.
# Deferred, not impersonated (runs elevated as the installer service, no console window), return ignored
# so a missing firewall service never blocks the install.
param([Parameter(Mandatory = $true)][string]$Msi)
$ErrorActionPreference = 'Stop'

$ruleName = 'Shapat (link a mobile, local network)'
$netsh = '"[System64Folder]netsh.exe" advfirewall firewall'
$program = '[INSTALLDIR]Shapat.exe'
$clear = "$netsh delete rule name=all program=`"$program`""
$allow = "$netsh add rule name=`"$ruleName`" dir=in action=allow program=`"$program`" protocol=TCP remoteip=localsubnet profile=any enable=yes"

# 34 EXE with a working directory + 64 ignore exit code + 1024 deferred + 2048 no impersonation
$type = 34 + 64 + 1024 + 2048

$installer = New-Object -ComObject WindowsInstaller.Installer
function Invoke($obj, $name, $kind, $argList) { $obj.GetType().InvokeMember($name, $kind, $null, $obj, $argList) }
$db = Invoke $installer 'OpenDatabase' 'InvokeMethod' @((Resolve-Path $Msi).Path, 1)  # msiOpenDatabaseModeTransact

function Exec([string]$sql) {
  $view = Invoke $db 'OpenView' 'InvokeMethod' @($sql)
  Invoke $view 'Execute' 'InvokeMethod' $null | Out-Null
  Invoke $view 'Close' 'InvokeMethod' $null | Out-Null
}
function Count([string]$sql) {
  $view = Invoke $db 'OpenView' 'InvokeMethod' @($sql)
  Invoke $view 'Execute' 'InvokeMethod' $null | Out-Null
  $n = 0
  while (Invoke $view 'Fetch' 'InvokeMethod' $null) { $n++ }
  Invoke $view 'Close' 'InvokeMethod' $null | Out-Null
  $n
}

if ((Count "SELECT Directory FROM Directory WHERE Directory='INSTALLDIR'") -ne 1) { throw 'INSTALLDIR is missing from the MSI' }
if ((Count "SELECT Action FROM CustomAction WHERE Action='ShapatFwAllow'") -ne 0) { throw 'The MSI already has the Shapat firewall actions' }

$actions = @(
  @{ Id = 'ShapatFwRemove'; Target = $clear; Condition = 'REMOVE~="ALL"'; Seq = 3400 },     # before RemoveFiles (3500)
  @{ Id = 'ShapatFwClear'; Target = $clear; Condition = 'NOT REMOVE~="ALL"'; Seq = 6550 },  # before InstallFinalize (6600)
  @{ Id = 'ShapatFwAllow'; Target = $allow; Condition = 'NOT REMOVE~="ALL"'; Seq = 6560 }
)
foreach ($a in $actions) {
  if ($a.Target.Contains("'")) { throw "single quote in $($a.Id)" }
  if ($a.Target.Length -gt 255) { throw "$($a.Id) is longer than the 255 characters of CustomAction.Target" }
  Exec "INSERT INTO CustomAction (Action, Type, Source, Target) VALUES ('$($a.Id)', $type, 'INSTALLDIR', '$($a.Target)')"
  Exec "INSERT INTO InstallExecuteSequence (Action, Condition, Sequence) VALUES ('$($a.Id)', '$($a.Condition)', $($a.Seq))"
}
Invoke $db 'Commit' 'InvokeMethod' $null | Out-Null
[System.Runtime.InteropServices.Marshal]::FinalReleaseComObject($db) | Out-Null
[System.Runtime.InteropServices.Marshal]::FinalReleaseComObject($installer) | Out-Null
$db = $null; $installer = $null
[GC]::Collect(); [GC]::WaitForPendingFinalizers()

Write-Host "Added firewall actions to $Msi"
Write-Host "  allow: $allow"
Write-Host "  clear: $clear"
