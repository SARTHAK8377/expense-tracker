# Builds the adaptive launcher icon foreground from a transparent 3D render.
# Usage: powershell -File design\make_launcher_icon.ps1 -Source design\icon-concepts-3d\renders\coins-fg.png
# Crops to the visible pixels, centres them, scales the longest side to $Fill of the 108 dp canvas
# (0.58 clipped the top coin under a circle mask), and writes
# mipmap-*/ic_launcher_foreground.png at every density. Also writes a 512 px Play Store icon
# from the full render next to the source when -StoreSource is given.
param(
    [Parameter(Mandatory = $true)][string]$Source,
    [string]$StoreSource,
    [double]$Fill = 0.47,
    # Shift as a fraction of the canvas. The tall stack and its coin sit in the top-right corner of
    # the crop, so moving left and down keeps that coin inside a circle mask.
    [double]$OffsetX = -0.035,
    [double]$OffsetY = 0.04,
    [string]$Res
)
if (-not $Res) { $Res = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\app\src\main\res')) }
if (-not (Test-Path (Join-Path $Res 'values'))) { throw "Not an Android res folder: $Res" }
Add-Type -AssemblyName System.Drawing
$src = [Drawing.Bitmap]::FromFile((Resolve-Path $Source))

# Bounding box of pixels that are more than faintly visible (sampled every 2 px; plenty at 1024).
$minX = $src.Width; $minY = $src.Height; $maxX = 0; $maxY = 0
for ($y = 0; $y -lt $src.Height; $y += 2) {
    for ($x = 0; $x -lt $src.Width; $x += 2) {
        if ($src.GetPixel($x, $y).A -gt 24) {
            if ($x -lt $minX) { $minX = $x }; if ($x -gt $maxX) { $maxX = $x }
            if ($y -lt $minY) { $minY = $y }; if ($y -gt $maxY) { $maxY = $y }
        }
    }
}
$bw = $maxX - $minX + 2; $bh = $maxY - $minY + 2
"content box: x $minX..$maxX, y $minY..$maxY ($bw x $bh)"

$densities = @{ 'mdpi' = 108; 'hdpi' = 162; 'xhdpi' = 216; 'xxhdpi' = 324; 'xxxhdpi' = 432 }
foreach ($d in $densities.Keys) {
    $size = $densities[$d]
    $scale = ($size * $Fill) / [Math]::Max($bw, $bh)
    $w = $bw * $scale; $h = $bh * $scale
    $bmp = New-Object Drawing.Bitmap $size, $size, ([Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [Drawing.Graphics]::FromImage($bmp)
    $g.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.PixelOffsetMode = [Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $g.Clear([Drawing.Color]::Transparent)
    $dest = New-Object Drawing.RectangleF (($size - $w) / 2 + $size * $OffsetX), (($size - $h) / 2 + $size * $OffsetY), $w, $h
    $g.DrawImage($src, $dest, (New-Object Drawing.RectangleF $minX, $minY, $bw, $bh), [Drawing.GraphicsUnit]::Pixel)
    $g.Dispose()
    $dir = Join-Path $Res "mipmap-$d"
    New-Item -ItemType Directory -Force $dir | Out-Null
    $bmp.Save((Join-Path $dir 'ic_launcher_foreground.png'), [Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
    "wrote mipmap-$d/ic_launcher_foreground.png ($size px)"
}
$src.Dispose()

if ($StoreSource) {
    $full = [Drawing.Bitmap]::FromFile((Resolve-Path $StoreSource))
    $store = New-Object Drawing.Bitmap 512, 512
    $g = [Drawing.Graphics]::FromImage($store)
    $g.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.DrawImage($full, 0, 0, 512, 512); $g.Dispose()
    $out = Join-Path $PSScriptRoot 'play-store-icon-512.png'
    $store.Save($out, [Drawing.Imaging.ImageFormat]::Png); $store.Dispose(); $full.Dispose()
    "wrote $out"
}
