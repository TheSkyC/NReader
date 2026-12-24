param(
    [ValidateSet("MinApi26", "MinApi28")]
    [string]$Flavor = "MinApi28",
    [Parameter(Mandatory = $true)]
    [string]$Serial
)

$ErrorActionPreference = "Stop"
$repoRoot = Split-Path -Parent $PSScriptRoot
$adb = (Get-Command adb -ErrorAction Stop).Source
$powershell = (Get-Command powershell.exe -ErrorAction Stop).Source
$variant = $Flavor.ToLowerInvariant()
$targetApk = Join-Path $repoRoot "app\build\outputs\apk\$variant\tagBenchmark\app-$variant-tagBenchmark.apk"
$testApk = Join-Path $repoRoot "app\build\outputs\apk\androidTest\$variant\tagBenchmark\app-$variant-tagBenchmark-androidTest.apk"
$targetPackage = "com.theskyc.nreader.tagbenchmark"
$testPackage = "$targetPackage.test"
$runner = "$testPackage/com.theskyc.nreader.TagBenchmarkRunner"
$setupTest = "com.theskyc.nreader.async.UpdateProxyProcessRecoveryTest#holdsScheduledProxyDownloadForExternalProcessStop"
$probe = "$targetPackage/com.theskyc.nreader.UpdateProxyRecoveryProbeActivity"
$logDirectory = Join-Path $repoRoot "app\build\proxy-recovery"
$hostServer = Join-Path $PSScriptRoot "update_proxy_recovery_host.ps1"
$token = [Guid]::NewGuid().ToString("N").Substring(0, 16)
$stdoutPath = Join-Path $logDirectory "$token-setup.out"
$hostLog = Join-Path $logDirectory "$token-host.log"
$hostStop = Join-Path $logDirectory "$token-stop"
$hostProcess = $null
$runnerProcess = $null
$installedPackages = @()
$reversePorts = @()
$cleanupProblems = @()

