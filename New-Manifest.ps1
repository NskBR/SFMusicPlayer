param([Parameter(Mandatory)][string]$Directory,[string]$Notes="")
$ErrorActionPreference="Stop"
$meta=Get-Content "$PSScriptRoot/app/build/outputs/apk/release/output-metadata.json" -Raw |ConvertFrom-Json
$version=$meta.elements[0]
if($meta.applicationId -ne "br.sf.musicplayer"){throw "Pacote incorreto"}
$hash=(Get-FileHash -Algorithm SHA256 "$Directory/SFMusicPlayer.apk").Hash.ToLowerInvariant()
$json=[ordered]@{versionCode=$version.versionCode;versionName=$version.versionName;sha256=$hash;sizeBytes=(Get-Item "$Directory/SFMusicPlayer.apk").Length;notes=$Notes}|ConvertTo-Json
[IO.File]::WriteAllText((Join-Path (Resolve-Path $Directory).Path "latest.json"),$json,[Text.UTF8Encoding]::new($false))
