[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^[a-zA-Z0-9_][a-zA-Z0-9_.-]*@[a-zA-Z0-9][a-zA-Z0-9.-]*$')]
    [string]$SshTarget,
    [Parameter(Mandatory)][string]$IdentityFile,
    [Parameter(Mandatory)][string]$KnownHostsFile,
    [Parameter(Mandatory)][string]$PythonPath,
    [Parameter(Mandatory)][string]$BackendDirectory,
    [Parameter(Mandatory)][string]$LogDirectory,
    [ValidateRange(1, 65535)][int]$LocalDatabasePort = 25432,
    [ValidateRange(1, 65535)][int]$LocalStoragePort = 29000,
    [ValidateRange(1, 65535)][int]$RemoteDatabasePort = 5432,
    [ValidateRange(1, 65535)][int]$RemoteStoragePort = 9000
)

$ErrorActionPreference = 'Stop'
if ($LocalDatabasePort -eq $LocalStoragePort) { throw 'The local forwarded ports must be distinct.' }
$ssh = (Get-Command ssh.exe -CommandType Application).Source
$identity = (Resolve-Path -LiteralPath $IdentityFile).Path
$knownHosts = (Resolve-Path -LiteralPath $KnownHostsFile).Path
$python = (Resolve-Path -LiteralPath $PythonPath).Path
$backend = (Resolve-Path -LiteralPath $BackendDirectory).Path
$logs = (Resolve-Path -LiteralPath $LogDirectory).Path
$statusLog = Join-Path $logs 'local-worker-status.log'
$ports = @($LocalDatabasePort, $LocalStoragePort)
# OpenSSH parses -o values as ssh_config entries, including their inner quotes.
$knownHostsOption = 'UserKnownHostsFile="' + $knownHosts.Replace('\', '/') + '"'
$arguments = @(
    '-N', '-T', '-o', 'BatchMode=yes', '-o', 'ConnectTimeout=10',
    '-o', 'StrictHostKeyChecking=yes', '-o', $knownHostsOption,
    '-o', 'IdentitiesOnly=yes', '-i', $identity, '-o', 'ExitOnForwardFailure=yes',
    '-o', 'ServerAliveInterval=20', '-o', 'ServerAliveCountMax=3',
    '-L', "127.0.0.1:${LocalDatabasePort}:127.0.0.1:$RemoteDatabasePort",
    '-L', "127.0.0.1:${LocalStoragePort}:127.0.0.1:$RemoteStoragePort", $SshTarget
)
$sshArguments = ($arguments | ForEach-Object {
    if ($_ -match '[\s"]') { '"' + $_.Replace('"', '\"') + '"' } else { $_ }
}) -join ' '

function Write-WorkerStatus([string]$Message) {
    Add-Content -LiteralPath $statusLog -Value ('{0:o} {1}' -f [DateTime]::Now, $Message)
}

function Start-PrivateTunnel {
    $process = Start-Process -FilePath $ssh -ArgumentList $sshArguments -PassThru -WindowStyle Hidden `
        -RedirectStandardError (Join-Path $logs 'local-tunnel-error.log')
    try {
        for ($attempt = 0; $attempt -lt 14; $attempt++) {
            if ($process.HasExited) { throw 'The SSH tunnel exited before both ports were ready.' }
            $listeners = @(Get-NetTCPConnection -State Listen -LocalAddress 127.0.0.1 -LocalPort $ports `
                -OwningProcess $process.Id -ErrorAction SilentlyContinue | Select-Object -ExpandProperty LocalPort -Unique)
            if ($listeners.Count -eq $ports.Count) { return $process }
            Start-Sleep -Seconds 1
        }
        throw 'The SSH tunnel did not open both forwarded ports.'
    } catch {
        if (!$process.HasExited) { Stop-Process -Id $process.Id -ErrorAction SilentlyContinue }
        throw
    }
}

$tunnel = $null
$worker = $null
try {
    $tunnel = Start-PrivateTunnel
    Write-WorkerStatus 'Private tunnel established; starting GPU worker'
    $worker = Start-Process -FilePath $python -ArgumentList '-m', 'app.worker.main', '--avatar', '--serve' `
        -WorkingDirectory $backend -PassThru -WindowStyle Hidden `
        -RedirectStandardOutput (Join-Path $logs 'local-worker.log') `
        -RedirectStandardError (Join-Path $logs 'local-worker-error.log')
    while (!$worker.WaitForExit(10000)) {
        if (!$tunnel.HasExited) { continue }
        Write-WorkerStatus 'Private SSH tunnel disconnected; reconnecting'
        try {
            $tunnel = Start-PrivateTunnel
            Write-WorkerStatus 'Private SSH tunnel reconnected'
        } catch {
            Write-WorkerStatus ('Private SSH reconnect failed: ' + $_.Exception.Message)
            if ($worker.WaitForExit(30000)) { break }
        }
    }
    throw "GPU worker exited with status $($worker.ExitCode)."
} finally {
    if ($worker -and !$worker.HasExited) { Stop-Process -Id $worker.Id -ErrorAction SilentlyContinue }
    if ($tunnel -and !$tunnel.HasExited) { Stop-Process -Id $tunnel.Id -ErrorAction SilentlyContinue }
}
