param(
    [Parameter(Mandatory)] [string] $Build,
    [Parameter(Mandatory)] [string] $Archive,
    [switch] $Legacy,
    [switch] $Signed
)

$ErrorActionPreference = 'Stop'
$image = Join-Path $Build 'compose/binaries/main/app/NetworkHelm'
$expected = @{}
foreach ($file in Get-ChildItem -LiteralPath $image -File -Recurse -Include *.dll,*.exe) {
    $relative = [IO.Path]::GetRelativePath($image, $file.FullName).Replace('\', '/')
    $expected.Add($relative, (Get-FileHash -LiteralPath $file.FullName).Hash)
}
foreach ($name in 'NetworkHelm.exe', 'runtime/bin/jaas.dll') {
    if (!$expected.ContainsKey($name)) { throw "Missing $name in the Windows image" }
}

if (!$Legacy) {
    $files = 'LuciWeb.exe', 'Microsoft.Web.WebView2.Core.dll', 'Microsoft.Web.WebView2.WinForms.dll', 'WebView2Loader.dll'
    foreach ($name in $files) {
        $path = "app/resources/luci/$name"
        if ($Signed -and $name -eq 'LuciWeb.exe') {
            if ((Get-AuthenticodeSignature -LiteralPath (Join-Path $image $path)).Status -ne 'Valid') {
                throw "Invalid signature on $name"
            }
        } elseif ($expected[$path] -ne (Get-FileHash -LiteralPath (Join-Path $Build "appResources/windows/luci/$name")).Hash) {
            throw "$path differs from the WebView2 build"
        }
    }
}

$zip = [IO.Compression.ZipFile]::OpenRead($Archive)
try {
    foreach ($entry in $zip.Entries) {
        $path = $entry.FullName.Replace('\', '/')
        if ($path -notmatch '\.(dll|exe)$') { continue }
        if ($path -notmatch '^NetworkHelm/(.+)$' -or !$expected.ContainsKey($Matches[1])) { throw "Unexpected or duplicate $path" }
        $relative = $Matches[1]
        $stream = $entry.Open()
        try {
            if ((Get-FileHash -InputStream $stream).Hash -ne $expected[$relative]) { throw "Unexpected hash for $path" }
        } finally {
            $stream.Dispose()
        }
        $expected.Remove($relative)
    }
    if ($expected.Count) { throw "Missing binaries in the portable archive: $($expected.Keys -join ', ')" }
} finally {
    $zip.Dispose()
}
