#Requires -Version 7.3
# Render the two WiX bitmap resources from the app icon. All UI text stays native.
using namespace System.Drawing
using namespace System.Drawing.Drawing2D
param([Parameter(Mandatory)][string]$OutputDirectory)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing.Common
$icon=[Image]::FromFile((Resolve-Path "$PSScriptRoot/../assets/lock-on.png").Path)
try {
    foreach ($kind in 'banner','dialog') {
        $banner=$kind -eq 'banner'
        $height=if ($banner) {58} else {312}
        $bmp=[Bitmap]::new(986, 2*$height, [Imaging.PixelFormat]::Format24bppRgb)
        $g=[Graphics]::FromImage($bmp)
        $ink=[LinearGradientBrush]::new([Rectangle]::new(0,0,493,$height), [Color]::FromArgb(20,39,74), [Color]::FromArgb(38,86,180), 60.0)
        $accent=[SolidBrush]::new([Color]::FromArgb(85,163,213,255))
        $edge=[Pen]::new([Color]::FromArgb(120,181,221,255),1.5)
        try {
            $g.ScaleTransform(2,2)
            $g.SmoothingMode=[SmoothingMode]::AntiAlias
            $g.InterpolationMode=[InterpolationMode]::HighQualityBicubic
            $g.Clear([Color]::White)
            if ($banner) {
                $g.FillPolygon($ink,[Point[]]@([Point]::new(378,0),[Point]::new(493,0),[Point]::new(493,58),[Point]::new(346,58)))
                $g.FillPolygon($accent,[Point[]]@([Point]::new(396,0),[Point]::new(410,0),[Point]::new(378,58),[Point]::new(364,58)))
                $g.DrawLine($edge,415,0,383,58)
                $g.DrawImage($icon,434,10,38,38)
            } else {
                $g.FillRectangle($ink,0,0,157,$height)
                $g.SetClip([Rectangle]::new(0,0,157,$height))
                $g.FillPolygon($accent,[Point[]]@([Point]::new(0,220),[Point]::new(157,268),[Point]::new(157,312),[Point]::new(0,312)))
                $g.DrawLine($edge,0,253,157,301)
                # A fan of cards on the welcome, progress and completion pages.
                $g.TranslateTransform(78.5,147)
                foreach ($angle in -15,15,0) {
                    $state=$g.Save()
                    $g.RotateTransform($angle)
                    $g.TranslateTransform(($angle*1.55),[math]::Abs($angle)*0.7)
                    $g.FillRectangle($ink,-36,-50,72,100)
                    $g.DrawRectangle($edge,-36,-50,72,100)
                    $g.Restore($state)
                }
                $g.DrawImage($icon,-23,-23,46,46)
            }
            if (!$banner) {
                $stack=$bmp.Clone([Rectangle]::new(0,0,314,$bmp.Height),$bmp.PixelFormat)
                try { $stack.Save((Join-Path $OutputDirectory 'stack.bmp'),[Imaging.ImageFormat]::Bmp) }
                finally { $stack.Dispose() }
            }
            $bmp.Save((Join-Path $OutputDirectory "$kind.bmp"),[Imaging.ImageFormat]::Bmp)
        } finally {
            $edge.Dispose()
            $accent.Dispose()
            $ink.Dispose()
            $g.Dispose()
            $bmp.Dispose()
        }
    }
} finally { $icon.Dispose() }
