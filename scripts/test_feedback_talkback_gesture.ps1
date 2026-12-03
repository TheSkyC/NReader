# Install the tagBenchmark app and AndroidTest APKs, then enable TalkBack before running.
# Requires adb on PATH and an authenticated local Android emulator console.
param(
    [Parameter(Mandatory = $true)]
    [ValidatePattern('^emulator-\d+$')]
    [string]$Serial
)

$ErrorActionPreference = "Stop"
$adb = (Get-Command adb -ErrorAction Stop).Source
$port = [int]($Serial -replace '^emulator-', '')
$session = [Guid]::NewGuid().ToString('N').Substring(0, 16)
$test = 'com.theskyc.nreader.FeedbackSearchDeviceTest#talkBackHardwareGestureActivatesFeedbackAction'
$runner = 'com.theskyc.nreader.tagbenchmark.test/com.theskyc.nreader.TagBenchmarkRunner'
$outputPath = Join-Path $env:TEMP "nreader-feedback-gesture-$session.out"
$errorPath = Join-Path $env:TEMP "nreader-feedback-gesture-$session.err"
$process = $null
$console = $null

function Invoke-Adb([string[]]$Arguments) {
    $output = & $adb -s $Serial @Arguments 2>&1
    if ($LASTEXITCODE -ne 0) { throw "adb failed: $($output -join ' ')" }
    return $output -join "`n"
}

function Wait-Marker([string]$Name, [int]$TimeoutSeconds) {
    $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
    while ([DateTime]::UtcNow -lt $deadline) {
        $lines = Invoke-Adb @('logcat', '-d', '-s', 'FeedbackGestureTest:I', '*:S')
        $match = [regex]::Match($lines, "$session $Name(?: (\d+) (\d+))?")
        if ($match.Success) { return $match }
        if ($process.HasExited) { throw "Instrumentation ended before $Name" }
        Start-Sleep -Milliseconds 200
    }
    throw "Timed out waiting for $Name"
}

function Send-Console([string]$Command) {
    $writer.WriteLine($Command)
    while ($true) {
        $reply = $reader.ReadLine()
        if ($reply -eq 'OK') { return }
        if ($null -eq $reply -or $reply.StartsWith('KO')) { throw 'Emulator console command failed' }
    }
}

if ((Invoke-Adb @('shell', 'settings', 'get', 'secure', 'touch_exploration_enabled')).Trim() -ne '1') {
    throw 'Enable TalkBack and touch exploration before running this test'
}

try {
    $console = [System.Net.Sockets.TcpClient]::new('127.0.0.1', $port)
    $console.ReceiveTimeout = 10000
    $stream = $console.GetStream()
    $reader = [System.IO.StreamReader]::new($stream)
    $writer = [System.IO.StreamWriter]::new($stream)
    $writer.AutoFlush = $true
    while (($line = $reader.ReadLine()) -ne 'OK') {
        if ($null -eq $line) { throw 'Emulator console closed' }
    }
    $authToken = [System.IO.File]::ReadAllText((Join-Path $env:USERPROFILE '.emulator_console_auth_token')).Trim()
    Send-Console ('auth ' + $authToken)

    $arguments = @('-s', $Serial, 'shell', 'am', 'instrument', '-w', '-r', '-e', 'class', $test,
        '-e', 'feedbackGestureSession', $session, $runner)
    $process = Start-Process -FilePath $adb -ArgumentList $arguments -RedirectStandardOutput $outputPath `
        -RedirectStandardError $errorPath -PassThru
    $position = Wait-Marker 'EXPLORE' 60
    if (-not $position.Groups[1].Success -or -not $position.Groups[2].Success) { throw 'Missing action coordinates' }
    $x = $position.Groups[1].Value
    $y = $position.Groups[2].Value
    Send-Console "event mouse $x $y 0 1"
    Start-Sleep -Milliseconds 400
    Send-Console "event mouse $x $y 0 0"
    $null = Wait-Marker 'DOUBLE' 20
    Send-Console "event mouse $x $y 0 1"
    Start-Sleep -Milliseconds 55
    Send-Console "event mouse $x $y 0 0"
    Start-Sleep -Milliseconds 65
    Send-Console "event mouse $x $y 0 1"
    Start-Sleep -Milliseconds 55
    Send-Console "event mouse $x $y 0 0"
    if (-not $process.WaitForExit(30000)) { throw 'Instrumentation did not finish' }
    $output = [System.IO.File]::ReadAllText($outputPath)
    if ($process.ExitCode -ne 0 -or $output -notmatch 'OK \(1 test\)' -or $output -match 'FAILURES!!!') {
        throw "Gesture test failed:`n$output"
    }
    Write-Output 'TalkBack exploration and double-tap test passed.'
} finally {
    if ($process -and -not $process.HasExited) { $process.Kill(); $process.WaitForExit() }
    if ($console) { $console.Dispose() }
    Remove-Item -LiteralPath $outputPath, $errorPath -ErrorAction SilentlyContinue
}
