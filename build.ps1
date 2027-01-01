# Builds build\afterglow.apk. Add -Install to put it on a phone connected by USB.
# -Friends builds build\afterglow-friends.apk instead: its own app ID and key, registered with Google for sharing.
# -Test builds build\afterglow-battery-test.apk: the friends app plus a Battery log switch (code in test\). For testing only,
# never share it. It installs over the friends app; build with -Friends -Install to go back.
param([switch]$Install, [switch]$Friends, [switch]$Test)
$ErrorActionPreference = 'Stop'
$tools = "$env:USERPROFILE\android-toolchain"
$jdk = (Get-ChildItem "$tools\jdk" -Directory | Select-Object -First 1).FullName + '\bin'
$bt = "$tools\build-tools\android-16"
$sdk = "$tools\platform\android-36\android.jar"
$out = "$PSScriptRoot\build"
$key = "$PSScriptRoot\debug.keystore"
$pass = 'pass:android'
$apk = "$out\afterglow.apk"
$rename = @()
$manifest = "$PSScriptRoot\AndroidManifest.xml"
$version = '3.20'
$code = '33'
$sources = @("$PSScriptRoot\src", "$out\gen")
if ($Friends -or $Test) {
    $key = "$env:USERPROFILE\afterglow-keys\afterglow-friends.jks"
    $pass = "file:$env:USERPROFILE\afterglow-keys\afterglow-friends-password.txt"
    $apk = "$out\afterglow-friends.apk"
    $rename = @('--rename-manifest-package', 'app.afterglow.friends')
    if (-not (Test-Path $key)) { throw "The friends key is missing: $key" }
    # Only this copy updates itself from GitHub: a store does that by itself, and doesn't allow this permission. The other one
    # lets it ask to stay awake; a third one is for telling about new versions; a store wants that to be done in the phone's settings. And only this one has Instant open
    # (Assistant.java): a store may not approve of an assistant that only draws.
    New-Item -ItemType Directory -Force $out | Out-Null
    $plain = Get-Content $manifest -Raw
    $manifest = "$out\AndroidManifest-friends.xml"
    $instant = @'
        <service android:name=".Assistant" android:exported="true" android:label="Afterglow"
            android:permission="android.permission.BIND_VOICE_INTERACTION">
            <intent-filter>
                <action android:name="android.service.voice.VoiceInteractionService" />
            </intent-filter>
            <meta-data android:name="android.voice_interaction" android:resource="@xml/assistant" />
        </service>
        <service android:name=".AssistantWindow" android:exported="true"
            android:permission="android.permission.BIND_VOICE_INTERACTION" />
        <service android:name=".AssistantEar" android:exported="true" android:label="Afterglow">
            <intent-filter>
                <action android:name="android.speech.RecognitionService" />
            </intent-filter>
        </service>
    </application>
'@
    $plain = $plain.Replace('    </application>', $instant)
    $plain.Replace('    <application ', "    <uses-permission android:name=`"android.permission.REQUEST_INSTALL_PACKAGES`" />`n    <uses-permission android:name=`"android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`" />`n    <uses-permission android:name=`"android.permission.POST_NOTIFICATIONS`" />`n    <application ") |
        Set-Content $manifest
}

function Invoke-Step {
    param([string]$Exe, [string[]]$Arguments)
    & $Exe @Arguments
    if ($LASTEXITCODE) { throw "$(Split-Path $Exe -Leaf) failed" }
}

New-Item -ItemType Directory -Force "$out\gen", "$out\classes", "$out\dex" | Out-Null
if ($Test) {
    $apk = "$out\afterglow-battery-test.apk"
    $sources += "$PSScriptRoot\test"
    $plain = Get-Content $manifest -Raw
    $manifest = "$out\AndroidManifest-test.xml"
    # An update from GitHub would replace the test, so this copy doesn't ask to install any.
    $plain.Replace('<application ', '<application android:name=".TestApp" ') -replace '.*REQUEST_INSTALL_PACKAGES.*\r?\n', '' | Set-Content $manifest
}
Get-ChildItem "$out\classes" -Recurse -Filter *.class | Remove-Item

Invoke-Step "$bt\aapt2.exe" @('compile', '--dir', "$PSScriptRoot\res", '-o', "$out\res.zip")
Invoke-Step "$bt\aapt2.exe" (@('link', '-o', "$out\raw.apk", '-I', $sdk,
    '--manifest', $manifest, '--java', "$out\gen", '-A', "$PSScriptRoot\assets",
    '--min-sdk-version', '33', '--target-sdk-version', '36',
    '--version-code', $code, '--version-name', $version, "$out\res.zip") + $rename)

$src = (Get-ChildItem $sources -Recurse -Filter *.java).FullName
Invoke-Step "$jdk\javac.exe" (@('-encoding', 'UTF-8', '-source', '17', '-target', '17', '-Xlint:all,-options,-serial',
    '-cp', $sdk, '-d', "$out\classes") + $src)
$classes = (Get-ChildItem "$out\classes" -Recurse -Filter *.class).FullName
Invoke-Step "$jdk\java.exe" (@('-cp', "$bt\lib\d8.jar", 'com.android.tools.r8.D8', '--release',
    '--min-api', '33', '--lib', $sdk, '--output', "$out\dex") + $classes)

Invoke-Step "$jdk\jar.exe" @('uf', "$out\raw.apk", '-C', "$out\dex", 'classes.dex')
Invoke-Step "$bt\zipalign.exe" @('-f', '-p', '4', "$out\raw.apk", $apk)
if (-not (Test-Path $key)) {
    Invoke-Step "$jdk\keytool.exe" @('-genkeypair', '-keystore', $key, '-storepass', 'android', '-keypass', 'android',
        '-alias', 'debug', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000', '-dname', 'CN=Music Box Debug')
}
Invoke-Step "$jdk\java.exe" @('-jar', "$bt\lib\apksigner.jar", 'sign', '--ks', $key, '--ks-pass', $pass, $apk)
Invoke-Step "$jdk\java.exe" @('-jar', "$bt\lib\apksigner.jar", 'verify', $apk)
"Built $apk"
if ($Install) { Invoke-Step 'adb' @('install', '-r', $apk) }
