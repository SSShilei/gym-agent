# Compare full frames at equal logical widths. No cropping, masking or edits.
param([switch]$CoachUpdate)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$base = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$dest = New-Item -ItemType Directory -Force (Join-Path $base 'build/compare22')
$pairs = [ordered]@{
  'today'='today'; 'today-rest'='today-rest'; 'today-complete'='today-complete'
  'picker'='more-picker'
  'plan'='plan'; 'edit'='edit'; 'fill'='fill'; 'filled'='filled'
  'coach-welcome-live'='welcome'; 'coach-question'='coach-q2'; 'coach-card'='coach-card'
  'coach-confirm'='coach-detail'; 'coach-receipt'='coach-receipt'; 'coach-stream'='coach-stream'
  'coach-interrupt'='coach-interrupt'; 'coach-ideas'='suggestions'; 'coach-choice'='chosen'
  'coach-decision'='decision'; 'coach-report'='report'; 'evidence'='evidence'
  'training-collapsed'='training-collapsed'; 'training-expanded'='training-expanded'
  'rest-normal'='rest-normal'; 'rest-ten'='last-ten'; 'finish-review'='finish-review'
  'history'='history'; 'body'='body'; 'waist'='health-waist'; 'diary'='diary'
  'today-active'='more-active'
  'today-rest-day'='more-rest-day'
  'today-empty'='more-rest-day'
  'training-undo'='more-undo'
  'plan-each'='more-each'
  'plan-rest'='more-rest'
  'history-day'='more-filter'
  'history-report'='more-detail'
  'history-review'='more-proof'
  'history-week'='more-bucket'
  'history-details'='more-details'
  'body-goal'='more-goal'
  'body-measure'='more-measure'
  'diary-add'='more-food'
  'diary-saved'='more-food-saved'
  'today-updated'='more-updated'
  'coach-choice-empty'='more-empty'
  'coach-week-drill'='more-third'
  'coach-week-details'='more-details'
  'coach-review-seven'='more-seven'
  'coach-history'='more-sessions'
  'coach-history-resume'='coach-q2'
  'coach-reopened-decision'='audit9-decision'
  'coach-import-plan'='audit9-import'
  'coach-future-selection'='chosen'
  'coach-future-decision'='audit9-decision'
  'coach-stopped'='coach-interrupt'
  'coach-expired'='choices'
}
if ($CoachUpdate) {
  $pairs = [ordered]@{}
  foreach ($name in 'coach-free','coach-day','coach-sets','coach-prefill','coach-daily-edit','coach-welcome-live','coach-question','coach-dates') {
    $pairs[$name]=$name
  }
  $pairs['coach-history-resume']='coach-experience'
}
$font = [Drawing.Font]::new('Segoe UI',12,[Drawing.FontStyle]::Bold)
try {
  foreach ($name in $pairs.Keys) {
    $ref = [Drawing.Image]::FromFile((Join-Path $base ("build/prototype22/360/"+$pairs[$name]+".png")))
    $actual = [Drawing.Image]::FromFile((Join-Path $base "build/device22/$name.png"))
    $rh = [int]($ref.Height*360/$ref.Width)
    $ah = [int]($actual.Height*360/$actual.Width)
    $frame = [Drawing.Bitmap]::new(756,([Math]::Max($rh,$ah)+52))
    $g = [Drawing.Graphics]::FromImage($frame)
    try {
      $g.Clear([Drawing.Color]::FromArgb(226,233,246))
      $g.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
      $g.DrawString('HTML   /   360 px',$font,[Drawing.Brushes]::MidnightBlue,12,10)
      $g.DrawString('ANDROID   /   360 dp',$font,[Drawing.Brushes]::MidnightBlue,384,10)
      $g.DrawImage($ref,12,40,360,$rh)
      $g.DrawImage($actual,384,40,360,$ah)
      $frame.Save((Join-Path $dest.FullName "$name.png"),[Drawing.Imaging.ImageFormat]::Png)
    } finally {
      $g.Dispose()
      $frame.Dispose()
      $actual.Dispose()
      $ref.Dispose()
    }
  }
} finally { $font.Dispose() }
Write-Output ("Compared "+$pairs.Count+" screen states.")