function Invoke-Adb([string[]]$Arguments) {
    $output = & $adb -s $Serial @Arguments 2>&1
    if ($LASTEXITCODE -ne 0) { throw "adb $($Arguments -join ' ') failed: $($output -join "`n")" }
    return $output -join "`n"
}

if (!(Test-Path $targetApk) -or !(Test-Path $testApk)) {
    throw "Build both :app:assemble${Flavor}TagBenchmark and :app:assemble${Flavor}TagBenchmarkAndroidTest first"
}
if ($Serial -notmatch '^emulator-\d+$') { throw "This test requires an explicitly selected local emulator" }
if ((Invoke-Adb @("shell", "am", "get-current-user")).Trim() -ne "0") { throw "Use the emulator's owner profile" }
$sdk = [int](Invoke-Adb @("shell", "getprop", "ro.build.version.sdk")).Trim()
if ($sdk -lt 26 -or ($Flavor -eq "MinApi28" -and $sdk -lt 28)) { throw "Emulator does not support $Flavor" }
$packages = Invoke-Adb @("shell", "pm", "list", "packages", "-u")
foreach ($package in @($targetPackage, $testPackage)) {
    if ($packages -match ("(?m)^package:" + [regex]::Escape($package) + "\r?$")) {
        throw "Benchmark package already exists; refusing to overwrite its data: $package"
    }
}
New-Item -ItemType Directory -Force -Path $logDirectory | Out-Null

try {
    foreach ($item in @(@($targetPackage, $targetApk), @($testPackage, $testApk))) {
        $options = @("install", "--no-incremental")
        if ($sdk -ge 28) { $options += "-R" }
        $installed = Invoke-Adb ($options + @("-t", "-g", $item[1]))
        if ($installed -notmatch '(?m)^Success\r?$') { throw "Installation failed: $installed" }
        $installedPackages += $item[0]
    }
    # Start-Process joins arguments; quote paths so repository paths may contain spaces.
    $hostArguments = @("-NoProfile", "-ExecutionPolicy", "Bypass", "-File", ('"' + $hostServer + '"'),
        "-LogPath", ('"' + $hostLog + '"'), "-StopPath", ('"' + $hostStop + '"'))
    $hostProcess = Start-Process -FilePath $powershell -ArgumentList $hostArguments -PassThru -NoNewWindow `
        -RedirectStandardOutput (Join-Path $logDirectory "$token-host.out") `
        -RedirectStandardError (Join-Path $logDirectory "$token-host.err")
    $deadline = (Get-Date).AddSeconds(15)
    do {
        if ($hostProcess.HasExited) { throw "Host proxy fixture exited during startup; inspect $logDirectory" }
        $ready = $null
        if (Test-Path $hostLog) {
            $hostOutput = [System.IO.File]::ReadAllText($hostLog)
            if (![string]::IsNullOrWhiteSpace($hostOutput)) {
                $ready = [regex]::Match($hostOutput, 'READY:(\d+):(\d+)')
            }
        }
        if ($null -ne $ready -and $ready.Success) { break }
        Start-Sleep -Milliseconds 100
    } while ((Get-Date) -lt $deadline)
    if ($null -eq $ready -or !$ready.Success) { throw "Host fixture did not start" }
    $proxyPort = $ready.Groups[1].Value
    $originPort = $ready.Groups[2].Value
    foreach ($port in @($proxyPort, $originPort)) {
        Invoke-Adb @("reverse", "--no-rebind", "tcp:$port", "tcp:$port") | Out-Null
        $reversePorts += $port
    }

    $arguments = @("-s", $Serial, "shell", "am", "instrument", "-w", "-r", "-e", "class", $setupTest,
        "-e", "recoveryPhase", "update-proxy-process", "-e", "recoveryToken", $token,
        "-e", "proxyPort", $proxyPort, "-e", "originPort", $originPort, $runner)
    $runnerProcess = Start-Process -FilePath $adb -ArgumentList $arguments -PassThru -NoNewWindow `
        -RedirectStandardOutput $stdoutPath -RedirectStandardError (Join-Path $logDirectory "$token-setup.err")
    $oldProcessId = $null
    $deadline = (Get-Date).AddSeconds(50)
    while ((Get-Date) -lt $deadline) {
        if ($runnerProcess.HasExited) { throw "Setup exited before its marker; inspect $stdoutPath" }
        $log = Invoke-Adb @("logcat", "-d", "-s", "TagRecoveryProcessDeath:I", "*:S")
        $marker = [regex]::Match($log, ('READY:' + $token + ':(\d+)\b'))
        if ($marker.Success -and (Get-Content $hostLog -Raw) -match '(?m)^PROXY:1\r?$') {
            $oldProcessId = $marker.Groups[1].Value
            break
        }
        Start-Sleep -Milliseconds 250
    }
    if ($null -eq $oldProcessId) { throw "Worker did not reach the proxy in the original process" }
    $processPattern = "(?m)^\s*$oldProcessId\s+$([regex]::Escape($targetPackage))\s*$"
    if ($runnerProcess.HasExited -or (Invoke-Adb @("shell", "ps", "-A", "-o", "PID,NAME")) -notmatch $processPattern) {
        throw "Prepared app process already exited"
    }
    Invoke-Adb @("shell", "am", "force-stop", $targetPackage) | Out-Null
    if (!$runnerProcess.WaitForExit(20000)) { throw "Instrumentation did not exit after force-stop" }
    if ((Invoke-Adb @("shell", "ps", "-A", "-o", "PID,NAME")) -match $processPattern -or
        (Get-Content $stdoutPath -Raw) -notmatch 'INSTRUMENTATION_RESULT: shortMsg=Process crashed\.') {
        throw "The expected app process termination was not observed"
    }

    Invoke-Adb @("shell", "am", "start", "-W", "-n", $probe, "--es", "token", $token) | Out-Null
    $deadline = (Get-Date).AddSeconds(130)
    $result = $null
    while ((Get-Date) -lt $deadline) {
        if ($hostProcess.HasExited) { throw "Host proxy fixture stopped before recovery completed" }
        $log = Invoke-Adb @("logcat", "-d", "-s", "UpdateProxyRecoveryProbe:I", "*:S")
        $result = [regex]::Match($log, ('(PASS|FAIL|ERROR|TIMEOUT):' + $token + ':(\d+)(?::([a-f0-9-]+):(\d+))?'))
        if ($result.Success) { break }
        Start-Sleep -Milliseconds 250
    }
    $log | Set-Content -LiteralPath (Join-Path $logDirectory "$token-probe.log") -Encoding UTF8
    if (!$result.Success -or $result.Groups[1].Value -ne "PASS" -or $result.Groups[2].Value -eq $oldProcessId) {
        throw "Original WorkManager task did not recover in a new process: $($result.Value)"
    }
    [System.IO.File]::WriteAllText($hostStop, "done")
    if (!$hostProcess.WaitForExit(10000) -or $hostProcess.ExitCode -ne 0) { throw "Host observation did not finish" }
    $observed = Get-Content $hostLog -Raw
    if ($observed -notmatch '(?m)^CLOSED:1\r?$' -or $observed -notmatch '(?m)^DONE:2:0\r?$') {
        throw "Expected two proxy requests, closure after process termination, and no direct request: $observed"
    }
    Write-Output "PASS: $Flavor API $sdk; PID $oldProcessId -> $($result.Groups[2].Value); Work $($result.Groups[3].Value); attempt $($result.Groups[4].Value); proxy 2, direct 0. Logs: $logDirectory\$token-*"
} finally {
    foreach ($package in $installedPackages) {
        try {
            $existing = Invoke-Adb @("shell", "pm", "list", "packages", "-u")
            if ($existing -match ("(?m)^package:" + [regex]::Escape($package) + "\r?$")) {
                $removed = Invoke-Adb @("uninstall", $package)
                if ($removed.Trim() -ne "Success") { throw $removed }
            }
        } catch { $cleanupProblems += "Could not remove test package ${package}: $_" }
    }
    foreach ($port in $reversePorts) {
        try { Invoke-Adb @("reverse", "--remove", "tcp:$port") | Out-Null }
        catch { $cleanupProblems += "Could not remove adb reverse tcp:${port}: $_" }
    }
    foreach ($process in @($runnerProcess, $hostProcess)) {
        if ($null -ne $process -and !$process.HasExited) { Stop-Process -Id $process.Id -Force }
    }
    if ($cleanupProblems.Count -gt 0) { throw ($cleanupProblems -join "`n") }
}
