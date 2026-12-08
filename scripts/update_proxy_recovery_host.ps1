param(
    [Parameter(Mandatory = $true)]
    [string]$LogPath,
    [Parameter(Mandatory = $true)]
    [string]$StopPath
)

$ErrorActionPreference = "Stop"
$proxy = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 0)
$origin = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 0)
$encoding = [System.Text.Encoding]::ASCII
$heldClient = $null
$proxyCount = 0
$directCount = 0
[System.IO.File]::WriteAllText($LogPath, "", [System.Text.Encoding]::UTF8)

function Add-Observation([string]$Value) {
    [System.IO.File]::AppendAllText($LogPath, $Value + [Environment]::NewLine, [System.Text.Encoding]::UTF8)
}

try {
    $proxy.Start()
    $origin.Start()
    $proxyPort = ([System.Net.IPEndPoint]$proxy.LocalEndpoint).Port
    $originPort = ([System.Net.IPEndPoint]$origin.LocalEndpoint).Port
    Add-Observation "READY:${proxyPort}:$originPort"
    $deadline = (Get-Date).AddMinutes(4)
    while ((Get-Date) -lt $deadline) {
        while ($origin.Pending()) {
            $client = $origin.AcceptTcpClient()
            $client.Dispose()
            $directCount++
            Add-Observation "DIRECT:$directCount"
        }
        if ($null -ne $heldClient -and $heldClient.Client.Poll(0, [System.Net.Sockets.SelectMode]::SelectRead)) {
            if ($heldClient.GetStream().ReadByte() -ne -1) { throw "Unexpected data before CONNECT response" }
            $heldClient.Dispose()
            $heldClient = $null
            Add-Observation "CLOSED:1"
        }
        if ($proxy.Pending()) {
            $client = $proxy.AcceptTcpClient()
            try {
                $client.ReceiveTimeout = 5000
                $reader = [System.IO.StreamReader]::new($client.GetStream(), $encoding, $false, 1024, $true)
                try {
                    $request = $reader.ReadLine()
                    $headerCount = 0
                    while ($null -ne ($line = $reader.ReadLine()) -and $line.Length -gt 0) {
                        if (++$headerCount -gt 100) { throw "Too many fixture request headers" }
                    }
                } finally { $reader.Dispose() }
                if ($request -eq "CONNECT 127.0.0.1:$originPort HTTP/1.1") {
                    $proxyCount++
                    Add-Observation "PROXY:$proxyCount"
                    if ($proxyCount -eq 1) {
                        $heldClient = $client
                        $client = $null
                    }
                }
                if ($null -ne $client) {
                    $bytes = $encoding.GetBytes("HTTP/1.1 502 Bad Gateway`r`nContent-Length: 0`r`nConnection: close`r`n`r`n")
                    $client.GetStream().Write($bytes, 0, $bytes.Length)
                    $client.GetStream().Flush()
                }
            } finally {
                if ($null -ne $client) { $client.Dispose() }
            }
        }
        if (Test-Path -LiteralPath $StopPath) {
            Add-Observation "DONE:${proxyCount}:$directCount"
            exit 0
        }
        Start-Sleep -Milliseconds 25
    }
    throw "Host proxy observation timed out"
} catch {
    Add-Observation "ERROR:$($_.Exception.GetType().Name)"
    Write-Error $_
    exit 1
} finally {
    if ($null -ne $heldClient) { $heldClient.Dispose() }
    $proxy.Stop()
    $origin.Stop()
}
