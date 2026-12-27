param(
    [Parameter(Mandatory, ParameterSetName = 'Sign')] [string] $Launcher,
    [Parameter(ParameterSetName = 'Sign')]
    [Parameter(Mandatory, ParameterSetName = 'Verify')] [string] $Package,
    [Parameter(Mandatory, ParameterSetName = 'Verify')] [switch] $VerifyOnly,
    [switch] $Msi
)

$ErrorActionPreference = 'Stop'
if (!$VerifyOnly) {
    if ([string]::IsNullOrWhiteSpace($env:WINDOWS_PFX_BASE64)) { throw 'WINDOWS_PFX_BASE64 is missing' }
    if ([string]::IsNullOrEmpty($env:WINDOWS_PFX_PASSWORD)) { throw 'WINDOWS_PFX_PASSWORD is missing' }
}
$signtool = Get-ChildItem 'C:\Program Files (x86)\Windows Kits\10\bin\*\x64\signtool.exe' |
    Sort-Object FullName -Descending | Select-Object -First 1
if (-not $signtool) { throw 'signtool.exe not found' }

function Test-NetworkHelmSignature([string] $Path) {
    & $signtool.FullName verify /pa /all /tw $Path
    if ($LASTEXITCODE -ne 0) { throw "Signature or timestamp verification failed for $Path" }
}

$targets = @($Launcher)
if (!$Package) {
    $hostPath = Join-Path (Split-Path -Parent $Launcher) 'app/resources/luci/LuciWeb.exe'
    if (Test-Path -LiteralPath $hostPath) { $targets += $hostPath }
}
if ($Package) {
    $zip = [IO.Compression.ZipFile]::OpenRead("$Package-portable.zip")
    try {
        $entries = @($zip.Entries | Where-Object { $_.FullName.Replace('\', '/') -eq 'NetworkHelm/NetworkHelm.exe' })
        if ($entries.Count -ne 1) { throw "Expected one launcher in $Package-portable.zip" }
        if ($VerifyOnly) {
            $Launcher = Join-Path $env:RUNNER_TEMP ([guid]::NewGuid().ToString() + '.exe')
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entries[0], $Launcher)
        } else {
            $stream = $entries[0].Open()
            try {
                $packed = (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash
            } finally {
                $stream.Dispose()
            }
            if ($packed -ne (Get-FileHash -LiteralPath $Launcher -Algorithm SHA256).Hash) {
                throw "The launcher in $Package-portable.zip differs from the signed image"
            }
        }
    } finally {
        $zip.Dispose()
    }
    Test-NetworkHelmSignature $Launcher
    $targets = @("$Package-setup.exe")
    if ($Msi) { $targets += "$Package.msi" }
    if ($VerifyOnly) {
        foreach ($target in $targets) { Test-NetworkHelmSignature $target }
        return
    }
}

$pfx = Join-Path $env:RUNNER_TEMP ([guid]::NewGuid().ToString() + '.pfx')
try {
    [IO.File]::WriteAllBytes($pfx, [Convert]::FromBase64String($env:WINDOWS_PFX_BASE64))
    foreach ($target in $targets) {
        & $signtool.FullName sign /f $pfx /p $env:WINDOWS_PFX_PASSWORD /fd SHA256 `
            /tr http://timestamp.digicert.com /td SHA256 $target
        if ($LASTEXITCODE -ne 0) { throw "Signing failed for $target" }
        Test-NetworkHelmSignature $target
    }
} finally {
    if (Test-Path -LiteralPath $pfx) { Remove-Item -LiteralPath $pfx -Force }
}
