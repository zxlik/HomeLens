# Run from a fresh clone. Existing binaries are verified, never silently replaced.
$ErrorActionPreference='Stop'
$work=Join-Path $PSScriptRoot '.work'
New-Item -ItemType Directory -Force $work | Out-Null
function Get-CheckedFile($Url,$Destination,$Expected){
    if(!(Test-Path -LiteralPath $Destination)){
        Invoke-WebRequest -Uri $Url -OutFile "$Destination.download" -UseBasicParsing
        if((Get-FileHash -LiteralPath "$Destination.download").Hash -ne $Expected){throw "Download checksum mismatch: $Destination"}
        Move-Item -LiteralPath "$Destination.download" -Destination $Destination
    }
    if((Get-FileHash -LiteralPath $Destination).Hash -ne $Expected){throw "Checksum mismatch: $Destination"}
}
Get-CheckedFile 'https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/3.6.5/libvlc-all-3.6.5.aar' (Join-Path $PSScriptRoot 'Android/libvlc.aar') '6a15a1f7acd0738a31acce0c7e5eb6f5f340b62e6b64d8f83df547da56a44b47'
$tools=Join-Path $PSScriptRoot 'Win10/tools'
$expected=@{'ffmpeg.exe'='3256173F3F8BFFD7DF12227C68ADF68025EDB1832273A9530688A7BB1ED8EDEC';'magick.exe'='555AFEFF63894B31D38C794F28952416F02FECCDC4B897D911A7F590F7410608'}
$bundle=Join-Path $work 'HomeLens-2.3.1-Win10-Android.zip'
Add-Type -AssemblyName System.IO.Compression.FileSystem
foreach($name in $expected.Keys){
    $target=Join-Path $tools $name
    if(!(Test-Path -LiteralPath $target)){
        Get-CheckedFile 'https://github.com/zxlik/HomeLens/releases/download/v2.3.1/HomeLens-2.3.1-Win10-Android.zip' $bundle '2D2ABFDD8C026993ABE376A945CA04145EF59B9D260FB1F88CFD8999C4E32CB8'
        $zip=[IO.Compression.ZipFile]::OpenRead($bundle)
        try{ [IO.Compression.ZipFileExtensions]::ExtractToFile($zip.GetEntry("HomeLens-Windows/tools/$name"),$target) }
        finally{$zip.Dispose()}
    }
    if((Get-FileHash $target).Hash -ne $expected[$name]){throw "Checksum mismatch: $name"}
}
Write-Host 'HomeLens dependencies verified.'
