[xml]$svg=Get-Content "$PSScriptRoot/logo.svg" -Raw
foreach($name in "icon","ic_status"){
    $paths=foreach($path in $svg.svg.path){
        $fill=if($name -eq "ic_status"){"#ffffff"}else{$path.fill}
        '    <path android:fillColor="'+$fill+'" android:pathData="'+$path.d+'"/>'
    }
    $xml=@('<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="48dp" android:height="48dp" android:viewportWidth="100" android:viewportHeight="100">')+$paths+'</vector>'
    Set-Content "$PSScriptRoot/app/src/main/res/drawable/$name.xml" $xml -Encoding utf8
}
# The SVG circle is the launcher background. Keep the notification mask transparent.
$background = $svg.svg.circle.fill
if ($background -notmatch '^#[0-9A-Fa-f]{6}$') { throw "Fundo SVG inválido" }
Set-Content "$PSScriptRoot/app/src/main/res/values/colors.xml" ('<resources><color name="launcher_black">'+$background+'</color></resources>') -Encoding utf8
