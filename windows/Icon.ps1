Add-Type -AssemblyName System.Drawing
$b = [System.Drawing.Bitmap]::new(256,256)
$g = [System.Drawing.Graphics]::FromImage($b)
$g.SmoothingMode='AntiAlias'
$g.Clear([System.Drawing.ColorTranslator]::FromHtml('#29389C'))
function Draw-Shape($color, $coords) {
  $points = for ($i=0;$i -lt $coords.Length;$i+=2){[System.Drawing.Point]::new($coords[$i],$coords[$i+1])}
  $g.FillPolygon([System.Drawing.SolidBrush]::new([System.Drawing.ColorTranslator]::FromHtml($color)),[System.Drawing.Point[]]$points)
}
Draw-Shape '#FFFFFF' @(39,59,90,59,129,147,105,199)
Draw-Shape '#00E5F5' @(105,199,165,59,217,59,150,199)
Draw-Shape '#FFFFFF' @(105,199,164,109,196,59,202,59,169,113)
$g.FillEllipse([System.Drawing.Brushes]::White,156,98,24,24)
$ico=[System.Drawing.Icon]::FromHandle($b.GetHicon())
$file=[IO.File]::Create((Join-Path $pwd 'app.ico'))
$ico.Save($file)
$file.Close()
