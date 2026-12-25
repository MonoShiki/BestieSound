param($Jar="$PSScriptRoot\..\.sdk\platform\android-35\android.jar", $Jdk=(Get-ChildItem 'C:\Program Files\Java\jdk-*' -Directory | Sort-Object Name -Descending | Select-Object -First 1).FullName)
$ErrorActionPreference='Stop'
Push-Location "$PSScriptRoot\.."
try {
    New-Item 'build\tests' -ItemType Directory -Force | Out-Null
    & "$Jdk\bin\javac.exe" --release 11 -encoding UTF-8 -cp $Jar -d build\tests src\main\java\dev\duo\listen\Routes.java tests\RoutesTest.java
    if($LASTEXITCODE){throw 'Compilation failed'}
    & "$Jdk\bin\java.exe" -cp build\tests dev.duo.listen.RoutesTest
    if($LASTEXITCODE){throw 'Test failed'}
} finally {Pop-Location}
