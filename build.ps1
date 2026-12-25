param($Jar="$PSScriptRoot\.sdk\platform\android-35\android.jar",
      $Tools="$PSScriptRoot\.sdk\tools\android-15",
      $Jdk=(Get-ChildItem 'C:\Program Files\Java\jdk-*' -Directory | Sort-Object Name -Descending | Select-Object -First 1).FullName)
$ErrorActionPreference='Stop'
function Invoke-BuildStep($exe, [string[]]$parameters){
    & $exe @parameters
    if ($LASTEXITCODE -ne 0) { throw "$exe failed ($LASTEXITCODE)" }
}
Push-Location $PSScriptRoot
try {
    foreach($rootBuild in @($false,$true)){
    $out="build\"+[Guid]::NewGuid().ToString()
    New-Item "$out\classes" -ItemType Directory -Force | Out-Null
    $src='src\main\java\dev\duo\listen'
    $manifest='AndroidManifest.xml'
    $apk='Duo.apk'
    if($rootBuild){
        $apk='BestieSound-Root.apk'
        $manifest="$out\AndroidManifest.xml"
        $xml=(Get-Content AndroidManifest.xml -Raw).Replace('package="dev.duo.listen"', 'package="dev.duo.listen.root"').Replace('android:label="BestieSound"', 'android:label="BestieSound Root"').Replace('android:name=".MainActivity"', 'android:name="dev.duo.listen.RootActivity"').Replace('android:name=".Relay"', 'android:name="dev.duo.listen.Relay"').Replace('<application ', '<queries><package android:name="org.lineageos.dualaudio"/></queries><application ')
        [IO.File]::WriteAllText((Join-Path $PWD $manifest),$xml)
    }
    $sources=@('-encoding','UTF-8','--release','11','-classpath',$Jar,'-d',"$out\classes","$src\MainActivity.java","$src\Relay.java","$src\Routes.java","$src\SystemGroup.java")
    if($rootBuild){$sources+='RootActivity.java'}
    Invoke-BuildStep "$Jdk\bin\javac.exe" $sources
    Invoke-BuildStep "$Jdk\bin\jar.exe" @('cf',"$out\app.jar",'-C',"$out\classes",'.')
    Invoke-BuildStep "$Jdk\bin\java.exe" @('-cp',"$Tools\lib\d8.jar",'com.android.tools.r8.D8','--min-api','29','--lib',$Jar,'--output',$out,"$out\app.jar")
    Invoke-BuildStep "$Tools\aapt2.exe" @('compile','--dir','src/main/res','-o',"$out\res.zip")
    Invoke-BuildStep "$Tools\aapt2.exe" @('link','-I',$Jar,'--manifest',$manifest,'-o',"$out\base.apk","$out\res.zip")
    Invoke-BuildStep "$Jdk\bin\jar.exe" @('uf',"$out\base.apk",'-C',$out,'classes.dex')
    Invoke-BuildStep "$Tools\zipalign.exe" @('4',"$out\base.apk","$out\aligned.apk")
    if (!(Test-Path 'duo-debug.jks')){
        Invoke-BuildStep "$Jdk\bin\keytool.exe" @('-genkeypair','-keystore','duo-debug.jks','-storepass','android','-keypass','android','-alias','debug','-dname','CN=Duo Debug','-keyalg','RSA','-validity','3650')
    }
    Invoke-BuildStep "$Jdk\bin\java.exe" @('-jar',"$Tools\lib\apksigner.jar",'sign','--ks','duo-debug.jks','--ks-pass','pass:android','--out',$apk,"$out\aligned.apk")
    Invoke-BuildStep "$Jdk\bin\java.exe" @('-jar',"$Tools\lib\apksigner.jar",'verify','--verbose',$apk)
    }
} finally { Pop-Location }
